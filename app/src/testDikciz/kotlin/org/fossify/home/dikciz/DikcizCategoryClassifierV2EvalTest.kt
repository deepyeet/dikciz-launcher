package org.fossify.home.dikciz

import android.content.ComponentName
import java.io.File
import java.util.concurrent.Executor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DW-7 eval of the on-device classifier over the DW-6
 * developer-grouped held-out split (254 real rows, no
 * synthetic ones), plus the invariants the tiers rest on.
 *
 * What the numbers do and do not show:
 * - Every held-out package is also in the shipped popular
 *   table, so the lookup is masked: the model is called
 *   directly.
 * - Alias rows carry curated alias terms as description
 *   tokens and have no label or manifest data; F-Droid
 *   rows carry name, summary tokens and permissions. Both
 *   are richer or poorer than a phone's inputs, so these
 *   are regression floors, not field estimates.
 * - The fixture has no manifest roles or Android
 *   categories, so MANIFEST_AND_MODEL and
 *   EXPLICIT_MANIFEST_ROLE have no support here (their
 *   logic is tested below on constructed signals).
 * - The split is grouped by developer, so the developer
 *   link has no support either, and there is no held-out
 *   launch history for the graph link.
 * - MEMBER_CENTROID has no usable support either: a
 *   proxy (purpose buckets filled with the popular
 *   table's other packages, package words only) matched
 *   1 of the 119 rows the model leaves (measured
 *   2026-12-28), so no floor is claimed for it.
 * - Scores are ordinal tier encodings, so there is no
 *   calibration metric.
 */
class DikcizCategoryClassifierV2EvalTest {

    private data class Row(
        val signals: DikcizAppClassifierSignals,
        val truth: DikcizAppDomain,
        val source: String,
    )

    private data class Score(
        val covered: Int,
        val total: Int,
        val leafCorrect: Int,
        val bucketCorrect: Int,
    ) {
        val coverage get() = covered.toDouble() / total
        val leafPrecision get() = leafCorrect.toDouble() / covered
        val bucketPrecision get() = bucketCorrect.toDouble() / covered

        override fun toString() =
            "n=$total covered=$covered coverage=$coverage " +
                "leafPrecision=$leafPrecision " +
                "bucketPrecision=$bucketPrecision"
    }

    private val model = DikcizShippedCategoryModel.model
    private val classifier = DikcizCategoryClassifierV2(model)

    private fun heldOut(): List<Row> {
        val name = "src/testDikcizDebug/resources/category-eval-v2.json"
        val text = listOf(File(name), File("app/$name"))
            .first { it.isFile }.readText()
        val rows = JSONObject(text).getJSONArray("heldOut")
        return (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            fun strings(key: String): List<String> {
                val array = row.getJSONArray(key)
                return (0 until array.length()).map(array::getString)
            }
            Row(
                signals = DikcizAppClassifierSignals(
                    packageName = row.getString("packageName"),
                    label = if (row.isNull("name")) {
                        ""
                    } else {
                        row.getString("name")
                    },
                    descriptionText =
                        strings("descriptionTokens").joinToString(" "),
                    manifestFlags = DikcizManifestFlags(
                        permissionBits = strings("permissions").toSet(),
                    ),
                ),
                truth = DikcizAppDomain.entries.first {
                    it.persistedValue == row.getString("domain")
                },
                source = row.getString("source"),
            )
        }
    }

    private fun masked() = DikcizCategoryClassifierV2(
        DikcizCategoryModel(
            popular = emptyMap(),
            bias = model.bias,
            features = model.features,
            marginThreshold = model.marginThreshold,
            manifestRoles = model.manifestRoles,
            androidCategories = model.androidCategories,
            iconWeights = model.iconWeights,
            iconCap = model.iconCap,
            megaVendors = model.megaVendors,
            bucketTemperature = model.bucketTemperature,
            minBucketProb = model.minBucketProb,
            subwordMorphemes = model.subwordMorphemes,
        ),
    )

    private fun bucket(domain: DikcizAppDomain): String =
        DikcizTaxonomy.project(domain, DikcizTaxonomyAxis.Purpose)!!

    private fun score(
        rows: List<Row>,
        predict: (Row) -> DikcizAppDomain?,
    ): Score {
        val hits = rows.mapNotNull { row ->
            predict(row)?.let { row.truth to it }
        }
        return Score(
            covered = hits.size,
            total = rows.size,
            leafCorrect = hits.count { it.first == it.second },
            bucketCorrect = hits.count {
                bucket(it.first) == bucket(it.second)
            },
        )
    }

    @Test
    fun heldOutModelTierHoldsItsFloors() {
        val rows = heldOut()
        assertEquals(254, rows.size)
        val masked = masked()
        val verdicts = rows.associateWith { masked.appVerdict(it.signals) }
        // With no manifest data only the model tier fires.
        assertEquals(
            setOf(
                DikcizCategoryTierV2.MODEL_FEATURE_HIT,
                DikcizCategoryTierV2.NONE,
            ),
            verdicts.values.map { it.tier }.toSet(),
        )
        val all = score(rows) { verdicts.getValue(it).domain }
        val bySource = rows.groupBy { it.source }.mapValues { (_, part) ->
            score(part) { verdicts.getValue(it).domain }
        }
        println("DW7 MODEL_FEATURE_HIT all: $all")
        bySource.forEach { println("DW7 MODEL_FEATURE_HIT ${it.key}: ${it.value}") }
        // Measured 2026-12-28 before the D29-2 guards:
        // coverage 0.531 (135/254), leaf 0.933 (126/135),
        // bucket 0.978 (132/135); alias 0.620 / 0.960;
        // fdroid 0.374 / 0.853. v1 covered 0.281.
        // With the guards (text must agree, encryption
        // lexicon): coverage unchanged 135/254, leaf
        // 125/135, bucket 131/135. The one loss is
        // "Encrypted Email" (truth email), which the
        // lexicon now suggests as password_auth. The
        // threshold was not tuned on these rows; floors
        // below are unchanged. Phone regime (package and
        // label only) is reported by
        // phoneRegimeGuardCostIsReported.
        assertTrue("$all", all.coverage >= COVERAGE_FLOOR)
        assertTrue("$all", all.coverage > V1_COVERAGE)
        assertTrue("$all", all.leafPrecision >= LEAF_FLOOR)
        assertTrue("$all", all.bucketPrecision >= BUCKET_FLOOR)
        val alias = bySource.getValue("app-aliases")
        assertTrue("$alias", alias.coverage >= ALIAS_COVERAGE_FLOOR)
        assertTrue("$alias", alias.leafPrecision >= ALIAS_LEAF_FLOOR)
        val fdroid = bySource.getValue("fdroid")
        assertTrue("$fdroid", fdroid.coverage >= FDROID_COVERAGE_FLOOR)
        assertTrue("$fdroid", fdroid.leafPrecision >= FDROID_LEAF_FLOOR)
    }

    /**
     * D29-2 guard cost in the phone regime (package and
     * label only, no description or permissions) and the
     * Wilson 95% intervals for both regimes. Reporting
     * only: no floor is claimed on the phone regime, and
     * the margin threshold is not tuned here.
     */
    @Test
    fun phoneRegimeGuardCostIsReported() {
        val rows = heldOut()
        val masked = masked()
        fun wilson(correct: Int, covered: Int): String {
            if (covered == 0) return "n/a"
            val z = 1.959964
            val p = correct.toDouble() / covered
            val denom = 1 + z * z / covered
            val centre = (p + z * z / (2 * covered)) / denom
            val half = z * kotlin.math.sqrt(
                p * (1 - p) / covered +
                    z * z / (4.0 * covered * covered),
            ) / denom
            return "%.3f-%.3f".format(centre - half, centre + half)
        }
        fun report(name: String, part: List<Row>) {
            val all = score(part) {
                masked.appVerdict(it.signals).domain
            }
            val phone = score(part) {
                masked.appVerdict(
                    it.signals.copy(
                        descriptionText = null,
                        manifestFlags = DikcizManifestFlags(),
                    ),
                ).domain
            }
            println(
                "D29-2 $name all-features: $all " +
                    "leafWilson=" +
                    wilson(all.leafCorrect, all.covered) +
                    " bucketWilson=" +
                    wilson(all.bucketCorrect, all.covered),
            )
            println(
                "D29-2 $name phone: $phone " +
                    "leafWilson=" +
                    wilson(phone.leafCorrect, phone.covered) +
                    " bucketWilson=" +
                    wilson(phone.bucketCorrect, phone.covered),
            )
        }
        report("held-out", rows)
        // Text rule alone must not cost coverage: every
        // row the guarded model covers, the text winner
        // agrees with by construction; the measured cost
        // of both guards together is in the comment on
        // heldOutModelTierHoldsItsFloors.
        assertTrue(rows.size == 254)
    }

    @Test
    fun popularTableWinsAndScoresAreTierEncodings() {
        val verdict = classifier.appVerdict(
            DikcizAppClassifierSignals("com.chase.sig.android", "x"),
        )
        assertEquals(DikcizCategoryTierV2.EXACT_POPULAR_APP, verdict.tier)
        assertEquals(DikcizAppDomain.Banking, verdict.domain)
        assertEquals(
            listOf(100, 85, 80, 60, 45, 40, 0),
            DikcizCategoryTierV2.entries.map { it.score },
        )
        assertEquals(
            listOf(
                DikcizCategoryTierV2.EXACT_POPULAR_APP,
                DikcizCategoryTierV2.MANIFEST_AND_MODEL,
                DikcizCategoryTierV2.EXPLICIT_MANIFEST_ROLE,
            ),
            DikcizCategoryTierV2.entries.filter { it.autoAssignEligible },
        )
    }

    @Test
    fun manifestRolesAreSureAndSoftCapabilitiesAreNot() {
        fun verdict(vararg capabilities: DikcizAppCapability) =
            classifier.appVerdict(
                DikcizAppClassifierSignals(
                    "zzqxv.qqzvj",
                    label = "",
                    manifestFlags = DikcizManifestFlags(
                        capabilities = capabilities.toSet(),
                    ),
                ),
            )
        val dialer = verdict(DikcizAppCapability.DIAL)
        assertEquals(
            DikcizCategoryTierV2.EXPLICIT_MANIFEST_ROLE,
            dialer.tier,
        )
        assertEquals(DikcizAppDomain.DialerContacts, dialer.domain)
        // Many apps share or send mail; that says nothing.
        assertEquals(
            DikcizCategoryTierV2.NONE,
            verdict(DikcizAppCapability.MAIL).tier,
        )
        // Two roles in different buckets say nothing sure.
        assertEquals(
            DikcizCategoryTierV2.NONE,
            verdict(
                DikcizAppCapability.DIAL, DikcizAppCapability.GAME,
            ).tier,
        )
    }

    @Test
    fun iconAloneNeverClassifies() {
        val icons = listOf(0.0, 1.0).flatMap { saturation ->
            listOf(0.0, 1.0).flatMap { edges ->
                listOf(0.0, 1.0).map { mono ->
                    DikcizIconVisualFeatures(saturation, edges, mono)
                }
            }
        }
        val triggers = icons.count { icon ->
            classifier.appVerdict(
                DikcizAppClassifierSignals(
                    "zzqxv.qqzvj", label = "", iconFeatures = icon,
                ),
            ) != DikcizCategoryVerdict.NONE
        }
        assertEquals(0, triggers)
    }

    @Test
    fun iconContributionIsCapped() {
        // An asset asking for a huge icon weight and cap
        // still moves one domain by at most 0.12.
        val loud = DikcizCategoryModel(
            popular = emptyMap(),
            bias = DoubleArray(DikcizAppDomain.entries.size),
            features = mapOf(
                "pkg:quill" to DikcizFeatureWeights(
                    intArrayOf(DikcizAppDomain.NotesTasks.ordinal),
                    doubleArrayOf(1.0),
                ),
            ),
            marginThreshold = 0.5,
            manifestRoles = emptyMap(),
            androidCategories = emptyMap(),
            iconWeights = mapOf(
                "saturationMean" to
                    mapOf(DikcizAppDomain.Camera to 100.0),
            ),
            iconCap = 100.0,
            megaVendors = emptySet(),
        )
        val prediction = DikcizCategoryClassifierV2(loud).predict(
            DikcizAppClassifierSignals(
                "org.quill",
                label = "",
                iconFeatures = DikcizIconVisualFeatures(1.0, 1.0, 1.0),
            ),
        )!!
        assertEquals(DikcizAppDomain.NotesTasks, prediction.domain)
        assertEquals(
            1.0 - DikcizCategoryModelAssets.MAXIMUM_ICON_CONTRIBUTION,
            prediction.margin,
            EPSILON,
        )
    }

    @Test
    fun emptyModelAbstainsWithoutFailing() {
        // The encryption lexicon is a name rule, not the
        // model: with an empty model it still suggests
        // Security & Privacy (never auto-assigns), and
        // everything else abstains.
        val empty = DikcizCategoryClassifierV2(DikcizCategoryModel.EMPTY)
        heldOut().forEach {
            val verdict = empty.appVerdict(it.signals)
            if (DikcizClassifierLexicon.matchesEncryption(
                    it.signals.label, it.signals.packageName,
                )
            ) {
                assertEquals(
                    DikcizAppDomain.PasswordAuth, verdict.domain,
                )
                assertFalse(verdict.tier.autoAssignEligible)
            } else {
                assertEquals(DikcizCategoryVerdict.NONE, verdict)
            }
        }
    }

    private fun app(packageName: String) = DikcizLaunchableApp(
        label = "",
        component = ComponentName(packageName, "$packageName.Main"),
        packageName = packageName,
        componentString = "$packageName/$packageName.Main",
        userSerialNumber = 0,
    )

    /** Knows two banks and nothing else. */
    private fun banks() = DikcizCategoryClassifierV2(
        DikcizCategoryModel(
            popular = mapOf(
                "org.acme.ledger" to DikcizAppDomain.Banking,
                "org.brio.bank" to DikcizAppDomain.Banking,
                "com.google.bank" to DikcizAppDomain.Banking,
            ),
            bias = DoubleArray(DikcizAppDomain.entries.size),
            features = emptyMap(),
            marginThreshold = 2.0,
            manifestRoles = emptyMap(),
            androidCategories = emptyMap(),
            iconWeights = emptyMap(),
            iconCap = 0.0,
            megaVendors = model.megaVendors,
        ),
    )

    private fun suggest(
        target: DikcizLaunchableApp,
        evidence: DikcizCategoryEvidenceSource,
    ) = DikcizCategorySuggester.suggest(
        listOf(target), emptyList(), evidence,
    ) { emptyList() }.single()

    @Test
    fun hiddenOrDontLearnSiblingsNeverFeedALink() {
        val target = app("org.acme.zzqxv")
        val installed = listOf(target, app("org.acme.ledger"))
        fun evidence(blocked: Set<String>) = DikcizCategoryEvidenceSource(
            classifier = banks(),
            installed = installed,
            blockedPackages = blocked,
        )
        val linked = suggest(target, evidence(emptySet()))
        assertEquals(
            DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK, linked.tier,
        )
        assertEquals("Finance", linked.suggestedNewCategory)
        val blocked = suggest(target, evidence(setOf("org.acme.ledger")))
        assertEquals(DikcizCategoryTierV2.NONE, blocked.tier)
        assertTrue(blocked.reasons.none { "Finance" in it })
        // A mega vendor's packages are no evidence at all.
        val vendor = app("com.google.zzqxv")
        assertEquals(
            DikcizCategoryTierV2.NONE,
            suggest(
                vendor,
                DikcizCategoryEvidenceSource(
                    classifier = banks(),
                    installed = listOf(vendor, app("com.google.bank")),
                ),
            ).tier,
        )
    }

    @Test
    fun graphLinkNeedsTwoVisibleNeighbours() {
        val target = app("net.zzqxv.thing")
        val peers = listOf(app("org.acme.ledger"), app("org.brio.bank"))
        val neighbours = mapOf(
            target.serializedTargetKey to
                peers.map { it.serializedTargetKey to 1.0 },
        )
        fun evidence(blocked: Set<String>) = DikcizCategoryEvidenceSource(
            classifier = banks(),
            installed = peers + target,
            graphNeighbors = neighbours,
            blockedPackages = blocked,
        )
        val linked = suggest(target, evidence(emptySet()))
        assertEquals(
            DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK, linked.tier,
        )
        assertEquals("Finance", linked.suggestedNewCategory)
        assertEquals(
            DikcizCategoryTierV2.NONE,
            suggest(target, evidence(setOf("org.brio.bank"))).tier,
        )
    }

    private class MemoryFiles : GraphStoreFiles {
        private var graph: String? = null
        private var query: String? = null
        override fun readGraph() = graph
        override fun writeGraph(text: String) {
            graph = text
        }
        override fun deleteGraph(): Boolean {
            graph = null
            return true
        }
        override fun graphExists() = graph != null
        override fun readQuery() = query
        override fun writeQuery(text: String) {
            query = text
        }
        override fun deleteQuery(): Boolean {
            query = null
            return true
        }
        override fun queryExists() = query != null
    }

    private object FixedKey : QueryKeyProvider {
        override fun loadOrCreate() = QueryKeyProvider.KeyMaterial(
            ByteArray(32) { it.toByte() }, false,
        )
        override fun delete() = true
    }

    private val start = 1_700_000_000_000L
    private val alpha = "com.example.alpha/.Main"
    private val beta = "com.example.beta/.Main"
    private val hidden = "com.example.hidden/.Main"
    private val unlearned = "com.example.unlearned/.Main"

    /** A wiring that saw alpha followed by each other app. */
    private fun learned(flags: GraphFlags): DikcizGraphWiring {
        val wiring = DikcizGraphWiring(
            executor = Executor { it.run() },
            files = MemoryFiles(),
            keyProvider = FixedKey,
            launcherPackage = "com.example.launcher",
            launchLog = { emptyList() },
            log = {},
        )
        wiring.applyFlags(flags, start)
        var at = start
        listOf(beta, hidden, unlearned).forEach { next ->
            repeat(3) {
                for (key in listOf(alpha, next)) {
                    wiring.onLaunch(
                        key,
                        DikcizLaunchSource.Search,
                        LaunchOrigin.OWNER,
                        at,
                    )
                    at += STEP_MILLISECONDS
                }
                at += SESSION_GAP_MILLISECONDS
            }
        }
        return wiring
    }

    private fun neighbours(wiring: DikcizGraphWiring): Set<String> =
        wiring.topLearnNeighbors(
            listOf(alpha), 8, start + SESSION_GAP_MILLISECONDS,
        )[alpha].orEmpty().map { it.first }.toSet()

    @Test
    fun graphNeighboursNeedGraphConsent() {
        val on = learned(GraphFlags(true, false, false))
        assertEquals(setOf(beta, hidden, unlearned), neighbours(on))
        assertEquals(
            setOf(beta, hidden, unlearned),
            neighbours(learned(GraphFlags(false, false, true))),
        )
        assertEquals(emptySet<String>(), neighbours(learned(GraphFlags.OFF)))
        // The query prior alone records no graph.
        assertEquals(
            emptySet<String>(),
            neighbours(learned(GraphFlags(false, true, false))),
        )
        // Consent withdrawn after learning.
        on.applyFlags(GraphFlags.OFF, start + SESSION_GAP_MILLISECONDS)
        assertEquals(emptySet<String>(), neighbours(on))
    }

    @Test
    fun graphNeighboursDropHiddenAndDontLearnApps() {
        val wiring = learned(GraphFlags(true, false, true))
        // The wiring's blocked set is hidden plus dontLearn.
        wiring.updateBlockedKeys(
            setOf("com.example.hidden", "com.example.unlearned"),
        )
        assertEquals(setOf(beta), neighbours(wiring))
        assertNull(
            wiring.topLearnNeighbors(listOf(hidden), 8, start)[hidden],
        )
    }

    @Test
    fun medianClassificationStaysUnderTwoMilliseconds() {
        val rows = heldOut()
        val installed = rows.take(INSTALLED_APPS).map { it.signals }
        val context = DikcizClassificationContext(
            peers = installed.associate {
                it.packageName to classifier.appVerdict(it)
            },
            centroids = DikcizMemberCentroid.prepare(
                installed.chunked(CATEGORY_SIZE).mapIndexed { index, part ->
                    DikcizAppCategory("c$index", "c$index") to part
                },
            ),
            megaVendors = model.megaVendors,
        )
        // Masked, so every tier runs rather than the table.
        val masked = masked()
        fun pass(): List<Long> = rows.map { row ->
            val before = System.nanoTime()
            masked.classify(
                row.signals.packageName,
                row.signals,
                DikcizTaxonomyAxis.Purpose,
                context,
            )
            System.nanoTime() - before
        }
        repeat(WARMUP_PASSES) { pass() }
        val times = (0 until MEASURED_PASSES).flatMap { pass() }.sorted()
        val median = times[times.size / 2] / NANOS_PER_MILLI
        println("DW7 classify median ms: $median over ${times.size} calls")
        assertTrue("median ${median}ms", median < MEDIAN_BUDGET_MS)
    }

    /**
     * CL-12 phone sets: 5 personas x 140, >=40% tail
     * guaranteed out of the popular table. Reports
     * masked / unmasked / tail views; structural
     * asserts only here -- ship floors are the CL-13
     * sealed gate, not tuned on these rows.
     */
    @Test
    fun phoneSetsReportMaskedUnmaskedAndTail() {
        val name =
            "src/testDikcizDebug/resources/category-phone-sets-v1.json"
        val text = listOf(File(name), File("app/$name"))
            .first { it.isFile }.readText()
        val rowsJson = JSONObject(text).getJSONArray("rows")
        assertEquals(700, rowsJson.length())
        data class PhoneRow(
            val row: Row, val tail: Boolean, val persona: String,
        )
        val phone = (0 until rowsJson.length()).map { index ->
            val json = rowsJson.getJSONObject(index)
            val permissions = json.getJSONArray("permissions")
            PhoneRow(
                row = Row(
                    signals = DikcizAppClassifierSignals(
                        packageName = json.getString("packageName"),
                        label = json.getString("name"),
                        manifestFlags = DikcizManifestFlags(
                            permissionBits = (0 until permissions.length())
                                .map(permissions::getString).toSet(),
                        ),
                    ),
                    truth = DikcizAppDomain.entries.first {
                        it.persistedValue == json.getString("domain")
                    },
                    source = json.getString("bucket"),
                ),
                tail = json.getBoolean("tail"),
                persona = json.getString("persona"),
            )
        }
        assertEquals(5, phone.map { it.persona }.toSet().size)
        phone.groupBy { it.persona }.forEach { (_, part) ->
            assertEquals(140, part.size)
            assertTrue(part.count { it.tail } >= 56)
        }
        val tail = phone.filter { it.tail }
        assertTrue(
            "tail rows must be out of the popular table",
            tail.none {
                it.row.signals.packageName in model.popular
            },
        )
        val masked = masked()
        fun report(label: String, part: List<PhoneRow>,
                   verdict: (Row) -> DikcizCategoryVerdict) {
            val result = score(part.map { it.row }) {
                verdict(it).domain
            }
            val tiers = part.groupingBy {
                verdict(it.row).tier
            }.eachCount()
            println("CL12 phone $label: $result tiers=$tiers")
        }
        report("masked", phone) { masked.appVerdict(it.signals) }
        report("unmasked", phone) { classifier.appVerdict(it.signals) }
        report("tail", tail) { classifier.appVerdict(it.signals) }
        report("tail-masked", tail) { masked.appVerdict(it.signals) }
    }

    /** CL-12: aggregates carry counts, never identifiers. */
    @Test
    fun summarizeAggregatesCarriesNoIdentifiers() {
        val signals = heldOut().map { it.signals }
        val aggregate = classifier.summarizeAggregates(signals)
        assertEquals(signals.size, aggregate.totalVisibleApps)
        assertEquals(
            signals.size, aggregate.tierCounts.values.sum(),
        )
        assertEquals(
            aggregate.totalVisibleApps - aggregate.abstainedCount,
            aggregate.bucketCounts.values.sum(),
        )
        val rendered = aggregate.toString()
        signals.forEach { app ->
            assertFalse(
                "aggregate leaks ${app.packageName}",
                app.packageName in rendered,
            )
            if (app.label.length > 3) {
                assertFalse(
                    "aggregate leaks label ${app.label}",
                    app.label in rendered,
                )
            }
        }
        println("CL12 aggregate: $aggregate")
    }

    private companion object {
        const val V1_COVERAGE = 0.281
        const val COVERAGE_FLOOR = 0.50
        const val LEAF_FLOOR = 0.90
        const val BUCKET_FLOOR = 0.95
        const val ALIAS_COVERAGE_FLOOR = 0.58
        const val ALIAS_LEAF_FLOOR = 0.93
        const val FDROID_COVERAGE_FLOOR = 0.33
        const val FDROID_LEAF_FLOOR = 0.80
        const val EPSILON = 1e-9
        const val STEP_MILLISECONDS = 30_000L
        const val SESSION_GAP_MILLISECONDS = 3_600_000L
        const val INSTALLED_APPS = 120
        const val CATEGORY_SIZE = 12
        const val WARMUP_PASSES = 3
        const val MEASURED_PASSES = 3
        const val NANOS_PER_MILLI = 1_000_000.0
        const val MEDIAN_BUDGET_MS = 2.0
    }

    /**
     * D29-15 locked test v3: 491 real F-Droid rows,
     * developer-disjoint from the popular table, frozen
     * before retraining. The retrained model failed the
     * ship gate on this set (see
     * category-locked-eval-v3.json), so the shipped
     * model is the base model measured here; floors are
     * its recorded primary-regime result, not a target
     * tuned on these rows.
     */
    @Test
    fun lockedTestV3HoldsBaseModelFloors() {
        val name =
            "src/testDikcizDebug/resources/category-test-v3.json"
        val text = listOf(File(name), File("app/$name"))
            .first { it.isFile }.readText()
        val document = JSONObject(text)
        val rowsJson = document.getJSONArray("rows")
        assertEquals(491, rowsJson.length())
        val rows = (0 until rowsJson.length()).map { index ->
            val row = rowsJson.getJSONObject(index)
            val permissions = row.getJSONArray("permissions")
            Row(
                signals = DikcizAppClassifierSignals(
                    packageName = row.getString("packageName"),
                    label = row.getString("name"),
                    descriptionText = null,
                    manifestFlags = DikcizManifestFlags(
                        permissionBits = (0 until permissions.length())
                            .map(permissions::getString).toSet(),
                    ),
                ),
                truth = DikcizAppDomain.entries.first {
                    it.persistedValue == row.getString("domain")
                },
                source = row.getString("bucket"),
            )
        }
        assertEquals(80, rows.count { it.source == "Finance" })
        assertEquals(
            80, rows.count { it.source == "Security & Privacy" })
        fun developerOf(packageName: String) =
            packageName.lowercase().split(".").take(2)
                .joinToString(".")
        val popularDevelopers =
            model.popular.keys.map(::developerOf).toSet()
        assertTrue(
            "locked developers must not overlap popular",
            rows.none {
                developerOf(it.signals.packageName) in
                    popularDevelopers
            },
        )
        assertEquals(
            DikcizAppDomain.PasswordAuth,
            model.popular["org.sufficientlysecure.keychain"],
        )
        val masked = masked()
        val result = score(rows) {
            masked.appVerdict(it.signals).domain
        }
        println("D29-15 locked v3 base primary: $result")
        // Recorded one-time result: covered 106/491,
        // bucket 87/106. Floors sit just below it.
        assertTrue("$result", result.coverage >= 0.20)
        assertTrue("$result", result.bucketPrecision >= 0.80)
    }
}
