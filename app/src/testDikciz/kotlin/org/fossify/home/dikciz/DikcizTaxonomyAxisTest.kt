package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DW-5: the 40-domain single-axis projection table (plan
 * section 4.2) pinned cell by cell, legacy hint/title
 * mapping, and positive/negative pin parity. The table
 * here is transcribed from the plan independently of the
 * implementation's when-branches, so a transposed cell
 * fails instead of agreeing with itself.
 */
class DikcizTaxonomyAxisTest {

    // domain id, purpose, life_context, activity_mode
    private val table = listOf(
        listOf("messaging", "Communication", "People", "Connect"),
        listOf("email", "Communication", "People", "Connect"),
        listOf(
            "dialer_contacts", "Communication", "People", "Connect",
        ),
        listOf(
            "video_meetings", "Communication", "People", "Connect",
        ),
        listOf("social_feeds", "Social", "People", "Connect"),
        listOf("dating", "Social", "People", "Connect"),
        listOf(
            "notes_tasks", "Productivity", "Work & Focus",
            "Create & Work",
        ),
        listOf(
            "calendar", "Productivity", "Work & Focus",
            "Create & Work",
        ),
        listOf(
            "office_docs_pdf", "Productivity", "Work & Focus",
            "Create & Work",
        ),
        listOf(
            "cloud_storage", "Productivity", "Work & Focus",
            "Create & Work",
        ),
        listOf(
            "browser", "Productivity", "Work & Focus",
            "Create & Work",
        ),
        listOf(
            "general_assistant", "Productivity", "Work & Focus",
            "Create & Work",
        ),
        listOf(
            "news", "Reading & Learning", "Play & Media",
            "Watch, Listen & Read",
        ),
        listOf(
            "books_comics", "Reading & Learning", "Play & Media",
            "Watch, Listen & Read",
        ),
        listOf(
            "podcasts", "Reading & Learning", "Play & Media",
            "Watch, Listen & Read",
        ),
        listOf(
            "learning_education", "Reading & Learning",
            "Play & Media", "Watch, Listen & Read",
        ),
        listOf(
            "translation_reference", "Reading & Learning",
            "Work & Focus", "Watch, Listen & Read",
        ),
        listOf(
            "music_streaming", "Media", "Play & Media",
            "Watch, Listen & Read",
        ),
        listOf(
            "video_streaming", "Media", "Play & Media",
            "Watch, Listen & Read",
        ),
        listOf(
            "radio_audio_rec", "Media", "Play & Media",
            "Watch, Listen & Read",
        ),
        listOf(
            "camera", "Photos & Camera", "Play & Media",
            "Create & Work",
        ),
        listOf(
            "photo_gallery_edit", "Photos & Camera", "Play & Media",
            "Create & Work",
        ),
        listOf(
            "games_action_rpg", "Games", "Play & Media",
            "Watch, Listen & Read",
        ),
        listOf(
            "games_casual_puzzle", "Games", "Play & Media",
            "Watch, Listen & Read",
        ),
        listOf(
            "banking", "Finance", "Money & Errands", "Spend & Eat",
        ),
        listOf(
            "payments_wallet", "Finance", "Money & Errands",
            "Spend & Eat",
        ),
        listOf(
            "investing_crypto", "Finance", "Money & Errands",
            "Spend & Eat",
        ),
        listOf(
            "retail_marketplace", "Shopping", "Money & Errands",
            "Spend & Eat",
        ),
        listOf(
            "groceries_deals", "Shopping", "Money & Errands",
            "Spend & Eat",
        ),
        listOf(
            "food_delivery_dining", "Food & Dining",
            "Money & Errands", "Spend & Eat",
        ),
        listOf(
            "maps_navigation", "Travel & Transit", "Out & About",
            "Move & Care",
        ),
        listOf(
            "transit_rideshare", "Travel & Transit", "Out & About",
            "Move & Care",
        ),
        listOf(
            "flights_hotels_auto", "Travel & Transit", "Out & About",
            "Move & Care",
        ),
        listOf(
            "fitness_sports", "Health & Fitness", "Out & About",
            "Move & Care",
        ),
        listOf(
            "medical_wellness", "Health & Fitness", "Out & About",
            "Move & Care",
        ),
        listOf(
            "password_auth", "Security & Privacy", "Work & Focus",
            "Control & Protect",
        ),
        listOf(
            "vpn_adblock", "Security & Privacy", "Work & Focus",
            "Control & Protect",
        ),
        listOf(
            "smart_home_hardware", "Utilities & Control",
            "Home & Device", "Control & Protect",
        ),
        listOf(
            "files_dev_admin", "Utilities & Control",
            "Home & Device", "Control & Protect",
        ),
        listOf(
            "device_tools", "Utilities & Control", "Home & Device",
            "Control & Protect",
        ),
    )

