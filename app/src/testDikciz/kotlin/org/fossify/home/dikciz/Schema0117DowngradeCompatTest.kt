package org.fossify.home.dikciz

import java.io.File
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DikcizDrawerNavigation
import org.fossify.home.dikciz.drawer.DrawerBackMode
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D29-0: freeze the 0.117.0 strict key sets so every
 * later Dec 29 unit proves its config still loads on
 * 0.115-0.117 (invariant I-7), and prove the one new
 * sibling namespace this plan adds,
 * `launcher.smartDefaults`, is carried verbatim by a
 * build that does not know it. Later units extend the
 * populated document with their own keys.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Schema0117DowngradeCompatTest {

    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun populatedDocumentStaysInsideFrozen0117KeySets() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.save(populated(store), context("write"))

        val root = JSONObject(configFile(environment).readText())
        val launcher = root.getJSONObject("launcher")
        for ((namespace, allowed) in FROZEN_LAUNCHER_KEYS) {
            val document = launcher.optJSONObject(namespace)
            assertTrue(
                "populated document writes $namespace",
                document != null,
            )
            assertKeySubset(namespace, allowed, document!!)
        }
        // The launcher object itself gains no namespace an
        // older build would choke on: unknown siblings are
        // preserved, known ones are the frozen list.
        assertKeySubset(
            "launcher",
            FROZEN_LAUNCHER_KEYS.keys + "home" +
                // D29-8: the one new sibling namespace;
                // 0.115-0.117 keep it verbatim (proven below).
                "smartDefaults" +
                // D30-6: 0.119's drawerNavigation sibling is
                // likewise copied verbatim by 0.117; it is
                // not a frozen strict namespace.
                "drawerNavigation",
            launcher,
        )
        assertKeySubset(
            "launcher.home",
            setOf(
                "background", "homePageId", "selectedPageId",
                "selectedThemeId", "styleDefaults", "nativeGrid",
                "pages",
            ),
            launcher.getJSONObject("home"),
        )

        val loaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertTrue(loaded.quarantinedNamespaces.isEmpty())
    }

    @Test
    fun unknownSmartDefaultsNamespaceIsKeptVerbatim() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.save(populated(store), context("write"))

        // The stamp shape plan section 3.3 writes, plus a
        // field no 0.117 build knows, to prove preservation
        // is structural rather than field-by-field.
        val stamp = JSONObject(
            """{"version":1,"state":"applied","notice":"pending",""" +
                """"changes":{"drawer.openKeyboard":false,""" +
                """"frecency.graphSearchEnabled":false},""" +
                """"futureField":{"nested":[1,"two",true]}}""",
        )
        val file = configFile(environment)
        val root = JSONObject(file.readText())
        root.getJSONObject("launcher").put("smartDefaults", stamp)
        file.writeText(root.toString())

        val reader = HomeConfigStore(environment)
        val loaded = reader.loadOrCreate(ConfigParseMode.STRICT)
        assertTrue(loaded.quarantinedNamespaces.isEmpty())
        assertEquals(
            stamp.toString(),
            loaded.launcherNamespaces
                .getJSONObject("smartDefaults").toString(),
        )

        // A save by a build that does not know the
        // namespace keeps it byte for byte (as JSON).
        reader.save(loaded, context("resave"))
        val after = JSONObject(file.readText())
            .getJSONObject("launcher")
            .getJSONObject("smartDefaults")
        assertEquals(stamp.toString(), after.toString())

        // And it loads again after that save.
        val reloaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertEquals(
            stamp.toString(),
            reloaded.launcherNamespaces
                .getJSONObject("smartDefaults").toString(),
        )
        assertFalse(
            reloaded.launcherNamespaces.has("drawerOrganization"),
        )
    }

    private fun populated(store: HomeConfigStore) =
        store.loadOrCreate().copy(
            chrome = DikcizChromeConfiguration(
                dockShowLabels = true,
                notificationDots = true,
            ),
            frecency = DikcizFrecencyConfiguration(
                graphSearchEnabled = true,
                chargingContext = true,
            ),
            appearance = DikcizAppearanceConfiguration(
                reduceMotion = true,
            ),
            drawer = DikcizDrawerConfiguration(
                layout = DrawerLayoutMode.List,
                openKeyboard = true,
            ),
            categoryOrganization = DikcizCategoryOrganization(
                drawerBrowseMode = DrawerBrowseMode.Grouped,
                pinnedMemberships = listOf(
                    DikcizCategoryMembership(
                        "travel", "com.example.maps/.MainActivity",
                    ),
                ),
            ),
            drawerOrganization = DikcizDrawerOrganization(
                categoryPresentation =
                    DrawerCategoryPresentation.Items,
                taxonomyAxis = DikcizTaxonomyAxis.Purpose,
                autoCategorizeNewApps = true,
                sectionCollapseMode =
                    DrawerSectionCollapseMode.OneRow,
                withinCategorySort = DrawerAppSortMode.Smart,
                categoryOrder = DrawerCategoryOrderMode.Smart,
                gestureFilterMode = DrawerGestureFilterMode.Jump,
                excludedMemberships = listOf(
                    DikcizCategoryMembership(
                        "travel", "com.example.maps/.MainActivity",
                    ),
                ),
            ),
            drawerNavigation = DikcizDrawerNavigation(
                backBehavior = DrawerBackMode.Layered,
            ),
        )

    private fun assertKeySubset(
        namespace: String,
        allowed: Set<String>,
        document: JSONObject,
    ) {
        val unknown = document.keys().asSequence()
            .filter { it !in allowed }.toList()
        assertEquals(
            "$namespace keys a 0.117 build would not take",
            emptyList<String>(), unknown,
        )
    }

    private fun context(name: String) =
        DikcizUndoContext.system(name, skipJournalReason = "test")

    private fun environment(): HomeStorageEnvironment {
        val assets = listOf(
            File("src/dikciz/assets"), File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        return HomeStorageEnvironment(
            sharedStorageRoot = temporary.newFolder(),
            appPrivateFilesDir = temporary.newFolder(),
            hasSharedStorageAccess = { true },
            openAsset = { name -> File(assets, name).inputStream() },
        )
    }

    private fun configFile(environment: HomeStorageEnvironment): File =
        environment.sharedStorageRoot.walkTopDown()
            .first { it.isFile && it.name == "config.json" }

    private companion object {
        /**
         * Every strict `launcher.*` namespace a populated
         * 0.117 document writes, with the exact key set
         * its 0.117 codec accepts. Adding a key here is a
         * downgrade decision, not a test fix.
         */
        val FROZEN_LAUNCHER_KEYS: Map<String, Set<String>> = mapOf(
            "chrome" to setOf(
                "dockMode", "dockCount", "dockHeightDp",
                "dockShowLabels", "dockShowReasons",
                "notificationDots", "topSearchBar",
                "rememberLastPage", "groupAutoSort",
                "pageIndicatorMode", "chromeShortcuts",
                "bridgeTogglesSeeded",
            ),
            "frecency" to setOf(
                "version", "weights", "halfLifeDays",
                "windowDays", "pins", "boosts", "exclusions",
                "hidden", "archived", "preset", "tempPins",
                "demotions", "dontLearn", "aliases",
                "hysteresisMargin", "churnBudgetPerDay",
                "suggestionsEnabled", "dockVariableSlotEnabled",
                "chargingContext", "bluetoothContext",
                "calendarChip", "unlockPageAutoSelect",
                "unlockPageRules", "negativeSignals",
                "coldStartGrace", "seasonalReactivation",
                "freezeStartedAtEpochMilliseconds",
                "freezeUntilEpochMilliseconds", "freezeLabel",
                "tags", "notes", "smartGroups", "savedSearches",
                "providerConditionalRanking",
                "catalogAliasesEnabled", "newInstallBoostEnabled",
                "graphSearchEnabled", "queryPriorEnabled",
                "graphSurfacesEnabled",
            ),
            "gestures" to setOf("version", "mappings"),
            "searchProviders" to setOf("version", "providers"),
            "profiles" to setOf(
                "version", "activeProfileId", "profiles",
            ),
            "appearance" to setOf(
                "mode", "reduceMotion", "haptics", "iconSize",
                "iconShape", "themedIcons", "labelLines",
            ),
            "drawer" to setOf(
                "layout", "openKeyboard", "showSuggestions",
                "searchHidden",
            ),
            "categoryOrganization" to setOf(
                "version", "drawerBrowseMode",
                "pinnedMemberships", "dismissedSuggestions",
            ),
            "drawerOrganization" to setOf(
                "version", "categoryPresentation",
                "taxonomyAxis", "autoCategorizeNewApps",
                "sectionCollapseMode", "withinCategorySort",
                "categoryOrder", "gestureFilterMode",
                "excludedMemberships",
            ),
        )
    }
}
