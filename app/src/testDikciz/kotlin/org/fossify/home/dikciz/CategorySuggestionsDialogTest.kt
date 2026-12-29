package org.fossify.home.dikciz

import android.content.ComponentName
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiStageTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * D29-3: the Review suggestions sheet works and explains
 * itself. Unticking a row must shrink the selection (the
 * row used to flip twice: once through onSwitchChanged,
 * once through onClick), Apply files only ticked rows,
 * Dismiss returns only unticked suggestions, and every
 * ungrouped app the classifier abstained on is listed
 * under "No confident suggestion" for manual filing.
 */
@RunWith(RobolectricTestRunner::class)
class CategorySuggestionsDialogTest : UiStageTest() {

    private fun suggestion(
        label: String,
        target: String,
    ) = DikcizCategorySuggestion(
        label = label,
        component = "org.example.${label.lowercase()}/.Main",
        packageName = "org.example.${label.lowercase()}",
        categoryId = target.lowercase(),
        categoryTitle = target,
        suggestedNewCategory = null,
        score = 60,
        confidence = "medium",
        reasons = listOf("Name and package keywords"),
        tier = DikcizCategoryTierV2.MODEL_FEATURE_HIT,
    )

    private fun rows(view: View): List<UiRow> {
        val found = mutableListOf<UiRow>()
        fun walk(current: View) {
            if (current is UiRow) found += current
            if (current is ViewGroup) {
                for (index in 0 until current.childCount) {
                    walk(current.getChildAt(index))
                }
            }
        }
        walk(view)
        return found
    }

    private fun texts(view: View): List<String> {
        val found = mutableListOf<String>()
        fun walk(current: View) {
            if (current is TextView) found += current.text.toString()
            if (current is ViewGroup) {
                for (index in 0 until current.childCount) {
                    walk(current.getChildAt(index))
                }
            }
        }
        walk(view)
        return found
    }

    private fun button(view: View, label: String): View {
        var found: View? = null
        fun walk(current: View) {
            if (current is TextView &&
                current.text.toString().startsWith(label)
            ) {
                found = current
            }
            if (current is ViewGroup) {
                for (index in 0 until current.childCount) {
                    walk(current.getChildAt(index))
                }
            }
        }
        walk(view)
        return found ?: error("no button $label in ${texts(view)}")
    }

    @Test
    fun untickingARowShrinksSelectionAndApplyCount() {
        val suggestions = listOf(
            suggestion("Alpha", "Finance"),
            suggestion("Beta", "Finance"),
            suggestion("Gamma", "Travel"),
        )
        var applied: List<DikcizCategorySuggestion>? = null
        var dismissed: List<DikcizCategorySuggestion>? = null
        val dialog = buildCategorySuggestionsDialog(
            context = context,
            suggestions = suggestions,
            safeMode = false,
            iconFor = { null },
            onApply = { selected, unselected ->
                applied = selected
                dismissed = unselected
            },
            onDismiss = { dismissed = it },
        )
        assertEquals(3, dialog.selected().size)
        val switchRows = rows(dialog.view).filter {
            it.trailing == UiRowTrailing.Switch
        }
        assertEquals(3, switchRows.size)
        switchRows.first().performClick()
        assertEquals(
            "untick must shrink the selection",
            2, dialog.selected().size,
        )
        assertEquals(1, dialog.unselected().size)
        assertTrue(
            texts(dialog.view).any { it == "Apply selected (2)" },
        )
        // Second click restores.
        switchRows.first().performClick()
        assertEquals(3, dialog.selected().size)
        assertTrue(
            texts(dialog.view).any { it == "Apply selected (3)" },
        )
        // Apply files only ticked rows.
        switchRows[1].performClick()
        button(dialog.view, "Apply selected").performClick()
        assertEquals(2, applied?.size)
        assertEquals(1, dismissed?.size)
    }

    @Test
    fun dismissReturnsOnlyUntickedSuggestions() {
        val suggestions = listOf(
            suggestion("Alpha", "Finance"),
            suggestion("Beta", "Finance"),
        )
        var dismissed: List<DikcizCategorySuggestion>? = null
        val dialog = buildCategorySuggestionsDialog(
            context = context,
            suggestions = suggestions,
            safeMode = false,
            iconFor = { null },
            onApply = { _, _ -> },
            onDismiss = { dismissed = it },
        )
        rows(dialog.view).first {
            it.trailing == UiRowTrailing.Switch
        }.performClick()
        button(dialog.view, "Dismiss").performClick()
        assertEquals(1, dismissed?.size)
    }

    @Test
    fun switchRowsReportThroughOnSwitchChangedOnly() {
        try {
            UiRow(context).configure(
                title = "Toggle",
                trailing = UiRowTrailing.Switch,
                switchChecked = true,
                onClick = {},
                onSwitchChanged = {},
            )
            fail("Switch row with onClick must be refused")
            // detekt: expected refusal is the assertion
        } catch (expected: IllegalArgumentException) {
            assertTrue(
                expected.message.orEmpty()
                    .contains("onSwitchChanged"),
            )
        }
    }

