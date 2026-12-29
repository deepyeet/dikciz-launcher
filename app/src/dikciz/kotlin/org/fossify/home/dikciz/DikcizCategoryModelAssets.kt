package org.fossify.home.dikciz

import android.content.Context
import android.os.Looper
import java.io.IOException
import java.io.InputStream
import org.json.JSONException
import org.json.JSONObject

/**
 * The bundled classifier assets (DW-6 output) as the
 * on-device classifier reads them (DW-7). Parsed once per
 * process, never on the main thread. A missing or
 * malformed asset reads as [DikcizCategoryModel.EMPTY]:
 * the model tiers abstain, nothing crashes and nothing is
 * cached, so a later call retries.
 */
internal class DikcizFeatureWeights(
    /** [DikcizAppDomain] ordinals, parallel to [weights]. */
    val domains: IntArray,
    val weights: DoubleArray,
)

// detekt: one field per table of the model asset
@Suppress("LongParameterList")
internal class DikcizCategoryModel(
    /** Exact package -> audited leaf domain. */
    val popular: Map<String, DikcizAppDomain>,
    /** Indexed by [DikcizAppDomain] ordinal. */
    val bias: DoubleArray,
    val features: Map<String, DikcizFeatureWeights>,
    /** Top-two logit gap a model hit needs. */
    val marginThreshold: Double,
    /** Manifest role name -> domain (dialer, vpn, ...). */
    val manifestRoles: Map<String, DikcizAppDomain>,
    /** `ApplicationInfo.category` -> domain. */
    val androidCategories: Map<Int, DikcizAppDomain>,
    /** Icon feature name -> domain -> weight. */
    val iconWeights: Map<String, Map<DikcizAppDomain, Double>>,
    /** Largest absolute icon contribution to one domain. */
    val iconCap: Double,
    /** Vendors too broad for a same-developer link. */
    val megaVendors: Set<String>,
    /**
     * CL-5/CL-8: hierarchical bucket-pooling temperature.
     * Null (every v1 asset) keeps the legacy flat leaf
     * margin; a positive value switches [predict] to
     * temperature-scaled bucket pooling.
     */
    val bucketTemperature: Double? = null,
    /** CL-8: minimum pooled probability of the top bucket. */
    val minBucketProb: Double = 0.0,
    /** CL-7: morphemes for the pkg_sub splitter. */
    val subwordMorphemes: List<String> = emptyList(),
) {
    companion object {
        /** Knows nothing: every model-backed tier abstains. */
        val EMPTY = DikcizCategoryModel(
            popular = emptyMap(),
            bias = DoubleArray(DikcizAppDomain.entries.size),
            features = emptyMap(),
            marginThreshold = Double.POSITIVE_INFINITY,
            manifestRoles = emptyMap(),
            androidCategories = emptyMap(),
            iconWeights = emptyMap(),
            iconCap = 0.0,
            megaVendors = emptySet(),
        )
    }
}

internal object DikcizCategoryModelAssets {
    const val POPULAR_ASSET = "categories/popular-apps-v1.json"
    const val MODEL_ASSET = "categories/classifier-model-v1.json"

    /** Plan invariant I-9: no asset may raise this. */
    const val MAXIMUM_ICON_CONTRIBUTION = 0.12

    // CL-5: v1 and v2 assets both decode; each asset
    // carries its own version so they can migrate apart.
    private val VERSIONS = setOf(1, 2)
    private const val PREFIX_ALPHABET =
        "0123456789abcdefghijklmnopqrstuvwxyz" +
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    @Volatile
    private var cached: DikcizCategoryModel? = null

    /**
     * The model for the calling thread: loaded on a worker,
     * but on the main thread only what is already in memory
     * (never a parse there).
     */
    fun forCurrentThread(
        context: Context,
        log: (String) -> Unit = {},
    ): DikcizCategoryModel =
        cached ?: if (Looper.myLooper() == Looper.getMainLooper()) {
            DikcizCategoryModel.EMPTY
        } else {
            load(log) { name -> context.assets.open(name) }
        }

    /** Worker threads only. */
    @Synchronized
    fun load(
        log: (String) -> Unit = {},
        openAsset: (String) -> InputStream,
    ): DikcizCategoryModel {
        cached?.let { return it }
        val model = try {
            parse(
                read(openAsset, POPULAR_ASSET),
                read(openAsset, MODEL_ASSET),
            )
        } catch (exception: IOException) {
            log(exception::class.java.simpleName)
            null
        } catch (exception: JSONException) {
            log(exception::class.java.simpleName)
            null
        } catch (exception: IllegalArgumentException) {
            log(exception::class.java.simpleName)
            null
        }
        cached = model
        return model ?: DikcizCategoryModel.EMPTY
    }

