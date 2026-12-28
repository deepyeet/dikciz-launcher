package org.fossify.home.dikciz.eval

import java.io.File
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * P5a search evaluation corpus models + parser (expansion spec
 * P5A-EXPANSION-SPEC.md). Test-only measurement instrument: zero
 * production scorer/UI/manifest behavior. `desired` is the P5b
 * quality bar and is never weakened; `baselineExpectation` is the
 * measured shipped-scorer ledger, bidirectionally locked against
 * search-eval-baseline-v1.json so P5b flips are explicit.
 */

internal data class EvalCandidate(
    val label: String,
    val packageName: String,
    val component: String,
    val category: String = "",
    val frecency: Double = 0.0,
    val pinIndex: Int? = null,
    val contextMultiplier: Double = 1.0,
    val extraText: String = "",
    val userAlias: Boolean = false,
    val catalogAliases: List<String> = emptyList(),
    val graphPrior: Double = 0.0,
    val newInstallPrior: Double = 0.0,
    val queryLearningPrior: Double = 0.0,
)

internal data class CandidateOverride(
    val packageName: String,
    val label: String? = null,
    val component: String? = null,
    val frecency: Double? = null,
    val pinIndex: Int? = null,
    val contextMultiplier: Double? = null,
    val extraText: String? = null,
    val userAlias: Boolean? = null,
    val catalogAliases: List<String> = emptyList(),
    val graphPrior: Double? = null,
    val newInstallPrior: Double? = null,
    val queryLearningPrior: Double? = null,
)

internal data class EvalDesired(
    val top1: String? = null,
    val topKPackages: List<String> = emptyList(),
    val topK: Int = 0,
    val mustRankAbove: List<Pair<String, String>> = emptyList(),
    val mustNotAppear: List<String> = emptyList(),
    val maxAllowedMatches: Int? = null,
    val literals: List<String> = emptyList(),
    val catalogTargets: List<String> = emptyList(),
    val catalogTopK: Int = 0,
    val maxPriorBonus: Int? = null,
    val tier01PriorBonusMustBeZero: Boolean = false,
    val exactPriorBonus: Map<String, Int> = emptyMap(),
    val expectedCatalogTierLabel: String? = null,
    val maxAvgSlotChurn: Double? = null,
    val maxPeakSlotChurn: Double? = null,
    val maxTop1AnchorChurn: Double? = null,
)

internal data class ReplayInitialApp(
    val packageName: String,
    val frecencyScore: Double = 0.0,
    val pinIndex: Int? = null,
    val installedAtMin: Int = -43200,
    val contextMultiplier: Double = 1.0,
)

internal data class ReplayEvent(
    val op: String,
    val atMin: Int,
    val packageName: String? = null,
    val label: String? = null,
    val query: String? = null,
    val assertTop1: String? = null,
    val assertRankAbove: List<Pair<String, String>> = emptyList(),
    val assertTailSlot: String? = null,
    val assertInBar: String? = null,
    val assertNotInBar: String? = null,
    val assertBarTop1: String? = null,
    val assertNotInSlotsPackage: String? = null,
    val assertNotInSlots: List<Int> = emptyList(),
)

internal data class ReplaySpec(
    val barSize: Int,
    val initialApps: List<ReplayInitialApp>,
    val events: List<ReplayEvent>,
)

internal data class EvalCase(
    val id: String,
    val kind: String,
    val category: String,
    val query: String?,
    val poolRef: String,
    val targetPackage: String?,
    val desired: EvalDesired,
    val baselineStatus: String,
    val baselineReason: String,
    val targetAdd: String?,
    val gateClass: String,
    val jsParityRequired: Boolean,
    /**
     * AN-F1 B3: the only sanctioned JS-parity exclusion is
     * CATALOG_ALIAS_KOTLIN_ONLY (Kotlin Tier 2.5 catalog has
     * no JS counterpart), verified mechanically by the
     * 4-condition verifier in the former JS parity checker plus
     * the gate test. Null on every ordinary case.
     */
    val jsParityExclusionClass: String? = null,
    val jsParityExclusionReason: String? = null,
    val garbageClass: String? = null,
    val poolExcludePackages: List<String> = emptyList(),
    /**
     * B3 explicitness: input/desired fields this case sets that
     * the shipped adapter does NOT consume yet (graph/newInstall/
     * queryLearning priors, catalogAliases, expectedCatalogTier
     * Label). The harness fails loudly on any inert field not
     * listed here, so a PASS can never silently be vacuous
     * evidence. P5b wiring removes entries + re-baselines.
     */
    val acknowledgedInertInputs: List<String> = emptyList(),
    val poolOverrides: List<CandidateOverride> = emptyList(),
    val replay: ReplaySpec? = null,
)

