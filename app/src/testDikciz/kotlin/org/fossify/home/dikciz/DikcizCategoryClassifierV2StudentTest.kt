package org.fossify.home.dikciz

import android.content.ComponentName
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release B tier: below popular/manifest/known and
 * the encryption rule, above the keyword model,
 * suggest-only, and absent (null student) everywhere
 * automatic filing is decided.
 */
class DikcizCategoryClassifierV2StudentTest {

    private val model = DikcizShippedCategoryModel.model

    private fun signals(packageName: String, label: String) =
        DikcizAppClassifierSignals(packageName, label)

    private fun withStudent(
        domain: DikcizAppDomain?,
    ) = DikcizCategoryClassifierV2(
        model,
        DikcizStudentDecider { _, _ -> domain },
    )

    @Test
    fun nullStudentChangesNothing() {
        val plain = DikcizCategoryClassifierV2(model)
        val samples = listOf(
            signals("com.chase.sig.android", "Chase"),
            signals("ai.granola", "Granola"),
            signals("org.example.pgp", "PGP"),
            signals("zzqxv.qqzvj", "Zzqxv"),
            signals("com.spotify.music", "Spotify"),
        )
        for (sample in samples) {
            assertEquals(
                plain.appVerdict(sample),
                DikcizCategoryClassifierV2(model, null)
                    .appVerdict(sample),
            )
        }
    }

