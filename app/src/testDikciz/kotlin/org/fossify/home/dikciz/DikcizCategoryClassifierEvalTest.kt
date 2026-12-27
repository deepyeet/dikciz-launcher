package org.fossify.home.dikciz

import android.content.ComponentName
import java.io.File
import kotlin.math.abs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * NS-4 frozen eval: stratified 70/30 split of the 468
 * hinted catalog entries (seed 20261228). Tier 1 (the
 * exact hint) is masked and used only as ground truth,
 * so the numbers below are what lexicon + member
 * centroid earn on packages they were not tuned on.
 * Android category is absent from the fixture, so
 * ANDROID_AND_LEXICON reports zero support here; it is
 * covered by synthetic cases instead. Label is absent
 * too: inputs are package tokens only, which understates
 * the on-device classifier (it also sees the label).
 *
 * ECE: each tier's stated confidence is its empirical
 * precision on the dev split; ECE is the support-weighted
 * |confidence - held-out accuracy| per tier.
 */
class DikcizCategoryClassifierEvalTest {

    private data class Row(val packageName: String, val hint: String) {
        val truth: String
            get() = DikcizCategoryTaxonomy
                .ALIAS_HINT_TO_CANONICAL.getValue(hint)
    }

    private fun fileOf(vararg paths: String): File =
        paths.map { File(it) }.first { it.isFile }

    private fun split(): Pair<List<Row>, List<Row>> {
        val text = fileOf(
            "src/testDikcizDebug/resources/" +
                "category-eval-split-v1.json",
            "app/src/testDikcizDebug/resources/" +
                "category-eval-split-v1.json",
        ).readText()
        val root = JSONObject(text)
        fun rows(key: String): List<Row> {
            val array = root.getJSONArray(key)
            return (0 until array.length()).map { index ->
                val row = array.getJSONObject(index)
                Row(
                    row.getString("packageName"),
                    row.getString("categoryHint"),
                )
            }
        }
        return rows("dev") to rows("heldOut")
    }

    private fun profiles(
        dev: List<Row>,
    ): List<DikcizCategoryMemberProfile> =
        dev.groupBy { it.truth }.map { (canonical, rows) ->
            DikcizCategoryMemberProfile(
                category = DikcizAppCategory(
                    id = canonical.lowercase(),
                    title = canonical,
                ),
                memberTexts = rows.map { it.packageName },
            )
        }

    private fun classify(
        row: Row,
        profiles: List<DikcizCategoryMemberProfile>,
    ): Pair<String?, DikcizCategoryEvidenceTier> {
        val result = DikcizCategoryClassifier.classify(
            label = "",
            packageName = row.packageName,
            catalogHint = null,
            androidCategory = -1,
            profiles = profiles,
        )
        val predicted = result.canonical ?: result.categoryId
            ?.let { id ->
                profiles.firstOrNull { it.category.id == id }
                    ?.category?.title
            }
        return predicted to result.tier
    }

    @Test
    fun taxonomyCoversEveryCatalogHint() {
        val catalog = JSONObject(
            fileOf(
                "src/dikciz/assets/search/app-aliases.json",
                "app/src/dikciz/assets/search/app-aliases.json",
            ).readText(),
        )
        val entries = catalog.getJSONArray("entries")
        val hints = mutableSetOf<String>()
        var hinted = 0
        for (index in 0 until entries.length()) {
            val hint = entries.getJSONObject(index)
                .optString("categoryHint")
            if (hint.isNotEmpty()) {
                hints += hint
                hinted += 1
            }
        }
        assertEquals(468, hinted)
        assertEquals(58, hints.size)
        assertEquals(
            hints,
            DikcizCategoryTaxonomy.ALIAS_HINT_TO_CANONICAL.keys,
        )
        assertTrue(
            DikcizCategoryTaxonomy.ALIAS_HINT_TO_CANONICAL.values
                .all { it in DikcizCategoryTaxonomy.CANONICAL },
        )
        assertEquals(18, DikcizCategoryTaxonomy.CANONICAL.size)
        assertEquals(
            DikcizCategoryTaxonomy.CANONICAL.toSet(),
            DikcizCategoryTaxonomy.LEXICON.keys,
        )
    }