    fun parse(popularText: String, modelText: String): DikcizCategoryModel {
        val popular = JSONObject(popularText)
        val model = JSONObject(modelText)
        val popularVersion = popular.getInt("version")
        val modelVersion = model.getInt("version")
        require(popularVersion in VERSIONS) { "popular version" }
        require(modelVersion in VERSIONS) { "model version" }
        val popularDomains = domains(popular)
        val modelDomains = domains(model)
        val scale = model.getDouble("quantScale")
        require(scale > 0) { "quantScale" }
        val temperature = if (model.has("bucketTemperature")) {
            model.getDouble("bucketTemperature").also {
                require(it > 0) { "bucketTemperature" }
            }
        } else {
            null
        }
        val minBucketProb = if (model.has("minBucketProb")) {
            model.getDouble("minBucketProb").also {
                require(it in 0.0..1.0) { "minBucketProb" }
            }
        } else {
            0.0
        }
        val morphemes = if (model.has("subwordMorphemes")) {
            val array = model.getJSONArray("subwordMorphemes")
            (0 until array.length()).map { array.getString(it) }
                .also { list ->
                    require(list.all { it.isNotEmpty() }) {
                        "subwordMorphemes"
                    }
                }
        } else {
            emptyList()
        }
        return DikcizCategoryModel(
            popular = popularApps(popular, popularVersion, popularDomains),
            bias = bias(model, modelDomains, scale),
            features = features(model, modelVersion, modelDomains, scale),
            marginThreshold = model.getDouble("marginThreshold"),
            manifestRoles = domainMap(model.getJSONObject("manifestRoles")),
            androidCategories = domainMap(
                model.getJSONObject("androidCategoryToDomain"),
            ).mapKeys { it.key.toInt() },
            iconWeights = iconWeights(model.getJSONObject("iconWeights")),
            iconCap = model.getDouble("iconTotalCap")
                .coerceIn(0.0, MAXIMUM_ICON_CONTRIBUTION),
            megaVendors = model.getJSONArray("megaVendors").let { array ->
                (0 until array.length()).map { array.getString(it) }.toSet()
            },
            bucketTemperature = temperature,
            minBucketProb = minBucketProb,
            subwordMorphemes = morphemes,
        )
    }

    private fun popularApps(
        popular: JSONObject,
        version: Int,
        domains: List<DikcizAppDomain>,
    ): Map<String, DikcizAppDomain> {
        if (version == 1) {
            val apps = popular.getJSONObject("apps")
            return apps.keys().asSequence().associateWith { name ->
                val index = apps.getInt(name)
                require(index in domains.indices) { "popular domain" }
                domains[index]
            }
        }
        // v2 front-coding: byDomain[i] is a pipe-delimited
        // sorted package list for domains[i]; each entry is
        // one base-62 char (shared prefix length with the
        // previous package in the same domain) + suffix.
        val byDomain = popular.getJSONArray("byDomain")
        require(byDomain.length() == domains.size) { "byDomain length" }
        val result = mutableMapOf<String, DikcizAppDomain>()
        for (domainIndex in domains.indices) {
            val encoded = byDomain.getString(domainIndex)
            if (encoded.isEmpty()) continue
            var previous = ""
            for (entry in encoded.split('|')) {
                require(entry.isNotEmpty()) { "front-coded entry" }
                val shared = PREFIX_ALPHABET.indexOf(entry[0])
                require(shared in 0..previous.length) {
                    "front-coded prefix"
                }
                val name = previous.substring(0, shared) +
                    entry.substring(1)
                require(name.isNotEmpty() && name > previous) {
                    "front-coded order"
                }
                require(result.put(name, domains[domainIndex]) == null) {
                    "popular duplicate"
                }
                previous = name
            }
        }
        return result
    }

    private fun read(
        openAsset: (String) -> InputStream,
        name: String,
    ): String = openAsset(name).bufferedReader(Charsets.UTF_8)
        .use { it.readText() }

    private fun domain(value: String): DikcizAppDomain =
        requireNotNull(DikcizAppDomain.fromPersistedValue(value)) {
            "unknown domain"
        }

    private fun domains(document: JSONObject): List<DikcizAppDomain> {
        val array = document.getJSONArray("domains")
        return (0 until array.length()).map { domain(array.getString(it)) }
    }

    private fun domainMap(
        document: JSONObject,
    ): Map<String, DikcizAppDomain> =
        document.keys().asSequence().associateWith {
            domain(document.getString(it))
        }

    private fun bias(
        model: JSONObject,
        domains: List<DikcizAppDomain>,
        scale: Double,
    ): DoubleArray {
        val values = model.getJSONArray("bias")
        require(values.length() == domains.size) { "bias length" }
        val bias = DoubleArray(DikcizAppDomain.entries.size)
        domains.forEachIndexed { index, domain ->
            bias[domain.ordinal] = values.getDouble(index) / scale
        }
        return bias
    }

    private fun features(
        model: JSONObject,
        version: Int,
        domains: List<DikcizAppDomain>,
        scale: Double,
    ): Map<String, DikcizFeatureWeights> {
        val document = model.getJSONObject("features")
        return document.keys().asSequence().associateWith { name ->
            val entries = document.getJSONArray(name)
            if (version == 1) {
                val ids = IntArray(entries.length())
                val weights = DoubleArray(entries.length())
                for (index in ids.indices) {
                    val pair = entries.getJSONArray(index)
                    require(pair.length() == 2) { "feature pair" }
                    val position = pair.getInt(0)
                    require(position in domains.indices) {
                        "domain index"
                    }
                    ids[index] = domains[position].ordinal
                    weights[index] = pair.getDouble(1) / scale
                }
                DikcizFeatureWeights(ids, weights)
            } else {
                // v2 flat alternating [domain, weight, ...].
                require(entries.length() % 2 == 0) {
                    "flat feature length"
                }
                val count = entries.length() / 2
                val ids = IntArray(count)
                val weights = DoubleArray(count)
                val seen = mutableSetOf<Int>()
                for (index in 0 until count) {
                    val position = entries.getInt(index * 2)
                    require(position in domains.indices) {
                        "domain index"
                    }
                    require(seen.add(position)) { "feature domain dup" }
                    ids[index] = domains[position].ordinal
                    weights[index] =
                        entries.getDouble(index * 2 + 1) / scale
                }
                DikcizFeatureWeights(ids, weights)
            }
        }
    }

    private fun iconWeights(
        document: JSONObject,
    ): Map<String, Map<DikcizAppDomain, Double>> =
        document.keys().asSequence().associateWith { feature ->
            val byDomain = document.getJSONObject(feature)
            byDomain.keys().asSequence()
                .associate { domain(it) to byDomain.getDouble(it) }
        }
}
