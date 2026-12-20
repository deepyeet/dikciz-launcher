package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject

/**
 * Intent catalogue (design §4.4): read-only discovery of exported
 * activities, deep-link intent filters and launcher shortcuts, as MCP
 * data. This is discoverability, not new power: launching an arbitrary
 * exported activity with typed extras stays behind the separate
 * intent authority, and `apps.launch` keeps meaning launchable entry
 * plus shortcuts only. Nothing here executes an intent.
 *
 * Package visibility is honest: without QUERY_ALL_PACKAGES (not
 * declared, and not added for this) Android filters what
 * PackageManager returns; `visibility` in the result says so instead
 * of claiming a complete device inventory.
 */
internal object DikcizIntentCatalogue {
    const val TYPE = "intentCatalogue"

    private const val MAXIMUM_PACKAGES = 200
    private const val MAXIMUM_ENTRIES = 500
    private const val MAXIMUM_FILTERS_PER_ACTIVITY = 8
    private const val MAXIMUM_VALUES_PER_FILTER = 16

    val KINDS = setOf("exportedActivities", "deepLinks", "shortcuts")

    fun validate(request: JSONObject) {
        val kind = request.optString("kind", "exportedActivities")
        if (kind !in KINDS) {
            DikcizNativeCommands.invalid(
                "kind must be exportedActivities, deepLinks or shortcuts",
            )
        }
        if (request.has("packageName") &&
            !Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
                .matches(request.getString("packageName"))
        ) {
            DikcizNativeCommands.invalid("packageName is not a package name")
        }
    }

    fun execute(context: Context, request: JSONObject): JSONObject {
        validate(request)
        val kind = request.optString("kind", "exportedActivities")
        val packageName = request.optString("packageName").takeIf { it.isNotEmpty() }
        val query = request.optString("query").lowercase()
        val entries = when (kind) {
            "shortcuts" -> shortcuts(context, packageName)
            else -> activities(context, packageName, deepLinksOnly = kind == "deepLinks")
        }.filter { entry ->
            // Hidden apps leave discovery too: exported activities,
            // deep links and shortcuts would name the package.
            entry.optString("packageName") !in
                DikcizHiddenApps.visibleTo(
                    context, DikcizActorContext.current(),
                )
        }.filter { entry ->
            query.isEmpty() || entry.toString().lowercase().contains(query)
        }
        val page = DikcizNativeCommands.page(entries, request)
        return page.put("kind", kind)
            .put("entryCount", entries.size)
            .put(
                "visibility",
                "packageManagerFiltered: no QUERY_ALL_PACKAGES in this build; " +
                    "absent packages may be invisible rather than uninstalled",
            )
            .put("launchAuthority", "none: catalogue is read-only discovery")
    }

    private fun activities(
        context: Context,
        packageName: String?,
        deepLinksOnly: Boolean,
    ): List<JSONObject> {
        val manager = context.packageManager
        val flags = PackageManager.GET_ACTIVITIES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                PackageManager.MATCH_DISABLED_COMPONENTS
            } else {
                0
            }
        val packages = try {
            if (packageName != null) {
                listOf(manager.getPackageInfo(packageName, flags))
            } else {
                @Suppress("DEPRECATION")
                manager.getInstalledPackages(flags).take(MAXIMUM_PACKAGES * 4)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            DikcizNativeCommands.failure(
                DikcizNativeCommands.ERROR_NOT_FOUND,
                "Package not found or not visible to Frecency",
            )
        }
        val probes = probes(manager)
        val result = mutableListOf<JSONObject>()
        var packageCount = 0
        for (info in packages) {
            if (packageCount >= MAXIMUM_PACKAGES || result.size >= MAXIMUM_ENTRIES) break
            val activities = info.activities ?: continue
            var counted = false
            for (activity in activities) {
                if (result.size >= MAXIMUM_ENTRIES) break
                if (!activity.exported) continue
                val filters = intentFilters(probes, activity)
                val deepLinks = filters.filter { it.optBoolean("browsable") }
                if (deepLinksOnly && deepLinks.isEmpty()) continue
                if (!counted) {
                    packageCount++
                    counted = true
                }
                result += JSONObject()
                    .put("packageName", activity.packageName)
                    .put(
                        "component",
                        ComponentName(activity.packageName, activity.name)
                            .flattenToString(),
                    )
                    .put("label", activity.loadLabel(manager).toString().take(120))
                    .put("exported", true)
                    .put("enabled", activity.enabled)
                    .put(
                        "permission",
                        activity.permission ?: JSONObject.NULL,
                    )
                    .put("launchable", isLaunchable(manager, activity))
                    .put(
                        "intentFilters",
                        JSONArray(if (deepLinksOnly) deepLinks else filters),
                    )
            }
        }
        return result.sortedWith(
            compareBy<JSONObject> { it.optString("packageName") }
                .thenBy { it.optString("component") },
        )
    }

    private fun isLaunchable(manager: PackageManager, activity: ActivityInfo): Boolean {
        val launch = manager.getLaunchIntentForPackage(activity.packageName)
        return launch?.component?.className == activity.name
    }

    /**
     * Intent filters are not exposed per-activity by PackageManager.
     * The catalogue therefore runs bounded resolution probes (no
     * explicit component, so Android filter matching decides) and
     * reports which exported activities each probe actually resolves
     * to. Host-specific app-link filters do not match the generic
     * https probe and are reported absent, never guessed; the result
     * `visibility` note covers this limit.
     */
    private data class Probe(
        val intent: Intent,
        val components: Set<String>,
    )