    @Test
    fun frozenSplitIsAPartition() {
        val (dev, heldOut) = split()
        assertEquals(322, dev.size)
        assertEquals(146, heldOut.size)
        val devPackages = dev.map { it.packageName }.toSet()
        val heldPackages = heldOut.map { it.packageName }.toSet()
        assertTrue(devPackages.intersect(heldPackages).isEmpty())
        assertEquals(468, devPackages.size + heldPackages.size)
    }

    @Test
    fun heldOutEvalReportsHonestMetrics() {
        val (dev, heldOut) = split()
        val profiles = profiles(dev)
        // Dev precision per tier = stated confidence.
        // Leave-one-out: a dev row must not sit in its own
        // centroid profile when its tier confidence is set.
        val devByTier = dev
            .map { row ->
                row to classify(
                    row,
                    profiles(dev.filter { it != row }),
                )
            }
            .filter { it.second.first != null }
            .groupBy { it.second.second }
        val devPrecision = devByTier.mapValues { (_, rows) ->
            rows.count { it.second.first == it.first.truth }
                .toDouble() / rows.size
        }
        val devOverall = devByTier.values.flatten().let { rows ->
            if (rows.isEmpty()) {
                0.0
            } else {
                rows.count { it.second.first == it.first.truth }
                    .toDouble() / rows.size
            }
        }
        val results = heldOut.map { it to classify(it, profiles) }
        val covered = results.filter { it.second.first != null }
        val coverage = covered.size.toDouble() / heldOut.size
        val precision = if (covered.isEmpty()) {
            0.0
        } else {
            covered.count { it.second.first == it.first.truth }
                .toDouble() / covered.size
        }
        // Macro-F1 over the 18 canonicals; abstain = FN.
        val f1s = DikcizCategoryTaxonomy.CANONICAL.map { label ->
            val tp = results.count {
                it.second.first == label && it.first.truth == label
            }
            val fp = results.count {
                it.second.first == label && it.first.truth != label
            }
            val fn = results.count {
                it.second.first != label && it.first.truth == label
            }
            if (tp == 0) {
                0.0
            } else {
                val p = tp.toDouble() / (tp + fp)
                val r = tp.toDouble() / (tp + fn)
                2 * p * r / (p + r)
            }
        }
        val macroF1 = f1s.average()
        val byTier = covered.groupBy { it.second.second }
        var ece = 0.0
        val tierReport = StringBuilder()
        for (tier in DikcizCategoryEvidenceTier.entries) {
            val rows = byTier[tier].orEmpty()
            val tierPrecision = if (rows.isEmpty()) {
                0.0
            } else {
                rows.count { it.second.first == it.first.truth }
                    .toDouble() / rows.size
            }
            val confidence = devPrecision[tier] ?: devOverall
            if (rows.isNotEmpty()) {
                ece += rows.size.toDouble() / covered.size *
                    abs(confidence - tierPrecision)
            }
            tierReport.append(
                " $tier n=${rows.size}" +
                    " precision=${"%.3f".format(tierPrecision)}" +
                    " devConfidence=${"%.3f".format(confidence)};",
            )
        }
        println(
            "NS-4 held-out eval (package tokens only, tier 1 " +
                "masked): n=${heldOut.size} " +
                "coverage=${"%.3f".format(coverage)} " +
                "precision=${"%.3f".format(precision)} " +
                "macroF1=${"%.3f".format(macroF1)} " +
                "ECE=${"%.3f".format(ece)} tiers:$tierReport",
        )
        // Floors are regression guards set below the
        // measured values, not targets tuned on held-out.
        assertTrue("coverage $coverage", coverage >= 0.20)
        assertTrue("precision $precision", precision >= 0.50)
        assertTrue("macroF1 $macroF1", macroF1 >= 0.10)
        assertTrue("ECE $ece", ece <= 0.35)
    }

