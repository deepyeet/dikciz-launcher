package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Activation pins (design R2/R6).
 *
 * Placed or subscribed content is a unit: a script with its policy,
 * subscriptions and enabled flags (visual rules add their rule
 * definition), an HTML widget's html/css/js and subscriptions, a
 * script-dashboard widget, a custom app bundle. The pin is a hash of the
 * whole unit stored in private `filesDir/control/activation-pins.json`,
 * excluded from backup/sync/undo. Any component change deactivates the
 * unit until an owner-actor save re-activates it; content is preserved,
 * never deleted.
 *
 * Grandfathering is bundled-only: HTML widgets whose source still equals
 * an APK-shipped widget-library package, and the inert script-dashboard
 * widget (no bound script or fields in the model), stay active. Owner
 * scripts, rules, widgets and custom apps are inactive after the T1a
 * upgrade until one owner re-activation save. A downgrade ignores pins
 * (residual risk, documented); re-upgrade pins still match unchanged
 * units, and units changed while downgraded are inactive.
 */
internal object DikcizActivationPins {
    private const val FILE_NAME = "activation-pins.json"
    // Mirrors DikcizHtmlWidgetLibrary's seeded packages; the grant/manifest
    // snapshot tests pin this list against the assets tree.
    private val BUNDLED_PACKAGE_IDS = listOf(
        "app-launcher", "home-dashboard", "most-used-apps", "command-deck",
        "quick-apps", "quick-note", "brightness", "lock-screen",
    )
    private const val VERSION = 1

    fun scriptKey(scriptId: String) = "script:$scriptId"
    fun widgetKey(widgetId: String) = "widget:$widgetId"
    fun customAppKey(appId: String) = "customApp:$appId"

    fun scriptHash(configuration: HomeConfiguration, scriptId: String): String? {
        val script = configuration.scripts.firstOrNull { it.id == scriptId } ?: return null
        val automation = configuration.automation.scripts.firstOrNull { it.scriptID == scriptId }
        val policy = automation?.let { configuration.automation.policy(it.policyID) }
        val rule = configuration.rootNamespaces.optJSONObject("automationRules")?.optJSONObject(scriptId)
        val unit = JSONObject()
            .put("source", script.source)
            .put("language", script.language.persistedValue)
            .put("apiVersion", script.apiVersion)
            .put("scriptEnabled", script.enabled)
            .put("automationEnabled", automation?.enabled ?: false)
            .put("policy", policy?.let {
                JSONObject()
                    .put("id", it.id)
                    .put("enabled", it.enabled)
                    .put("capabilities", JSONArray(it.capabilities.map { cap -> cap.persistedValue }.sorted()))
                    .put("actions", JSONArray(it.actions.map { cap -> cap.persistedValue }.sorted()))
                    .put("mediaSessionPackages", JSONArray(it.mediaSessionPackages.sorted()))
                    .put("notificationActionPackages", JSONArray(it.notificationActionPackages.sorted()))
            } ?: JSONObject.NULL)
            .put("subscriptions", JSONArray(automation?.subscriptions.orEmpty().map(::subscriptionJson)))
            .put("rule", rule ?: JSONObject.NULL)
        return hash(unit)
    }

    fun widgetHash(widget: HomeWidget): String? = when (widget) {
        is HtmlHomeWidget -> hash(
            JSONObject()
                .put("html", widget.html)
                .put("css", widget.css)
                .put("javascript", widget.javascript)
                .put("enabled", widget.enabled)
                .put("subscriptions", JSONArray(widget.eventSubscriptions.map(::subscriptionJson))),
        )
        is ScriptDashboardHomeWidget -> hash(
            JSONObject().put("dashboard", widget.id).put("enabled", widget.enabled),
        )
        else -> null
    }

    fun customAppHash(app: DikcizCustomApp): String = hash(
        JSONObject()
            .put("manifest", app.manifest)
            .put("html", app.html)
            .put("css", app.css)
            .put("javascript", app.javascript)
            .put("source", app.source),
    )

    private fun subscriptionJson(subscription: DikcizAutomationSubscription): JSONObject = JSONObject()
        .put("event", subscription.event.persistedValue)
        .put("minimumIntervalMilliseconds", subscription.minimumIntervalMilliseconds)
        .put("coalescingKey", subscription.coalescingKey ?: JSONObject.NULL)
        .put("packageNames", JSONArray(subscription.packageNames.sorted()))
        .put("sensorTypes", JSONArray(subscription.sensorTypes.sorted()))
        .put("samplingPeriodMicroseconds", subscription.samplingPeriodMicroseconds ?: JSONObject.NULL)
        .put("alarmIntervalMilliseconds", subscription.alarmIntervalMilliseconds ?: JSONObject.NULL)
        .put("locationPrecision", subscription.locationPrecision?.persistedValue ?: JSONObject.NULL)
        .put("healthRefreshIntervalMilliseconds", subscription.healthRefreshIntervalMilliseconds ?: JSONObject.NULL)
        .put("customEventName", subscription.customEventName ?: JSONObject.NULL)

