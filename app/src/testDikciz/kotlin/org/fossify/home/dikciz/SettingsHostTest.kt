package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P3a-T1: registry completeness, value pinning, back stack,
 * ST-5 screen mapping, owner-check pins, focus path.
 */
class SettingsHostTest {

    private fun sourceRoot(): File {
        val candidates = listOf(
            File("app/src/dikciz/kotlin"),
            File("src/dikciz/kotlin"),
            File("../app/src/dikciz/kotlin"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("dikciz kotlin source root not found")
    }

    private fun pinnedValues(): Map<String, String> {
        val stream = javaClass.getResourceAsStream(
            "/semantic-settings-values-v1.json",
        ) ?: error("semantic-settings-values-v1.json missing")
        val json = JSONObject(
            stream.bufferedReader().use { it.readText() },
        )
        return json.keys().asSequence()
            .associateWith { json.getString(it) }
    }

    @Test
    fun all46PinnedValuesAreRegisteredExactlyOnce() {
        val pinned = pinnedValues()
        assertEquals(46, pinned.size)
        val registered = SettingsRegistry.rows.map { it.id }
        assertEquals(
            "registry IDs must be unique",
            registered.size, registered.toSet().size,
        )
        pinned.values.forEach { value ->
            assertTrue(
                "pinned ID $value not in registry",
                value in registered,
            )
        }
    }

    @Test
    fun noClaudeInNewIdsOrTitles() {
        SettingsRegistry.rows.forEach { row ->
            assertFalse(row.id.contains("Muse", ignoreCase = true))
        }
        val strings = listOf(
            "app/src/dikciz/res/values/strings_settings.xml",
            "src/dikciz/res/values/strings_settings.xml",
        ).map(::File).firstOrNull { it.isFile }
            ?: error("strings_settings.xml not found")
        assertFalse(
            strings.readText().contains("Muse", ignoreCase = true),
        )
    }

    @Test
    fun rootHasEightEntries() {
        val root = SettingsRegistry.of(SettingsScreenId.ROOT)
            .filter { it.rendered }
        assertEquals(8, root.size)
        assertTrue(root.all { it.kind == RowKind.OPEN_SCREEN })
        assertEquals(
            setOf(
                SettingsScreenId.HOME_GRID,
                SettingsScreenId.SEARCH_PREDICTIONS,
                SettingsScreenId.APPEARANCE,
                SettingsScreenId.GESTURES_DOCK,
                SettingsScreenId.APPS,
                SettingsScreenId.BACKUP,
                SettingsScreenId.POWER_AUTOMATION,
                SettingsScreenId.ABOUT,
            ),
            root.map { it.target }.toSet(),
        )
    }

    @Test
    fun newIdsUseScreenAndItemPrefixes() {
        val pinned = pinnedValues().values.toSet()
        SettingsRegistry.rows
            .filter { it.id !in pinned }
            .forEach { row ->
                assertTrue(
                    "new ID ${row.id} must use settings:screen:/item: " +
                        "or be a pre-existing literal",
                    row.id.startsWith("settings:screen:") ||
                        row.id.startsWith("settings:item:") ||
                        row.id in PRE_EXISTING_LITERALS,
                )
            }
    }

    @Test
    fun st5EveryPinnedIdResolvesToItsMapScreen() {
        val expected = mapOf(
            "settings:bridges" to SettingsScreenId.POWER_AUTOMATION,
            "settings:policy" to SettingsScreenId.POWER_AUTOMATION,
            "settings:reset" to SettingsScreenId.POWER_AUTOMATION,
            "settings:safe-mode" to SettingsScreenId.POWER_AUTOMATION,
            "settings:themes" to SettingsScreenId.APPEARANCE,
            "settings:hidden-apps" to SettingsScreenId.APPS,
            "settings:save-pages" to SettingsScreenId.HOME_GRID,
            "settings:save-page-grid" to SettingsScreenId.HOME_GRID,
            "settings:automation" to SettingsScreenId.POWER_AUTOMATION,
            "settings:automation:grant-sms" to
                SettingsScreenId.POWER_AUTOMATION,
            "settings:device-access:next" to
                SettingsScreenId.POWER_AUTOMATION,
        )
        expected.forEach { (id, screen) ->
            assertEquals(id, screen, SettingsRegistry.resolve(id)?.screen)
        }
        // Prefix families resolve concrete constructed IDs.
        assertEquals(
            SettingsScreenId.HOME_GRID,
            SettingsRegistry.resolve("settings:grid:columns")?.screen,
        )
        assertEquals(
            SettingsScreenId.HOME_GRID,
            SettingsRegistry.resolve("settings:page:home:title")
                ?.screen,
        )
        assertEquals(
            SettingsScreenId.APPEARANCE,
            SettingsRegistry.resolve("settings:appearance:widget")
                ?.screen,
        )
        assertNull(SettingsRegistry.resolve("settings:nope"))
        assertNull(SettingsRegistry.resolve("widget:abc"))
    }

    @Test
    fun backStackDepthsAndRestore() {
        val stack = SettingsBackStack()
        assertEquals(SettingsScreenId.ROOT, stack.current)
        assertNull(stack.back())
        stack.open(SettingsScreenId.POWER_AUTOMATION)
        stack.open(SettingsScreenId.POWER_AUTOMATION)
        assertEquals(1, stack.depth)
        stack.open(SettingsScreenId.APPS)
        stack.open(SettingsScreenId.BACKUP)
        assertEquals(3, stack.depth)
        assertEquals(SettingsScreenId.APPS, stack.back())
        assertEquals(SettingsScreenId.POWER_AUTOMATION, stack.back())
        assertEquals(SettingsScreenId.ROOT, stack.back())
        assertNull(stack.back())

        stack.open(SettingsScreenId.SEARCH_PREDICTIONS)
        stack.open(SettingsScreenId.LEARNED)
        val saved = stack.save()
        val restored = SettingsBackStack()
        restored.restore(saved + listOf("NOPE", "ROOT"))
        assertEquals(SettingsScreenId.LEARNED, restored.current)
        assertEquals(saved, restored.save())
        restored.clear()
        assertEquals(SettingsScreenId.ROOT, restored.current)
    }

    @Test
    fun ownerChecksPinnedAtThreeCallSites() {
        val handlers = File(
            sourceRoot(),
            "org/fossify/home/dikciz/DikcizHomeCommandHandlers.kt",
        ).readText()
        listOf("limitsSet", "controlPortsSet", "tsnetSet")
            .forEach { action ->
                assertTrue(
                    "owner check for $action missing",
                    handlers.contains(
                        "requireSettingsOwner(command, \"$action\")",
                    ),
                )
            }
        assertEquals(
            3,
            Regex("requireSettingsOwner\\(command,")
                .findAll(handlers).count(),
        )
        val dialogs = File(
            sourceRoot(),
            "org/fossify/home/dikciz/DikcizSettingsDialogs.kt",
        ).readText()
        assertTrue(dialogs.contains("fun DikcizHomeActivity.requireSettingsOwner"))
        assertTrue(dialogs.contains("isOwner != true"))
    }

    @Test
    fun focusConfirmationPathLandsOnPolicyRow() {
        // One setter (activity notification handoff), one reader
        // (policy dialog); host opens Power with policy focused.
        val host = File(
            sourceRoot(),
            "org/fossify/home/dikciz/FrecencySettingsHost.kt",
        ).readText()
        assertTrue(host.contains("openPolicyConfirmation"))
        assertTrue(host.contains("focusConfirmationId = confirmationId"))
        assertTrue(host.contains("\"settings:policy\""))
        val row = SettingsRegistry.byId("settings:policy")
        assertNotNull(row)
        assertEquals(
            SettingsScreenId.POWER_AUTOMATION, row?.screen,
        )
        assertTrue(row?.guarded == true)
    }

    @Test
    fun externalReturnKeepsSettingsHomeIntentCloses() {
        // B2: resetSurfacesForHomeReturn runs on every
        // onStart (external settings / grant / recents
        // returns); only the Home-intent path may close the
        // host, or the way back is lost.
        val activity = File(
            sourceRoot(),
            "org/fossify/home/dikciz/DikcizHomeActivity.kt",
        ).readText()
        assertTrue(
            activity.contains(
                "resetSurfacesForHomeReturn(closeSettingsHost = true)",
            ),
        )
        // onStart call stays the default (no close).
        assertTrue(
            activity.contains("resetSurfacesForHomeReturn()\n"),
        )
        val events = File(
            sourceRoot(),
            "org/fossify/home/dikciz/DikcizHomePackageEvents.kt",
        ).readText()
        assertTrue(events.contains("closeSettingsHost: Boolean = false"))
        assertTrue(
            events.contains(
                "if (closeSettingsHost) settingsHostHolder?.closeFromHome()",
            ),
        )
    }

    @Test
    fun applicationPreferencesIntentIsConsumedAndWarmHandled() {
        // B2: consumed after handling (no reopen at root on
        // recents/lock returns) and handled in onNewIntent
        // for the warm case.
        val host = File(
            sourceRoot(),
            "org/fossify/home/dikciz/FrecencySettingsHost.kt",
        ).readText()
        assertTrue(host.contains("intent.action = null"))
        val activity = File(
            sourceRoot(),
            "org/fossify/home/dikciz/DikcizHomeActivity.kt",
        ).readText()
        val onNewIntent = activity
            .substringAfter("override fun onNewIntent")
            .substringBefore("private fun openRequestedShortcutSurface")
        assertTrue(onNewIntent.contains("openSettingsFromIntent(intent)"))
    }

    @Test
    fun hostDialogsAreTrackedActiveDialogs() {
        // B2: no bare dialog.show() in the host — Home must
        // close host dialogs too, not leave a destructive
        // confirm floating over the home screen.
        val host = File(
            sourceRoot(),
            "org/fossify/home/dikciz/FrecencySettingsHost.kt",
        ).readText()
        assertFalse(host.contains("dialog.show()"))
        assertFalse(host.contains("confirmation.show()"))
        assertTrue(host.contains("private fun showHostDialog("))
        assertTrue(host.contains("activity.showActiveDialog("))
        // closeFromHome dismisses the (now tracked) dialog.
        val closeFromHome = host
            .substringAfter("fun closeFromHome()")
            .substringBefore("fun back()")
        assertTrue(closeFromHome.contains("activeDialog?.dismiss()"))
    }

    @Test
    fun hostRowsCoveredUnderModalDialog() {
        // B3: covered host rows are unlisted/untappable;
        // dialog-internal views stay reachable; no dialog
        // or host closed means nothing is covered.
        fun covered(
            hostOpen: Boolean = true,
            dialogShowing: Boolean = true,
            id: String = "settings:item:undo",
            inDialog: Boolean = false,
        ) = SettingsModalGate.isHostRowCovered(
            hostOpen, dialogShowing, id, inDialog,
        )
        assertTrue(covered())
        assertTrue(covered(id = "settings:safe-mode"))
        assertFalse(covered(inDialog = true))
        assertFalse(covered(dialogShowing = false))
        assertFalse(covered(hostOpen = false))
        assertFalse(covered(id = "launcher:dock"))
        assertFalse(SettingsModalGate.mayActivateOrReveal(true))
        assertTrue(SettingsModalGate.mayActivateOrReveal(false))
        // Wiring: snapshot + lookup filter covered rows,
        // activate/reveal refuse under a dialog.
        val activity = File(
            sourceRoot(),
            "org/fossify/home/dikciz/DikcizHomeActivity.kt",
        ).readText()
        assertTrue(
            activity.contains("isSettingsHostRowCoveredByDialog"),
        )
        val host = File(
            sourceRoot(),
            "org/fossify/home/dikciz/FrecencySettingsHost.kt",
        ).readText()
        assertEquals(
            2,
            Regex("SettingsModalGate\\.mayActivateOrReveal")
                .findAll(host).count(),
        )
    }

    @Test
    fun newConfigRowsRequireConfigAuthorityForAutomation() {
        // Policy fails closed until attached. This JVM test must not
        // depend on an earlier test in the worker having attached it.
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(null)
        // B4 / IF-09: every new switch, gesture chooser and
        // dock-count row is gated; existing rows are not.
        val gated = SettingsRegistry.rows
            .filter { it.requiresConfigAuthority() }
        assertTrue(gated.isNotEmpty())
        assertTrue(
            gated.all {
                it.id.startsWith("settings:item:") &&
                    it.configKey != null
            },
        )
        listOf(
            "settings:item:suggestions",
            "settings:item:graph-search",
            "settings:item:query-memory",
            "settings:item:graph-surfaces",
            "settings:item:group-auto-sort",
            "settings:item:dock-labels",
            "settings:item:dock-count",
            "settings:item:gesture-swipe-up",
            "settings:item:gesture-two-finger-down",
        ).forEach { id ->
            assertTrue(
                id,
                SettingsRegistry.byId(id)
                    ?.requiresConfigAuthority() == true,
            )
        }
        // Existing switch rows keep today's tap authority.
        listOf(
            "settings:top-search-bar",
            "settings:dock-show-reasons",
            "settings:home-return",
            "settings:item:undo",
            "settings:item:reset-learned",
            "settings:item:version",
        ).forEach { id ->
            assertFalse(
                id,
                SettingsRegistry.byId(id)
                    ?.requiresConfigAuthority() == true,
            )
        }
        // ConfigKeys stay unique (IF-08).
        val keys = SettingsRegistry.rows.mapNotNull { it.configKey }
        assertEquals(keys.size, keys.toSet().size)
        // A UI_CONTROL-only actor has no config authority;
        // configReplace-class and owner do.
        val uiOnly = DikcizActor.token(
            DikcizRemoteAccess(
                "uionlyuionlyuionly", "ui-only",
                setOf("command.tap"),
            ) { true },
        )
        assertFalse(
            DikcizUndoCommands.hasConfigWriteAuthority(uiOnly),
        )
        val configWriter = DikcizActor.token(
            DikcizRemoteAccess(
                "configwriter0000", "config-writer",
                setOf("command.configReplace"),
            ) { true },
        )
        assertTrue(
            DikcizUndoCommands.hasConfigWriteAuthority(configWriter),
        )
        assertTrue(
            DikcizUndoCommands.hasConfigWriteAuthority(
                DikcizActor.ownerUi("test"),
            ),
        )
        // Wiring: the tap path checks before activating.
        val handlers = File(
            sourceRoot(),
            "org/fossify/home/dikciz/DikcizHomeCommandHandlers.kt",
        ).readText()
        val tap = handlers
            .substringAfter("fun DikcizHomeActivity.tapAutomationView")
            .substringBefore("fun DikcizHomeActivity.tapAutomationControl")
        assertTrue(tap.contains("requiresConfigAuthority()"))
        assertTrue(tap.contains("hasConfigWriteAuthority("))
        assertTrue(
            tap.indexOf("requiresConfigAuthority()") <
                tap.indexOf("settingsHostHolder?.activate"),
        )
    }

    @Test
    fun settingsSearchNotOfferedOverMcp() {
        // B5 / §10.2.6: field + results are not
        // semantic-registered, so snapshot/find cannot read
        // the typed query and setText cannot drive search.
        val host = File(
            sourceRoot(),
            "org/fossify/home/dikciz/FrecencySettingsHost.kt",
        ).readText()
        assertFalse(host.contains("\"settings:item:search\""))
        assertFalse(host.contains("search-result:"))
        assertNull(SettingsRegistry.resolve("settings:item:search"))
        assertNull(
            SettingsRegistry.byId("settings:item:search"),
        )
    }

    @Test
    fun applicationPreferencesOpensHost() {
        val manifest = listOf(
            File("app/src/dikciz/AndroidManifest.xml"),
            File("src/dikciz/AndroidManifest.xml"),
        ).firstOrNull { it.isFile }
            ?: error("dikciz manifest not found")
        assertTrue(
            manifest.readText().contains(
                "android.intent.action.APPLICATION_PREFERENCES",
            ),
        )
    }

    @Test
    fun rootAccessAndTermuxRowsRegisteredAndPowerGated() {
        val rootRow = SettingsRegistry.byId("settings:item:root-access")
        assertNotNull("settings:item:root-access must be registered", rootRow)
        assertEquals(SettingsScreenId.POWER_AUTOMATION, rootRow!!.screen)
        assertTrue("root access row must be guarded", rootRow.guarded)
        assertNull("root access is private state, not config", rootRow.configKey)
        assertNull(
            "root access hidden when Power mode off",
            SettingsRegistry.screenOf(rootRow, powerOn = false),
        )
        assertEquals(
            SettingsScreenId.POWER_AUTOMATION,
            SettingsRegistry.screenOf(rootRow, powerOn = true),
        )

        val termuxRow = SettingsRegistry.byId("settings:item:termux")
        assertNotNull("settings:item:termux must be registered", termuxRow)
        assertEquals(SettingsScreenId.POWER_AUTOMATION, termuxRow!!.screen)
        assertTrue("termux row must be guarded", termuxRow.guarded)
        assertNull("termux is private state, not config", termuxRow.configKey)
        assertNull(
            "termux hidden when Power mode off",
            SettingsRegistry.screenOf(termuxRow, powerOn = false),
        )
        assertEquals(
            SettingsScreenId.POWER_AUTOMATION,
            SettingsRegistry.screenOf(termuxRow, powerOn = true),
        )
    }

    @Test
    fun shellMcpToolDescriptionsDoNotClaimRootByDefault() {
        val tools = DikcizMcpControlPlane.toolCatalogue(includePermissions = false)
            .getJSONArray("tools")
        val byName = (0 until tools.length())
            .map { tools.getJSONObject(it) }
            .associateBy { it.getString("name") }
        val shell = byName.getValue("frecency_shell")
        val shellCmdDesc = shell.getJSONObject("inputSchema")
            .getJSONObject("properties")
            .getJSONObject("command")
            .getString("description")
        assertFalse(
            "frecency_shell command description still claims root by default: $shellCmdDesc",
            shellCmdDesc.contains("Root is requested by default", ignoreCase = true),
        )
        val stream = byName.getValue("frecency_shell_stream")
        val streamDesc = stream.getString("description")
        assertFalse(
            "frecency_shell_stream description still claims root by default: $streamDesc",
            streamDesc.contains("Root defaults to true", ignoreCase = true),
        )
        val streamCmdDesc = stream.getJSONObject("inputSchema")
            .getJSONObject("properties")
            .getJSONObject("command")
            .getString("description")
        assertFalse(
            "frecency_shell_stream command description still claims root by default: $streamCmdDesc",
            streamCmdDesc.contains("Root is requested by default", ignoreCase = true),
        )
        // MCP refusal wording names the Settings page title ("Root access").
        assertTrue(
            DikcizRootGate.disabledError().message.orEmpty().contains("Frecency Settings, Root access"),
        )
        assertTrue(
            DikcizRootGate.appShellRefusedError().message.orEmpty().contains("Frecency Settings, Root access"),
        )
        assertTrue(
            DikcizRootGate.corruptError().message.orEmpty().contains("Frecency Settings, Root access"),
        )
    }

    companion object {
        /** Literal row IDs that predate P3a (T0b table 5). */
        private val PRE_EXISTING_LITERALS = setOf(
            "settings:diagnostics",
            "settings:dock-mode",
            "settings:home-return",
            "settings:dock-show-reasons",
            "settings:top-search-bar",
            "settings:new-install-boost",
            "settings:catalog-aliases",
            "settings:backups",
            "settings:archived-apps",
            "settings:appearance:widget",
        )
    }
}
