package org.fossify.home.dikciz

import org.fossify.home.dikciz.drawer.DikcizDrawerCodec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Settings and MCP parity (D29-12). `settings-mcp-parity-v1.json`
 * classifies every SettingsRegistry row and every patchable key.
 * The check runs both ways: a row, configuration leaf, patch field
 * or writing command the table does not know fails, and so does a
 * table entry that names something the product no longer has.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsMcpParityTest {

    private data class Product(
        val rows: Map<String, String?>,
        val leaves: Set<String>,
        /** Command type to the patch fields its production parser takes. */
        val fields: Map<String, Set<String>>,
        val commands: Map<String, Set<String>>,
    )

    private fun table(): JSONObject {
        val stream = javaClass.getResourceAsStream("/settings-mcp-parity-v1.json")
            ?: error("settings-mcp-parity-v1.json missing from test resources")
        return JSONObject(stream.bufferedReader().use { it.readText() })
    }

    private fun JSONObject.entries(section: String): Map<String, JSONObject> {
        val document = getJSONObject(section)
        return document.keys().asSequence()
            .associateWith { document.getJSONObject(it) }
    }

    private fun JSONObject.strings(name: String): List<String> {
        val array = optJSONArray(name) ?: return emptyList()
        return (0 until array.length()).map { array.getString(it) }
    }

    /** Catalogue command type to its input schema property names. */
    private fun catalogue(): Map<String, Set<String>> {
        val tools = DikcizMcpControlPlane.toolCatalogue().getJSONArray("tools")
        return (0 until tools.length()).associate { index ->
            val tool = tools.getJSONObject(index)
            val command = tool.getJSONObject("_meta")
                .getJSONObject("frecency").getString("command")
            val properties = tool.getJSONObject("inputSchema")
                .optJSONObject("properties") ?: JSONObject()
            command to properties.keys().asSequence().toSet()
        }
    }

    private fun product(): Product {
        val commands = catalogue()
        val fields = linkedMapOf<String, Set<String>>(
            "frecencyUpdate" to DikcizFrecencyCodec.PATCH_KEYS,
            "gesturesUpdate" to DikcizGesturesCodec.PATCH_KEYS,
            "searchProvidersUpdate" to DikcizSearchProvidersCodec.PATCH_KEYS,
            "profilesUpdate" to DikcizProfilesCodec.PATCH_KEYS,
            "loggingSet" to DikcizSettingsCommands.LOGGING_KEYS,
            "limitsSet" to DikcizSettingsCommands.LIMIT_CAPS.keys,
            "appearanceSet" to (
                DikcizAppearanceCodec.KEYS.map { "mode.$it" } +
                    DikcizDrawerCodec.KEYS.map { "drawer.$it" } +
                    DikcizDrawerLayoutKeys.KEYS.map { "drawer.organization.$it" } +
                    // themeFile is refused, so it is not a field.
                    listOf("widgetDefault", "background")
                ).toSet() - setOf("mode.version", "drawer.version"),
            "privilegedUpdate" to DikcizSettingsPolicy.PRIVILEGED_PATCH_KEYS,
            "bridgesUpdate" to (
                DikcizSettingsPolicy.BRIDGE_SECTION_KEYS.flatMap { (section, keys) ->
                    keys.map { "$section.$it" }
                } + listOf("reset", "reaffirmHolders")
                ).toSet(),
            "dataSurfaceUpdate" to DikcizSettingsPolicy.DATA_SURFACE_PATCH_KEYS,
        )
        // Flat commands: the input schema is the production surface.
        listOf(
            "chromeSet", "gridSet", "themeApply", "controlPortsSet",
            "tsnetSet", "listenerKeepaliveSet", "policyUpdate",
        ).forEach { command ->
            fields[command] = commands.getValue(command) - SCHEMA_CONTROL_FIELDS
        }
        return Product(
            rows = SettingsRegistry.rows.associate { it.id to it.configKey },
            leaves = ConfigKeyEnumeration.allKeys(),
            fields = fields,
            commands = commands,
        )
    }

    private fun violations(table: JSONObject, product: Product): List<String> {
        val rows = table.entries("rows")
        val keys = table.entries("keys")
        val found = mutableListOf<String>()

        (product.rows.keys - rows.keys).forEach { found += "row not in table: $it" }
        (rows.keys - product.rows.keys).forEach { found += "table row not in Settings: $it" }

        product.rows.forEach { (id, configKey) ->
            val entry = rows[id] ?: return@forEach
            if (configKey == null) return@forEach
            val expected = if (configKey == "limits") {
                product.leaves.filter { it.startsWith("limits.") }
            } else {
                listOf(configKey)
            }
            val missing = expected - entry.strings("keys").toSet()
            if (missing.isNotEmpty()) found += "row $id does not list $missing"
            if (entry.getString("kind") == "mcpOnly") {
                found += "row $id has a Settings place but is mcpOnly"
            }
        }
        rows.forEach { (id, entry) ->
            entry.strings("keys").filter { it !in keys }
                .forEach { found += "row $id names unknown key $it" }
        }

        (product.leaves - keys.keys).forEach { found += "config leaf not in table: $it" }
        keys.forEach { (name, entry) ->
            val command = entry.optString("command")
            val field = entry.optString("field")
            if (command.isNotEmpty() && field.isNotEmpty() &&
                field !in product.fields[command].orEmpty()
            ) {
                found += "key $name names no such field: $command $field"
            }
            if (name !in product.leaves && field.isEmpty() && name !in OUTSIDE_CONFIG_KEYS) {
                found += "key $name is neither a config leaf nor a patch field"
            }
        }

        val claimed = keys.values
            .map { it.optString("command") to it.optString("field") }
            .toSet()
        product.fields.forEach { (command, names) ->
            names.filter { command to it !in claimed }
                .forEach { found += "patch field not in table: $command $it" }
        }

        val named = (rows.values + keys.values).flatMap { entry ->
            listOf(entry.optString("command")) + entry.strings("also")
        }.filter { it.isNotEmpty() }.toSet()
        (named - product.commands.keys).forEach { found += "table names unknown command $it" }
        product.commands.keys
            .filter { command -> WRITING_SUFFIXES.any { command.endsWith(it) } }
            .filter { it !in named }
            .forEach { found += "writing command not in table: $it" }

        (rows + keys).forEach { (name, entry) ->
            val kind = entry.optString("kind")
            if (kind !in KINDS) found += "$name has unknown kind $kind"
            if (kind in REASON_KINDS && entry.optString("reason").trim().length < 10) {
                found += "$name ($kind) has no written reason"
            }
        }
        keys.forEach { (name, entry) ->
            val kind = entry.optString("kind")
            val command = entry.optString("command")
            if (kind in setOf("command", "config", "mcpOnly") && command.isEmpty()) {
                found += "key $name ($kind) names no command"
            }
            if (kind == "config" && command != "configReplace") {
                found += "key $name is config but not through configReplace"
            }
            if (kind == "phoneOnly") {
                val page = entry.optString("page")
                if (!page.startsWith("Frecency ")) found += "key $name names no page"
                if (command.isNotEmpty() &&
                    page != DikcizSettingsPolicy.phoneOnlyPage(command)
                ) {
                    found += "key $name page differs from the $command refusal"
                }
            }
        }
        return found
    }

    private fun Map<String, JSONObject>.ofKind(
        kind: String,
        pending: String = "",
    ): Set<String> = filterValues {
        it.getString("kind") == kind && it.optString("pending") == pending
    }.keys

    @Test
    fun tableAndProductAgreeBothWays() {
        assertEquals(emptyList<String>(), violations(table(), product()).sorted())
    }

    @Test
    fun productGrowthAndStaleTableEntriesBothFail() {
        val product = product()
        fun failsWith(expected: String, changed: Product = product, edit: (JSONObject) -> Unit = {}) {
            val table = table().also(edit)
            val found = violations(table, changed)
            assertTrue("expected '$expected' in $found", found.any { expected in it })
        }
        failsWith(
            "row not in table: settings:item:new",
            product.copy(rows = product.rows + ("settings:item:new" to null)),
        )
        failsWith("table row not in Settings: settings:item:gone") {
            it.getJSONObject("rows")
                .put("settings:item:gone", JSONObject().put("kind", "info"))
        }
        failsWith(
            "config leaf not in table: drawer.newLeaf",
            product.copy(leaves = product.leaves + "drawer.newLeaf"),
        )
        failsWith("key drawer.gone is neither") {
            it.getJSONObject("keys").put(
                "drawer.gone",
                JSONObject().put("kind", "command").put("command", "appearanceSet"),
            )
        }
        val grown = product.fields.getValue("appearanceSet") + "drawer.organization.taxonomyAxis"
        failsWith(
            "patch field not in table: appearanceSet drawer.organization.taxonomyAxis",
            product.copy(fields = product.fields + ("appearanceSet" to grown)),
        )
        failsWith(
            "names no such field: appearanceSet drawer.organization.categoryOrder",
            product.copy(
                fields = product.fields + (
                    "appearanceSet" to product.fields.getValue("appearanceSet") -
                        "drawer.organization.categoryOrder"
                    ),
            ),
        )
        failsWith(
            "writing command not in table: newThingSet",
            product.copy(commands = product.commands + ("newThingSet" to emptySet())),
        )
        failsWith("table names unknown command removedSet") {
            it.getJSONObject("keys").getJSONObject("appNames").put("command", "removedSet")
        }
        failsWith("has no written reason") {
            it.getJSONObject("keys").getJSONObject("powerMode").remove("reason")
        }
    }

    /**
     * The exceptions the plan accepts, spelled out: moving a key
     * out of MCP reach, or into it, has to be edited here too.
     */
    @Test
    fun knownExceptionsAreExactlyThese() {
        val table = table()
        val keys = table.entries("keys")
        assertEquals(
            setOf(
                "drawerOrganization.taxonomyAxis",
                "drawerOrganization.autoCategorizeNewApps",
                "categoryOrganization.dismissedSuggestions",
                "appNames",
            ),
            keys.ofKind("config"),
        )
        assertEquals(PHONE_ONLY_KEYS, keys.ofKind("phoneOnly"))
        assertEquals(PHONE_ONLY_ROWS, table.entries("rows").ofKind("phoneOnly"))
        assertEquals(MCP_ONLY_KEYS, keys.ofKind("mcpOnly"))
        assertEquals(
            PENDING_RANKING_PAGE.map { "frecency.$it" }.toSet(),
            keys.ofKind("mcpOnly", "D29-13"),
        )
        assertEquals(
            PENDING_APP_RULES_PAGE.map { "frecency.$it" }.toSet(),
            keys.ofKind("mcpOnly", "D29-14"),
        )
    }

    private companion object {
        val KINDS = setOf("command", "config", "phoneOnly", "androidUi", "info", "mcpOnly")
        val REASON_KINDS = setOf("phoneOnly", "androidUi", "info", "mcpOnly")
        val WRITING_SUFFIXES = listOf("Set", "Update", "Apply", "Configure", "Enable", "Disable")
        val SCHEMA_CONTROL_FIELDS = setOf(
            "_ack", "_fields", "autoRequestPermissions", "discardQuarantined",
            "expectedConfigRevision", "expectedRevision",
        )
        val PHONE_ONLY_KEYS = setOf(
            "privileged.accessibility",
            "privileged.notification",
            "privileged.shizuku",
            "privileged.reaffirmHolders",
            "privileged.reset",
            "bridges.termux.enabled",
            "bridges.tasker.enabled",
            "bridges.muse.enabled",
            "bridges.share.enabled",
            "bridges.tasker.writeEnabled",
            "bridges.tasker.writePrefix",
            "bridges.reaffirmHolders",
            "bridges.reset",
            "dataSurface.enrolments",
            "dataSurface.widgetConsents",
            "dataSurface.reset",
            "dataSurface.fileIndexEnablement",
            "controlPorts.listenAddress",
            "tsnet.authKey",
            "tsnet.enrolment",
            "remoteAuth.password",
            "policy.confirmation",
            "root.gate",
            "powerMode",
            "smartDefaults.notice",
            "refile.taxonomySwitch",
            "learned.reset",
        )
        val PHONE_ONLY_ROWS = setOf(
            "settings:item:reset-learned",
            "settings:item:category-taxonomy",
            "settings:item:power-mode",
            "settings:item:root-access",
            "settings:item:termux",
            "settings:automation:stop-all",
        )
        val MCP_ONLY_KEYS = setOf(
            "frecency.unlockPageRules",
            "searchProviders.customActions",
            "searchProviders.fileRoots",
            "searchProviders.webSearchUrlTemplate",
            "profiles.profiles",
            "profiles.delete",
            "profiles.saveCurrentAs",
            "dataSurface.sensorTriggers",
            "analytics.explain",
            "analytics.usage",
            "audit.retention",
            "eventJournal.retention",
            "policy.document",
        )
        val PENDING_RANKING_PAGE = setOf(
            "preset", "weights", "halfLifeDays", "windowDays", "hysteresisMargin",
            "churnBudgetPerDay", "freezeStartedAtEpochMilliseconds",
            "freezeUntilEpochMilliseconds", "freezeLabel",
        )
        val PENDING_APP_RULES_PAGE = setOf(
            "tempPins", "boosts", "exclusions", "aliases", "tags", "notes",
            "smartGroups", "savedSearches",
        )

        /** Owner state and tools with neither a config leaf nor a patch field. */
        val OUTSIDE_CONFIG_KEYS = setOf(
            "dataSurface.fileIndexEnablement",
            "controlPorts.listenAddress",
            "tsnet.authKey",
            "tsnet.enrolment",
            "remoteAuth.password",
            "remoteAuth.paused",
            "policy.emergencyDisabled",
            "policy.document",
            "policy.confirmation",
            "root.gate",
            "powerMode",
            "smartDefaults.notice",
            "refile.taxonomySwitch",
            "learned.reset",
            "analytics.explain",
            "analytics.usage",
            "audit.retention",
            "eventJournal.retention",
            "device.doNotDisturb",
            "undo.history",
        )
    }
}
