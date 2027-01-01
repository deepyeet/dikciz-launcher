package org.fossify.home.dikciz

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.io.File
import java.nio.file.Files
import org.fossify.home.dikciz.ui.UiStageTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * C4 (owner decision O3): agent category proposals are
 * propose-only for `launcher.edit.v7`. Proposing changes
 * no category, direct writes are refused naming the
 * missing grant, other allowed LAUNCHER cells cannot
 * rewrite categories through app-group tiles, rows
 * expire and are withdrawn with their token, limits
 * hold, hidden apps are not disclosed, markup in a
 * reason shows as text, and Apply still undoes.
 */
class CategoryProposalsTest {

    private val cell = DikcizGridRectangle(
        column = 0, row = 0, columnSpan = 2, rowSpan = 2,
    )

    private fun group(
        id: String,
        title: String,
        components: List<String>,
    ) = AppGroupHomeWidget(
        id = id, title = title, components = components,
        enabled = true, cell = cell,
    )

    private fun configuration(
        widgets: List<HomeWidget> = listOf(
            group(
                "money", "Money",
                listOf("com.bank/com.bank.Main"),
            ),
            group(
                "fun", "Fun",
                listOf("com.game/com.game.Main"),
            ),
        ),
        categories: DikcizCategoriesConfiguration =
            DikcizCategoriesConfiguration(),
        frecency: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
        organization: DikcizCategoryOrganization =
            DikcizCategoryOrganization(),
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
        rootNamespaces = JSONObject(),
        launcherNamespaces = JSONObject(),
        homePageID = "home",
        selectedPageID = "home",
        pages = listOf(
            HomePage(
                id = "home", title = "Home",
                position = PagePosition(0, 0), widgets = widgets,
            ),
        ),
        frecency = frecency,
        categories = categories,
        categoryOrganization = organization,
    )

    private fun row(
        id: String = "row-1",
        tokenId: String? = "token-1",
        component: String = "com.shop/com.shop.Main",
        categoryId: String? = "money",
        categoryTitle: String = "Money",
        reason: String = "It sells things",
        createdAt: Long = 1_000,
        expiresAt: Long = 1_000 +
            DikcizCategoryProposals.EXPIRY_MILLISECONDS,
    ) = DikcizCategoryProposal(
        id = id, tokenId = tokenId, clientName = "Muse",
        categoryId = categoryId, categoryTitle = categoryTitle,
        component = component, reason = reason,
        createdAt = createdAt, expiresAt = expiresAt,
    )

    private fun access(vararg permissions: String) =
        DikcizRemoteAccess(
            id = "token-1", name = "Muse",
            permissions = permissions.toSet(),
        ) { true }

    private fun tempStore(): File {
        val dir = Files.createTempDirectory("proposals").toFile()
        return DikcizCategoryProposals.file(dir)
    }

    @Test
    fun proposingChangesNoCategory() {
        val config = configuration()
        val before = DikcizCategories.effective(config)
        val file = tempStore()
        val stored = DikcizCategoryProposals.add(
            file, listOf(row()), now = 2_000,
            liveTokenIds = setOf("token-1"),
        )
        assertEquals(1, stored?.size)
        // The configuration is untouched: not materialised,
        // same effective categories, app still ungrouped.
        assertFalse(config.categories.materialized)
        assertEquals(before, DikcizCategories.effective(config))
        assertTrue(
            DikcizCategories.effective(config).none { category ->
                category.components.any {
                    it.startsWith("com.shop/")
                }
            },
        )
        // The row waits in the backup-excluded store only.
        assertTrue(file.path.endsWith(
            "control/category-proposals.json",
        ))
        assertEquals(
            listOf("row-1"),
            DikcizCategoryProposals.load(file).map { it.id },
        )
    }

    @Test
    fun editV7MayProposeButNotWriteDirectly() {
        val bundle = access(
            DikcizRemotePolicy.PERMISSION_LAUNCHER_EDIT_V7,
        )
        assertTrue(
            DikcizRemotePolicy.permits(
                bundle, "categoryManage",
                JSONObject().put("action", "propose"),
            ),
        )
        for (action in listOf(
            "create", "rename", "delete", "assign", "unassign",
        )) {
            assertFalse(
                action,
                DikcizRemotePolicy.permits(
                    bundle, "categoryManage",
                    JSONObject().put("action", action),
                ),
            )
            try {
                bundle.requireCommand(
                    "categoryManage",
                    JSONObject().put("action", action),
                )
                fail("direct $action must be refused")
            } catch (failure: DikcizAutomationRequestException) {
                assertTrue(
                    failure.message.orEmpty().contains(
                        "command.categoryManage.action.$action",
                    ),
                )
            }
        }
        // Catalogue visibility stays for propose.
        assertTrue(
            DikcizRemotePolicy.permits(
                bundle, "categoryManage", null,
            ),
        )
    }

