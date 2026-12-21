package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.json.JSONArray
import org.json.JSONObject

/**
 * Native weather provider behind `dataProjection {kind:"weather"}`
 * (widgets redesign §4). Widget JavaScript has no network
 * (`connect-src 'none'` plus intercept-all), and that stays:
 * consented data must have no egress path from a widget
 * document. Instead the host fetches Open-Meteo and the widget
 * renders the narrow projection, under the same per-widget
 * consent as every other kind.
 *
 * Bounds: two fixed HTTPS hosts, no redirects off-host, ~5 s
 * connect/read timeouts, response size cap, single-flight per
 * normalised city (one lock for the whole provider; weather is
 * cached 30 minutes so contention is negligible), geocode
 * cached indefinitely per city string, forecast cache in
 * private storage served stale on network failure rather than
 * blanking. No location permission and no GPS fallback: the
 * city is manual, supplied by the widget from its own state.
 * Open-Meteo data is CC BY 4.0; the widget footer attributes it.
 *
 * Abuse bound: a consented weather widget can query arbitrary
 * city names. Egress is limited to the two fixed hosts with a
 * city string as the only payload, rate-limited by cache and
 * single-flight. That is the accepted cost, same shape as the
 * agenda projection's hours parameter.
 */
internal object DikcizWeatherProvider {
    const val UNITS_FAHRENHEIT = "fahrenheit"
    const val UNITS_CELSIUS = "celsius"
    val UNITS = setOf(UNITS_FAHRENHEIT, UNITS_CELSIUS)

    const val REASON_CITY_NOT_FOUND = "city_not_found"
    const val REASON_NETWORK_UNAVAILABLE = "network_unavailable"
    const val REASON_PROVIDER_ERROR = "provider_error"

    private const val GEOCODE_HOST = "geocoding-api.open-meteo.com"
    private const val FORECAST_HOST = "api.open-meteo.com"
    private const val CACHE_FILE_NAME = "weather-cache.json"
    private const val CACHE_MILLISECONDS = 30 * 60 * 1000L
    private const val TIMEOUT_MILLISECONDS = 5_000
    private const val MAXIMUM_RESPONSE_BYTES = 512 * 1024
    private const val MAXIMUM_CITY_CHARACTERS = 80
    private const val MAXIMUM_CACHE_ENTRIES = 32

    private val lock = Any()

    /** Test seam: replaces the HTTPS fetch. */
    @Volatile
    internal var fetchForTest: ((String) -> String?)? = null

    /** Test seam: in-memory cache instead of private storage. */
    @Volatile
    internal var cacheForTest: JSONObject? = null

    fun validateCity(city: String): String? {
        val trimmed = city.trim()
        return when {
            trimmed.isEmpty() -> "city is required"
            trimmed.length > MAXIMUM_CITY_CHARACTERS ->
                "city is too long"
            trimmed.any(Char::isISOControl) -> "city is invalid"
            else -> null
        }
    }

    internal fun normalizeCity(city: String): String =
        city.trim().lowercase().replace(Regex("\\s+"), " ")