internal data class SyntheticPoolSpec(
    val seed: Long,
    val count: Int,
    val nouns: List<String>,
    val bannedInitialisms: List<String>,
)

internal data class EvalCorpus(
    val schemaVersion: Int,
    val corpusVersion: String,
    val split: String,
    val core124: List<EvalCandidate>,
    val syntheticPool: SyntheticPoolSpec?,
    val syntheticSeed: Long,
    val syntheticCount: Int,
    val cases: List<EvalCase>,
) {
    /** C1 pure-nonsense queries, for core-512 collision hygiene. */
    fun c1Queries(): List<String> = cases
        .filter { it.category == "garbage-c1" }
        .mapNotNull { it.query?.lowercase(Locale.ROOT) }

    fun pool(ref: String): List<EvalCandidate> = when (ref) {
        "core-124" -> core124
        "core-512" -> DikcizSearchEvalCorpusLoader.generateCore512(
            core124,
            syntheticPool ?: throw IllegalStateException(
                "core-512 requested but no synthetic pool spec",
            ),
            c1Queries(),
        )
        else -> throw IllegalStateException("unknown poolRef $ref")
    }
}

/**
 * Deterministic 64-bit LCG shared byte-for-byte with the JS
 * replica in the former JS parity checker (removed in D29-5 with the widget scorer) (BigInt there,
 * wrapping Long here). Zero runtime randomness, Locale.ROOT.
 */
internal class EvalPrng(seed: Long) {
    private var state: Long = seed

    fun nextInt(bound: Int): Int {
        require(bound > 0) { "bound must be positive" }
        state = state * MULTIPLIER + INCREMENT
        return ((state ushr 33) % bound).toInt()
    }

    companion object {
        private const val MULTIPLIER = 6364136223846793005L
        private const val INCREMENT = 1442695040888963407L
    }
}

internal object DikcizSearchEvalCorpusLoader {

    fun loadDev(): EvalCorpus =
        parse(resourceText("search-eval-corpus-v1.json"))

    fun loadHeldOut(dev: EvalCorpus): EvalCorpus {
        val held = parse(resourceText("search-eval-heldout-v1.json"))
        // Held-out file carries no pool (firewall: tuning reads the
        // dev file only); it ranks over the same core-124.
        return held.copy(
            core124 = dev.core124,
            syntheticPool = dev.syntheticPool,
        )
    }

    fun resourceText(name: String): String {
        val stream = javaClass.getResourceAsStream("/$name")
        if (stream != null) {
            return stream.readBytes().toString(Charsets.UTF_8)
        }
        val candidates = listOf(
            "src/testDikcizDebug/resources/$name",
            "app/src/testDikcizDebug/resources/$name",
        )
        for (path in candidates) {
            val file = File(path)
            if (file.isFile) return file.readText()
        }
        throw IllegalStateException("eval resource $name not found")
    }

    fun isSubsequence(needle: String, haystack: String): Boolean {
        var index = 0
        for (ch in haystack) {
            if (index < needle.length && ch == needle[index]) index++
        }
        return index >= needle.length
    }

    /**
     * core-512 = core-124 + seeded two-noun synthetic apps.
     * Hygiene by construction: unique labels, no C1 query as a
     * label OR packageName subsequence (P5a-F1 widening: the
     * xyz/.xyz TLD package leak), no banned segment initialism.
     * The JS
     * replica in the former JS parity checker implements this exact
     * draw/check sequence.
     */
    fun generateCore512(
        core124: List<EvalCandidate>,
        spec: SyntheticPoolSpec,
        c1Queries: List<String>,
    ): List<EvalCandidate> {
        val seen = core124
            .map { it.label.lowercase(Locale.ROOT) }
            .toMutableSet()
        val prng = EvalPrng(spec.seed)
        val out = core124.toMutableList()
        var guard = 0
        while (out.size < core124.size + spec.count) {
            guard++
            check(guard < 100000) { "core-512 generation did not converge" }
            val noun1 = spec.nouns[prng.nextInt(spec.nouns.size)]
            val noun2 = spec.nouns[prng.nextInt(spec.nouns.size)]
            if (noun1 == noun2) continue
            val label = "$noun1 $noun2"
            val lower = label.lowercase(Locale.ROOT)
            if (lower in seen) continue
            if (c1Queries.any { isSubsequence(it, lower) }) continue
            val index = out.size - core124.size
            val pkg = "com.synth$index." +
                "${noun1.lowercase(Locale.ROOT)}." +
                noun2.lowercase(Locale.ROOT)
            if (c1Queries.any { isSubsequence(it, pkg) }) continue
            val initials = "${noun1[0]}${noun2[0]}"
                .uppercase(Locale.ROOT)
            if (initials in spec.bannedInitialisms) continue
            seen.add(lower)
            out.add(
                EvalCandidate(
                    label = label,
                    packageName = pkg,
                    component = "$pkg/.Main",
                    category = "Synthetic",
                ),
            )
        }
        return out
    }