    @Test
    fun projectionTableIsCompleteAndExact() {
        assertEquals(40, table.size)
        assertEquals(40, DikcizAppDomain.entries.size)
        assertEquals(
            DikcizAppDomain.entries.map { it.persistedValue }.toSet(),
            table.map { it[0] }.toSet(),
        )
        for (row in table) {
            val id = row[0]
            val domain = DikcizAppDomain.fromPersistedValue(id)!!
            assertEquals(
                id, row[1],
                DikcizTaxonomy.project(
                    domain, DikcizTaxonomyAxis.Purpose,
                ),
            )
            assertEquals(
                id, row[2],
                DikcizTaxonomy.project(
                    domain, DikcizTaxonomyAxis.LifeContext,
                ),
            )
            assertEquals(
                id, row[3],
                DikcizTaxonomy.project(
                    domain, DikcizTaxonomyAxis.ActivityMode,
                ),
            )
            assertNull(
                DikcizTaxonomy.project(
                    domain, DikcizTaxonomyAxis.None,
                ),
            )
        }
    }

    @Test
    fun bucketsAreSingleAxisAndFullyUsed() {
        assertEquals(14, DikcizTaxonomy.PURPOSE_BUCKETS.size)
        assertEquals(6, DikcizTaxonomy.LIFE_CONTEXT_BUCKETS.size)
        assertEquals(6, DikcizTaxonomy.ACTIVITY_MODE_BUCKETS.size)
        // No audience, persona, technology or provenance
        // bucket leaks into Purpose (invariant I-8).
        for (mixed in listOf("Kids", "Developer", "AI", "System")) {
            assertFalse(mixed in DikcizTaxonomy.PURPOSE_BUCKETS)
        }
        for (axis in DikcizTaxonomyAxis.entries) {
            val buckets = DikcizTaxonomy.buckets(axis)
            val used = DikcizAppDomain.entries.mapNotNull {
                DikcizTaxonomy.project(it, axis)
            }.toSet()
            assertEquals(axis.name, buckets.toSet(), used)
        }
    }

    @Test
    fun everyCatalogHintMapsExceptKids() {
        val assets = listOf(
            File("src/dikciz/assets"), File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        val catalog = JSONObject(
            File(assets, "search/app-aliases.json").readText(),
        )
        val entries = catalog.getJSONArray("entries")
        val hints = mutableSetOf<String>()
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            if (entry.has("categoryHint")) {
                hints += entry.getString("categoryHint")
            }
        }
        assertEquals(58, hints.size)
        assertEquals(
            hints - "kids",
            DikcizTaxonomy.LEGACY_HINT_TO_DOMAIN.keys,
        )
        // The hint map agrees with the 0.116.0 canonical map
        // on which hints exist (kids aside, it is per-app).
        assertEquals(
            hints,
            DikcizCategoryTaxonomy.ALIAS_HINT_TO_CANONICAL.keys,
        )
    }

    @Test
    fun legacyTitlesMapWithoutForcingRenames() {
        assertEquals(
            "Finance", DikcizTaxonomy.legacyTitleEquivalent("Money"),
        )
        assertEquals(
            "Utilities & Control",
            DikcizTaxonomy.legacyTitleEquivalent("Dev"),
        )
        assertEquals(
            "Utilities & Control",
            DikcizTaxonomy.legacyTitleEquivalent(" system "),
        )
        // An audience has no single-purpose equivalent.
        assertNull(DikcizTaxonomy.legacyTitleEquivalent("Kids"))
        assertNull(DikcizTaxonomy.legacyTitleEquivalent("Banana"))
        for (canonical in DikcizCategoryTaxonomy.CANONICAL) {
            if (canonical == "Kids") continue
            val bucket = DikcizTaxonomy.legacyTitleEquivalent(
                canonical,
            )
            assertTrue(
                canonical,
                bucket in DikcizTaxonomy.PURPOSE_BUCKETS,
            )
        }
    }

