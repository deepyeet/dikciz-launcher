package org.fossify.home.dikciz

import java.io.File
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DikcizDrawerNavigation
import org.fossify.home.dikciz.drawer.DrawerBackMode
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D30-6: freeze the 0.118.0 strict key sets. 0.119 adds
 * exactly one sibling namespace, `launcher.drawerNavigation`
 * (D30-1); every strict namespace a populated 0.119 document
 * writes stays inside the keys a 0.118 build accepts, so a
 * downgrade copies the new sibling (and the 0.118
 * `launcher.smartDefaults` stamp) verbatim instead of
 * quarantining a namespace the owner uses. The live
 * old-APK downgrade is exercised by
 * scripts/emulator-upgrade-roundtrip.sh when an old debug
 * APK is supplied; here the old reader is simulated at the
 * JSON level (read, unrelated modify, save, reload).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Schema0118DowngradeCompatTest {

    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun populatedDocumentStaysInsideFrozen0118KeySets() {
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
        // Only siblings a 0.118 build copies verbatim may
        // sit beside the frozen strict namespaces and home:
        // smartDefaults (0.118 itself), drawerNavigation
        // (the one 0.119 addition) and knownApps (the
        // known-apps filing switch, a sibling precisely so
        // the frozen drawerOrganization shape is untouched).
        assertKeySubset(
            "launcher",
            FROZEN_LAUNCHER_KEYS.keys + "home" +
                "smartDefaults" + "drawerNavigation" +
                "knownApps",
            launcher,
        )
        assertEquals(
            false,
            launcher.getJSONObject("knownApps")
                .getBoolean("autoFile"),
        )
        assertEquals(
            "layered",
            launcher.getJSONObject("drawerNavigation")
                .getString("backBehavior"),
        )
        // Ranking 6/6: notification and burst are written
        // inside the frozen frecency weights object, not as
        // new top-level frecency keys.
        val weights = launcher.getJSONObject("frecency")
            .getJSONObject("weights")
        assertEquals(0.25, weights.getDouble("notification"), 0.0)
        assertEquals(0.4, weights.getDouble("burst"), 0.0)

        val loaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertTrue(loaded.quarantinedNamespaces.isEmpty())
        assertEquals(
            DrawerBackMode.Layered,
            loaded.drawerNavigation.effectiveBackBehavior,
        )
        assertEquals(false, loaded.knownApps.autoFile)
    }

    @Test
    fun simulated0118ReadModifySaveKeepsNewSiblingsVerbatim() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.save(populated(store), context("write"))
        val file = configFile(environment)
        val before = JSONObject(file.readText())
            .getJSONObject("launcher")
        val navigationBefore =
            before.getJSONObject("drawerNavigation").toString()
        val stampBefore =
            before.getJSONObject("smartDefaults").toString()
        val knownAppsBefore =
            before.getJSONObject("knownApps").toString()

        // A 0.118 reader knows smartDefaults but not
        // drawerNavigation: it copies the unknown sibling
        // verbatim while saving an unrelated chrome edit.
        val root = JSONObject(file.readText())
        root.getJSONObject("launcher")
            .getJSONObject("chrome")
            .put("dockShowLabels", false)
        file.writeText(root.toString())

        val reloaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertTrue(reloaded.quarantinedNamespaces.isEmpty())
        assertEquals(
            DrawerBackMode.Layered,
            reloaded.drawerNavigation.effectiveBackBehavior,
        )
        assertEquals(
            DikcizSmartDefaultsStamp.State.Applied,
            DikcizSmartDefaultsMigration.stampOf(reloaded)?.state,
        )

        // A resave by the current build keeps both siblings
        // byte for byte as JSON.
        HomeConfigStore(environment)
            .save(reloaded, context("resave"))
        val after = JSONObject(file.readText())
            .getJSONObject("launcher")
        assertEquals(
            navigationBefore,
            after.getJSONObject("drawerNavigation").toString(),
        )
        assertEquals(
            stampBefore,
            after.getJSONObject("smartDefaults").toString(),
        )
        assertEquals(
            knownAppsBefore,
            after.getJSONObject("knownApps").toString(),
        )
    }

    private fun populated(store: HomeConfigStore): HomeConfiguration {
        val base = store.loadOrCreate().copy(
            chrome = DikcizChromeConfiguration(
                dockShowLabels = true,
                notificationDots = true,
            ),
            frecency = DikcizFrecencyConfiguration(
                weights = DikcizFrecencyWeights(
                    frequency = 1.2,
                    recency = 0.9,
                    foreground = 0.6,
                    search = 0.7,
                    notification = 0.25,
                    burst = 0.4,
                ),
                graphSearchEnabled = true,
                chargingContext = true,
                freezeStartedAtEpochMilliseconds = 1_700_000_000_000,
                freezeUntilEpochMilliseconds = 1_800_000_000_000,
                freezeLabel = "trip",
                hidden = listOf("com.example.hidden"),
                dontLearn = listOf("com.example.private"),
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
            knownApps = DikcizKnownAppsSettings(
                autoFile = false,
            ),
        )
        return DikcizSmartDefaultsMigration.withStamp(
            base,
            DikcizSmartDefaultsStamp(
                version = DikcizSmartDefaults.VERSION,
                state = DikcizSmartDefaultsStamp.State.Applied,
                noticePending = false,
                changes = emptyMap(),
            ),
        )
    }

    private fun assertKeySubset(
        namespace: String,
        allowed: Set<String>,
        document: JSONObject,
    ) {
        val unknown = document.keys().asSequence()
            .filter { it !in allowed }.toList()
        assertEquals(
            "$namespace keys a 0.118 build would not take",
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
         * 0.118 document writes, with the exact key set its
         * 0.118 codec accepts (identical to the 0.117 set:
         * 0.118 added only the smartDefaults sibling).
         * Adding a key here is a downgrade decision, not a
         * test fix.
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
