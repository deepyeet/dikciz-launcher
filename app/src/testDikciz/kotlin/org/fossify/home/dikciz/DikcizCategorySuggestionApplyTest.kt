package org.fossify.home.dikciz

import android.content.ComponentName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * NS-4 review B1/B3 and the orphan-pin prune: applying a
 * mixed selected/unselected batch for one proposed new
 * category, deleting a category, and classifying against
 * precomputed centroid profiles.
 */
class DikcizCategorySuggestionApplyTest {

    private fun suggestion(
        component: String,
        categoryId: String? = null,
        categoryTitle: String? = null,
        suggestedNewCategory: String? = null,
    ) = DikcizCategorySuggestion(
        label = component.substringBefore('/'),
        component = component,
        packageName = component.substringBefore('/'),
        categoryId = categoryId,
        categoryTitle = categoryTitle,
        suggestedNewCategory = suggestedNewCategory,
        score = 60,
        confidence = "medium",
        reasons = emptyList(),
        tier = DikcizCategoryTierV2.MODEL_FEATURE_HIT,
    )

    private fun app(label: String, packageName: String) =
        DikcizLaunchableApp(
            label = label,
            component = ComponentName(
                packageName, "$packageName.Main",
            ),
            packageName = packageName,
            componentString = "$packageName/$packageName.Main",
            userSerialNumber = 0,
        )

    @Test
    fun mixedNewCategoryDismissalKeysToCreatedCategory() {
        // B1: one Finance row checked, one unchecked, no
        // Finance category yet. The dismissal must key to
        // the id Finance is created with, not to the
        // suffixed slug a post-apply lookup would invent.
        val kept = suggestion(
            "com.bank.kept/com.bank.kept.Main",
            suggestedNewCategory = "Finance",
        )
        val dropped = suggestion(
            "com.bank.dropped/com.bank.dropped.Main",
            suggestedNewCategory = "Finance",
        )
        val result = applyCategorySuggestionsTo(
            categories = emptyList(),
            organization = DikcizCategoryOrganization(),
            selected = listOf(kept),
            unselected = listOf(dropped),
        )
        assertEquals(1, result.applied)
        assertEquals(
            listOf("finance"),
            result.categories.map { it.id },
        )
        assertEquals(
            listOf(kept.component),
            result.categories.single().components,
        )
        assertEquals(
            listOf(
                DikcizCategoryMembership(
                    "finance", dropped.component,
                ),
            ),
            result.organization.dismissedSuggestions,
        )
        assertEquals(
            listOf(
                DikcizCategoryMembership(
                    "finance", kept.component,
                ),
            ),
            result.organization.pinnedMemberships,
        )
        // And the dismissal actually suppresses the next
        // suggestion for the dropped app.
        // A real banking package renamed to the dropped
        // key would hide the point, so the dismissal is
        // recorded for the banking app itself.
        val bank = app("Chase", "com.chase.sig.android")
        val dismissal = result.organization.withDismissed(
            listOf(
                DikcizCategoryMembership(
                    "finance", bank.serializedTargetKey,
                ),
            ),
        )
        fun suggest(organization: DikcizCategoryOrganization) =
            DikcizCategorySuggester.suggest(
                listOf(bank),
                result.categories,
                DikcizShippedCategoryModel.evidence(),
                organization = organization,
            ) { emptyList() }
        assertEquals(
            "finance",
            suggest(result.organization).single().categoryId,
        )
        val again = suggest(dismissal)
        assertNull(again.single().categoryId)
        assertNull(again.single().suggestedNewCategory)
    }