    fun parse(text: String): EvalCorpus {
        val root = JSONObject(text)
        val pools = root.optJSONObject("pools")
        val core124 = mutableListOf<EvalCandidate>()
        var syntheticPool: SyntheticPoolSpec? = null
        if (pools != null) {
            val apps = pools.optJSONArray("core-124") ?: JSONArray()
            for (i in 0 until apps.length()) {
                val app = apps.getJSONObject(i)
                core124.add(
                    EvalCandidate(
                        label = app.getString("label"),
                        packageName = app.getString("packageName"),
                        component = app.getString("component"),
                        category = app.optString("category"),
                    ),
                )
            }
            pools.optJSONObject("core-512")?.let { spec ->
                syntheticPool = SyntheticPoolSpec(
                    seed = spec.getLong("syntheticSeed"),
                    count = spec.getInt("syntheticCount"),
                    nouns = stringList(spec.getJSONArray("nouns")),
                    bannedInitialisms = stringList(
                        spec.getJSONArray("bannedInitialisms"),
                    ),
                )
            }
        }
        val synthetic = root.getJSONObject("synthetic")
        val casesArray = root.getJSONArray("cases")
        val cases = (0 until casesArray.length()).map {
            parseCase(casesArray.getJSONObject(it))
        }
        val ids = cases.map { it.id }
        check(ids.size == ids.toSet().size) { "duplicate case ids" }
        return EvalCorpus(
            schemaVersion = root.getInt("schemaVersion"),
            corpusVersion = root.getString("corpusVersion"),
            split = root.getString("split"),
            core124 = core124,
            syntheticPool = syntheticPool,
            syntheticSeed = synthetic.getLong("seed"),
            syntheticCount = synthetic.getInt("count"),
            cases = cases,
        )
    }

    private fun parseCase(obj: JSONObject): EvalCase {
        val baseline = obj.getJSONObject("baselineExpectation")
        return EvalCase(
            id = obj.getString("id"),
            kind = obj.getString("kind"),
            category = obj.getString("category"),
            query = obj.optStringOrNull("query"),
            poolRef = obj.optString("poolRef", "core-124"),
            targetPackage = obj.optStringOrNull("targetPackage"),
            desired = parseDesired(obj.getJSONObject("desired")),
            baselineStatus = baseline.getString("status"),
            baselineReason = baseline.optString("reason"),
            targetAdd = baseline.optStringOrNull("targetAdd"),
            gateClass = obj.getString("gateClass"),
            jsParityRequired = obj.getBoolean("jsParityRequired"),
            jsParityExclusionClass = obj.optStringOrNull(
                "jsParityExclusionClass",
            ),
            jsParityExclusionReason = obj.optStringOrNull(
                "jsParityExclusionReason",
            ),
            garbageClass = obj.optStringOrNull("garbageClass"),
            poolExcludePackages = stringList(
                obj.optJSONArray("poolExcludePackages"),
            ),
            acknowledgedInertInputs = stringList(
                obj.optJSONArray("acknowledgedInertInputs"),
            ),
            poolOverrides = parseOverrides(
                obj.optJSONArray("poolOverrides"),
            ),
            replay = obj.optJSONObject("replay")?.let { parseReplay(it) },
        )
    }

    private fun parseDesired(obj: JSONObject): EvalDesired {
        val topK = obj.optJSONObject("topK")
        val exactPrior = mutableMapOf<String, Int>()
        obj.optJSONObject("exactPriorBonus")?.let { map ->
            for (key in map.keys()) exactPrior[key] = map.getInt(key)
        }
        return EvalDesired(
            top1 = obj.optStringOrNull("top1"),
            topKPackages = topK?.let {
                stringList(it.getJSONArray("packages"))
            } ?: emptyList(),
            topK = topK?.optInt("k", 0) ?: 0,
            mustRankAbove = pairList(obj.optJSONArray("mustRankAbove")),
            mustNotAppear = stringList(obj.optJSONArray("mustNotAppear")),
            maxAllowedMatches = if (obj.has("maxAllowedMatches")) {
                obj.getInt("maxAllowedMatches")
            } else {
                null
            },
            literals = stringList(obj.optJSONArray("literals")),
            catalogTargets = stringList(obj.optJSONArray("catalogTargets")),
            catalogTopK = obj.optInt("catalogTopK", 0),
            maxPriorBonus = if (obj.has("maxPriorBonus")) {
                obj.getInt("maxPriorBonus")
            } else {
                null
            },
            tier01PriorBonusMustBeZero =
                obj.optBoolean("tier01PriorBonusMustBeZero", false),
            exactPriorBonus = exactPrior,
            expectedCatalogTierLabel =
                obj.optStringOrNull("expectedCatalogTierLabel"),
            maxAvgSlotChurn = obj.optDoubleOrNull("maxAvgSlotChurn"),
            maxPeakSlotChurn = obj.optDoubleOrNull("maxPeakSlotChurn"),
            maxTop1AnchorChurn = obj.optDoubleOrNull("maxTop1AnchorChurn"),
        )
    }