    /**
     * Projection document (without kind/fieldsVersion, which the
     * caller stamps): available with place/current/today/hourly/
     * daily, or unavailable with a plain reason.
     */
    // detekt: parse fallback - provider forecast parse failure serves stale cache or provider_error unavailable
    @Suppress("TooGenericExceptionCaught")
    fun projection(
        context: Context,
        city: String,
        units: String,
        nowMilliseconds: Long = System.currentTimeMillis(),
    ): JSONObject = synchronized(lock) {
        val normalized = normalizeCity(city)
        val cache = loadCache(context)
        // v2: forecasts cached before the fields-version-2
        // shape (daily/hourly precipitation, place time zone)
        // must not be served as if they carried it.
        val forecastKey = "v2|$normalized|$units"
        val cachedForecast = cache.optJSONObject("forecasts")
            ?.optJSONObject(forecastKey)
        if (cachedForecast != null &&
            nowMilliseconds -
            cachedForecast.optLong("fetchedAtMilliseconds") <
            CACHE_MILLISECONDS
        ) {
            return@synchronized JSONObject(cachedForecast.toString())
                .put("stale", false)
        }
        val place = geocode(context, cache, normalized)
            ?: return@synchronized unavailable(REASON_CITY_NOT_FOUND)
        val forecast = fetch(forecastUrl(place, units))
        if (forecast == null) {
            // Network/provider failure: stale cache beats a blank
            // widget; no cache is an honest unavailable.
            return@synchronized if (cachedForecast != null) {
                JSONObject(cachedForecast.toString()).put("stale", true)
            } else {
                unavailable(REASON_NETWORK_UNAVAILABLE)
            }
        }
        val parsed = try {
            parseForecast(
                JSONObject(forecast),
                place,
                units,
                nowMilliseconds,
            )
        } catch (_: Exception) {
            return@synchronized if (cachedForecast != null) {
                JSONObject(cachedForecast.toString()).put("stale", true)
            } else {
                unavailable(REASON_PROVIDER_ERROR)
            }
        }
        storeForecast(context, cache, forecastKey, parsed)
        parsed.put("stale", false)
    }

    private fun unavailable(reason: String): JSONObject = JSONObject()
        .put("state", "unavailable")
        .put("reason", reason)
        .put("items", JSONArray())

    internal data class Place(
        val name: String,
        val region: String,
        val country: String,
        val latitude: Double,
        val longitude: Double,
        val timeZone: String = "",
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("name", name)
            .put("region", region)
            .put("country", country)
            .put("latitude", latitude)
            .put("longitude", longitude)
            .put("timeZone", timeZone)

        companion object {
            fun fromJson(document: JSONObject): Place? {
                val latitude = document.optDouble("latitude", Double.NaN)
                val longitude = document.optDouble("longitude", Double.NaN)
                if (!latitude.isFinite() || !longitude.isFinite()) {
                    return null
                }
                return Place(
                    name = document.optString("name"),
                    region = document.optString("region"),
                    country = document.optString("country"),
                    latitude = latitude,
                    longitude = longitude,
                    // Places cached before timeZone existed read
                    // back blank; parseForecast then falls back
                    // to the forecast document's own timezone.
                    // An invalid cached zone reads back blank
                    // too, never through to the widget.
                    timeZone = DikcizWeatherProvider.validTimeZone(
                        document.optString("timeZone"),
                    ) ?: "",
                )
            }
        }
    }

    // detekt: parse fallback - geocode response parse failure is city-not-found (null)
    @Suppress("TooGenericExceptionCaught")
    private fun geocode(
        context: Context,
        cache: JSONObject,
        normalizedCity: String,
    ): Place? {
        cache.optJSONObject("places")?.optJSONObject(normalizedCity)
            ?.let { cached -> Place.fromJson(cached)?.let { return it } }
        val encoded = URLEncoder.encode(normalizedCity, "UTF-8")
        val body = fetch(
            "https://$GEOCODE_HOST/v1/search?name=$encoded" +
                "&count=1&language=en&format=json",
        ) ?: return null
        val place = try {
            parseGeocode(JSONObject(body))
        } catch (_: Exception) {
            null
        } ?: return null
        val places = cache.optJSONObject("places") ?: JSONObject()
        if (places.length() >= MAXIMUM_CACHE_ENTRIES) {
            // Bounded private cache: drop the whole geocode map
            // rather than tracking LRU for a city picker.
            places.keys().asSequence().toList()
                .forEach(places::remove)
        }
        places.put(normalizedCity, place.toJson())
        cache.put("places", places)
        saveCache(context, cache)
        return place
    }

