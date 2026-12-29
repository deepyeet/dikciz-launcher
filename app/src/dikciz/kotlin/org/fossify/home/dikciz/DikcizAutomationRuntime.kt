package org.fossify.home.dikciz

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.json.JSONObject

internal object DikcizAutomationEventBus {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, AUTOMATION_EVENT_THREAD_NAME)
    }
    private val configurationChangeListeners = ConcurrentHashMap<String, () -> Unit>()
    private val eventListeners = ConcurrentHashMap<String, (DikcizAutomationEvent) -> Unit>()
    private val htmlDomPatchListeners = ConcurrentHashMap<String, (DikcizAutomationAction.PatchDom) -> String>()
    private val remoteEventListeners = ConcurrentHashMap<String, (DikcizAutomationEvent) -> Unit>()
    private val runtimes = ConcurrentHashMap<String, DikcizAutomationRuntime>()

    fun enqueue(context: Context, event: DikcizAutomationEvent) {
        val applicationContext = context.applicationContext
        val parent = DikcizAutomationDebugger.capture()
        executor.execute { DikcizAutomationDebugger.withParent(parent) { dispatch(applicationContext, event) } }
    }



    fun enqueueCustomEvent(
        context: Context,
        eventName: String,
        source: String,
        payload: JSONObject,
        coalescingKey: String?,
        customEventDepth: Int,
    ): Boolean {
        if (
            !DikcizAutomationEventNames.isValidCustomName(eventName) ||
            customEventDepth > MAXIMUM_CUSTOM_EVENT_DEPTH
        ) {
            return false
        }
        enqueue(
            context,
            DikcizAutomationEvent(
                type = DikcizAutomationEventType.Custom,
                source = source,
                timestampMilliseconds = System.currentTimeMillis(),
                coalescingKey = coalescingKey ?: eventName,
                payload = JSONObject(payload.toString()),
                customEventName = eventName,
                customEventDepth = customEventDepth,
            ),
        )
        return true
    }

    fun dispatchDirectActions(
        context: Context,
        actor: DikcizActor,
        sourceWidgetAddress: String,
        actions: List<DikcizAutomationAction>,
    ): List<DikcizAutomationDirectActionResult> {
        return runtime(context.applicationContext).dispatchDirectActions(actor, sourceWidgetAddress, actions)
    }

    fun acceptConfiguration(context: Context, configuration: HomeConfiguration) {
        runtime(context.applicationContext).acceptConfiguration(configuration)
    }

    fun lastAcceptedConfiguration(context: Context): HomeConfiguration? {
        return runtime(context.applicationContext).lastAcceptedConfiguration()
    }

    fun setConfigurationChangeListener(
        context: Context,
        listener: (() -> Unit)?,
    ) {
        val packageName = context.applicationContext.packageName
        if (listener == null) {
            configurationChangeListeners.remove(packageName)
            return
        }
        configurationChangeListeners[packageName] = listener
    }

    fun setEventListener(
        context: Context,
        listener: ((DikcizAutomationEvent) -> Unit)?,
    ) {
        val packageName = context.applicationContext.packageName
        if (listener == null) {
            eventListeners.remove(packageName)
            return
        }
        eventListeners[packageName] = listener
    }

    fun setHtmlDomPatchListener(
        context: Context,
        listener: ((DikcizAutomationAction.PatchDom) -> String)?,
    ) {
        val packageName = context.applicationContext.packageName
        if (listener == null) {
            htmlDomPatchListeners.remove(packageName)
            return
        }
        htmlDomPatchListeners[packageName] = listener
    }

    fun patchRenderedHtmlDom(
        context: Context,
        action: DikcizAutomationAction.PatchDom,
    ): String {
        return htmlDomPatchListeners[context.applicationContext.packageName]?.invoke(action)
            ?: DikcizHtmlDomPatchOutcome.TargetNotRendered
    }

    fun setRemoteEventListener(
        context: Context,
        listener: ((DikcizAutomationEvent) -> Unit)?,
    ) {
        val packageName = context.applicationContext.packageName
        if (listener == null) {
            remoteEventListeners.remove(packageName)
            return
        }
        remoteEventListeners[packageName] = listener
    }

    fun notifyConfigurationChanged(context: Context) {
        configurationChangeListeners[context.applicationContext.packageName]?.invoke()
    }

    private fun runtime(context: Context): DikcizAutomationRuntime {
        return runtimes.getOrPut(context.packageName) { DikcizAutomationRuntime(context) }
    }






    private fun dispatch(
        context: Context,
        event: DikcizAutomationEvent,
    ) {
        val reference = DikcizEventJournal.append(event)
        DikcizAutomationDebugger.dispatch(reference, event.name) {
            eventListeners[context.packageName]?.invoke(event)
            remoteEventListeners[context.packageName]?.invoke(event)
        }
    }

    private const val AUTOMATION_EVENT_THREAD_NAME = "dikciz-automation-events"
    private const val MAXIMUM_CUSTOM_EVENT_DEPTH = 16
}

