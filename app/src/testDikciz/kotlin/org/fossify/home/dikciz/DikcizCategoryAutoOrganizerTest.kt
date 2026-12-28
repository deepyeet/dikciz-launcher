package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * DW-7 organiser: what it files, what it must never
 * touch (pins, negative pins, dismissals, hidden and
 * don't-learn apps), the caps, and that a taxonomy switch
 * is one undo step.
 */
class DikcizCategoryAutoOrganizerTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private var storeCount = 0

    private fun store(): HomeConfigStore {
        storeCount += 1
        val assets = listOf(
            File("src/dikciz/assets"),
            File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        return HomeConfigStore(
            HomeStorageEnvironment(
                sharedStorageRoot = temporary.newFolder("shared$storeCount"),
                appPrivateFilesDir = temporary.newFolder("files$storeCount"),
                hasSharedStorageAccess = { true },
                openAsset = { name -> File(assets, name).inputStream() },
            ),
        )
    }

    private fun configuration(
        categories: List<DikcizAppCategory> = emptyList(),
        axis: DikcizTaxonomyAxis? = DikcizTaxonomyAxis.Purpose,
        pins: List<DikcizCategoryMembership> = emptyList(),
        dismissed: List<DikcizCategoryMembership> = emptyList(),
        excluded: List<DikcizCategoryMembership> = emptyList(),
        autoCategorize: Boolean? = null,
        hidden: Set<String> = emptySet(),
        dontLearn: Set<String> = emptySet(),
        from: HomeConfiguration = store().loadOrCreate(),
    ): HomeConfiguration = DikcizCategories
        .withCategories(from, categories)
        .copy(
            categoryOrganization = DikcizCategoryOrganization(
                pinnedMemberships = pins,
                dismissedSuggestions = dismissed,
            ),
            drawerOrganization = DikcizDrawerOrganization(
                taxonomyAxis = axis,
                autoCategorizeNewApps = autoCategorize,
                excludedMemberships = excluded,
            ),
            frecency = from.frecency.copy(
                hidden = hidden.toList(),
                dontLearn = dontLearn.toList(),
            ),
        )

    private fun key(packageName: String) =
        "$packageName/$packageName.Main"

    private fun app(
        packageName: String,
        domain: DikcizAppDomain,
        tier: DikcizCategoryTierV2 =
            DikcizCategoryTierV2.EXACT_POPULAR_APP,
        component: String = key(packageName),
        frecency: Double = 0.0,
    ) = DikcizOrganizeApp(
        component = component,
        packageName = packageName,
        label = packageName,
        verdict = DikcizCategoryVerdict(tier, domain = domain),
        frecency = frecency,
    )

    private val bank = app("a.bank", DikcizAppDomain.Banking)
    private val mail = app(
        "a.mail",
        DikcizAppDomain.Email,
        DikcizCategoryTierV2.MANIFEST_AND_MODEL,
    )
    private val dialer = app(
        "a.dial",
        DikcizAppDomain.DialerContacts,
        DikcizCategoryTierV2.EXPLICIT_MANIFEST_ROLE,
    )
    private val guess = app(
        "a.guess",
        DikcizAppDomain.News,
        DikcizCategoryTierV2.MODEL_FEATURE_HIT,
    )
    private val linked = app(
        "a.link",
        DikcizAppDomain.Camera,
        DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK,
    )

    private fun members(configuration: HomeConfiguration) =
        DikcizCategories.effective(configuration)
            .associate { it.title to it.components }

    @Test
    fun freshOrganiseFilesOnlySureVerdictsInAxisOrder() {
        val organised = DikcizCategoryAutoOrganizer.organizeFresh(
            configuration(),
            listOf(bank, mail, dialer, guess, linked),
        )
        assertEquals(
            listOf("Communication", "Finance"),
            DikcizCategories.effective(organised).map { it.title },
        )
        assertEquals(
            mapOf(
                "Communication" to listOf(key("a.dial"), key("a.mail")),
                "Finance" to listOf(key("a.bank")),
            ),
            members(organised),
        )
        // Running it again changes nothing.
        assertSame(
            organised,
            DikcizCategoryAutoOrganizer.organizeFresh(
                organised, listOf(bank, mail, dialer),
            ),
        )
    }

    @Test
    fun freshOrganiseNeedsAChosenAxis() {
        for (axis in listOf(null, DikcizTaxonomyAxis.None)) {
            val before = configuration(axis = axis)
            assertSame(
                before,
                DikcizCategoryAutoOrganizer.organizeFresh(
                    before, listOf(bank),
                ),
            )
        }
    }

    @Test
    fun freshOrganiseRespectsEveryOwnerDecision() {
        val custom = DikcizAppCategory(
            "custom", "Custom", listOf(key("a.bank")),
        )
        val before = configuration(
            categories = listOf(custom),
            pins = listOf(
                DikcizCategoryMembership("custom", key("a.bank")),
            ),
            excluded = listOf(
                DikcizCategoryMembership("communication", key("a.mail")),
            ),
            dismissed = listOf(
                DikcizCategoryMembership("communication", key("a.dial")),
            ),
            hidden = setOf("a.hidden"),
            dontLearn = setOf("a.private"),
        )
        val after = DikcizCategoryAutoOrganizer.organizeFresh(
            before,
            listOf(
                bank, mail, dialer,
                app("a.hidden", DikcizAppDomain.Email),
                app("a.private", DikcizAppDomain.Email),
            ),
        )
        assertSame(before, after)
    }

    private fun switchStart(
        from: HomeConfiguration = store().loadOrCreate(),
    ) = configuration(
        categories = listOf(
            DikcizAppCategory(
                "mine", "Mine", listOf(key("a.pinned")),
            ),
            DikcizAppCategory(
                "finance", "Finance",
                listOf(key("a.bank"), key("a.declined")),
            ),
            DikcizAppCategory(
                "communication", "Communication",
                listOf(key("a.mail"), key("a.hidden")),
            ),
            DikcizAppCategory(
                "scraps", "Scraps", listOf(key("a.guess")),
            ),
        ),
        pins = listOf(
            DikcizCategoryMembership("mine", key("a.pinned")),
        ),
        excluded = listOf(
            DikcizCategoryMembership(
                "money-errands", key("a.declined"),
            ),
        ),
        hidden = setOf("a.hidden"),
        from = from,
    )

    private val switchApps = listOf(
        app("a.pinned", DikcizAppDomain.Banking),
        bank,
        app("a.declined", DikcizAppDomain.PaymentsWallet),
        mail,
        dialer,
        guess,
        app("a.hidden", DikcizAppDomain.Email),
    )

    @Test
    fun switchKeepsPinsAndRefilesTheRest() {
        val before = switchStart()
        val plan = DikcizCategoryAutoOrganizer.planSwitch(
            before, DikcizTaxonomyAxis.LifeContext, switchApps,
        )
        val after = plan.configuration
        assertEquals(
            mapOf(
                // The pin stays where the owner put it.
                "Mine" to listOf(key("a.pinned")),
                // A hidden member is not refiled, so its
                // category survives with just it.
                "Communication" to listOf(key("a.hidden")),
                "People" to listOf(key("a.dial"), key("a.mail")),
                "Money & Errands" to listOf(key("a.bank")),
            ),
            members(after),
        )
        assertEquals(
            DikcizTaxonomyAxis.LifeContext,
            after.drawerOrganization.taxonomyAxis,
        )
        assertEquals(
            DrawerBrowseMode.Grouped,
            after.categoryOrganization.drawerBrowseMode,
        )
        assertEquals(
            before.categoryOrganization.pinnedMemberships,
            after.categoryOrganization.pinnedMemberships,
        )
        assertEquals(
            before.drawerOrganization.excludedMemberships,
            after.drawerOrganization.excludedMemberships,
        )
        assertEquals(
            DikcizTaxonomySwitchPreview(
                // a.dial had no category.
                assignedCount = 1,
                // a.bank and a.mail changed category.
                movedCount = 2,
                pinnedKeptCount = 1,
                // a.declined (excluded) and a.guess (unsure).
                ungroupedCount = 2,
                cappedOverflowCount = 0,
            ),
            plan.preview,
        )
        // Planning writes nothing into its input.
        assertEquals(switchStart(before), before)
    }

    @Test
    fun switchToNoneKeepsOnlyPinsAndHiddenMembers() {
        val plan = DikcizCategoryAutoOrganizer.planSwitch(
            switchStart(), DikcizTaxonomyAxis.None, switchApps,
        )
        assertEquals(
            mapOf(
                "Mine" to listOf(key("a.pinned")),
                "Communication" to listOf(key("a.hidden")),
            ),
            members(plan.configuration),
        )
        assertEquals(
            DrawerBrowseMode.Alphabetical,
            plan.configuration.categoryOrganization.drawerBrowseMode,
        )
        assertEquals(0, plan.preview.assignedCount)
        assertEquals(5, plan.preview.ungroupedCount)
    }

    @Test
    fun pinsAndExclusionsAreCopyLevel() {
        val work = key("a.bank") + "#u10"
        val stale = "a.bank/a.bank.OldMain"
        val pinned = configuration(
            categories = listOf(
                DikcizAppCategory("mine", "Mine", listOf(stale)),
            ),
            pins = listOf(DikcizCategoryMembership("mine", stale)),
        )
        val apps = listOf(
            bank,
            app("a.bank", DikcizAppDomain.Banking, component = work),
        )
        // The pin under a stale activity holds the personal
        // copy; the work copy is its own app.
        val filed = DikcizCategoryAutoOrganizer.organizeFresh(pinned, apps)
        assertEquals(
            mapOf("Mine" to listOf(stale), "Finance" to listOf(work)),
            members(filed),
        )
        val declined = configuration(
            excluded = listOf(
                DikcizCategoryMembership("finance", stale),
            ),
        )
        assertEquals(
            mapOf("Finance" to listOf(work)),
            members(
                DikcizCategoryAutoOrganizer.organizeFresh(declined, apps),
            ),
        )
    }

    @Test
    fun fullCategoryLeavesTheLeastUsedUngrouped() {
        val cap = DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS
        val apps = (0 until cap + OVERFLOW).map { index ->
            app(
                "a.chat$index",
                DikcizAppDomain.Messaging,
                frecency = index.toDouble(),
            )
        }
        val plan = DikcizCategoryAutoOrganizer.planSwitch(
            configuration(), DikcizTaxonomyAxis.Purpose, apps,
        )
        val filed = members(plan.configuration).getValue("Communication")
        assertEquals(cap, filed.size)
        assertEquals(OVERFLOW, plan.preview.cappedOverflowCount)
        assertEquals(OVERFLOW, plan.preview.ungroupedCount)
        assertEquals(cap, plan.preview.assignedCount)
        repeat(OVERFLOW) {
            assertTrue(key("a.chat$it") !in filed)
        }
    }

    @Test
    fun fullCategoryListTakesNoNewCategory() {
        val cap = DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES
        val categories = (0 until cap).map { index ->
            DikcizAppCategory(
                "c$index", "C$index", listOf(key("a.member$index")),
            )
        }
        val full = configuration(
            categories = categories,
            pins = categories.map {
                DikcizCategoryMembership(it.id, it.components.single())
            },
        )
        val plan = DikcizCategoryAutoOrganizer.planSwitch(
            full, DikcizTaxonomyAxis.Purpose, listOf(bank),
        )
        assertEquals(
            cap,
            DikcizCategories.effective(plan.configuration).size,
        )
        assertEquals(1, plan.preview.cappedOverflowCount)
        assertEquals(1, plan.preview.ungroupedCount)
        assertEquals(cap, plan.preview.pinnedKeptCount)
    }

    @Test
    fun newAppIsFiledOnlyWhenAskedAndSure() {
        fun classify(
            configuration: HomeConfiguration,
            vararg apps: DikcizOrganizeApp,
        ) = DikcizCategoryAutoOrganizer.classifyNewApp(
            configuration, apps.toList(),
        )
        // Off by default.
        assertNull(classify(configuration(), bank))
        assertNull(classify(configuration(autoCategorize = false), bank))
        val on = configuration(autoCategorize = true)
        assertEquals(
            mapOf("Finance" to listOf(key("a.bank"))),
            members(classify(on, bank)!!),
        )
        assertNull(classify(on, guess))
        assertNull(classify(on, linked))
        assertNull(
            classify(
                configuration(
                    autoCategorize = true,
                    axis = DikcizTaxonomyAxis.None,
                ),
                bank,
            ),
        )
        assertNull(
            classify(
                configuration(
                    autoCategorize = true, hidden = setOf("a.bank"),
                ),
                bank,
            ),
        )
        assertNull(
            classify(
                configuration(
                    autoCategorize = true, dontLearn = setOf("a.bank"),
                ),
                bank,
            ),
        )
        assertNull(
            classify(
                configuration(
                    autoCategorize = true,
                    excluded = listOf(
                        DikcizCategoryMembership("finance", key("a.bank")),
                    ),
                ),
                bank,
            ),
        )
        // Already somewhere: left there.
        assertNull(classify(classify(on, bank)!!, bank))
    }

    @Test
    fun newAppOnlyJoinsExistingCategoriesWithoutAnAxis() {
        val unchosen = configuration(autoCategorize = true, axis = null)
        assertNull(
            DikcizCategoryAutoOrganizer.classifyNewApp(
                unchosen, listOf(bank),
            ),
        )
        val withMoney = configuration(
            categories = listOf(DikcizAppCategory("money", "Money")),
            autoCategorize = true,
            axis = null,
        )
        assertEquals(
            mapOf("Money" to listOf(key("a.bank"))),
            members(
                DikcizCategoryAutoOrganizer.classifyNewApp(
                    withMoney, listOf(bank),
                )!!,
            ),
        )
    }

    @Test
    fun switchIsOneUndoStep() {
        val store = store()
        store.save(
            switchStart(store.loadOrCreate()),
            DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
        )
        val before = store.loadOrCreate()
        fun revision(configuration: HomeConfiguration) =
            DikcizCanonicalJson.structuralRevision(
                store.configurationDocument(configuration),
            )
        val plan = DikcizCategoryAutoOrganizer.planSwitch(
            before, DikcizTaxonomyAxis.LifeContext, switchApps,
        )
        store.save(
            plan.configuration,
            DikcizUndoContext.fromActor(
                DikcizActor.ownerUi("test"), SWITCH_COMMAND,
            ),
        )
        assertEquals(
            members(plan.configuration), members(store.loadOrCreate()),
        )
        // The journal is process-wide: pick this save's.
        val journal = DikcizUndo.journalOrNull()!!
        val entry = journal.entries().single {
            it.commandType == SWITCH_COMMAND
        }
        assertEquals(revision(before), entry.beforeRevision)
        assertEquals(
            entry.beforeRevision,
            DikcizCanonicalJson.structuralRevision(journal.preimage(entry)),
        )
    }

    private companion object {
        const val OVERFLOW = 3
        const val SWITCH_COMMAND = "dw7TaxonomySwitchTest"
    }
}