    @Test
    fun explicitGrantAndOwnerKeepDirectWrites() {
        val explicit = access("command.categoryManage.action.assign")
        assertTrue(
            DikcizRemotePolicy.permits(
                explicit, "categoryManage",
                JSONObject().put("action", "assign"),
            ),
        )
        assertFalse(
            DikcizRemotePolicy.permits(
                explicit, "categoryManage",
                JSONObject().put("action", "delete"),
            ),
        )
        val all = access("command.categoryManage")
        for (action in listOf(
            "create", "rename", "delete", "assign", "unassign",
            "propose",
        )) {
            assertTrue(
                action,
                DikcizRemotePolicy.permits(
                    all, "categoryManage",
                    JSONObject().put("action", action),
                ),
            )
        }
        val owner = access(DikcizRemotePolicy.OWNER)
        assertTrue(
            DikcizRemotePolicy.permits(
                owner, "categoryManage",
                JSONObject().put("action", "delete"),
            ),
        )
    }

    @Test
    fun bypassSweepOverEveryRegistryCell() {
        val bundle = access(
            DikcizRemotePolicy.PERMISSION_LAUNCHER_EDIT_V7,
        )
        // Ask the authorisation function about every
        // registry cell without running anything.
        val allowed = DikcizCommandRegistry.CELLS.filter { cell ->
            val probe = JSONObject()
            for ((field, value) in cell.predicate) {
                when (value) {
                    DikcizCommandRegistry.ABSENT -> Unit
                    DikcizCommandRegistry.OWNER_COLLECTION ->
                        probe.put(field, "owner-collection-probe")
                    DikcizCommandRegistry.RESERVED_COLLECTION ->
                        probe.put(field, "docs")
                    "true" -> probe.put(field, true)
                    "false" -> probe.put(field, false)
                    else -> probe.put(field, value)
                }
            }
            DikcizRemotePolicy.permits(bundle, cell.type, probe)
        }
        val allowedIds = allowed.map { it.id }.toSet()
        // No direct category write, no whole-config
        // replace, no backup restore, no undo: those keep
        // their own owner-level grants.
        for (denied in listOf(
            "categoryManage[action=create]",
            "categoryManage[action=rename]",
            "categoryManage[action=delete]",
            "categoryManage[action=assign]",
            "categoryManage[action=unassign]",
            "configReplace", "configSeed", "reset",
            "undoApply",
        )) {
            assertFalse(denied, denied in allowedIds)
        }
        assertTrue(
            allowed.none { it.type == "backupRestore" },
        )
        assertTrue("categoryManage[action=propose]" in allowedIds)

        // Run the allowed LAUNCHER.* mutation shapes
        // against a temporary implicit-category
        // configuration through the freeze guard the
        // save paths apply: effective categories must
        // not move, however the tiles/pages change.
        val actor = DikcizActor.token(bundle)
        val before = configuration()
        val beforeEffective = DikcizCategories.effective(before)
        val mutations: List<(HomeConfiguration) -> HomeConfiguration> =
            listOf(
                // addWidget appGroup / layout widgetAdd
                { config ->
                    config.copy(pages = config.pages.map { page ->
                        page.copy(widgets = page.widgets + group(
                            "new", "New",
                            listOf("com.shop/com.shop.Main"),
                        ))
                    })
                },
                // widgetManage patch appGroup members/title
                { config ->
                    config.copy(pages = config.pages.map { page ->
                        page.copy(widgets = page.widgets.map {
                            if (it is AppGroupHomeWidget &&
                                it.id == "money"
                            ) {
                                it.copy(
                                    title = "Renamed",
                                    components = listOf(
                                        "com.shop/com.shop.Main",
                                    ),
                                )
                            } else {
                                it
                            }
                        })
                    })
                },
                // widgetManage delete / pageManage delete
                { config ->
                    config.copy(pages = config.pages.map { page ->
                        page.copy(widgets = page.widgets.filterNot {
                            it.id == "money"
                        })
                    })
                },
                // Direct namespace rewrite attempt
                { config ->
                    DikcizCategories.withCategories(
                        config,
                        listOf(
                            DikcizAppCategory(
                                "x", "X",
                                listOf("com.shop/com.shop.Main"),
                            ),
                        ),
                    )
                },
            )
        for (mutate in mutations) {
            val raw = mutate(before)
            // The raw mutation really would move categories.
            assertTrue(
                DikcizCategories.effective(raw) != beforeEffective,
            )
            val frozen = DikcizCategoryFreeze.freeze(
                before, raw, actor,
            )
            assertEquals(
                beforeEffective,
                DikcizCategories.effective(frozen),
            )
            assertEquals(
                beforeEffective, frozen.categories.categories,
            )
        }
        // An unchanged save is not materialised as a
        // side effect.
        val untouched = DikcizCategoryFreeze.freeze(
            before, before.copy(selectedPageID = "home"), actor,
        )
        assertFalse(untouched.categories.materialized)
        // Owner and explicit direct holders are untouched.
        val ownerActor = DikcizActor.token(
            access(DikcizRemotePolicy.OWNER),
        )
        val explicitActor = DikcizActor.token(
            access("command.categoryManage.action.assign"),
        )
        for (privileged in listOf(ownerActor, explicitActor)) {
            val raw = mutations.first()(before)
            assertEquals(
                raw,
                DikcizCategoryFreeze.freeze(before, raw, privileged),
            )
        }
    }

