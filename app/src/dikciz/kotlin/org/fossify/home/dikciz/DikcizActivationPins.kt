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
 * Activation pins (design R2/R6, code-review blocker B1).
 *
 * Placed or subscribed content is a unit: a script with its policy,
 * subscriptions and enabled flags (visual rules add their rule
 * definition), an HTML widget's html/css/js and subscriptions, a
 * script-dashboard widget, a custom app bundle. The pin is a hash of the
 * whole unit plus per-component hashes (for diff summaries), stored in
 * private `filesDir/control/activation-pins.json`, excluded from
 * backup/sync/undo. Any component change deactivates the unit; content
 * is preserved, never deleted.
 *
 * Pinning is an explicit owner action naming the units, never a side
 * effect of saving: [activate] requires an ownerUi/ownerToken actor and
 * an explicit unit list, and a null/unknown/scoped/script/widget/custom
 * actor pins nothing. A plain owner config save therefore cannot
 * silently activate units planted by another writer; the owner reviews
 * [inactiveUnitDetails] (unit list + changed-component summary) and
 * activates exactly the units listed. Restore pins only under an owner
 * actor with `activateAutomation=true`, and reports the units pinned.
 *
 * Grandfathering is bundled-only and checks subscriptions too: an HTML
 * widget whose source still equals an APK-shipped widget-library package
 * AND whose subscriptions are empty or packageChanged-only (metadata,
 * no content) stays active, as does the inert script-dashboard widget.
 * Copying bundled source and subscribing to notification content is not
 * grandfathered. Owner scripts, rules, widgets and custom apps are
 * inactive after the T1a upgrade until explicit owner activation.
 * Corrupt pin storage fails closed for owner content. A downgrade
 * ignores pins (residual risk, documented); re-upgrade pins still match
 * unchanged units, and units changed while downgraded are inactive.
 */
internal object DikcizActivationPins {
    private const val FILE_NAME = "activation-pins.json"
    // Mirrors DikcizHtmlWidgetLibrary's seeded packages; the grant/manifest
    // snapshot tests pin this list against the assets tree.
    private val BUNDLED_PACKAGE_IDS = listOf(
        "app-launcher", "home-dashboard", "most-used-apps", "command-deck",
        "quick-apps", "quick-note", "brightness", "lock-screen",
        "notifications-important",
        // T8 consented data widgets (grandfathered as bundled;
        // data access still needs per-widget consent).
        "agenda", "contacts-quick", "frecency-apps",
        "device-status", "clock-alarm",
    )
    private const val VERSION = 2
    private const val LEGACY_VERSION = 1

    fun scriptKey(scriptId: String) = "script:$scriptId"
    fun playbookKey(playbookId: String) = "playbook:$playbookId"
    fun appStateMachineKey(machineId: String) =
        "appStateMachine:$machineId"
    fun widgetKey(widgetId: String) = "widget:$widgetId"
    fun customAppKey(appId: String) = "customApp:$appId"

    /** One pinnable unit: whole-unit hash plus per-component hashes. */
    internal data class Unit(
        val key: String,
        val hash: String,
        val components: Map<String, String>,
    )

    /** A present-but-inactive unit, for owner review before activation. */
    internal data class InactiveUnit(
        val key: String,
        val kind: String,
        val id: String,
        /** "new" (never pinned) or "changed" (pin exists, hash differs). */
        val change: String,
        /** Component names whose hash differs from the pin; empty for new. */
        val changedComponents: List<String>,
        val currentHash: String,
        val pinnedHash: String?,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("unit", key)
            .put("kind", kind)
            .put("id", id)
            .put("change", change)
            .put("changedComponents", JSONArray(changedComponents))
            .put("currentHash", currentHash)
            .put("pinnedHash", pinnedHash ?: JSONObject.NULL)
    }

    private fun unit(key: String, components: Map<String, Any?>): Unit {
        val componentHashes = components.mapValues { (_, value) ->
            hash(JSONObject().put("value", value ?: JSONObject.NULL))
        }
        val whole = JSONObject()
        components.forEach { (name, value) -> whole.put(name, value ?: JSONObject.NULL) }
        return Unit(key, hash(whole), componentHashes)
    }

    /**
     * T9: a playbook / app-state-machine definition document as one
     * pinnable unit. The whole canonical document is the unit, so
     * any field change (states, transitions, actions, gates,
     * inputs) deactivates it until owner re-activation.
     */
    fun documentUnit(key: String, document: JSONObject): Unit =
        unit(key, linkedMapOf("document" to document))

    fun isUnitActive(context: Context, unit: Unit): Boolean =
        pins(context)[unit.key]?.hash == unit.hash

