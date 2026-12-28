package org.fossify.home.dikciz

import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PL-7 IC-2: Every configuration key across HomeConfiguration and its nested
 * config classes MUST either:
 *  1. Be backed by a rendered SettingsRegistry row (directly via row.configKey
 *     or via [EXTRA_ROW_BACKED_KEYS] whose owning row is verified rendered), OR
 *  2. Carry an explicit non-blank written reason in
 *     `config-key-coverage-v1.json`.
 *
 * Adding a new field to any config data class without adding a settings row OR
 * a written reason fails this test immediately.
 */
class SettingsConfigKeyCoverageTest {

    private fun reflectDataClassFieldNames(clazz: Class<*>): List<String> {
        val ctorCount = clazz.declaredConstructors
            .filterNot { it.isSynthetic }
            .maxOfOrNull { it.parameterCount }
            ?: error("No constructor found on ${clazz.name}")
        // Kotlin data classes emit component1()..componentN() matching the
        // primary constructor parameters in order; declaredFields match in
        // declaration order before static/companion fields.
        val instanceFields = clazz.declaredFields
            .filterNot { java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .filterNot { it.isSynthetic }
            .filterNot { it.name.endsWith("\$delegate") }
            .map { it.name }
            .take(ctorCount)
        assertTrue(
            "Expected $ctorCount constructor fields on ${clazz.simpleName}, got $instanceFields",
            instanceFields.size == ctorCount,
        )
        return instanceFields
    }

    private fun enumerateAllConfigKeys(): Set<String> {
        val keys = linkedSetOf<String>()
        val nested = mapOf<String, Class<*>>(
            "limits" to DikcizLimits::class.java,
            "logging" to DikcizLoggingConfiguration::class.java,
            "nativeGrid" to DikcizNativeGrid::class.java,
            "chrome" to DikcizChromeConfiguration::class.java,
            "frecency" to DikcizFrecencyConfiguration::class.java,
            "searchProviders" to DikcizSearchProvidersConfiguration::class.java,
            "profiles" to DikcizProfilesConfiguration::class.java,
            "categories" to DikcizCategoriesConfiguration::class.java,
            "appearance" to DikcizAppearanceConfiguration::class.java,
            "drawer" to DikcizDrawerConfiguration::class.java,
            "categoryOrganization" to DikcizCategoryOrganization::class.java,
            "drawerOrganization" to DikcizDrawerOrganization::class.java,
        )
        reflectDataClassFieldNames(HomeConfiguration::class.java).forEach { field ->
            when {
                field == "gestures" -> {
                    DikcizGesture.entries.forEach { gesture ->
                        keys += "gestures.${gesture.persistedValue}"
                    }
                }
                field in nested -> {
                    reflectDataClassFieldNames(nested.getValue(field)).forEach { child ->
                        keys += "$field.$child"
                    }
                }
                else -> keys += field
            }
        }
        return keys
    }

    private fun loadAllowlist(): Map<String, String> {
        val stream = javaClass.getResourceAsStream("/config-key-coverage-v1.json")
            ?: error("config-key-coverage-v1.json missing from test resources")
        val json = JSONObject(stream.bufferedReader().use { it.readText() })
        return json.keys().asSequence().associateWith { json.getString(it) }
    }

    private fun rowBackedKeys(): Map<String, String> {
        val renderedIds = SettingsRegistry.rows
            .filter { it.rendered }
            .map { it.id }
            .toSet()
        val result = linkedMapOf<String, String>()
        // Direct configKey declarations on rendered rows.
        SettingsRegistry.rows
            .filter { it.rendered && it.configKey != null }
            .forEach { row ->
                val key = row.configKey!!
                if (key == "limits") {
                    reflectDataClassFieldNames(DikcizLimits::class.java).forEach { f ->
                        result["limits.$f"] = row.id
                    }
                } else {
                    result[key] = row.id
                }
            }
        // Multi-key / dialog-backed rendered rows (each owning row MUST be rendered).
        EXTRA_ROW_BACKED_KEYS.forEach { (configKey, rowId) ->
            assertTrue(
                "Owning row $rowId for $configKey is not a rendered SettingsRegistry row",
                rowId in renderedIds,
            )
            result[configKey] = rowId
        }
        return result
    }

    @Test
    fun everyConfigKeyHasRenderedSettingsRowOrWrittenReason() {
        val allKeys = enumerateAllConfigKeys()
        val backed = rowBackedKeys()
        val allowlist = loadAllowlist()

        val uncovered = allKeys.filter { it !in backed && it !in allowlist }.sorted()
        assertTrue(
            "Config keys missing both a rendered settings row and a written reason in " +
                "config-key-coverage-v1.json: $uncovered",
            uncovered.isEmpty(),
        )

        val staleAllowlist = allowlist.keys.filter { it !in allKeys }.sorted()
        assertTrue(
            "Stale keys in config-key-coverage-v1.json that no longer exist in config: $staleAllowlist",
            staleAllowlist.isEmpty(),
        )

        val duplicated = allowlist.keys.filter { it in backed }.sorted()
        assertTrue(
            "Keys listed in config-key-coverage-v1.json that already have a settings row: $duplicated",
            duplicated.isEmpty(),
        )

        val blankReasons = allowlist.filterValues { it.trim().length < 10 }.keys.sorted()
        assertTrue(
            "Allowlist entries must carry a real written reason (>=10 chars): $blankReasons",
            blankReasons.isEmpty(),
        )
    }

    companion object {
        /**
         * Keys owned by rendered rows whose configKey field is null or maps a
         * sibling field on the same sheet/screen (every target rowId is asserted
         * to be rendered in SettingsRegistry).
         */
        private val EXTRA_ROW_BACKED_KEYS = mapOf(
            "selectedThemeID" to "settings:themes",
            "homePageID" to "settings:home-return",
            "styleDefaults" to "settings:appearance:widget",
            "pages" to "settings:item:pages",
            "nativeGrid.columns" to "settings:item:grid",
            "nativeGrid.rows" to "settings:item:grid",
            "nativeGrid.gapDP" to "settings:item:grid",
            "nativeGrid.outerPaddingDP" to "settings:item:grid",
            "logging.level" to "settings:logging",
            "logging.retentionDays" to "settings:logging",
            "logging.maxTotalBytes" to "settings:logging",
            "chrome.dockMode" to "settings:dock-mode",
            "appearance.mode" to "settings:item:appearance-mode",
            "appearance.iconSize" to "settings:item:icon-size",
            "appearance.iconShape" to "settings:item:icon-shape",
            "appearance.labelLines" to "settings:item:label-lines",
            "frecency.hidden" to "settings:hidden-apps",
            "frecency.archived" to "settings:archived-apps",
            "frecency.pins" to "settings:item:learned-pinned",
            "frecency.demotions" to "settings:item:learned-demoted",
            "frecency.dontLearn" to "settings:item:learned-not-learned",
            "profiles.profiles" to "settings:item:profiles",
        )
    }
}