    private fun parseOverrides(
        array: JSONArray?,
    ): List<CandidateOverride> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { i ->
            val obj = array.getJSONObject(i)
            CandidateOverride(
                packageName = obj.getString("packageName"),
                label = obj.optStringOrNull("label"),
                component = obj.optStringOrNull("component"),
                frecency = obj.optDoubleOrNull("frecency"),
                pinIndex = if (obj.has("pinIndex")) {
                    obj.getInt("pinIndex")
                } else {
                    null
                },
                contextMultiplier = obj.optDoubleOrNull(
                    "contextMultiplier",
                ),
                extraText = obj.optStringOrNull("extraText"),
                userAlias = if (obj.has("userAlias")) {
                    obj.getBoolean("userAlias")
                } else {
                    null
                },
                catalogAliases = stringList(
                    obj.optJSONArray("catalogAliases"),
                ),
                graphPrior = obj.optDoubleOrNull("graphPrior"),
                newInstallPrior = obj.optDoubleOrNull("newInstallPrior"),
                queryLearningPrior = obj.optDoubleOrNull(
                    "queryLearningPrior",
                ),
            )
        }
    }

    private fun parseReplay(obj: JSONObject): ReplaySpec {
        val initial = obj.getJSONArray("initialApps")
        val events = obj.getJSONArray("events")
        return ReplaySpec(
            barSize = obj.getInt("barSize"),
            initialApps = (0 until initial.length()).map { i ->
                val app = initial.getJSONObject(i)
                ReplayInitialApp(
                    packageName = app.getString("packageName"),
                    frecencyScore = app.optDouble("frecencyScore", 0.0),
                    pinIndex = if (app.has("pinIndex")) {
                        app.getInt("pinIndex")
                    } else {
                        null
                    },
                    installedAtMin = app.optInt(
                        "installedAtMin",
                        -43200,
                    ),
                    contextMultiplier = app.optDouble(
                        "contextMultiplier",
                        1.0,
                    ),
                )
            },
            events = (0 until events.length()).map { i ->
                val ev = events.getJSONObject(i)
                val notInSlots = ev.optJSONObject("assertNotInSlots")
                ReplayEvent(
                    op = ev.getString("op"),
                    atMin = ev.getInt("atMin"),
                    packageName = ev.optStringOrNull("packageName"),
                    label = ev.optStringOrNull("label"),
                    query = ev.optStringOrNull("query"),
                    assertTop1 = ev.optStringOrNull("assertTop1"),
                    assertRankAbove = pairList(
                        ev.optJSONArray("assertRankAbove"),
                    ),
                    assertTailSlot = ev.optStringOrNull("assertTailSlot"),
                    assertInBar = ev.optStringOrNull("assertInBar"),
                    assertNotInBar = ev.optStringOrNull("assertNotInBar"),
                    assertBarTop1 = ev.optStringOrNull("assertBarTop1"),
                    assertNotInSlotsPackage = notInSlots
                        ?.optStringOrNull("packageName"),
                    assertNotInSlots = notInSlots?.let {
                        intList(it.getJSONArray("slots"))
                    } ?: emptyList(),
                )
            },
        )
    }

    internal fun stringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { array.getString(it) }
    }

    private fun intList(array: JSONArray): List<Int> =
        (0 until array.length()).map { array.getInt(it) }

    private fun pairList(array: JSONArray?): List<Pair<String, String>> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { i ->
            val pair = array.getJSONArray(i)
            pair.getString(0) to pair.getString(1)
        }
    }
}

internal fun JSONObject.optStringOrNull(name: String): String? =
    if (has(name) && !isNull(name)) getString(name) else null

internal fun JSONObject.optDoubleOrNull(name: String): Double? =
    if (has(name) && !isNull(name)) getDouble(name) else null