    private fun probes(manager: PackageManager): List<Probe> {
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            Intent(Intent.ACTION_VIEW).addCategory(Intent.CATEGORY_BROWSABLE)
                .addCategory(Intent.CATEGORY_DEFAULT)
                .setData(android.net.Uri.parse("https://example.invalid/")),
            Intent(Intent.ACTION_VIEW).addCategory(Intent.CATEGORY_BROWSABLE)
                .addCategory(Intent.CATEGORY_DEFAULT)
                .setData(android.net.Uri.parse("http://example.invalid/")),
            Intent(Intent.ACTION_SEND).addCategory(Intent.CATEGORY_DEFAULT)
                .setType("text/plain"),
            Intent(Intent.ACTION_VIEW).addCategory(Intent.CATEGORY_DEFAULT),
        )
        return intents.map { intent ->
            val resolved = try {
                @Suppress("DEPRECATION")
                manager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            } catch (_: RuntimeException) {
                emptyList()
            }
            Probe(
                intent,
                resolved.map {
                    ComponentName(it.activityInfo.packageName, it.activityInfo.name)
                        .flattenToString()
                }.toSet(),
            )
        }
    }

    private fun intentFilters(
        probes: List<Probe>,
        activity: ActivityInfo,
    ): List<JSONObject> {
        val component = ComponentName(activity.packageName, activity.name)
            .flattenToString()
        val filters = mutableListOf<JSONObject>()
        for (probe in probes) {
            if (filters.size >= MAXIMUM_FILTERS_PER_ACTIVITY) break
            if (component !in probe.components) continue
            val categories = JSONArray()
            probe.intent.categories?.take(MAXIMUM_VALUES_PER_FILTER)
                ?.forEach(categories::put)
            filters += JSONObject()
                .put("action", probe.intent.action ?: JSONObject.NULL)
                .put("categories", categories)
                .put("scheme", probe.intent.data?.scheme ?: JSONObject.NULL)
                .put("mimeType", probe.intent.type ?: JSONObject.NULL)
                .put(
                    "browsable",
                    probe.intent.hasCategory(Intent.CATEGORY_BROWSABLE),
                )
                .put("probe", true)
        }
        return filters
    }

    private fun shortcuts(context: Context, packageName: String?): List<JSONObject> {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
            ?: return emptyList()
        if (!launcherApps.hasShortcutHostPermission()) {
            return listOf(
                JSONObject().put("available", false)
                    .put("reason", "shortcut_host_permission_required")
                    .put(
                        "detail",
                        "Frecency is not the default launcher, so Android " +
                            "does not expose other apps shortcuts to it",
                    ),
            )
        }
        val query = LauncherApps.ShortcutQuery()
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
            )
        if (packageName != null) query.setPackage(packageName)
        val shortcuts = try {
            launcherApps.getShortcuts(query, Process.myUserHandle()).orEmpty()
        } catch (_: RuntimeException) {
            emptyList()
        }
        return shortcuts.take(MAXIMUM_ENTRIES).map { shortcut ->
            JSONObject()
                .put("packageName", shortcut.`package`)
                .put("shortcutId", shortcut.id)
                .put(
                    "shortLabel",
                    shortcut.shortLabel?.toString()?.take(120) ?: JSONObject.NULL,
                )
                .put(
                    "longLabel",
                    shortcut.longLabel?.toString()?.take(200) ?: JSONObject.NULL,
                )
                .put("enabled", shortcut.isEnabled)
                .put("dynamic", shortcut.isDynamic)
                .put("manifest", shortcut.isDeclaredInManifest)
                .put("pinned", shortcut.isPinned)
                .put(
                    "activity",
                    shortcut.activity?.flattenToString() ?: JSONObject.NULL,
                )
                .put("rank", shortcut.rank)
        }.sortedWith(
            compareBy<JSONObject> { it.optString("packageName") }
                .thenBy { it.optInt("rank") },
        )
    }

    private fun text(maximum: Int) =
        JSONObject().put("type", "string").put("maxLength", maximum)

    private fun integer(minimum: Int, maximum: Int, default: Int? = null) =
        JSONObject().put("type", "integer").put("minimum", minimum)
            .put("maximum", maximum).apply { default?.let { put("default", it) } }

    val DEFINITION = DikcizNativeCommands.Definition(
        TYPE, "frecency_intent_catalogue",
        "Read-only intent catalogue as data: exported activities, deep-link " +
            "intent filters (bounded resolution probes) or launcher shortcuts, " +
            "optionally for one packageName, with query filter and paging. " +
            "Discovery only; launching arbitrary exported activities is not " +
            "granted by this tool. Package visibility is PackageManager-filtered " +
            "(no QUERY_ALL_PACKAGES). Explicit command.intentCatalogue grant or " +
            "apps.read.v2 only; apps.read is unchanged.",
        mapOf(
            "kind" to text(32).put(
                "description",
                "exportedActivities (default), deepLinks or shortcuts.",
            ),
            "packageName" to text(255),
            "query" to text(128),
            "limit" to integer(
                1, DikcizNativeCommands.MAXIMUM_LIMIT,
                DikcizNativeCommands.DEFAULT_LIMIT,
            ),
            "offset" to integer(0, DikcizNativeCommands.MAXIMUM_OFFSET, 0),
        ),
        readOnly = true,
    )
}