internal data class DikcizAutomationDirectActionResult(
    val type: String,
    val outcome: String,
)

internal fun DikcizAutomationEvent.toDocument(): JSONObject {
    return JSONObject()
        .put(FIELD_COALESCING_KEY, coalescingKey)
        .put(FIELD_PAYLOAD, JSONObject(payload.toString()))
        .put(FIELD_SOURCE, source)
        .put(FIELD_TIMESTAMP_MILLISECONDS, timestampMilliseconds)
        .put(FIELD_TYPE, name)
}

private const val FIELD_COALESCING_KEY = "coalescingKey"
private const val FIELD_PAYLOAD = "payload"
private const val FIELD_SOURCE = "source"
private const val FIELD_TIMESTAMP_MILLISECONDS = "timestampMilliseconds"
private const val FIELD_TYPE = "type"

internal class DikcizAutomationRuntime(
    private val context: Context,
    private val homeConfigStore: HomeConfigStore = HomeConfigStore(context),
) {
    private val logger = DikcizLogger(LOG_TAG, homeConfigStore.logDirectory)
    private val privilegedShell = DikcizPrivilegedShell(
        rootAllowed = DikcizRootGate::isGateOn,
    )
    private val appActionRunner = DikcizAppActionRunner(
        context = context,
        packageManager = context.packageManager,
        logger = logger,
        privilegedShell = privilegedShell,
        launchComponent = ::startLaunchableComponent,
        // Direct action dispatch has no selected page. The action document
        // rejects addShortcut before it can reach this runner.
        addShortcut = { false },
    )
    @Volatile
    private var lastAcceptedConfiguration: HomeConfiguration? = null


    fun acceptConfiguration(configuration: HomeConfiguration) {
        lastAcceptedConfiguration = configuration
        logger.configure(configuration.logging)
    }

    fun lastAcceptedConfiguration(): HomeConfiguration? = lastAcceptedConfiguration

    fun dispatchDirectActions(
        actor: DikcizActor,
        sourceWidgetAddress: String,
        actions: List<DikcizAutomationAction>,
    ): List<DikcizAutomationDirectActionResult> {
        val configuration = loadConfiguration() ?: run {
            return actions.map { action ->
                DikcizAutomationDirectActionResult(
                    type = DikcizAutomationActionDocument.type(action),
                    outcome = REASON_CONFIGURATION_UNAVAILABLE,
                )
            }
        }
        val directEvent = DikcizAutomationEvent(
            type = DikcizAutomationEventType.Custom,
            customEventName = "automationDispatch",
            source = sourceWidgetAddress,
            timestampMilliseconds = System.currentTimeMillis(),
            coalescingKey = sourceWidgetAddress,
            payload = JSONObject(),
        )
        var activeConfiguration = configuration
        return actions.map { action ->
            // T1a: a tap on placed content is not owner authorisation for a
            // widget-chosen action. Direct actions run as the originating
            // actor (htmlWidget:<address> for widget dispatch) and only
            // action-registry cells that actor may run execute.
            val denial = actionDenial(actor, action)
            val execution = if (denial != null) {
                AutomationActionExecution(activeConfiguration, denial)
            } else {
                executeAction(
                    configuration = activeConfiguration,
                    actor = actor,
                    sourceID = sourceWidgetAddress,
                    event = directEvent,
                    action = action,
                )
            }
            activeConfiguration = execution.configuration
            DikcizAutomationDirectActionResult(
                type = DikcizAutomationActionDocument.type(action),
                outcome = execution.outcome,
            )
        }
    }

    private fun loadConfiguration(): HomeConfiguration? {
        if (!homeConfigStore.hasSharedStorageAccess()) {
            logger.warn(EVENT_DELIVERY_REJECTED, mapOf(FIELD_REASON to REASON_STORAGE_UNAVAILABLE))
            return null
        }
        val configuration = try {
            homeConfigStore.loadOrCreate()
        } catch (exception: HomeConfigException) {
            val fallbackConfiguration = lastAcceptedConfiguration
            logger.warn(
                EVENT_CONFIGURATION_REJECTED,
                mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_REASON to if (fallbackConfiguration == null) {
                        REASON_CONFIGURATION_UNAVAILABLE
                    } else {
                        REASON_LAST_ACCEPTED_CONFIGURATION
                    },
                ),
            )
            return fallbackConfiguration
        }
        acceptConfiguration(configuration)
        return configuration
    }








    /**
     * Execution-time action check (grant + T5 policy). Returns the
     * denial outcome code — capability_denied, policy_denied or
     * policy_requirement_unmet — or null when the action may run.
     * This commits policy state.
     */
    private fun actionDenial(
        actor: DikcizActor,
        action: DikcizAutomationAction,
    ): String? = try {
        // Each action execution is its own dispatch with a fresh
        // server identity; it claims its own rate slot / approval.
        DikcizActorPipeline.requireAction(
            actor, action,
            executionId = DikcizActorPipeline.newExecutionId(),
        )
        null
    } catch (exception: DikcizAutomationRequestException) {
        exception.code
    }


    // detekt: boundary-rethrow - any action failure is marked failed in the debugger, then rethrown unchanged
    @Suppress("TooGenericExceptionCaught")
    private fun executeAction(
        configuration: HomeConfiguration,
        actor: DikcizActor,
        sourceID: String,
        event: DikcizAutomationEvent,
        action: DikcizAutomationAction,
    ): AutomationActionExecution {
        val actionType = DikcizAutomationActionDocument.type(action)
        val span = DikcizAutomationDebugger.begin("action", actionType)
        try {
        val execution = when (action) {
            is DikcizAutomationAction.SelectPage -> selectPage(configuration, action.pageID)
            is DikcizAutomationAction.PatchWidget -> patchWidget(
                configuration,
                action.widgetAddress,
                action.values,
            )
            is DikcizAutomationAction.PatchDom -> patchDom(configuration, action)
            is DikcizAutomationAction.LaunchApp -> launchApp(configuration, action.component)
            is DikcizAutomationAction.AppAction -> appAction(configuration, actor, action)
            is DikcizAutomationAction.PostNotification -> postNotification(configuration, action.title, action.text)
            is DikcizAutomationAction.ExplicitIntent -> dispatchExplicitIntent(configuration, action)
            is DikcizAutomationAction.NotificationControl -> notificationControl(configuration, actor, action)
            is DikcizAutomationAction.EmitEvent -> emitEvent(configuration, event, sourceID, action)
            is DikcizAutomationAction.AccessibilityAction -> accessibilityAction(configuration, actor, action)
            is DikcizAutomationAction.AccessibilityGesture -> accessibilityGesture(configuration, actor, action)
            is DikcizAutomationAction.AccessibilityGlobalAction -> accessibilityGlobalAction(configuration, actor, action)
            is DikcizAutomationAction.SwitchProfile ->
                switchProfile(configuration, action.profileID)
        }
        logAction(sourceID, event.name, actionType, execution.outcome)
        DikcizAutomationDebugger.mark(if (execution.outcome in SUCCESSFUL_ACTION_OUTCOMES) "completed" else "rejected", execution.outcome)
        return execution
        } catch (exception: Exception) {
            DikcizAutomationDebugger.mark("failed", exception.javaClass.simpleName)
            throw exception
        } finally { DikcizAutomationDebugger.finish(span) }
    }



    private fun accessibilityAction(
        configuration: HomeConfiguration,
        actor: DikcizActor,
        action: DikcizAutomationAction.AccessibilityAction,
    ): AutomationActionExecution {
        return try {
            DikcizPrivilegedExecution.requireNotOwnForeground(actor)
            val result = DikcizAccessibilityAutomation.performAction(
                snapshotID = action.snapshotID,
                nodeID = action.nodeID,
                actionName = action.action,
                text = action.text,
                actor = actor,
                allowDikcizControl = actor.effective.isOwner,
                allowDockLongClick = DikcizActorPipeline.mayReadUsage(actor),
            )
            AutomationActionExecution(configuration, result.getString(FIELD_OUTCOME))
        } catch (exception: DikcizAccessibilityAutomationException) {
            AutomationActionExecution(configuration, exception.code)
        } catch (exception: DikcizAutomationRequestException) {
            AutomationActionExecution(configuration, exception.code)
        }
    }

    private fun accessibilityGesture(
        configuration: HomeConfiguration,
        actor: DikcizActor,
        action: DikcizAutomationAction.AccessibilityGesture,
    ): AutomationActionExecution {
        return try {
            DikcizPrivilegedExecution.requireNotOwnForeground(actor)
            val result = DikcizAccessibilityAutomation.performGesture(
                action.gesture,
                actor = actor,
                allowDockLongPress = DikcizActorPipeline.mayReadUsage(actor),
            )
            AutomationActionExecution(configuration, result.getString(FIELD_OUTCOME))
        } catch (exception: DikcizAccessibilityAutomationException) {
            AutomationActionExecution(configuration, exception.code)
        } catch (exception: DikcizAutomationRequestException) {
            AutomationActionExecution(configuration, exception.code)
        }
    }

    private fun accessibilityGlobalAction(
        configuration: HomeConfiguration,
        actor: DikcizActor,
        action: DikcizAutomationAction.AccessibilityGlobalAction,
    ): AutomationActionExecution {
        return try {
            DikcizPrivilegedExecution.requireNotOwnForeground(actor)
            val result = DikcizAccessibilityAutomation.performGlobalAction(
                action.action.persistedValue, actor,
            )
            AutomationActionExecution(configuration, result.getString(FIELD_OUTCOME))
        } catch (exception: DikcizAccessibilityAutomationException) {
            AutomationActionExecution(configuration, exception.code)
        } catch (exception: DikcizAutomationRequestException) {
            AutomationActionExecution(configuration, exception.code)
        }
    }

    private fun emitEvent(
        configuration: HomeConfiguration,
        event: DikcizAutomationEvent,
        sourceID: String,
        action: DikcizAutomationAction.EmitEvent,
    ): AutomationActionExecution {
        val accepted = DikcizAutomationEventBus.enqueueCustomEvent(
            context = context,
            eventName = action.eventName,
            source = sourceID,
            payload = action.payload,
            coalescingKey = action.coalescingKey,
            customEventDepth = event.customEventDepth + 1,
        )
        return AutomationActionExecution(
            configuration,
            if (accepted) OUTCOME_EXECUTED else REASON_EVENT_DEPTH_EXCEEDED,
        )
    }

    private fun selectPage(
        configuration: HomeConfiguration,
        pageID: String,
    ): AutomationActionExecution = homeConfigStore.withConfigurationLock {
        selectPageFromStoredConfiguration(loadConfiguration() ?: configuration, pageID)
    }

    private fun selectPageFromStoredConfiguration(
        configuration: HomeConfiguration,
        pageID: String,
    ): AutomationActionExecution {
        if (configuration.pages.none { it.id == pageID }) {
            return AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
        }
        return save(configuration, configuration.copy(selectedPageID = pageID))
    }

    private fun switchProfile(
        configuration: HomeConfiguration,
        profileID: String,
    ): AutomationActionExecution = homeConfigStore.withConfigurationLock {
        val current = loadConfiguration() ?: configuration
        val updated = DikcizProfiles.applySwitch(current, profileID)
            ?: return@withConfigurationLock AutomationActionExecution(
                current, REASON_TARGET_UNAVAILABLE,
            )
        val execution = save(current, updated)
        if (execution.outcome == OUTCOME_EXECUTED) {
            DikcizChangeFeed.profileChanged(
                context, actorLabel(), profileID,
            )
        }
        execution
    }

    private fun actorLabel(): String =
        DikcizActorContext.current()?.effective?.label ?: "automation"

    private fun patchWidget(
        configuration: HomeConfiguration,
        widgetAddress: String,
        values: JSONObject,
    ): AutomationActionExecution = homeConfigStore.withConfigurationLock {
        val current = loadConfiguration() ?: configuration
        try {
            patchWidgetFromStoredConfiguration(current, widgetAddress, values)
        } catch (_: HomeConfigException) {
            AutomationActionExecution(current, REASON_CONFIGURATION_REJECTED)
        }
    }

    private fun patchWidgetFromStoredConfiguration(
        configuration: HomeConfiguration,
        widgetAddress: String,
        values: JSONObject,
    ): AutomationActionExecution {
        val target = configuration.widgetTarget(widgetAddress)
            ?: return AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
        var patched = false
        val pages = configuration.pages.map { page ->
            if (page.id != target.pageID) {
                return@map page
            }
            page.copy(widgets = page.widgets.map { widget ->
                if (widget.id != target.widgetID) {
                    return@map widget
                }
                val updatedWidget = patchableWidget(widget, values, configuration.limits)
                    ?: return@map widget
                patched = true
                updatedWidget
            })
        }
        if (!patched) {
            return AutomationActionExecution(configuration, REASON_TARGET_DENIED)
        }
        return save(configuration, configuration.copy(pages = pages))
    }

    private fun patchDom(
        configuration: HomeConfiguration,
        action: DikcizAutomationAction.PatchDom,
    ): AutomationActionExecution {
        val target = configuration.widgetTarget(action.widgetAddress)
            ?: return AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
        val widget = configuration.pages
            .first { page -> page.id == target.pageID }
            .widgets
            .first { widget -> widget.id == target.widgetID }
        if (widget !is HtmlHomeWidget) {
            return AutomationActionExecution(configuration, DikcizHtmlDomPatchOutcome.TargetNotHtml)
        }
        return AutomationActionExecution(
            configuration,
            DikcizAutomationEventBus.patchRenderedHtmlDom(context, action),
        )
    }

    private fun patchableWidget(
        widget: HomeWidget,
        values: JSONObject,
        limits: DikcizLimits,
    ): HomeWidget? {
        return when (widget) {
            is HtmlHomeWidget -> {
                if (!values.hasOnly(HTML_WIDGET_PATCH_FIELDS)) {
                    return null
                }
                val state = values.optJSONObject(FIELD_STATE)
                widget.copy(
                    title = values.optStringOrCurrent(FIELD_TITLE, widget.title),
                    html = values.optStringOrCurrent(FIELD_HTML, widget.html),
                    css = values.optStringOrCurrent(FIELD_CSS, widget.css),
                    javascript = values.optStringOrCurrent(FIELD_JAVASCRIPT, widget.javascript),
                    state = state?.let { JSONObject(it.toString()) } ?: widget.state,
                    eventSubscriptions = if (values.has(FIELD_EVENT_SUBSCRIPTIONS)) {
                        homeConfigStore.parseHtmlEventSubscriptions(values, limits)
                    } else {
                        widget.eventSubscriptions
                    },
                    itemStates = DikcizHtmlWidgetStateStore.initialStates(
                        values.optStringOrCurrent(FIELD_HTML, widget.html),
                        values.optJSONObject(FIELD_ITEM_STATES) ?: widget.itemStates,
                    ),
                )
            }

            is AppHomeWidget,
            is AppGroupHomeWidget,
            is ProviderHomeWidget,
            is SuggestionsHomeWidget,
            is QuarantinedHomeWidget,
            -> null
        }
    }

    private fun JSONObject.hasOnly(allowedFields: Set<String>): Boolean {
        val keys = keys()
        while (keys.hasNext()) {
            if (keys.next() !in allowedFields) {
                return false
            }
        }
        return true
    }

    private fun JSONObject.optStringOrCurrent(key: String, current: String): String {
        return if (has(key)) getString(key) else current
    }



    private fun save(
        previousConfiguration: HomeConfiguration,
        updatedConfiguration: HomeConfiguration,
    ): AutomationActionExecution {
        return try {
            homeConfigStore.save(
                updatedConfiguration,
                DikcizUndoContext.fromActor(
                    DikcizActorContext.current(), "automationAction",
                ),
                knownBefore = previousConfiguration,
            )
            acceptConfiguration(updatedConfiguration)
            DikcizAutomationEventBus.notifyConfigurationChanged(context)
            AutomationActionExecution(updatedConfiguration, OUTCOME_EXECUTED)
        } catch (_: HomeConfigException) {
            AutomationActionExecution(previousConfiguration, REASON_CONFIGURATION_REJECTED)
        } catch (_: DikcizUndoException) {
            AutomationActionExecution(previousConfiguration, REASON_CONFIGURATION_REJECTED)
        }
    }

    private fun appAction(
        configuration: HomeConfiguration,
        actor: DikcizActor,
        action: DikcizAutomationAction.AppAction,
    ): AutomationActionExecution {
        val component = DikcizAppIdentifiers.parseComponent(
            action.component,
            configuration.limits.maxComponentCharacters,
        ) ?: return AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
        val application = DikcizAppCatalogue.find(
            packageManager = context.packageManager,
            launcherPackageName = context.packageName,
            component = component,
        ) ?: return AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
        if (action.action == DikcizAppActionType.Launch) {
            return AutomationActionExecution(configuration, launchComponent(component))
        }
        // D29-9 (V-20): ForceStop resolves one backend and enforces
        // its gate under the originating actor with no fall-through.
        val result = if (action.action == DikcizAppActionType.ForceStop) {
            try {
                val backend = appActionRunner.resolveForceStopBackendForCommand()
                if (backend == DikcizAppActionRunner.BACKEND_SHIZUKU) {
                    DikcizPrivileged.attach(context)
                    DikcizPrivileged.requireShizuku(actor)
                } else {
                    DikcizRootGate.attach(context)
                    DikcizRootGate.requireRoot(actor)
                }
                appActionRunner.runForceStop(component, backend, actor)
            } catch (exception: DikcizAutomationRequestException) {
                return AutomationActionExecution(configuration, exception.code)
            }
        } else {
            // R2-1: AppInfo/Uninstall session-end is hooked
            // centrally in DikcizAppActionRunner, covering
            // this typed-action caller and the command/UI
            // callers alike; no duplicate hook here.
            appActionRunner.run(action.action, application, actor)
        }
        if (result.isSuccessful) {
            return AutomationActionExecution(configuration, OUTCOME_EXECUTED)
        }
        return AutomationActionExecution(configuration, result.outcome)
    }

    private fun startLaunchableComponent(component: ComponentName): Boolean {
        return launchComponent(component) !in setOf(REASON_TARGET_UNAVAILABLE, REASON_ANDROID_REJECTED)
    }

    private fun launchComponent(component: ComponentName): String {
        return try {
            val launch = DikcizActivityLaunches.start(
                context,
                DikcizActivityLaunches.appIntent(component),
                logger,
            )
            // R-1 (A-2 residual): a typed-action launch is
            // an automation start — not learned, and it
            // ends the graph session so the owner's starts
            // either side of it never link across it.
            // Conservative even if owner-tapped via a
            // widget. Notified on accepted start, before
            // the observation wait, like the bridge funnel.
            DikcizGraphSessionHooks.notifyUnknownStart()
            launch.awaitOutcome()
        } catch (_: ActivityNotFoundException) {
            REASON_TARGET_UNAVAILABLE
        } catch (_: SecurityException) {
            REASON_ANDROID_REJECTED
        }
    }

    private fun launchApp(
        configuration: HomeConfiguration,
        componentValue: String,
    ): AutomationActionExecution {
        val component = ComponentName.unflattenFromString(componentValue)
            ?: return AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
        return AutomationActionExecution(configuration, launchComponent(component))
    }

    private fun postNotification(
        configuration: HomeConfiguration,
        title: String,
        text: String,
    ): AutomationActionExecution {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return AutomationActionExecution(configuration, REASON_ANDROID_PERMISSION_DENIED)
        }
        val notificationManager = context.getSystemService(NotificationManager::class.java)
            ?: return AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
        notificationManager.createNotificationChannel(
            NotificationChannel(
                AUTOMATION_NOTIFICATION_CHANNEL_ID,
                AUTOMATION_NOTIFICATION_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        notificationManager.notify(
            DikcizNotificationIds.dynamicId(title),
            NotificationCompat.Builder(context, AUTOMATION_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build(),
        )
        return AutomationActionExecution(configuration, OUTCOME_EXECUTED)
    }



    private fun dispatchExplicitIntent(
        configuration: HomeConfiguration,
        action: DikcizAutomationAction.ExplicitIntent,
    ): AutomationActionExecution {
        val component = ComponentName.unflattenFromString(action.component)
            ?: return AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
        val intent = Intent(action.action).setComponent(component)
        return try {
            when (action.intentType) {
                DikcizAutomationIntentType.Activity -> {
                    val launch = DikcizActivityLaunches.start(
                        context, intent, logger,
                    )
                    // R-1: explicit-intent activity start is
                    // an automation start; end the session.
                    DikcizGraphSessionHooks.notifyUnknownStart()
                    return AutomationActionExecution(
                        configuration,
                        launch.awaitOutcome(),
                    )
                }

                DikcizAutomationIntentType.Broadcast -> context.sendBroadcast(intent)
            }
            AutomationActionExecution(configuration, OUTCOME_EXECUTED)
        } catch (_: ActivityNotFoundException) {
            AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
        } catch (_: SecurityException) {
            AutomationActionExecution(configuration, REASON_ANDROID_REJECTED)
        }
    }




    private fun notificationControl(
        configuration: HomeConfiguration,
        actor: DikcizActor,
        action: DikcizAutomationAction.NotificationControl,
    ): AutomationActionExecution {
        if (!DikcizAutomationStatus.hasNotificationListenerAccess(context)) {
            return AutomationActionExecution(configuration, REASON_ANDROID_PERMISSION_DENIED)
        }
        // T7: second gate + dormant suspension; redeem re-checks
        // actor binding, per-app policy and policy epoch inside
        // the registry, and any mismatch burns the token.
        try {
            DikcizPrivileged.attach(context)
            DikcizPrivileged.requireNotification(actor)
        } catch (exception: DikcizAutomationRequestException) {
            return AutomationActionExecution(configuration, exception.code)
        }
        val allowedPackages: Set<String>? = null
        return when (
            DikcizNotificationActionRegistry.consume(action.actionToken, actor, allowedPackages)
        ) {
            DikcizNotificationActionResult.Executed -> {
                AutomationActionExecution(configuration, OUTCOME_EXECUTED)
            }

            DikcizNotificationActionResult.TargetUnavailable -> {
                AutomationActionExecution(configuration, REASON_TARGET_UNAVAILABLE)
            }

            DikcizNotificationActionResult.AndroidRejected,
            DikcizNotificationActionResult.ReplyUnsupported -> {
                AutomationActionExecution(configuration, REASON_ANDROID_REJECTED)
            }
        }
    }


    private data class AutomationActionExecution(
        val configuration: HomeConfiguration,
        val outcome: String,
    )







    private fun logAction(
        sourceID: String,
        eventType: String,
        actionType: String,
        outcome: String,
    ) {
        val fields = mapOf(
            FIELD_ACTION_TYPE to actionType,
            FIELD_EVENT_TYPE to eventType,
            FIELD_OUTCOME to outcome,
            FIELD_SOURCE_ID to sourceID,
        )
        if (outcome in SUCCESSFUL_ACTION_OUTCOMES) {
            logger.info(EVENT_ACTION_COMPLETED, fields)
            return
        }
        // A rejection carries the machine-readable reason alongside the
        // outcome, so a reader can filter refusals without parsing outcomes.
        logger.warn(EVENT_ACTION_REJECTED, fields + mapOf(FIELD_REASON to outcome))
    }

    private companion object {
        val SUCCESSFUL_ACTION_OUTCOMES = setOf(OUTCOME_EXECUTED, DikcizActivityLaunches.LAUNCHED)
        const val AUTOMATION_NOTIFICATION_CHANNEL_ID = "dikciz-automation"
        const val AUTOMATION_NOTIFICATION_CHANNEL_NAME = "Frecency automation"
        const val EVENT_ACTION_COMPLETED = "automation_action_completed"
        const val EVENT_ACTION_REJECTED = "automation_action_rejected"
        const val EVENT_ACCESSIBILITY_SNAPSHOT_UNAVAILABLE = "accessibility_snapshot_unavailable"
        const val EVENT_CONFIGURATION_REJECTED = "automation_configuration_rejected"
        const val EVENT_DELIVERY_REJECTED = "automation_delivery_rejected"
        const val FIELD_ACTION_TYPE = "action_type"
        const val FIELD_CSS = "css"
        const val FIELD_ERROR_CLASS = "error_class"
        const val FIELD_EVENT_TYPE = "event_type"
        const val FIELD_OUTCOME = "outcome"
        const val FIELD_SOURCE_ID = "source_id"
        const val FIELD_REASON = "reason"
        const val FIELD_HTML = "html"
        const val FIELD_JAVASCRIPT = "javascript"
        const val FIELD_STATE = "state"
        const val FIELD_EVENT_SUBSCRIPTIONS = HomeConfigStore.HTML_EVENT_SUBSCRIPTIONS_KEY
        const val FIELD_ITEM_STATES = DikcizHtmlWidgetStateStore.ITEM_STATES_FIELD
        const val FIELD_TITLE = "title"
        const val LOG_TAG = "DikcizAutomation"
        const val OUTCOME_EXECUTED = "executed"
        const val REASON_ANDROID_PERMISSION_DENIED = "android_permission_denied"
        const val REASON_ANDROID_REJECTED = "android_rejected"
        const val REASON_CONFIGURATION_REJECTED = "configuration_rejected"
        const val REASON_CONFIGURATION_UNAVAILABLE = "configuration_unavailable"
        const val REASON_EVENT_DEPTH_EXCEEDED = "event_depth_exceeded"
        const val REASON_LAST_ACCEPTED_CONFIGURATION = "last_accepted_configuration"
        const val REASON_STORAGE_UNAVAILABLE = "storage_unavailable"
        const val REASON_TARGET_DENIED = "target_denied"
        const val REASON_TARGET_UNAVAILABLE = "target_unavailable"
        const val RESOLVE_ACTIVITY_FLAGS = PackageManager.MATCH_DEFAULT_ONLY

        val HTML_WIDGET_PATCH_FIELDS = setOf(
            FIELD_TITLE,
            FIELD_HTML,
            FIELD_CSS,
            FIELD_JAVASCRIPT,
            FIELD_STATE,
            FIELD_ITEM_STATES,
            FIELD_EVENT_SUBSCRIPTIONS,
        )
    }
}