    /** Canonical JSON: object keys sorted recursively, then SHA-256. */
    fun hash(unit: JSONObject): String {
        val canonical = canonical(unit).toString()
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun canonical(value: Any?): Any? = when (value) {
        is JSONObject -> JSONObject().apply {
            value.keys().asSequence().sorted().forEach { key -> put(key, canonical(value.get(key))) }
        }
        is JSONArray -> JSONArray((0 until value.length()).map { canonical(value.get(it)) })
        else -> value
    }

    private fun storeFile(context: Context) = File(context.filesDir, "control/$FILE_NAME")

    @Synchronized
    fun pins(context: Context): Map<String, String> {
        val file = storeFile(context)
        if (!file.exists() && !File(file.path + ".bak").exists()) return emptyMap()
        return try {
            val document = JSONObject(
                AtomicFile(file).openRead().use { it.readBytes().toString(StandardCharsets.UTF_8) },
            )
            require(document.opt("version") == VERSION)
            val pins = document.getJSONObject("pins")
            pins.keys().asSequence().associateWith { pins.getString(it) }
        } catch (_: Exception) {
            // Corrupt pin storage fails closed: owner content inactive,
            // bundled content still grandfathered.
            emptyMap()
        }
    }

    @Synchronized
    fun activate(context: Context, units: Map<String, String>) {
        val merged = pins(context) + units
        val file = storeFile(context)
        val parent = file.parentFile ?: return
        if (!parent.exists() && !parent.mkdirs()) return
        val document = JSONObject().put("version", VERSION)
            .put("pins", JSONObject(merged as Map<*, *>))
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        try {
            output = atomicFile.startWrite()
            output.write(document.toString(2).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
        } catch (_: Exception) {
            output?.let(atomicFile::failWrite)
        }
    }

    /** All pinnable units in a configuration, for an owner-actor save. */
    fun configurationUnits(configuration: HomeConfiguration): Map<String, String> {
        val units = mutableMapOf<String, String>()
        for (script in configuration.scripts) {
            scriptHash(configuration, script.id)?.let { units[scriptKey(script.id)] = it }
        }
        for (page in configuration.pages) {
            for (widget in page.widgets) {
                widgetHash(widget)?.let { units[widgetKey(widget.id)] = it }
            }
        }
        return units
    }

    fun isScriptActive(context: Context, configuration: HomeConfiguration, scriptId: String): Boolean {
        val hash = scriptHash(configuration, scriptId) ?: return false
        return pins(context)[scriptKey(scriptId)] == hash
    }

    fun isWidgetActive(context: Context, widget: HomeWidget): Boolean {
        if (widget is ScriptDashboardHomeWidget) return true
        val hash = widgetHash(widget) ?: return true
        if (pins(context)[widgetKey(widget.id)] == hash) return true
        return widget is HtmlHomeWidget && isBundledWidget(context, widget)
    }

    fun isCustomAppActive(context: Context, app: DikcizCustomApp): Boolean =
        pins(context)[customAppKey(app.id)] == customAppHash(app)

    /** Bundled grandfathering: source still equals an APK-shipped package. */
    fun isBundledWidget(context: Context, widget: HtmlHomeWidget): Boolean {
        for (packageId in BUNDLED_PACKAGE_IDS) {
            val html = assetText(context, "widget-library/$packageId/index.html") ?: continue
            val css = assetText(context, "widget-library/$packageId/style.css") ?: continue
            val javascript = assetText(context, "widget-library/$packageId/script.js") ?: continue
            if (widget.html == html && widget.css == css && widget.javascript == javascript) return true
        }
        return false
    }

    private fun assetText(context: Context, path: String): String? = try {
        context.assets.open(path).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    } catch (_: Exception) {
        null
    }

    /** Units present but not active, for status surfaces and re-activation prompts. */
    fun inactiveUnits(context: Context, configuration: HomeConfiguration): List<String> {
        val pins = pins(context)
        return configurationUnits(configuration)
            .filter { (key, hash) ->
                pins[key] != hash && !(key.startsWith("widget:") && configuration.pages
                    .flatMap { it.widgets }
                    .firstOrNull { widgetKey(it.id) == key }
                    ?.let { it is ScriptDashboardHomeWidget || (it is HtmlHomeWidget && isBundledWidget(context, it)) } == true)
            }
            .keys.sorted()
    }
}