    internal fun parseGeocode(document: JSONObject): Place? {
        val result = document.optJSONArray("results")
            ?.optJSONObject(0) ?: return null
        val latitude = result.optDouble("latitude", Double.NaN)
        val longitude = result.optDouble("longitude", Double.NaN)
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        return Place(
            name = result.optString("name").take(80),
            region = result.optString("admin1").take(80),
            country = result.optString("country").take(80),
            latitude = latitude,
            longitude = longitude,
            timeZone = validTimeZone(
                result.optString("timezone").take(64),
            ) ?: "",
        )
    }

    /**
     * A provider-supplied zone id the widget can actually
     * use, or null: blank and anything [ZoneId.of] rejects
     * (junk, a truncated name) is null, so `place.timeZone`
     * falls back to JSON null instead of handing the widget
     * a zone its date handling would throw on.
     */
    // detekt: parse probe - provider zone id rejected by ZoneId.of falls back to null
    @Suppress("TooGenericExceptionCaught")
    internal fun validTimeZone(value: String): String? {
        val candidate = value.trim()
        if (candidate.isEmpty()) return null
        return try {
            ZoneId.of(candidate)
            candidate
        } catch (_: Exception) {
            null
        }
    }

    internal fun forecastUrl(place: Place, units: String): String {
        val temperatureUnit =
            if (units == UNITS_CELSIUS) "celsius" else "fahrenheit"
        val windUnit = if (units == UNITS_CELSIUS) "kmh" else "mph"
        return "https://$FORECAST_HOST/v1/forecast" +
            "?latitude=${place.latitude}&longitude=${place.longitude}" +
            "&current=temperature_2m,apparent_temperature," +
            "relative_humidity_2m,weather_code,is_day,wind_speed_10m," +
            "precipitation" +
            "&hourly=temperature_2m,weather_code," +
            "precipitation_probability,precipitation" +
            "&daily=weather_code,temperature_2m_max," +
            "temperature_2m_min,precipitation_probability_max," +
            "sunrise,sunset" +
            "&timezone=auto&forecast_days=4" +
            "&temperature_unit=$temperatureUnit" +
            "&wind_speed_unit=$windUnit"
    }

    /** WMO weather code to the projection's condition enum. */
    internal fun conditionForCode(code: Int): String = when (code) {
        0 -> "clear"
        1, 2 -> "partlyCloudy"
        3 -> "cloudy"
        45, 48 -> "fog"
        51, 53, 55, 56, 57 -> "drizzle"
        61, 63, 65, 66, 67, 80, 81, 82 -> "rain"
        71, 73, 75, 77, 85, 86 -> "snow"
        95, 96, 99 -> "thunderstorm"
        else -> "unknown"
    }