    @Test
    fun absentDrawerOrganizationKeepsExistingBehaviour() {
        val absent = DikcizDrawerOrganization()
        assertTrue(absent.isDefault)
        assertNull(absent.taxonomyAxis)
        assertEquals(
            DrawerAppSortMode.Alphabetical,
            absent.effectiveWithinCategorySort,
        )
        assertEquals(
            DrawerCategoryOrderMode.Custom,
            absent.effectiveCategoryOrder,
        )
        assertFalse(absent.effectiveAutoCategorizeNewApps)
        assertEquals(
            DrawerCategoryPresentation.Sections,
            absent.effectiveCategoryPresentation,
        )
        assertEquals(
            DrawerSectionCollapseMode.Remember,
            absent.effectiveSectionCollapseMode,
        )
        assertEquals(
            DrawerGestureFilterMode.Filter,
            absent.effectiveGestureFilterMode,
        )
    }

    @Test
    fun pinParityAssignUnassignDelete() {
        val component = "com.example.maps/.MainActivity"
        val work = "com.example.maps/.MainActivity#u10"
        var organization = DikcizCategoryOrganization()
        var drawer = DikcizDrawerOrganization()
            .withExcluded("travel", component)

        // Assign pins (copy-level) and clears the exclusion;
        // the work copy is a different copy and stays free.
        val assigned = DikcizCategoryPinParity.assigned(
            organization, drawer, listOf("travel" to component),
        )
        organization = assigned.first
        drawer = assigned.second
        assertTrue(organization.isPinned("travel", component))
        assertFalse(organization.isPinned("travel", work))
        assertFalse(drawer.isExcluded("travel", component))

        // A stale-activity twin of the same copy still
        // counts as pinned, and re-pinning replaces it
        // instead of duplicating.
        assertTrue(
            organization.isPinned(
                "travel", "com.example.maps/.OldActivity",
            ),
        )
        val repinned = organization.withPin(
            "travel", "com.example.maps/.OldActivity",
        )
        assertEquals(1, repinned.pinnedMemberships.size)
        assertEquals(
            "com.example.maps/.OldActivity",
            repinned.pinnedMemberships.single().component,
        )

        // Unassign unpins and records the negative pin.
        val unassigned = DikcizCategoryPinParity.unassigned(
            organization, drawer, listOf("travel" to component),
        )
        organization = unassigned.first
        drawer = unassigned.second
        assertFalse(organization.isPinned("travel", component))
        assertTrue(drawer.isExcluded("travel", component))
        assertFalse(drawer.isExcluded("travel", work))

        // Delete prunes both kinds, only for that category.
        val other = DikcizCategoryPinParity.assigned(
            organization, drawer, listOf("media" to component),
        )
        val deleted = DikcizCategoryPinParity.categoryDeleted(
            other.first, other.second, "travel",
        )
        assertFalse(deleted.second.isExcluded("travel", component))
        assertTrue(deleted.first.isPinned("media", component))
    }

    @Test
    fun excludedCapAndCopyDedupe() {
        var drawer = DikcizDrawerOrganization()
        repeat(DikcizDrawerOrganization.MAXIMUM_EXCLUDED + 5) {
            drawer = drawer.withExcluded(
                "travel", "com.example.app$it/.Main",
            )
        }
        assertEquals(
            DikcizDrawerOrganization.MAXIMUM_EXCLUDED,
            drawer.excludedMemberships.size,
        )
        // Re-excluding an existing copy replaces, never grows.
        val replaced = drawer.withExcluded(
            "travel", "com.example.app0/.Other",
        )
        assertEquals(
            DikcizDrawerOrganization.MAXIMUM_EXCLUDED,
            replaced.excludedMemberships.size,
        )
        assertTrue(replaced.isExcluded("travel", "com.example.app0/.Main"))
    }
}