    @Test
    fun sevenAbstainedAppsRenderSevenRows() {
        val abstained = (1..7).map { index ->
            DikcizAbstainedApp(
                component = "org.example.app$index/.Main",
                label = "App $index",
                weakGuess = if (index == 1) "Travel" else null,
            )
        }
        var picked: DikcizAbstainedApp? = null
        var dismissed: List<DikcizCategorySuggestion>? = null
        val dialog = buildCategorySuggestionsDialog(
            context = context,
            suggestions = emptyList(),
            safeMode = false,
            iconFor = { null },
            onApply = { _, _ -> },
            onDismiss = { dismissed = it },
            abstained = abstained,
            onPickCategory = { picked = it },
        )
        assertEquals(7, dialog.abstainedShown())
        val shown = texts(dialog.view)
        assertTrue(shown.contains("No confident suggestion"))
        assertTrue(shown.contains("Maybe Travel?"))
        for (index in 1..7) {
            assertTrue(shown.contains("App $index"))
        }
        // Tapping a row opens the picker for that app.
        rows(dialog.view).first {
            it.trailing == UiRowTrailing.Arrow
        }.performClick()
        assertEquals("App 1", picked?.label)
        // Filing removes the row; the rest stay.
        dialog.removeAbstained(picked!!.component)
        assertEquals(6, dialog.abstainedShown())
        assertFalse(texts(dialog.view).contains("App 1"))
        // Dismiss never dismisses abstained apps.
        button(dialog.view, "Dismiss").performClick()
        assertEquals(emptyList<DikcizCategorySuggestion>(), dismissed)
    }

    private fun configuration(
        hidden: List<String> = emptyList(),
        dontLearn: List<String> = emptyList(),
        dismissed: List<DikcizCategoryMembership> = emptyList(),
    ) = HomeConfiguration(
        version = 1,
        limits = DikcizLimits(
            maxConfigBytes = 1_000_000,
            maxComponentCharacters = 512,
            maxHtmlWidgetDocumentBytes = 262_144,
            maxHtmlWidgetsPerPage = 8,
            maxIdentifierCharacters = 64,
            maxPages = 16, maxTextCharacters = 4096,
            maxTitleCharacters = 128, maxWidgetsPerPage = 64,
        ),
        logging = DikcizLoggingConfiguration(
            DikcizLogLevel.Info, 7, 16 * 1024 * 1024,
        ),
        rootNamespaces = org.json.JSONObject(),
        launcherNamespaces = org.json.JSONObject(),
        homePageID = "home",
        selectedPageID = "home",
        pages = listOf(
            HomePage(
                id = "home", title = "Home",
                position = PagePosition(0, 0),
                widgets = emptyList(),
            ),
        ),
        frecency = DikcizFrecencyConfiguration(
            hidden = hidden, dontLearn = dontLearn,
        ),
        categories = DikcizCategoriesConfiguration(
            categories = listOf(
                DikcizAppCategory("finance", "Finance"),
                DikcizAppCategory("travel", "Travel"),
            ),
            materialized = true,
        ),
        categoryOrganization = DikcizCategoryOrganization(
            dismissedSuggestions = dismissed,
        ),
    )

    private fun app(label: String, packageName: String) =
        DikcizLaunchableApp(
            label = label,
            component = ComponentName(
                packageName, "$packageName.Main",
            ),
            packageName = packageName,
            componentString = "$packageName/$packageName.Main",
        )

    @Test
    fun producerListsAbstainedAndNeverHidden() {
        val apps = listOf(
            app("PGP", "org.example.pgp"),
            app("Zzqxv", "org.example.zzqxv"),
            app("Secret", "org.example.secret"),
            app("Quiet", "org.example.quiet"),
        )
        val review = categoryReview(
            configuration = configuration(
                hidden = listOf("org.example.secret"),
                dontLearn = listOf("org.example.quiet"),
            ),
            apps = apps,
            ownPackageName = "eu.psyb0t.dikciz.launcher",
            evidence = DikcizShippedCategoryModel.evidence(
                installed = apps,
                blockedPackages = setOf(
                    "org.example.secret", "org.example.quiet",
                ),
            ),
        )
        val labels = review.suggestions.map { it.label } +
            review.abstained.map { it.label }
        assertFalse(labels.contains("Secret"))
        assertFalse(labels.contains("Quiet"))
        // PGP is a Security suggestion, never an abstained
        // "Maybe Finance".
        assertTrue(
            review.abstained.none { it.weakGuess == "Finance" },
        )
        assertTrue(
            review.suggestions.any {
                it.label == "PGP" &&
                    it.targetTitle == "Security & Privacy"
            },
        )
        assertTrue(review.abstained.any { it.label == "Zzqxv" })
        assertFalse(review.isEmpty)
    }

    @Test
    fun producerNeverListsADismissedSuggestionAsAbstained() {
        // The owner already unchecked PGP -> Security &
        // Privacy once. That is a decided membership, not
        // an abstention: the app must not reappear under
        // "No confident suggestion", and with nothing else
        // ungrouped the review is empty (pill stays down).
        val apps = listOf(app("PGP", "org.example.pgp"))
        val review = categoryReview(
            configuration = configuration(
                dismissed = listOf(
                    DikcizCategoryMembership(
                        "security-privacy",
                        "org.example.pgp/org.example.pgp.Main",
                    ),
                ),
            ),
            apps = apps,
            ownPackageName = "eu.psyb0t.dikciz.launcher",
            evidence = DikcizShippedCategoryModel.evidence(
                installed = apps,
            ),
        )
        assertTrue(review.suggestions.isEmpty())
        assertTrue(review.abstained.isEmpty())
        assertTrue(review.isEmpty)
    }
}