    /** Explicit owner deactivation: remove pins for exactly [keys]. */
    @Synchronized
    fun deactivate(
        context: Context,
        actor: DikcizActor?,
        keys: Collection<String>,
    ): List<String> {
        if (!DikcizActorContext.mayActivate(actor) || keys.isEmpty()) {
            return emptyList()
        }
        val merged = pins(context).toMutableMap()
        val removed = keys.filter { merged.remove(it) != null }
        if (removed.isEmpty()) return keys.sorted()
        val file = storeFile(context)
        val parent = file.parentFile ?: return emptyList()
        if (!parent.exists() && !parent.mkdirs()) return emptyList()
        val pinsJson = JSONObject()
        merged.forEach { (key, pin) ->
            pinsJson.put(
                key,
                JSONObject().put("hash", pin.hash)
                    .put("components", JSONObject(pin.components as Map<*, *>)),
            )
        }
        val document = JSONObject().put("version", VERSION)
            .put("pins", pinsJson)
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        return try {
            output = atomicFile.startWrite()
            output.write(document.toString(2).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
            keys.sorted()
        } catch (_: Exception) {
            output?.let(atomicFile::failWrite)
            emptyList()
        }
    }

    fun scriptUnit(configuration: HomeConfiguration, scriptId: String): Unit? {
        val script = configuration.scripts.firstOrNull { it.id == scriptId } ?: return null
        val automation = configuration.automation.scripts.firstOrNull { it.scriptID == scriptId }
        val policy = automation?.let { configuration.automation.policy(it.policyID) }
        val rule = configuration.rootNamespaces.optJSONObject("automationRules")?.optJSONObject(scriptId)
        return unit(
            scriptKey(scriptId),
            linkedMapOf(
                "source" to script.source,
                "language" to script.language.persistedValue,
                "apiVersion" to script.apiVersion,
                "scriptEnabled" to script.enabled,
                "automationEnabled" to (automation?.enabled ?: false),
                "policy" to policy?.let {
                    JSONObject()
                        .put("id", it.id)
                        .put("enabled", it.enabled)
                        .put("capabilities", JSONArray(it.capabilities.map { cap -> cap.persistedValue }.sorted()))
                        .put("actions", JSONArray(it.actions.map { cap -> cap.persistedValue }.sorted()))
                        .put("mediaSessionPackages", JSONArray(it.mediaSessionPackages.sorted()))
                        .put("notificationActionPackages", JSONArray(it.notificationActionPackages.sorted()))
                },
                "subscriptions" to JSONArray(automation?.subscriptions.orEmpty().map(::subscriptionJson)),
                "rule" to rule,
            ),
        )
    }

    fun widgetUnit(widget: HomeWidget): Unit? = when (widget) {
        is HtmlHomeWidget -> unit(
            widgetKey(widget.id),
            linkedMapOf(
                "html" to widget.html,
                "css" to widget.css,
                "javascript" to widget.javascript,
                "enabled" to widget.enabled,
                "subscriptions" to JSONArray(widget.eventSubscriptions.map(::subscriptionJson)),
            ),
        )
        is ScriptDashboardHomeWidget -> unit(
            widgetKey(widget.id),
            linkedMapOf("dashboard" to widget.id, "enabled" to widget.enabled),
        )
        else -> null
    }

    fun customAppUnit(app: DikcizCustomApp): Unit = unit(
        customAppKey(app.id),
        linkedMapOf(
            "manifest" to app.manifest,
            "html" to app.html,
            "css" to app.css,
            "javascript" to app.javascript,
            "source" to app.source,
        ),
    )

    fun scriptHash(configuration: HomeConfiguration, scriptId: String): String? =
        scriptUnit(configuration, scriptId)?.hash

    fun widgetHash(widget: HomeWidget): String? = widgetUnit(widget)?.hash

    fun customAppHash(app: DikcizCustomApp): String = customAppUnit(app).hash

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

    private data class Pin(val hash: String, val components: Map<String, String>)

    @Synchronized
    private fun pins(context: Context): Map<String, Pin> {
        val file = storeFile(context)
        if (!file.exists() && !File(file.path + ".bak").exists()) return emptyMap()
        return try {
            val document = JSONObject(
                AtomicFile(file).openRead().use { it.readBytes().toString(StandardCharsets.UTF_8) },
            )
            val pins = document.getJSONObject("pins")
            when (document.opt("version")) {
                // v1 pins carry no component hashes; diff summaries for
                // them report the whole unit as changed until re-pinned.
                LEGACY_VERSION -> pins.keys().asSequence()
                    .associateWith { Pin(pins.getString(it), emptyMap()) }
                VERSION -> pins.keys().asSequence().associateWith { key ->
                    val entry = pins.getJSONObject(key)
                    val components = entry.optJSONObject("components")
                    Pin(
                        entry.getString("hash"),
                        components?.keys()?.asSequence()
                            ?.associateWith { components.getString(it) }.orEmpty(),
                    )
                }
                else -> emptyMap()
            }
        } catch (_: Exception) {
            // Corrupt pin storage fails closed: owner content inactive,
            // bundled content still grandfathered.
            emptyMap()
        }
    }

    /**
     * Explicit owner activation of exactly [units]. Returns the unit keys
     * pinned. A null, unknown, scoped, script, widget or custom-app actor
     * pins nothing and returns an empty list; callers that must surface
     * the denial check [DikcizActorContext.mayActivate] first.
     */
    @Synchronized
    fun activate(context: Context, actor: DikcizActor?, units: Collection<Unit>): List<String> {
        if (!DikcizActorContext.mayActivate(actor) || units.isEmpty()) return emptyList()
        val merged = pins(context).toMutableMap()
        units.forEach { merged[it.key] = Pin(it.hash, it.components) }
        val file = storeFile(context)
        val parent = file.parentFile ?: return emptyList()
        if (!parent.exists() && !parent.mkdirs()) return emptyList()
        val pinsJson = JSONObject()
        merged.forEach { (key, pin) ->
            pinsJson.put(
                key,
                JSONObject().put("hash", pin.hash)
                    .put("components", JSONObject(pin.components as Map<*, *>)),
            )
        }
        val document = JSONObject().put("version", VERSION).put("pins", pinsJson)
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        return try {
            output = atomicFile.startWrite()
            output.write(document.toString(2).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
            units.map(Unit::key).sorted()
        } catch (_: Exception) {
            output?.let(atomicFile::failWrite)
            emptyList()
        }
    }

    /** All pinnable units in a configuration, keyed by unit key. */
    fun configurationUnits(configuration: HomeConfiguration): Map<String, Unit> {
        val units = mutableMapOf<String, Unit>()
        for (script in configuration.scripts) {
            scriptUnit(configuration, script.id)?.let { units[it.key] = it }
        }
        for (page in configuration.pages) {
            for (widget in page.widgets) {
                widgetUnit(widget)?.let { units[it.key] = it }
            }
        }
        return units
    }

    fun isScriptActive(context: Context, configuration: HomeConfiguration, scriptId: String): Boolean {
        val unit = scriptUnit(configuration, scriptId) ?: return false
        return pins(context)[unit.key]?.hash == unit.hash
    }

    fun isWidgetActive(context: Context, widget: HomeWidget): Boolean {
        if (widget is ScriptDashboardHomeWidget) return true
        val unit = widgetUnit(widget) ?: return true
        if (pins(context)[unit.key]?.hash == unit.hash) return true
        return widget is HtmlHomeWidget && isBundledWidget(context, widget)
    }

    fun isCustomAppActive(context: Context, app: DikcizCustomApp): Boolean {
        val unit = customAppUnit(app)
        return pins(context)[unit.key]?.hash == unit.hash
    }

    /**
     * Bundled grandfathering: source still equals an APK-shipped package
     * and subscriptions carry no content authority (empty, or
     * packageChanged metadata only, as in the bundled starter).
     */
    fun isBundledWidget(context: Context, widget: HtmlHomeWidget): Boolean {
        if (widget.eventSubscriptions.any {
                it.event != DikcizAutomationEventType.PackageChanged
            }
        ) {
            return false
        }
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

    /**
     * Units present but not active, with the changed-component summary an
     * owner reviews before explicitly activating them.
     */
    fun inactiveUnitDetails(
        context: Context,
        configuration: HomeConfiguration,
        customApps: List<DikcizCustomApp> = emptyList(),
    ): List<InactiveUnit> {
        val pins = pins(context)
        val units = configurationUnits(configuration).values +
            customApps.map(::customAppUnit)
        return units.mapNotNull { unit ->
            val pin = pins[unit.key]
            if (pin?.hash == unit.hash) return@mapNotNull null
            if (unit.key.startsWith("widget:")) {
                val widget = configuration.pages.flatMap { it.widgets }
                    .firstOrNull { widgetKey(it.id) == unit.key }
                if (widget is ScriptDashboardHomeWidget ||
                    (widget is HtmlHomeWidget && isBundledWidget(context, widget))
                ) {
                    return@mapNotNull null
                }
            }
            val kind = unit.key.substringBefore(':')
            InactiveUnit(
                key = unit.key,
                kind = kind,
                id = unit.key.substringAfter(':'),
                change = if (pin == null) "new" else "changed",
                changedComponents = if (pin == null) {
                    emptyList()
                } else if (pin.components.isEmpty()) {
                    listOf("unit")
                } else {
                    (unit.components.keys + pin.components.keys)
                        .filter { unit.components[it] != pin.components[it] }.sorted()
                },
                currentHash = unit.hash,
                pinnedHash = pin?.hash,
            )
        }.sortedBy(InactiveUnit::key)
    }

    /** Inactive unit keys, for status surfaces. */
    fun inactiveUnits(context: Context, configuration: HomeConfiguration): List<String> =
        inactiveUnitDetails(context, configuration).map(InactiveUnit::key)
}
