package org.fossify.home.dikciz

import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.scenes.UiKitScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** NS-4 Review Suggestions pictures. Invented apps only. */
@RunWith(RobolectricTestRunner::class)
class CategorySuggestionsDialogPictureTest : UiStageTest() {

    @After
    fun restore() {
        UiKitScenes.restorePalette()
        applyFontScale(1.0f)
    }

    private fun suggestion(
        index: Int,
        target: String,
        existing: Boolean,
        tier: DikcizCategoryTierV2,
        reason: String,
        coUsed: Boolean = false,
    ): DikcizCategorySuggestion {
        val app = UiFixtures.app(index)
        return DikcizCategorySuggestion(
            label = app.label,
            component = app.serializedTargetKey,
            packageName = app.packageName,
            categoryId = if (existing) target.lowercase() else null,
            categoryTitle = if (existing) target else null,
            suggestedNewCategory = if (existing) null else target,
            score = tier.score,
            confidence = tier.confidence,
            reasons = listOf(reason),
            tier = tier,
            coUsed = coUsed,
        )
    }

    private val suggestions = listOf(
        suggestion(
            7, "Finance", true,
            DikcizCategoryTierV2.EXACT_POPULAR_APP,
            "Catalog match · Finance",
        ),
        suggestion(
            1, "Travel", true,
            DikcizCategoryTierV2.MANIFEST_AND_MODEL,
            "Android category: Maps · Travel",
        ),
        suggestion(
            5, "Reading", false,
            DikcizCategoryTierV2.MODEL_FEATURE_HIT,
            "Matches Reading keywords reader",
        ),
        suggestion(
            20, "Security", false,
            DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK,
            "Often opened with your Security apps",
            coUsed = true,
        ),
    )

    private fun content(
        dark: Boolean = false,
        safeMode: Boolean = false,
        abstained: List<DikcizAbstainedApp> = emptyList(),
    ): CategorySuggestionsDialog {
        UiKitScenes.installPalette(dark = dark)
        return buildCategorySuggestionsDialog(
            context = context,
            suggestions = suggestions,
            safeMode = safeMode,
            iconFor = { suggestion ->
                val index = suggestion.packageName
                    .removePrefix("example.invented.app").toInt()
                UiFixtures.icon(index)
            },
            onApply = { _, _ -> },
            onDismiss = {},
            abstained = abstained,
            abstainedIconFor = { app ->
                val index = app.component
                    .removePrefix("example.invented.app")
                    .substringBefore('/').toInt()
                UiFixtures.icon(index)
            },
            onPickCategory = {},
        )
    }

    private fun picture(
        name: String,
        content: CategorySuggestionsDialog,
        widthDp: Int = 412,
        heightDp: Int = 915,
        fontScale: Float = 1.0f,
    ) {
        val stage = FrameLayout(context).apply {
            setBackgroundColor(UiTheme.current.surface)
            addView(
                ScrollView(context).apply {
                    addView(content.view)
                },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        capture(name, stage, widthDp, heightDp, fontScale)
        val findings = UiAudit.audit(stage).map { it.key() }
            .filterNot { it.startsWith("r7|") }
        assertEquals(name, "", findings.joinToString("\n"))
    }

    @Test
    fun light() {
        val content = content()
        assertEquals(4, content.selected().size)
        picture("221-category-review-light", content)
    }

    @Test
    fun dark() {
        picture("222-category-review-dark", content(dark = true))
    }

    @Test
    fun font13() {
        applyFontScale(1.3f)
        picture(
            "223-category-review-font13-light", content(),
            fontScale = 1.3f,
        )
    }

    @Test
    fun font20() {
        applyFontScale(2.0f)
        picture(
            "224-category-review-font20-light", content(),
            fontScale = 2.0f,
        )
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-xhdpi")
    fun landscape() {
        picture(
            "225-category-review-landscape-light", content(),
            widthDp = 640, heightDp = 320,
        )
    }

    @Test
    fun abstainedSection() {
        val abstained = listOf(
            DikcizAbstainedApp(
                component = UiFixtures.app(3).serializedTargetKey,
                label = UiFixtures.app(3).label,
                weakGuess = "Travel & Transit",
            ),
            DikcizAbstainedApp(
                component = UiFixtures.app(9).serializedTargetKey,
                label = UiFixtures.app(9).label,
                weakGuess = null,
            ),
        )
        val content = content(abstained = abstained)
        assertEquals(2, content.abstainedShown())
        picture("251-category-review-abstained-light", content)
    }

    @Test
    fun everyTierNamesItsSource() {
        fun badge(tier: DikcizCategoryTierV2, coUsed: Boolean = false) = categoryTierBadge(
            suggestion(1, "Travel", true, tier, "why", coUsed),
        )?.let(context::getString)

        assertEquals("Popular", badge(DikcizCategoryTierV2.EXACT_POPULAR_APP))
        assertEquals("Manifest", badge(DikcizCategoryTierV2.MANIFEST_AND_MODEL))
        assertEquals("Manifest", badge(DikcizCategoryTierV2.EXPLICIT_MANIFEST_ROLE))
        assertEquals("Known", badge(DikcizCategoryTierV2.KNOWN_APP))
        assertEquals("Co-used", badge(DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK, coUsed = true))
        assertEquals("Similar", badge(DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK))
        assertEquals("Similar", badge(DikcizCategoryTierV2.MODEL_FEATURE_HIT))
        assertEquals("Similar", badge(DikcizCategoryTierV2.MEMBER_CENTROID))
        assertEquals(null, badge(DikcizCategoryTierV2.NONE))
    }

    @Test
    fun safeModeDisablesApply() {
        val content = content(safeMode = true)
        attach(content.view, 412, 915)
        val texts = mutableListOf<String>()
        fun walk(view: View) {
            if (view is android.widget.TextView) {
                texts += view.text.toString()
                if (view.text.toString()
                        .startsWith("Apply selected")
                ) {
                    assertTrue(!view.isEnabled)
                }
            }
            if (view is android.view.ViewGroup) {
                for (index in 0 until view.childCount) {
                    walk(view.getChildAt(index))
                }
            }
        }
        walk(content.view)
        assertTrue(texts.any { it.startsWith("Apply selected") })
    }
}