    @Test
    fun tiersAndSyntheticAndroidCategory() {
        val exact = DikcizCategoryClassifier.classify(
            label = "Whatever",
            packageName = "com.example.whatever",
            catalogHint = "banking",
        )
        assertEquals("Finance", exact.canonical)
        assertEquals(
            DikcizCategoryEvidenceTier.EXACT_CATALOG_HINT,
            exact.tier,
        )
        // Proprietary APK shape: no catalog entry, the
        // manifest category carries it.
        val androidOnly = DikcizCategoryClassifier.classify(
            label = "Zqxjk",
            packageName = "com.zqxjk",
            androidCategory = 6,
        )
        assertEquals("Travel", androidOnly.canonical)
        assertEquals(
            DikcizCategoryEvidenceTier.LEXICON_OR_ANDROID,
            androidOnly.tier,
        )
        val agree = DikcizCategoryClassifier.classify(
            label = "Maps",
            packageName = "com.example.maps",
            androidCategory = 6,
        )
        assertEquals(
            DikcizCategoryEvidenceTier.ANDROID_AND_LEXICON,
            agree.tier,
        )
        val none = DikcizCategoryClassifier.classify(
            label = "Zqxjk",
            packageName = "com.zqxjk",
        )
        assertNull(none.canonical)
        assertEquals(DikcizCategoryEvidenceTier.NONE, none.tier)
    }

    @Test
    fun centroidMatchesCustomCategory() {
        val profiles = listOf(
            DikcizCategoryMemberProfile(
                DikcizAppCategory("trains", "Trains"),
                listOf(
                    "Alpha Railway com.alpha.railway",
                    "Beta Railway com.beta.railway",
                ),
            ),
            DikcizCategoryMemberProfile(
                DikcizAppCategory("baking", "Baking"),
                listOf(
                    "Gamma Oven com.gamma.oven",
                    "Delta Oven com.delta.oven",
                ),
            ),
        )
        val result = DikcizCategoryClassifier.classify(
            label = "Zeta Railway",
            packageName = "com.zeta.railway",
            profiles = profiles,
        )
        assertEquals("trains", result.categoryId)
        assertEquals(
            DikcizCategoryEvidenceTier.MEMBER_CENTROID,
            result.tier,
        )
    }

    private fun app(
        label: String,
        packageName: String,
        serial: Long = 0,
    ) = DikcizLaunchableApp(
        label = label,
        component = ComponentName(packageName, "$packageName.Main"),
        packageName = packageName,
        componentString = "$packageName/$packageName.Main",
        userSerialNumber = serial,
    )

    @Test
    fun pinsAndDismissalsSuppressPerCopy() {
        val personal = app("Wallet Pay", "com.wallet.pay")
        val work = app("Wallet Pay", "com.wallet.pay", serial = 10)
        val categories = listOf(
            DikcizAppCategory("money", "Money"),
        )
        val organization = DikcizCategoryOrganization()
            .withPin("money", personal.serializedTargetKey)
        val suggestions = DikcizCategorySuggester.suggest(
            listOf(personal, work),
            categories,
            organization = organization,
        ) { emptyList() }
        val byComponent = suggestions.associateBy { it.component }
        assertNull(
            byComponent.getValue(personal.serializedTargetKey)
                .categoryId,
        )
        assertEquals(
            "money",
            byComponent.getValue(work.serializedTargetKey)
                .categoryId,
        )
        // Unpin lets the suggestion back.
        val unpinned = DikcizCategorySuggester.suggest(
            listOf(personal),
            categories,
            organization = organization.withoutPin(
                "money", personal.serializedTargetKey,
            ),
        ) { emptyList() }
        assertEquals("money", unpinned[0].categoryId)
        // Dismissed new-category pair is keyed by slug.
        val dismissed = DikcizCategorySuggester.suggest(
            listOf(app("Flight Booker", "com.flight.booker")),
            emptyList(),
            organization = DikcizCategoryOrganization()
                .withDismissed(
                    listOf(
                        DikcizCategoryMembership(
                            "travel",
                            "com.flight.booker/" +
                                "com.flight.booker.Main",
                        ),
                    ),
                ),
        ) { emptyList() }
        assertNull(dismissed[0].suggestedNewCategory)
    }

    @Test
    fun copyKeySeparatesWorkCopies() {
        assertEquals(
            "com.wallet.pay#0",
            dikcizCopyKey("com.wallet.pay/com.wallet.pay.Main"),
        )
        assertEquals(
            "com.wallet.pay#10",
            dikcizCopyKey(
                "com.wallet.pay/com.wallet.pay.Main#u10",
            ),
        )
    }
}
