package org.fossify.home.dikciz

import android.content.ContextWrapper
import java.io.File
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 0.52.0 widgets overhaul: bundled seeding refresh identity,
 * consent carry-over, weather parsing, next-step card detection,
 * agenda scroll-region precedence, dock sizing, and shared-CSS
 * drift. Pure logic; live WebView/Open-Meteo behaviour is not
 * exercised here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DikcizWidgetRefresh052Test {

    private val resources
        get() = RuntimeEnvironment.getApplication().resources

    private fun library(): File =
        File("src/dikciz/assets/widget-library")
            .takeIf { it.isDirectory }
            ?: File("app/src/dikciz/assets/widget-library")

    private fun assetSource(packageId: String) =
        DikcizBundledWidgetRefresh.BundledSource(
            packageId,
            File(library(), "$packageId/index.html").readText(),
            File(library(), "$packageId/style.css").readText(),
            File(library(), "$packageId/script.js").readText(),
        )

    private fun configuration(widgets: List<HomeWidget>) =
        HomeConfiguration(
            version = 1,
            limits = DikcizLimits(
                maxConfigBytes = 1_000_000,
                maxComponentCharacters = 512,
                maxHtmlWidgetDocumentBytes = 262_144,
                maxHtmlWidgetsPerPage = 8,
                maxIdentifierCharacters = 64,
                maxPages = 16,
                maxTextCharacters = 4096,
                maxTitleCharacters = 128,
                maxWidgetsPerPage = 64,
            ),
            logging = DikcizLoggingConfiguration(
                DikcizLogLevel.Info, 7, 16 * 1024 * 1024,
            ),
            rootNamespaces = JSONObject(),
            launcherNamespaces = JSONObject(),
            pages = listOf(
                HomePage(
                    "home", "home", PagePosition(0, 0), widgets,
                ),
            ),
            homePageID = "home",
            selectedPageID = "home",
        )

    // ---- library seeding decision --------------------------------

    @Test
    fun libraryRefreshOnlyOverwritesShippedSource() {
        val current = assetSource("agenda")
        // Absent: seed.
        assertTrue(
            DikcizBundledWidgetRefresh.libraryShouldWrite(
                "agenda", null, current,
            ),
        )
        // Current: write path (manifest may differ).
        assertTrue(
            DikcizBundledWidgetRefresh.libraryShouldWrite(
                "agenda", current, current,
            ),
        )
        // Owner-edited: never overwritten.
        val edited = current.copy(html = current.html + "<!-- mine -->")
        assertFalse(
            DikcizBundledWidgetRefresh.libraryShouldWrite(
                "agenda", edited, current,
            ),
        )
        // A shipped source of another package is not agenda's.
        val clock = assetSource("clock-alarm")
        assertFalse(
            DikcizBundledWidgetRefresh.libraryShouldWrite(
                "agenda", clock, current,
            ),
        )
    }

    // ---- placed refresh + consent migration ----------------------

    @Test
    fun placedRefreshPreservesPlacementAndState() {
        // Simulate a stale placed copy: current source is the
        // "new" asset, the placed widget carries an older shipped
        // hash by using another package's current source as the
        // stand-in old version of itself.
        val current = assetSource("agenda")
        val stale = assetSource("clock-alarm")
        val placed = HtmlHomeWidget(
            id = "w1",
            title = "My agenda",
            html = stale.html,
            css = stale.css,
            javascript = stale.javascript,
            state = JSONObject().put("city", "Sammamish"),
            showTitle = true,
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 8, 3),
        )
        val result = DikcizBundledWidgetRefresh.refreshPlaced(
            configuration(listOf(placed)),
            mapOf("clock-alarm" to current.copy(packageId = "clock-alarm")),
        )
        val refreshed = result.configuration.pages.single()
            .widgets.single() as HtmlHomeWidget
        assertEquals(current.html, refreshed.html)
        assertEquals(current.css, refreshed.css)
        assertEquals(current.javascript, refreshed.javascript)
        assertEquals("w1", refreshed.id)
        assertEquals("My agenda", refreshed.title)
        assertTrue(refreshed.showTitle)
        assertEquals(
            "Sammamish", refreshed.state.getString("city"),
        )
        assertEquals(DikcizGridRectangle(0, 0, 8, 3), refreshed.cell)
        assertEquals(1, result.migrations.size)
        assertEquals("clock-alarm", result.migrations.single().packageId)
    }

    @Test
    fun placedOwnerEditedSourceIsUntouched() {
        val current = assetSource("agenda")
        val edited = HtmlHomeWidget(
            id = "w1",
            title = "Agenda",
            html = current.html + "<!-- owner edit -->",
            css = current.css,
            javascript = current.javascript,
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 8, 3),
        )
        val result = DikcizBundledWidgetRefresh.refreshPlaced(
            configuration(listOf(edited)),
            mapOf("agenda" to current),
        )
        assertFalse(result.changed)
        val kept = result.configuration.pages.single()
            .widgets.single() as HtmlHomeWidget
        assertEquals(edited.html, kept.html)
    }

    @Test
    fun consentMigrationRequiresSameFieldsVersion() {
        // Per-kind versions: weather is ahead at 2, the rest
        // stay at the compatible base version.
        assertEquals(2, DikcizDataSurface.fieldsVersion("weather"))
        assertEquals(2, DikcizDataSurface.fieldsVersion("frecency"))
        assertEquals(1, DikcizDataSurface.fieldsVersion("agenda"))
        assertEquals(
            1, DikcizDataSurface.PROJECTION_FIELDS_VERSION,
        )
        assertEquals(
            2,
            DikcizDataSurface.fieldsVersions().getValue("weather"),
        )
        assertEquals(
            DikcizDataSurface.PROJECTION_KINDS.toSet(),
            DikcizDataSurface.fieldsVersions().keys,
        )
        // A consent created without an explicit version stamps
        // its own kind's current version.
        assertEquals(
            2,
            DikcizDataSurface.WidgetConsent(
                "1H1V-w1", "weather", "sha256:old",
            ).fieldsVersion,
        )
        assertEquals(
            1,
            DikcizDataSurface.WidgetConsent(
                "1H1V-w1", "agenda", "sha256:old",
            ).fieldsVersion,
        )
        val migration = DikcizBundledWidgetRefresh.ConsentMigration(
            widgetAddress = "1H1V-w1",
            packageId = "agenda",
            oldConsentHash = "sha256:old",
            newConsentHash = "sha256:new",
        )
        val state = DikcizDataSurface.State(
            widgetConsents = listOf(
                // agenda at its current version (1): carries over.
                DikcizDataSurface.WidgetConsent(
                    "1H1V-w1", "agenda", "sha256:old", 1,
                ),
                // weather at its current version (2): carries over.
                DikcizDataSurface.WidgetConsent(
                    "1H1V-w1", "weather", "sha256:old", 2,
                ),
                // weather still at the pre-bump version (1): the
                // owner re-approves the new field set, so the
                // consent stays bound to the old source.
                DikcizDataSurface.WidgetConsent(
                    "1H1V-w1", "clock", "sha256:old", 2,
                ),
                DikcizDataSurface.WidgetConsent(
                    "1H1V-w1", "contacts", "sha256:other", 1,
                ),
                DikcizDataSurface.WidgetConsent(
                    "1H1V-w2", "agenda", "sha256:old", 1,
                ),
            ),
        )
        val migrated = DikcizBundledWidgetRefresh.migrateConsents(
            state, listOf(migration),
        )
        assertEquals(
            "sha256:new", migrated.widgetConsents[0].sourceHash,
        )
        assertEquals(
            "sha256:new", migrated.widgetConsents[1].sourceHash,
        )
        // clock's current version is 1, so a version-2 consent
        // is not current for its kind and does not migrate.
        assertEquals(
            "sha256:old", migrated.widgetConsents[2].sourceHash,
        )
        assertEquals(
            "sha256:other", migrated.widgetConsents[3].sourceHash,
        )
        assertEquals(
            "sha256:old", migrated.widgetConsents[4].sourceHash,
        )
        // A stale weather consent (version 1) alone at the
        // refreshed address does not carry over either.
        val staleWeather = DikcizBundledWidgetRefresh.migrateConsents(
            DikcizDataSurface.State(
                widgetConsents = listOf(
                    DikcizDataSurface.WidgetConsent(
                        "1H1V-w1", "weather", "sha256:old", 1,
                    ),
                ),
            ),
            listOf(migration),
        )
        assertEquals(
            "sha256:old",
            staleWeather.widgetConsents.single().sourceHash,
        )
    }

    @Test
    fun consentCreationStampsPerKindFieldsVersion() {
        val patch = JSONObject().put(
            "widgetConsents",
            JSONArray()
                .put(
                    JSONObject()
                        .put("widgetAddress", "1H1V-w1")
                        .put("kind", "weather")
                        .put("enabled", true),
                )
                .put(
                    JSONObject()
                        .put("widgetAddress", "1H1V-w1")
                        .put("kind", "agenda")
                        .put("enabled", true),
                ),
        )
        val next = DikcizDataSurfaceCommands.applyPatch(
            DikcizDataSurface.State(), patch,
        ) { "sha256:current" }
        assertEquals(
            2,
            next.consent("1H1V-w1", "weather")!!.fieldsVersion,
        )
        assertEquals(
            1,
            next.consent("1H1V-w1", "agenda")!!.fieldsVersion,
        )
    }

    // ---- weather --------------------------------------------------

    @Test
    fun weatherConditionCodesAndGeocode() {
        assertEquals("clear", DikcizWeatherProvider.conditionForCode(0))
        assertEquals(
            "partlyCloudy", DikcizWeatherProvider.conditionForCode(2),
        )
        assertEquals("rain", DikcizWeatherProvider.conditionForCode(63))
        assertEquals("snow", DikcizWeatherProvider.conditionForCode(73))
        assertEquals(
            "thunderstorm", DikcizWeatherProvider.conditionForCode(95),
        )
        assertEquals(
            "unknown", DikcizWeatherProvider.conditionForCode(42),
        )
        val place = DikcizWeatherProvider.parseGeocode(
            JSONObject().put(
                "results",
                JSONArray().put(
                    JSONObject()
                        .put("name", "Sammamish")
                        .put("admin1", "Washington")
                        .put("country", "United States")
                        .put("latitude", 47.616)
                        .put("longitude", -122.035)
                        .put("timezone", "America/Los_Angeles"),
                ),
            ),
        )
        assertNotNull(place)
        assertEquals("Sammamish", place!!.name)
        assertEquals("America/Los_Angeles", place.timeZone)
        // The forecast request asks for the hourly precipitation
        // amount behind precipitationMillimeters.
        val url = DikcizWeatherProvider.forecastUrl(
            place, DikcizWeatherProvider.UNITS_FAHRENHEIT,
        )
        assertTrue(
            url.contains(
                "precipitation_probability,precipitation",
            ),
        )
        assertNull(
            DikcizWeatherProvider.parseGeocode(JSONObject()),
        )
        // A geocoded timezone ZoneId.of rejects is dropped to
        // blank, never carried into place.timeZone.
        val badZonePlace = DikcizWeatherProvider.parseGeocode(
            JSONObject().put(
                "results",
                JSONArray().put(
                    JSONObject()
                        .put("name", "Sammamish")
                        .put("latitude", 47.616)
                        .put("longitude", -122.035)
                        .put("timezone", "Not/AZone"),
                ),
            ),
        )
        assertNotNull(badZonePlace)
        assertEquals("", badZonePlace!!.timeZone)
    }

    @Test
    fun weatherForecastShape() {
        // 14 hourly and 5 daily entries in, capped at 12 and 4.
        val hourlyTimes = JSONArray()
        val hourlyTemperatures = JSONArray()
        val hourlyCodes = JSONArray()
        val hourlyProbabilities = JSONArray()
        val hourlyPrecipitation = JSONArray()
        for (hour in 0 until 14) {
            hourlyTimes.put(
                "2026-12-18T" +
                    (10 + hour).toString().padStart(2, '0') + ":00",
            )
            hourlyTemperatures.put(52.0 + hour)
            hourlyCodes.put(3)
            hourlyProbabilities.put(10 + hour)
            hourlyPrecipitation.put(hour * 0.5)
        }
        val dailyDates = JSONArray()
        val dailyCodes = JSONArray()
        val dailyHighs = JSONArray()
        val dailyLows = JSONArray()
        val dailyProbabilities = JSONArray()
        val dailySunrises = JSONArray()
        val dailySunsets = JSONArray()
        for (day in 0 until 5) {
            val date = "2026-12-" + (18 + day)
            dailyDates.put(date)
            dailyCodes.put(3)
            dailyHighs.put(55.0 + day)
            dailyLows.put(44.0 + day)
            dailyProbabilities.put(20 + day * 10)
            dailySunrises.put(date + "T07:55")
            dailySunsets.put(date + "T16:20")
        }
        val document = JSONObject()
            .put("utc_offset_seconds", -28_800)
            .put("timezone", "America/Los_Angeles")
            .put(
                "current",
                JSONObject()
                    .put("temperature_2m", 52.0)
                    .put("apparent_temperature", 50.0)
                    .put("relative_humidity_2m", 70)
                    .put("weather_code", 3)
                    .put("is_day", 1)
                    .put("wind_speed_10m", 6.0)
                    .put("precipitation", 0.0),
            )
            .put(
                "hourly",
                JSONObject()
                    .put("time", hourlyTimes)
                    .put("temperature_2m", hourlyTemperatures)
                    .put("weather_code", hourlyCodes)
                    .put(
                        "precipitation_probability",
                        hourlyProbabilities,
                    )
                    .put("precipitation", hourlyPrecipitation),
            )
            .put(
                "daily",
                JSONObject()
                    .put("time", dailyDates)
                    .put("weather_code", dailyCodes)
                    .put("temperature_2m_max", dailyHighs)
                    .put("temperature_2m_min", dailyLows)
                    .put(
                        "precipitation_probability_max",
                        dailyProbabilities,
                    )
                    .put("sunrise", dailySunrises)
                    .put("sunset", dailySunsets),
            )
        val result = DikcizWeatherProvider.parseForecast(
            document, "Sammamish", "Washington", "United States",
            "fahrenheit", 1_700_000_000_000L,
        )
        assertEquals("available", result.getString("state"))
        assertEquals(
            "Sammamish",
            result.getJSONObject("place").getString("name"),
        )
        assertEquals(
            "America/Los_Angeles",
            result.getJSONObject("place").getString("timeZone"),
        )
        assertEquals(
            "cloudy",
            result.getJSONObject("current").getString("condition"),
        )
        assertEquals(
            55.0,
            result.getJSONObject("today").getDouble("high"),
            0.001,
        )
        assertEquals(
            20.0,
            result.getJSONObject("today")
                .getDouble("precipitationProbabilityPercent"),
            0.001,
        )
        val hourly = result.getJSONArray("hourly")
        assertEquals(12, hourly.length())
        assertEquals(
            0.0,
            hourly.getJSONObject(0)
                .getDouble("precipitationMillimeters"),
            0.001,
        )
        assertEquals(
            0.5,
            hourly.getJSONObject(1)
                .getDouble("precipitationMillimeters"),
            0.001,
        )
        assertEquals(
            10.0,
            hourly.getJSONObject(0)
                .getDouble("precipitationProbabilityPercent"),
            0.001,
        )
        val daily = result.getJSONArray("daily")
        assertEquals(4, daily.length())
        assertEquals(
            20.0,
            daily.getJSONObject(0)
                .getDouble("precipitationProbabilityPercent"),
            0.001,
        )
        assertEquals(
            50.0,
            daily.getJSONObject(3)
                .getDouble("precipitationProbabilityPercent"),
            0.001,
        )
        assertEquals(
            1_700_000_000_000L,
            result.getLong("fetchedAtMilliseconds"),
        )
        // A forecast document without its own timezone falls
        // back to the geocoded place's zone.
        val zoneless = JSONObject(document.toString())
            .apply { remove("timezone") }
        val fallback = DikcizWeatherProvider.parseForecast(
            zoneless, "Sammamish", "Washington", "United States",
            "fahrenheit", 1_700_000_000_000L,
            placeTimeZone = "America/Los_Angeles",
        )
        assertEquals(
            "America/Los_Angeles",
            fallback.getJSONObject("place").getString("timeZone"),
        )
        // An invalid forecast timezone falls back to the
        // geocoded place's valid zone...
        val badZoneDocument = JSONObject(document.toString())
            .put("timezone", "Not/AZone")
        val badZoneFallback = DikcizWeatherProvider.parseForecast(
            badZoneDocument, "Sammamish", "Washington",
            "United States", "fahrenheit", 1_700_000_000_000L,
            placeTimeZone = "America/Los_Angeles",
        )
        assertEquals(
            "America/Los_Angeles",
            badZoneFallback.getJSONObject("place")
                .getString("timeZone"),
        )
        // ...and with no valid zone from either source,
        // place.timeZone is null, not the invalid string.
        val noValidZone = DikcizWeatherProvider.parseForecast(
            badZoneDocument, "Sammamish", "Washington",
            "United States", "fahrenheit", 1_700_000_000_000L,
            placeTimeZone = "Also/NotAZone",
        )
        assertTrue(
            noValidZone.getJSONObject("place").isNull("timeZone"),
        )
        val zonelessBadPlace = DikcizWeatherProvider.parseForecast(
            zoneless, "Sammamish", "Washington", "United States",
            "fahrenheit", 1_700_000_000_000L,
            placeTimeZone = "Not/AZone",
        )
        assertTrue(
            zonelessBadPlace.getJSONObject("place")
                .isNull("timeZone"),
        )
    }

    // ---- next-step card -------------------------------------------

    private fun projectionRequest(kind: String) = JSONObject()
        .put(
            DikcizAutomationControlPlane.KEY_TYPE,
            DikcizDataSurface.TYPE_PROJECTION,
        )
        .put("kind", kind)

    private fun unavailableResponse(reason: String) = JSONObject()
        .put(
            DikcizAutomationControlPlane.KEY_TYPE,
            DikcizAutomationControlPlane.TYPE_RESULT,
        )
        .put(
            "result",
            JSONObject()
                .put("state", "unavailable")
                .put("reason", reason),
        )

    @Test
    fun nextStepDetectionIsClosedSet() {
        val enrolment = DikcizDataConsentPrompt.unavailableNextStep(
            projectionRequest("agenda"),
            unavailableResponse("enrolment_required"),
        )
        assertNotNull(enrolment)
        assertEquals(
            DikcizDataConsentPrompt.NextStepTarget.DataSurface,
            enrolment!!.target,
        )
        assertTrue(
            DikcizDataConsentPrompt.nextStepMessage(resources, enrolment)
                .contains("Calendar"),
        )
        val listener = DikcizDataConsentPrompt.unavailableNextStep(
            projectionRequest("notifications"),
            unavailableResponse("notification_listener_unavailable"),
        )
        assertEquals(
            DikcizDataConsentPrompt.NextStepTarget.Privileged,
            listener!!.target,
        )
        // Reasons with no settings fix stay in-widget.
        assertNull(
            DikcizDataConsentPrompt.unavailableNextStep(
                projectionRequest("weather"),
                unavailableResponse("network_unavailable"),
            ),
        )
        assertNull(
            DikcizDataConsentPrompt.unavailableNextStep(
                projectionRequest("notifications"),
                unavailableResponse("grant_suspended"),
            ),
        )
    }

    // ---- agenda scroll precedence ---------------------------------

    @Test
    fun scrollableWidgetOwnsVerticalDragsUntilEdge() {
        fun resolve(
            gesture: DikcizGesture,
            context: DikcizGestureContext,
        ) = DikcizGesturePrecedence.resolve(
            gesture, DikcizGesturesConfiguration(), context,
        )
        val scrollable = DikcizGestureContext(
            startOnWidget = true,
            startOnScrollableWidget = true,
            widgetCanScrollUp = true,
            widgetCanScrollDown = true,
            hasPageAbove = true,
            hasPageBelow = true,
            hasPageToRight = true,
        )
        assertEquals(
            DikcizGestureDecision.Ignore("widget_scroll"),
            resolve(DikcizGesture.SwipeUp, scrollable),
        )
        assertEquals(
            DikcizGestureDecision.Ignore("widget_scroll"),
            resolve(DikcizGesture.SwipeDown, scrollable),
        )
        // Horizontal always pages.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Right),
            resolve(DikcizGesture.SwipeLeft, scrollable),
        )
        // At the scroll edge the same drag pages.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Down),
            resolve(
                DikcizGesture.SwipeUp,
                scrollable.copy(widgetCanScrollDown = false),
            ),
        )
        // Edge strips always page.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Down),
            resolve(
                DikcizGesture.SwipeUp,
                scrollable.copy(startInWidgetEdgeStrip = true),
            ),
        )
    }

    // ---- dock sizing ----------------------------------------------

    @Test
    fun dockIconMatchesGridAndRowStaysUnlabeled() {
        // No label band is reserved at any height: dockShowLabels
        // scopes to the chrome shortcut row, never this row.
        assertEquals(48, DikcizDockView.iconSizeDp(64))
        assertEquals(36, DikcizDockView.iconSizeDp(48))
        assertTrue(DikcizDockView.buttonWidthDp(64) >= 52)
        assertEquals(16, DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT)
        assertFalse(DikcizChromeConfiguration().dockShowLabels)
    }

    // ---- shared CSS drift ------------------------------------------

    @Test
    fun bundledStyleCssMatchesSharedSources() {
        val shared = File(library(), "_shared")
        val core = File(shared, "card.css").readText()
        for (packageId in listOf(
            "agenda", "clock-alarm", "frecency-apps",
            "device-status", "contacts-quick",
            "notifications-important", "weather", "muse-status",
        )) {
            val delta = File(shared, "$packageId.css").readText()
            val shipped = File(library(), "$packageId/style.css")
                .readText()
            assertEquals(
                "$packageId style.css drifted from _shared; " +
                    "run scripts/sync-widget-css.py",
                core.trimEnd('\n') + "\n" + delta, shipped,
            )
        }
    }

    // ---- retired bundled packages (0.104.0) ------------------------

    @Test
    fun bundledPackageIdsMatchAssets() {
        val assets = library().listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith("_") }
            .map { it.name }
            .sorted()
        assertEquals(12, assets.size)
        assertEquals(
            assets,
            DikcizActivationPins.BUNDLED_PACKAGE_ID_LIST.sorted(),
        )
    }

    @Test
    fun retiredWidgetsStayGrandfatheredButUntouched() {
        // Retirement stops new seeding only: every historical
        // hash of the three retired packages stays in the flat
        // grandfathering union, so an already-placed unedited
        // copy stays active with no activation prompt. The
        // active-map lookups behind placed/library refresh
        // never match a retired hash, so refresh never touches
        // (or overwrites) a retired copy.
        assertEquals(
            setOf("most-used-apps", "app-launcher", "brightness"),
            DikcizActivationPins.RETIRED_BUNDLED_SOURCE_HASHES.keys,
        )
        for ((packageId, hashes) in
            DikcizActivationPins.RETIRED_BUNDLED_SOURCE_HASHES) {
            assertTrue("$packageId hashes retained", hashes.isNotEmpty())
            assertFalse(
                "$packageId no longer seeded",
                packageId in DikcizActivationPins.BUNDLED_PACKAGE_ID_LIST,
            )
            assertFalse(
                "$packageId absent from active hash map",
                packageId in
                    DikcizActivationPins.BUNDLED_SOURCE_HASHES_BY_PACKAGE,
            )
            for (hash in hashes) {
                assertTrue(
                    "$packageId hash grandfathered",
                    hash in DikcizActivationPins.BUNDLED_SOURCE_HASHES,
                )
                assertNull(
                    "$packageId hash invisible to placed refresh",
                    DikcizActivationPins.bundledPackageIdForHash(hash),
                )
                assertFalse(
                    "$packageId hash invisible to library refresh",
                    DikcizActivationPins.isBundledSourceHash(
                        packageId, hash,
                    ),
                )
            }
        }
    }

    @Test
    fun seededRetiredPackageStillListsInPicker() {
        // An existing install keeps its already-seeded retired
        // package under /sdcard/Frecency/widget-library/: the
        // picker lists on-disk packages, not just the seeded
        // set, and listing deletes nothing.
        val root = Files.createTempDirectory("dikciz-library").toFile()
        try {
            val seeded = File(root, "most-used-apps")
            assertTrue(seeded.mkdirs())
            val files = mapOf(
                "index.html" to "<section>Most used</section>\n",
                "style.css" to ".card{}\n",
                "script.js" to "void 0;\n",
                "widget.json" to JSONObject()
                    .put("version", 2)
                    .put("id", "most-used-apps")
                    .put("title", "Most used apps")
                    .put(
                        "description",
                        "Your most-used apps, sized to fit.",
                    )
                    .put(
                        "span",
                        JSONObject()
                            .put("columnSpan", 8)
                            .put("rowSpan", 3),
                    )
                    .toString(),
            )
            files.forEach { (name, content) ->
                File(seeded, name).writeText(content)
            }
            // listPackages never touches the Context (only
            // installBundledPackages reads assets); allocate a
            // stub without running Android stub constructors.
            val unsafe = Class.forName("sun.misc.Unsafe")
                .getDeclaredField("theUnsafe")
                .apply { isAccessible = true }
                .get(null)
            val context = unsafe.javaClass
                .getMethod("allocateInstance", Class::class.java)
                .invoke(unsafe, ContextWrapper::class.java)
                as ContextWrapper
            val listed = DikcizHtmlWidgetLibrary(context, root)
                .listPackages()
            assertEquals(listOf("most-used-apps"), listed.map { it.id })
            assertEquals("Most used apps", listed.single().title)
            files.forEach { (name, content) ->
                assertEquals(content, File(seeded, name).readText())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun starterHomePlacesFrequentApps() {
        val configFile = File("src/dikciz/assets/config.json")
            .takeIf { it.isFile }
            ?: File("app/src/dikciz/assets/config.json")
        val pages = JSONObject(configFile.readText())
            .getJSONObject("launcher")
            .getJSONObject("home")
            .getJSONArray("pages")
        val widgets = pages.getJSONObject(0).getJSONArray("widgets")
        val htmlWidgets = (0 until widgets.length())
            .map { widgets.getJSONObject(it) }
            .filter { it.getString("type") == "html" }
        assertEquals(
            listOf("quick-apps", "frecency-apps"),
            htmlWidgets.map { it.getString("id") },
        )
        val frequent = htmlWidgets.single {
            it.getString("id") == "frecency-apps"
        }
        assertEquals("Frequent apps", frequent.getString("title"))
        assertTrue(frequent.getBoolean("enabled"))
        assertEquals("fixed", frequent.getString("heightMode"))
        assertEquals(0, frequent.getJSONObject("state").length())
        assertEquals(0, frequent.getJSONObject("itemStates").length())
        val cell = frequent.getJSONObject("cell")
        assertEquals(0, cell.getInt("column"))
        assertEquals(2, cell.getInt("row"))
        assertEquals(8, cell.getInt("columnSpan"))
        assertEquals(3, cell.getInt("rowSpan"))
        val subscriptions = frequent.getJSONArray("eventSubscriptions")
        assertEquals(1, subscriptions.length())
        assertEquals(
            "packageChanged",
            subscriptions.getJSONObject(0).getString("event"),
        )
        assertEquals(
            0,
            subscriptions.getJSONObject(0)
                .getInt("minimumIntervalMilliseconds"),
        )
        // Starter source is the shipped package verbatim, so
        // activation grandfathering covers it; data access
        // still needs the one-tap Allow card (consent).
        val source = assetSource("frecency-apps")
        assertEquals(source.html, frequent.getString("html"))
        assertEquals(source.css, frequent.getString("css"))
        assertEquals(source.javascript, frequent.getString("javascript"))
        assertEquals(
            "frecency-apps",
            DikcizActivationPins.bundledPackageIdForHash(
                DikcizActivationPins.bundledSourceHash(
                    source.html, source.css, source.javascript,
                ),
            ),
        )
    }
}