    internal fun parseForecast(
        document: JSONObject,
        placeName: String,
        placeRegion: String,
        placeCountry: String,
        units: String,
        fetchedAtMilliseconds: Long,
        placeTimeZone: String = "",
    ): JSONObject {
        val offsetSeconds = document.optLong("utc_offset_seconds", 0)
        val current = document.getJSONObject("current")
        val hourly = document.optJSONObject("hourly")
        val daily = document.optJSONObject("daily")
        val result = JSONObject()
            .put("state", "available")
            .put(
                "place",
                JSONObject()
                    .put("name", placeName)
                    .put("region", placeRegion)
                    .put("country", placeCountry)
                    .put(
                        "timeZone",
                        validTimeZone(document.optString("timezone"))
                            ?: validTimeZone(placeTimeZone)
                            ?: JSONObject.NULL,
                    ),
            )
            .put("units", units)
            .put(
                "current",
                JSONObject()
                    .put(
                        "temperature",
                        numberOrNull(current, "temperature_2m"),
                    )
                    .put(
                        "apparentTemperature",
                        numberOrNull(current, "apparent_temperature"),
                    )
                    .put(
                        "humidityPercent",
                        numberOrNull(current, "relative_humidity_2m"),
                    )
                    .put(
                        "condition",
                        conditionForCode(current.optInt("weather_code", -1)),
                    )
                    .put("isDay", current.optInt("is_day", 1) != 0)
                    .put(
                        "windSpeed",
                        numberOrNull(current, "wind_speed_10m"),
                    )
                    .put(
                        "precipitation",
                        numberOrNull(current, "precipitation"),
                    ),
            )
            .put("fetchedAtMilliseconds", fetchedAtMilliseconds)
            .put("items", JSONArray())
        if (daily != null) {
            val dates = daily.optJSONArray("time")
            if (dates != null && dates.length() > 0) {
                result.put(
                    "today",
                    JSONObject()
                        .put(
                            "high",
                            arrayNumberOrNull(
                                daily, "temperature_2m_max", 0,
                            ),
                        )
                        .put(
                            "low",
                            arrayNumberOrNull(
                                daily, "temperature_2m_min", 0,
                            ),
                        )
                        .put(
                            "precipitationProbabilityPercent",
                            arrayNumberOrNull(
                                daily,
                                "precipitation_probability_max",
                                0,
                            ),
                        )
                        .put(
                            "sunriseMilliseconds",
                            arrayTimeOrNull(daily, "sunrise", 0, offsetSeconds),
                        )
                        .put(
                            "sunsetMilliseconds",
                            arrayTimeOrNull(daily, "sunset", 0, offsetSeconds),
                        ),
                )
                val days = JSONArray()
                for (index in 0 until minOf(4, dates.length())) {
                    days.put(
                        JSONObject()
                            .put("date", dates.optString(index))
                            .put(
                                "condition",
                                conditionForCode(
                                    daily.optJSONArray("weather_code")
                                        ?.optInt(index, -1) ?: -1,
                                ),
                            )
                            .put(
                                "high",
                                arrayNumberOrNull(
                                    daily, "temperature_2m_max", index,
                                ),
                            )
                            .put(
                                "low",
                                arrayNumberOrNull(
                                    daily, "temperature_2m_min", index,
                                ),
                            )
                            .put(
                                "precipitationProbabilityPercent",
                                arrayNumberOrNull(
                                    daily,
                                    "precipitation_probability_max",
                                    index,
                                ),
                            ),
                    )
                }
                result.put("daily", days)
            }
        }
        if (hourly != null) {
            val times = hourly.optJSONArray("time")
            val hours = JSONArray()
            if (times != null) {
                var taken = 0
                for (index in 0 until times.length()) {
                    if (taken >= 12) break
                    val at = isoToMilliseconds(
                        times.optString(index),
                        offsetSeconds,
                    ) ?: continue
                    if (at < fetchedAtMilliseconds - 3_600_000L) continue
                    hours.put(
                        JSONObject()
                            .put("atMilliseconds", at)
                            .put(
                                "temperature",
                                arrayNumberOrNull(
                                    hourly, "temperature_2m", index,
                                ),
                            )
                            .put(
                                "condition",
                                conditionForCode(
                                    hourly.optJSONArray("weather_code")
                                        ?.optInt(index, -1) ?: -1,
                                ),
                            )
                            .put(
                                "precipitationProbabilityPercent",
                                arrayNumberOrNull(
                                    hourly,
                                    "precipitation_probability",
                                    index,
                                ),
                            )
                            .put(
                                "precipitationMillimeters",
                                arrayNumberOrNull(
                                    hourly, "precipitation", index,
                                ),
                            ),
                    )
                    taken++
                }
            }
            result.put("hourly", hours)
        }
        return result
    }

    private fun parseForecast(
        document: JSONObject,
        place: Place,
        units: String,
        fetchedAtMilliseconds: Long,
    ): JSONObject = parseForecast(
        document,
        place.name,
        place.region,
        place.country,
        units,
        fetchedAtMilliseconds,
        place.timeZone,
    )

    private fun numberOrNull(document: JSONObject, key: String): Any {
        val value = document.opt(key) as? Number
            ?: return JSONObject.NULL
        return if (value.toDouble().isFinite()) value else JSONObject.NULL
    }

    private fun arrayNumberOrNull(
        document: JSONObject,
        key: String,
        index: Int,
    ): Any {
        val value = document.optJSONArray(key)?.opt(index) as? Number
            ?: return JSONObject.NULL
        return if (value.toDouble().isFinite()) value else JSONObject.NULL
    }