    @Test
    fun studentSuggestsButNeverFiles() {
        val verdict = withStudent(DikcizAppDomain.News)
            .appVerdict(signals("zzqxv.qqzvj", "Zzqxv"))
        assertEquals(
            DikcizCategoryTierV2.NAME_EMBEDDING, verdict.tier,
        )
        assertEquals(70, verdict.tier.score)
        assertEquals("medium", verdict.tier.confidence)
        assertFalse(verdict.tier.autoAssignEligible)
        assertEquals(DikcizAppDomain.News, verdict.domain)
        assertTrue(
            verdict.reasons.any {
                it.startsWith("Name resembles known apps")
            },
        )
        // The organiser only files auto-eligible tiers:
        // a student verdict plans no placement.
        val app = DikcizOrganizeApp(
            component = "zzqxv.qqzvj/zzqxv.Main",
            packageName = "zzqxv.qqzvj",
            label = "Zzqxv",
            verdict = verdict,
        )
        val assets = listOf(
            File("src/dikciz/assets"),
            File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        val base = HomeConfigStore(
            HomeStorageEnvironment(
                sharedStorageRoot = createTempDir("student-shared"),
                appPrivateFilesDir = createTempDir("student-files"),
                hasSharedStorageAccess = { true },
                openAsset = { name ->
                    File(assets, name).inputStream()
                },
            ),
        ).loadOrCreate()
        val planned = DikcizCategoryAutoOrganizer.planSwitch(
            base,
            DikcizTaxonomyAxis.Purpose,
            listOf(app),
        ).configuration
        assertTrue(
            DikcizCategories.effective(planned)
                .none { app.component in it.components },
        )
    }

    @Test
    fun popularKnownAndManifestBeatStudent() {
        val student = withStudent(DikcizAppDomain.News)
        assertEquals(
            DikcizCategoryTierV2.EXACT_POPULAR_APP,
            student.appVerdict(
                signals("com.chase.sig.android", "Chase"),
            ).tier,
        )
        assertEquals(
            DikcizCategoryTierV2.KNOWN_APP,
            student.appVerdict(signals("ai.granola", "Granola")).tier,
        )
    }

    @Test
    fun encryptionNameNeverFinance() {
        val name = "src/testDikcizDebug/resources/" +
            "category-pgp-regression-v1.json"
        val apps = JSONObject(
            listOf(File(name), File("app/$name"))
                .first { it.isFile }.readText(),
        ).getJSONArray("apps")
        val alwaysFinance = withStudent(DikcizAppDomain.Banking)
        for (index in 0 until apps.length()) {
            val app = apps.getJSONObject(index)
            val verdict = alwaysFinance.appVerdict(
                signals(
                    app.getString("packageName"),
                    app.getString("label"),
                ),
            )
            val bucket = verdict.domain?.let {
                DikcizTaxonomy.project(
                    it, DikcizTaxonomyAxis.Purpose,
                )
            }
            assertTrue(
                "${app.getString("label")} -> $bucket",
                bucket != "Finance",
            )
            assertEquals(
                DikcizAppDomain.PasswordAuth, verdict.domain,
            )
        }
    }

    @Test
    fun axisNoneSkipsStudent() {
        val verdict = withStudent(DikcizAppDomain.News).classify(
            "zzqxv.qqzvj/zzqxv.Main",
            signals("zzqxv.qqzvj", "Zzqxv"),
            DikcizTaxonomyAxis.None,
        )
        assertEquals(DikcizCategoryTierV2.NONE, verdict.tier)
    }

    @Test
    fun sameSectionRuleOnAllAxes() {
        // Every anchor projects on every axis, so a
        // student suggestion names a section on each.
        for (anchor in DikcizEmbeddingStudent.ANCHORS) {
            for (axis in listOf(
                DikcizTaxonomyAxis.Purpose,
                DikcizTaxonomyAxis.LifeContext,
                DikcizTaxonomyAxis.ActivityMode,
            )) {
                assertTrue(
                    "$anchor on $axis",
                    DikcizTaxonomy.project(anchor, axis) != null,
                )
            }
        }
    }

    @Test
    fun pinnedDismissedAndExcludedStaySuppressed() {
        val app = DikcizLaunchableApp(
            label = "Zzqxv",
            component = ComponentName(
                "zzqxv.qqzvj", "zzqxv.qqzvj.Main",
            ),
            packageName = "zzqxv.qqzvj",
            componentString = "zzqxv.qqzvj/zzqxv.qqzvj.Main",
            userSerialNumber = 0,
        )
        val evidence = DikcizCategoryEvidenceSource(
            classifier = withStudent(DikcizAppDomain.News),
            installed = listOf(app),
        )
        fun suggest(
            organization: DikcizCategoryOrganization =
                DikcizCategoryOrganization(),
            drawerOrganization: DikcizDrawerOrganization =
                DikcizDrawerOrganization(),
        ) = DikcizCategorySuggester.suggest(
            listOf(app),
            emptyList(),
            evidence,
            organization = organization,
            drawerOrganization = drawerOrganization,
        ) { emptyList() }.single()
        val plain = suggest()
        assertEquals(
            DikcizCategoryTierV2.NAME_EMBEDDING, plain.tier,
        )
        assertEquals(
            "Reading & Learning", plain.suggestedNewCategory,
        )
        val member = DikcizCategoryMembership(
            "reading-learning", app.serializedTargetKey,
        )
        for (suppressed in listOf(
            suggest(
                organization = DikcizCategoryOrganization(
                    pinnedMemberships = listOf(member),
                ),
            ),
            suggest(
                organization = DikcizCategoryOrganization(
                    dismissedSuggestions = listOf(member),
                ),
            ),
            suggest(
                drawerOrganization = DikcizDrawerOrganization(
                    excludedMemberships = listOf(member),
                ),
            ),
        )) {
            assertNull(suppressed.categoryId)
            assertNull(suppressed.suggestedNewCategory)
            assertEquals(
                DikcizCategoryTierV2.NONE, suppressed.tier,
            )
        }
        // Accepting pins (the shared apply path), and
        // the dismissal then holds across tiers: the
        // same pair suppressed above came from the
        // student tier, keyed by category and copy.
        val applied = applyCategorySuggestionsTo(
            categories = emptyList(),
            organization = DikcizCategoryOrganization(),
            selected = listOf(plain),
            unselected = emptyList(),
        )
        assertEquals(1, applied.applied)
        assertTrue(
            applied.organization.pinnedMemberships
                .any { it.component == app.serializedTargetKey },
        )
    }

    @Test
    fun studentSwitchDefaultsOnAndRoundTrips() {
        assertTrue(
            DikcizEmbeddingStudentSettings()
                .effectiveSuggestions,
        )
        assertTrue(DikcizEmbeddingStudentSettings().isDefault)
        val off = DikcizEmbeddingStudentSettings(
            suggestions = false,
        )
        assertFalse(off.effectiveSuggestions)
        val launcher = JSONObject().put(
            DikcizEmbeddingStudentCodec.NAMESPACE_KEY,
            with(DikcizEmbeddingStudentCodec) { off.toJson() },
        )
        assertEquals(
            off,
            DikcizEmbeddingStudentCodec.parseOptional(
                launcher, "launcher",
            ),
        )
        assertEquals(
            DikcizEmbeddingStudentSettings(),
            DikcizEmbeddingStudentCodec.parseOptional(
                JSONObject(), "launcher",
            ),
        )
        // Share restore keeps the phone's own switch.
        val live = JSONObject(
            """{"launcher":{"embeddingStudent":
                {"version":1,"suggestions":false}}}""",
        )
        val staged = JSONObject("""{"launcher":{"home":{}}}""")
        val merged = DikcizBackupV3.mergeLiveLearning(
            live, staged,
        )
        assertEquals(
            false,
            merged.getJSONObject("launcher")
                .getJSONObject("embeddingStudent")
                .getBoolean("suggestions"),
        )
        val shared = DikcizBackupV3.shareConfiguration(live)
        assertFalse(
            shared.getJSONObject("launcher")
                .has("embeddingStudent"),
        )
    }
}