    @Test
    fun expiryLimitsAndWithdrawal() {
        val file = tempStore()
        val now = 10_000L
        // Expired rows are pruned on read and persisted.
        DikcizCategoryProposals.save(
            file,
            listOf(
                row(id = "old", createdAt = 1, expiresAt = now),
                row(id = "fresh", createdAt = now),
            ),
        )
        assertEquals(
            listOf("fresh"),
            DikcizCategoryProposals.live(
                file, now, setOf("token-1"),
            ).map { it.id },
        )
        assertEquals(
            listOf("fresh"),
            DikcizCategoryProposals.load(file).map { it.id },
        )
        // Withdrawal: token gone (expired/disabled/revoked
        // all read as not-live) removes its rows; a phone
        // row with no token stays.
        DikcizCategoryProposals.save(
            file,
            listOf(
                row(id = "mine"),
                row(id = "phone", tokenId = null),
            ),
        )
        assertEquals(
            listOf("phone"),
            DikcizCategoryProposals.live(
                file, now, emptySet(),
            ).map { it.id },
        )
        // Unknown token record defers withdrawal.
        DikcizCategoryProposals.save(file, listOf(row(id = "mine")))
        assertEquals(
            1,
            DikcizCategoryProposals.live(file, now, null).size,
        )
        // Store cap: a propose that would exceed 200 rows
        // is refused whole, existing rows kept.
        val full = (1..DikcizCategoryProposals.MAXIMUM_ROWS)
            .map { row(id = "r$it", createdAt = now) }
        DikcizCategoryProposals.save(file, full)
        assertNull(
            DikcizCategoryProposals.add(
                file, listOf(row(id = "extra", createdAt = now)),
                now, setOf("token-1"),
            ),
        )
        assertEquals(
            DikcizCategoryProposals.MAXIMUM_ROWS,
            DikcizCategoryProposals.load(file).size,
        )
        // Reason: one line, capped, markup kept as text.
        assertEquals(
            "<b>hi</b> there",
            DikcizCategoryProposals.sanitizeReason(
                "<b>hi</b>\n\tthere",
            ),
        )
        assertEquals(
            DikcizCategoryProposals.MAXIMUM_REASON_CHARACTERS,
            DikcizCategoryProposals.sanitizeReason(
                "x".repeat(500),
            ).length,
        )
    }