    private fun arrayTimeOrNull(
        document: JSONObject,
        key: String,
        index: Int,
        offsetSeconds: Long,
    ): Any = document.optJSONArray(key)?.optString(index)
        ?.let { isoToMilliseconds(it, offsetSeconds) }
        ?: JSONObject.NULL

    /** Open-Meteo local ISO time plus its UTC offset to epoch ms. */
    // detekt: parse fallback - provider timestamp/offset parse failure is a null time
    @Suppress("TooGenericExceptionCaught")
    internal fun isoToMilliseconds(
        value: String,
        offsetSeconds: Long,
    ): Long? = try {
        LocalDateTime.parse(value)
            .toInstant(ZoneOffset.ofTotalSeconds(offsetSeconds.toInt()))
            .toEpochMilli()
    } catch (_: Exception) {
        null
    }

    // detekt: boundary - any network open/read failure is null; caller serves stale cache or unavailable
    @Suppress("TooGenericExceptionCaught")
    private fun fetch(url: String): String? {
        fetchForTest?.let { return it(url) }
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return null
        }
        return try {
            connection.connectTimeout = TIMEOUT_MILLISECONDS
            connection.readTimeout = TIMEOUT_MILLISECONDS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty(
                "User-Agent",
                "FrecencyLauncher weather projection",
            )
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return null
            }
            val bytes = connection.inputStream.use { input ->
                val buffer = ByteArray(MAXIMUM_RESPONSE_BYTES + 1)
                var total = 0
                while (total < buffer.size) {
                    val read = input.read(
                        buffer,
                        total,
                        buffer.size - total,
                    )
                    if (read < 0) break
                    total += read
                }
                if (total > MAXIMUM_RESPONSE_BYTES) {
                    return null
                }
                buffer.copyOf(total)
            }
            String(bytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun cacheFile(context: Context): File =
        File(context.filesDir, "control/$CACHE_FILE_NAME")

    // detekt: parse fallback - unreadable/corrupt cache is an empty cache; next refresh refetches
    @Suppress("TooGenericExceptionCaught")
    private fun loadCache(context: Context): JSONObject {
        cacheForTest?.let { return JSONObject(it.toString()) }
        return try {
            val file = cacheFile(context)
            if (file.isFile && file.length() <= MAXIMUM_RESPONSE_BYTES) {
                JSONObject(file.readText(StandardCharsets.UTF_8))
            } else {
                JSONObject()
            }
        } catch (_: Exception) {
            JSONObject()
        }
    }

    // detekt: best-effort cache - failed cache write only means the next refresh fetches again
    @Suppress("TooGenericExceptionCaught")
    private fun saveCache(context: Context, cache: JSONObject) {
        if (cacheForTest != null) {
            cacheForTest = JSONObject(cache.toString())
            return
        }
        try {
            val file = cacheFile(context)
            file.parentFile?.mkdirs()
            val temporary = File(file.parentFile, "$CACHE_FILE_NAME.tmp")
            temporary.writeText(cache.toString(), StandardCharsets.UTF_8)
            if (!temporary.renameTo(file)) {
                temporary.delete()
            }
        } catch (_: Exception) {
            // Cache is an optimisation; a failed write only means
            // the next refresh fetches again.
        }
    }

    private fun storeForecast(
        context: Context,
        cache: JSONObject,
        key: String,
        forecast: JSONObject,
    ) {
        val forecasts = cache.optJSONObject("forecasts") ?: JSONObject()
        if (forecasts.length() >= MAXIMUM_CACHE_ENTRIES &&
            !forecasts.has(key)
        ) {
            forecasts.keys().asSequence().toList()
                .forEach(forecasts::remove)
        }
        forecasts.put(key, JSONObject(forecast.toString()))
        cache.put("forecasts", forecasts)
        saveCache(context, cache)
    }
}