    @Test
    fun dismissedNewCategoryWithoutApplyKeysToProspectiveSlug() {
        val dropped = suggestion(
            "com.flight.booker/com.flight.booker.Main",
            suggestedNewCategory = "Travel",
        )
        assertEquals(
            listOf(
                DikcizCategoryMembership(
                    "travel", dropped.component,
                ),
            ),
            dismissedSuggestionPairs(listOf(dropped), emptyList()),
        )
        // Slug already taken by an unrelated category: the
        // prospective id is the suffixed one creation
        // would use.
        val taken = listOf(
            DikcizAppCategory("travel", "Trips"),
        )
        assertEquals(
            "travel-2",
            dismissedSuggestionPairs(
                listOf(dropped), taken,
            ).single().categoryId,
        )
        // Stale suggestion: a category with the proposed
        // title now exists under another id; key to it.
        val stale = listOf(
            DikcizAppCategory("money", "Finance"),
        )
        val finance = suggestion(
            "com.bank.x/com.bank.x.Main",
            suggestedNewCategory = "Finance",
        )
        assertEquals(
            "money",
            dismissedSuggestionPairs(
                listOf(finance), stale,
            ).single().categoryId,
        )
    }

    @Test
    fun deletingCategoryPrunesOnlyItsPins() {
        val organization = DikcizCategoryOrganization()
            .withPin("finance", "com.a/com.a.Main")
            .withPin("travel", "com.b/com.b.Main")
            .withDismissed(
                listOf(
                    DikcizCategoryMembership(
                        "finance", "com.c/com.c.Main",
                    ),
                ),
            )
        val pruned = organization.withoutCategoryPins("finance")
        assertEquals(
            listOf(
                DikcizCategoryMembership(
                    "travel", "com.b/com.b.Main",
                ),
            ),
            pruned.pinnedMemberships,
        )
        // Dismissals survive: a proposed category is keyed
        // by prospective slug before it exists.
        assertEquals(
            organization.dismissedSuggestions,
            pruned.dismissedSuggestions,
        )
        assertTrue(
            organization.withoutCategoryPins("absent") ==
                organization,
        )
    }

    @Test
    fun legacyDuplicateCopiesDoNotBlockClassify() {
        // Owner 0.116.0: a legacy group carried the same copy
        // under two activities; materialising it verbatim made
        // classify fail with "components has duplicate
        // members". Apply must dedupe copy-level and treat a
        // suggestion for an already-member copy (different
        // activity string) as already applied.
        val existing = DikcizAppCategory(
            id = "money",
            title = "Money",
            components = listOf(
                "com.bank/com.bank.OldMain",
                "com.bank/com.bank.NewMain",
                "com.bank/com.bank.WorkMain#u10",
            ),
        )
        val duplicate = suggestion(
            "com.bank/com.bank.NewMain",
            categoryId = "money",
            categoryTitle = "Money",
        )
        val fresh = suggestion(
            "com.shop/com.shop.Main",
            categoryId = "money",
            categoryTitle = "Money",
        )
        val result = applyCategorySuggestionsTo(
            categories = listOf(existing),
            organization = DikcizCategoryOrganization(),
            selected = listOf(duplicate, fresh),
            unselected = emptyList(),
        )
        assertEquals(1, result.applied)
        assertEquals(
            listOf(
                "com.bank/com.bank.NewMain",
                "com.bank/com.bank.WorkMain#u10",
                "com.shop/com.shop.Main",
            ),
            result.categories.single().components,
        )
        // The written list passes copy-level validation.
        DikcizCategoriesCodec.validateCategory(
            result.categories.single(), "test",
        )
    }

    @Test
    fun preparedCentroidProfilesMatchRawProfiles() {
        // B3: preparing once must not change results.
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
            // No usable tokens: dropped at prepare time,
            // exactly as the per-app path skipped it.
            DikcizCategoryMemberProfile(
                DikcizAppCategory("empty", "Empty"),
                listOf("a b"),
            ),
        )
        val prepared = DikcizCategoryClassifier
            .prepareProfiles(profiles)
        assertEquals(2, prepared.size)
        for ((label, pkg) in listOf(
            "Zeta Railway" to "com.zeta.railway",
            "Epsilon Oven" to "com.epsilon.oven",
            "Zqxjk" to "com.zqxjk",
        )) {
            val raw = DikcizCategoryClassifier.classify(
                label = label,
                packageName = pkg,
                profiles = profiles,
            )
            val batch = DikcizCategoryClassifier.classifyPrepared(
                label = label,
                packageName = pkg,
                centroidProfiles = prepared,
            )
            assertEquals(raw, batch)
        }
    }
}