    @Test
    fun hiddenArchivedAndDecidedAreSkipped() {
        val hidden = configuration(
            frecency = DikcizFrecencyConfiguration(
                hidden = listOf("com.secret"),
                archived = listOf(
                    DikcizArchivedApp("com.old", 1),
                ),
                dontLearn = listOf("com.quiet"),
            ),
        )
        for (component in listOf(
            "com.secret/com.secret.Main",
            "com.old/com.old.Main",
            "com.quiet/com.quiet.Main",
        )) {
            assertEquals(
                "hidden",
                DikcizCategoryProposals.skipReason(
                    hidden, "money", "Money", component,
                    "eu.example.launcher",
                ),
            )
        }
        // Already a member, dismissed, pinned elsewhere
        // decided: all skipped; a plain app is not.
        val decided = configuration(
            organization = DikcizCategoryOrganization(
                dismissedSuggestions = listOf(
                    DikcizCategoryMembership(
                        "money", "com.shop/com.shop.Main",
                    ),
                ),
            ),
        )
        assertEquals(
            "alreadyMember",
            DikcizCategoryProposals.skipReason(
                decided, "money", "Money",
                "com.bank/com.bank.Main", "eu.example.launcher",
            ),
        )
        assertEquals(
            "decided",
            DikcizCategoryProposals.skipReason(
                decided, "money", "Money",
                "com.shop/com.shop.Main", "eu.example.launcher",
            ),
        )
        assertNull(
            DikcizCategoryProposals.skipReason(
                decided, "money", "Money",
                "com.other/com.other.Main", "eu.example.launcher",
            ),
        )
        assertEquals(
            "categoryGone",
            DikcizCategoryProposals.skipReason(
                decided, "nope", "Nope",
                "com.other/com.other.Main", "eu.example.launcher",
            ),
        )
    }

    @Test
    fun applyThenUndoRestoresMembershipAndProposal() {
        val config = configuration()
        val categories = DikcizCategories.effective(config)
        val proposal = row()
        val suggestion = DikcizCategoryProposals.suggestion(
            proposal, "Shop",
        )
        assertEquals("Muse", suggestion.agentClient)
        assertEquals("row-1", suggestion.agentProposalId)
        val result = applyCategorySuggestionsTo(
            categories = categories,
            organization = config.categoryOrganization,
            selected = listOf(suggestion),
            unselected = emptyList(),
            drawerOrganization = config.drawerOrganization,
        )
        assertEquals(1, result.applied)
        assertTrue(
            result.categories.first { it.id == "money" }
                .components.contains("com.shop/com.shop.Main"),
        )
        // Undo as the sheet does it: membership back to
        // the previous categories, proposal row restored.
        val file = tempStore()
        DikcizCategoryProposals.save(file, listOf(proposal))
        val removed = DikcizCategoryProposals.remove(
            file, setOf("row-1"),
        )
        assertTrue(DikcizCategoryProposals.load(file).isEmpty())
        DikcizCategoryProposals.restore(file, removed, now = 2_000)
        assertEquals(
            listOf("row-1"),
            DikcizCategoryProposals.load(file).map { it.id },
        )
        // The pre-apply categories are the undo target and
        // do not contain the applied app.
        assertTrue(
            categories.first { it.id == "money" }
                .components.none { it.startsWith("com.shop/") },
        )
    }
}

/** Markup in a reason renders as literal text, with the Agent badge. */
@RunWith(RobolectricTestRunner::class)
class CategoryProposalMarkupTest : UiStageTest() {

    @Test
    fun markupReasonShowsAsTextWithAgentBadge() {
        val suggestion = DikcizCategoryProposals.suggestion(
            DikcizCategoryProposal(
                id = "row-1", tokenId = "token-1",
                clientName = "Muse", categoryId = "money",
                categoryTitle = "Money",
                component = "com.shop/com.shop.Main",
                reason = "<b>bold</b> & <script>alert(1)</script>",
                createdAt = 1_000,
                expiresAt = 1_000 +
                    DikcizCategoryProposals.EXPIRY_MILLISECONDS,
            ),
            "Shop",
        )
        val dialog = buildCategorySuggestionsDialog(
            context = context,
            suggestions = listOf(suggestion),
            safeMode = false,
            iconFor = { null },
            onApply = { _, _ -> },
            onDismiss = {},
        )
        val texts = mutableListOf<String>()
        fun walk(view: View) {
            if (view is TextView) texts += view.text.toString()
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    walk(view.getChildAt(index))
                }
            }
        }
        walk(dialog.view)
        assertTrue(
            texts.toString(),
            texts.any {
                it.contains("Agent · Muse") &&
                    it.contains(
                        "<b>bold</b> & <script>alert(1)</script>",
                    )
            },
        )
    }
}
