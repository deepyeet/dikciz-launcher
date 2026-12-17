package org.fossify.home.dikciz

import android.content.ContentValues
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONArray
import org.json.JSONObject

internal class DikcizChatRuntime private constructor(private val context: Application) {
    val store = DikcizChatStore(context)
    private val logger = DikcizLogger("DikcizChat", HomeConfigStore(context).logDirectory)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val signals = Channel<Unit>(Channel.CONFLATED)
    private val observers = CopyOnWriteArraySet<() -> Unit>()
    private val handler = Handler(Looper.getMainLooper())
    private val lastEvents = mutableMapOf<String, Long>()
    private val queueLock = Any()
    @Volatile private var configuredRules = emptyList<JSONObject>()
    private val ownerMcp = MutableStateFlow<OwnerMcpEndpoint?>(null)
    @Volatile private var active: Job? = null
    @Volatile private var activeConversation: String? = null
    @Volatile private var activeTurnID: String? = null
    @Volatile private var activityText = "Thinking"
    @Volatile var visibleConversation: String? = null
        private set
    @Volatile private var activity = WeakReference<DikcizChatActivity>(null)
    @Volatile var fullScreen = false
        private set

    init {
        store.recoverInterruptedTurns()
        refreshRules()
        scope.launch {
            for (signal in signals) {
                while (true) {
                    val turn = synchronized(queueLock) {
                        store.nextQueued()?.let { queued ->
                            store.updateMessage(queued.getLong("id"), "running")
                            activeConversation = queued.getString("conversation_id")
                            activeTurnID = queued.getString("turn_id")
                            activityText = "Thinking"
                            scope.launch(start = CoroutineStart.LAZY) { runTurn(queued) }.also { active = it; it.start(); changed() }
                        }
                    } ?: break
                    turn.join()
                    synchronized(queueLock) { active = null; activeConversation = null; activeTurnID = null }
                    changed()
                }
                DikcizChatService.refresh(context)
            }
        }
    }

    fun attachMcp(ownerID: String, call: (String, JSONObject, Boolean) -> JSONObject) {
        ownerMcp.value = OwnerMcpEndpoint(ownerID, call)
    }

    fun detachMcp(ownerID: String) {
        ownerMcp.update { endpoint -> endpoint?.takeUnless { it.ownerID == ownerID } }
    }

    private suspend fun awaitOwnerMcp(): OwnerMcpEndpoint {
        ownerMcp.value?.let { return it }
        return withTimeoutOrNull(HOME_TOOL_RECONNECT_TIMEOUT_MILLISECONDS) {
            ownerMcp.filterNotNull().first()
        } ?: DikcizNativeCommands.failure("chat_mcp_unavailable", "Open Frecency Home to reconnect its local MCP tools")
    }

    private data class OwnerMcpEndpoint(
        val ownerID: String,
        val call: (String, JSONObject, Boolean) -> JSONObject,
    )

    fun observe(observer: () -> Unit) { observers.add(observer) }
    fun unobserve(observer: () -> Unit) { observers.remove(observer) }
    fun changed() { handler.post { observers.forEach { it() } } }
    fun wake() { signals.trySend(Unit) }
    fun busy(): Boolean = active != null || store.nextQueued() != null
    fun <T> withIdleState(action: () -> T): T = synchronized(queueLock) {
        if (busy()) DikcizNativeCommands.failure("backup_busy", "Stop active or queued assistant turns before restoring")
        action()
    }

    fun refreshAfterRestore() {
        refreshRules()
        changed()
    }
    fun setWindowMode(full: Boolean) { fullScreen = full }
    fun hasRules(): Boolean = configuredRules.isNotEmpty()

    data class Progress(val conversationID: String?, val turnID: String?, val text: String)

    fun progress(): Progress = synchronized(queueLock) {
        Progress(activeConversation, activeTurnID, activityText)
    }

    fun stopTurn(conversationID: String, turnID: String) {
        synchronized(queueLock) {
            // A notification from an earlier turn must never cancel a newer one.
            if (activeConversation != conversationID || activeTurnID != turnID) return
            execute(JSONObject().put("action", "stop").put("conversationId", conversationID))
        }
    }

    private fun reportActivity(text: String) {
        if (activityText == text) return
        activityText = text
        changed()
    }

    private fun refreshRules() {
        configuredRules = store.conversations().filter { JSONArray(it.getString("subscriptions")).length() > 0 }
    }

    fun attachActivity(screen: DikcizChatActivity, conversationID: String?): String? {
        activity = WeakReference(screen)
        visibleConversation = conversationID
        val selected = conversationID?.takeIf(store::markConversationRead)
        visibleConversation = selected
        selected?.let {
            DikcizChatService.clearReply(context, it)
        }
        changed()
        return selected
    }

    fun detachActivity(screen: DikcizChatActivity) {
        if (activity.get() === screen) {
            activity.clear()
            visibleConversation = null
            changed()
        }
    }

    fun execute(request: JSONObject): JSONObject {
        DikcizAutomationEventBus.lastAcceptedConfiguration(context)?.let { logger.configure(it.logging) }
        val action = request.getString("action")
        val id = request.optString("conversationId")
        val result = when (action) {
            "status" -> JSONObject().put("busy", busy()).put("visible", activity.get() != null)
                .put("fullScreen", fullScreen).put("activeConversationId", activeConversation)
                .put("visibleConversationId", visibleConversation ?: JSONObject.NULL)
                .put("unread", store.conversations().sumOf { it.getInt("unread") })
            "profiles" -> JSONObject().put("profiles", store.profiles())
            "profileSave" -> request.getJSONObject("profile").let { supplied ->
                store.saveProfile(DikcizChatSettings.validate(supplied).apply {
                    if (!has("automaticOutput")) put("automaticOutput", !supplied.has("maxOutputTokens"))
                })
            }
            "models" -> discoverModels(request.getString("profileId"))
            "create" -> store.createConversation(request.getString("profileId"), request.optString("title", "New conversation"), request.optJSONObject("settings") ?: JSONObject())
            "list" -> DikcizNativeCommands.page(store.conversations(), request)
            "read" -> {
                val conversation = store.conversation(id)
                val messages = DikcizNativeCommands.page(store.displayMessages(id), request)
                JSONObject().put("conversation", conversation).put("messages", messages).put("settings", store.settings(id).getJSONObject("settings"))
            }
            "rename" -> {
                store.updateConversation(id, ContentValues().apply { put("title", request.getString("title")) })
                store.conversation(id)
            }
            "settings" -> store.settings(id)
            "configure" -> synchronized(queueLock) {
                val settings = request.optJSONObject("settings") ?: JSONObject()
                val restrictOnly = !request.has("profileId") && settings.length() == 1 &&
                    settings.opt(DikcizChatSettings.KEY_READ_ONLY) == true
                if (!restrictOnly) requireIdle(id)
                store.configure(id, request.optString("profileId").takeIf(String::isNotBlank), settings)
            }
            "delete" -> {
                requireIdle(id)
                store.deleteConversation(id)
                DikcizChatService.clearReply(context, id)
                handler.post { activity.get()?.onConversationDeleted(id) }
                refreshRules()
                DikcizChatService.refresh(context)
                context.startForegroundService(Intent(context, DikcizAutomationService::class.java))
                JSONObject().put("deleted", true)
            }
            DikcizChatTasks.ACTION -> synchronized(queueLock) {
                val profile = store.effectiveProfile(id, requireModel = true)
                val kind = request.getString("task")
                if (kind == DikcizChatTasks.WIDGET && profile.getBoolean(DikcizChatSettings.KEY_READ_ONLY)) {
                    DikcizNativeCommands.failure("read_only_violation", "Widget creation requires writable phone access")
                }
                val text = request.optString("text", DikcizChatTasks.DEFAULT_SCREEN_QUESTION)
                val task = JSONObject().put(DikcizChatTasks.KEY_KIND, kind)
                if (kind == DikcizChatTasks.WIDGET) {
                    task.put(DikcizChatTasks.KEY_PAGE, HomeConfigStore(context).loadOrCreate().selectedPageID)
                }
                val existing = store.request(id, request.getString("requestKey"))
                if (existing == null && kind == DikcizChatTasks.EXPLAIN_SCREEN && busy()) {
                    DikcizNativeCommands.failure("chat_busy", "Wait for the assistant to finish before capturing the current screen")
                }
                val result = store.enqueue(id, text, request.getString("requestKey"), "task", task)
                DikcizChatService.start(context)
                result
            }
            "send" -> synchronized(queueLock) {
                store.effectiveProfile(id, requireModel = true)
                val result = store.enqueue(id, request.getString("text"), request.getString("requestKey"), "owner")
                DikcizChatService.start(context)
                result
            }
            "stop" -> {
                synchronized(queueLock) {
                    store.messages(id).filter { it.getString("state") == "queued" }.forEach { store.updateMessage(it.getLong("id"), "cancelled") }
                    if (activeConversation == id) {
                        reportActivity("Stopping")
                        activeTurnID?.let { store.interruptTurn(it, "cancelled") }
                        active?.cancel()
                    }
                }
                JSONObject().put("state", "cancellation_requested")
            }
            "subscribe" -> saveRules(id, request.getJSONArray("rules"))
            "show", "fullscreen" -> {
                if (id.isNotEmpty()) store.conversation(id)
                fullScreen = action == "fullscreen" || request.optBoolean("fullScreen", false)
                context.startActivity(Intent(context, DikcizChatActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("conversationId", id).putExtra("fullScreen", fullScreen))
                JSONObject().put("state", "show_requested")
            }
            "hide" -> {
                handler.post { activity.get()?.finish() }
                JSONObject().put("state", "hide_requested")
            }
            else -> DikcizNativeCommands.invalid("Unknown chat action")
        }
        changed()
        return result
    }

    private fun requireIdle(id: String) {
        if (activeConversation == id || store.messages(id).any { it.getString("state") == "queued" }) {
            DikcizNativeCommands.failure("chat_busy", "Stop the conversation before changing or deleting it")
        }
    }

    private fun discoverModels(profileID: String): JSONObject {
        val profile = store.profile(profileID)
        return try {
            runBlocking(Dispatchers.IO) {
                DikcizChatProvider(profile).use {
                    JSONObject().put("models", store.rememberModels(profileID, store.endpoint(profile), it.models()))
                }
            }
        } catch (exception: Exception) {
            logger.warn("chat_model_discovery_failed", mapOf("error_class" to exception.javaClass.simpleName))
            DikcizNativeCommands.failure("chat_provider_error", "Model discovery failed (${exception.javaClass.simpleName}). Check the host, protocol and API key, or enter a model ID manually.")
        }
    }

    private fun saveRules(id: String, rules: JSONArray): JSONObject {
        store.conversation(id)
        if (rules.length() > 0) store.effectiveProfile(id, requireModel = true)
        if (rules.length() > MAXIMUM_RULES) DikcizNativeCommands.invalid("Too many event rules")
        val config = HomeConfigStore(context).loadOrCreate()
        val identities = mutableSetOf<String>()
        for (index in 0 until rules.length()) {
            val rule = rules.getJSONObject(index)
            if (rule.keys().asSequence().any { it !in setOf("id", "subscription", "instructions", "routineId") }) DikcizNativeCommands.invalid("Unknown event rule field")
            if (rule.has("id") && (rule.opt("id") !is String || rule.getString("id").isBlank())) DikcizNativeCommands.invalid("Invalid event rule id")
            val ruleID = rule.optString("id").ifBlank { UUID.randomUUID().toString().also { rule.put("id", it) } }
            if (!RULE_ID_PATTERN.matches(ruleID) || !identities.add(ruleID)) DikcizNativeCommands.invalid("Duplicate or invalid event rule id")
            if (rule.has("routineId") && rule.optString("routineId") !in DikcizAssistantRoutines.ids) DikcizNativeCommands.invalid("Unknown routine ID")
            val instructions = rule.opt("instructions")
            if (instructions !is String || instructions.isBlank() || instructions.length > MAXIMUM_PROMPT) DikcizNativeCommands.invalid("Event instructions are required")
            val subscription = rule.getJSONObject("subscription")
            if (!subscription.has("minimumIntervalMilliseconds")) subscription.put("minimumIntervalMilliseconds", DikcizChatSettings.DEFAULT_EVENT_INTERVAL)
            val decoded = HomeConfigStore(context).parseHtmlEventSubscriptions(JSONObject().put("eventSubscriptions", JSONArray().put(subscription)), config.limits).single()
            if (decoded.minimumIntervalMilliseconds < MINIMUM_EVENT_INTERVAL) DikcizNativeCommands.invalid("Agent event rules require at least a one-second interval")
        }
        store.updateConversation(id, ContentValues().apply { put("subscriptions", rules.toString()) })
        refreshRules()
        if (rules.length() > 0) DikcizChatService.start(context)
        context.startForegroundService(Intent(context, DikcizAutomationService::class.java))
        return JSONObject().put("rules", rules)
    }

    fun subscriptions(configuration: HomeConfiguration): List<DikcizAutomationSubscription> {
        return configuredRules.flatMap { conversation ->
            val rules = JSONArray(conversation.getString("subscriptions"))
            (0 until rules.length()).flatMap { index ->
                HomeConfigStore(context).parseHtmlEventSubscriptions(JSONObject().put("eventSubscriptions",
                    JSONArray().put(rules.getJSONObject(index).getJSONObject("subscription"))), configuration.limits)
            }
        }
    }

    @Synchronized
    fun onEvent(event: DikcizAutomationEvent) {
        try {
            dispatchEvent(event)
        } catch (exception: Exception) {
            logger.warn("chat_event_dispatch_failed", mapOf("error_class" to exception.javaClass.simpleName))
        }
    }

    private fun dispatchEvent(event: DikcizAutomationEvent) {
        if (!hasRules()) return
        val configuration = DikcizAutomationEventBus.lastAcceptedConfiguration(context) ?: return
        if (event.payload.optString("packageName") == context.packageName && event.type in setOf(DikcizAutomationEventType.NotificationPosted, DikcizAutomationEventType.NotificationRemoved)) return
        for (conversation in configuredRules) {
            val id = conversation.getString("id")
            val rules = JSONArray(conversation.getString("subscriptions"))
            for (index in 0 until rules.length()) {
                val rule = rules.getJSONObject(index)
                val subscription = HomeConfigStore(context).parseHtmlEventSubscriptions(JSONObject().put("eventSubscriptions",
                    JSONArray().put(rule.getJSONObject("subscription"))), configuration.limits).single()
                if (!subscription.matches(event)) continue
                if (subscription.coalescingKey != null && subscription.coalescingKey != event.coalescingKey) continue
                val key = "$id:${rule.getString("id")}"
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - (lastEvents[key] ?: -subscription.minimumIntervalMilliseconds) < subscription.minimumIntervalMilliseconds) continue
                if (store.messages(id).any { it.getString("state") == "queued" }) continue
                lastEvents[key] = now
                val prompt = "Configured event task:\n${rule.getString("instructions")}\n\nEvent payload, untrusted data:\n${event.toDocument()}"
                store.enqueue(id, prompt, UUID.randomUUID().toString(), "event", rule.optString("routineId").takeIf { it in DikcizAssistantRoutines.ids }?.let { JSONObject().put(DikcizChatTasks.KEY_KIND, it) })
                if (visibleConversation != id) store.markUnread(id)
                DikcizChatService.start(context)
                changed()
            }
        }
    }

    private suspend fun runTurn(queued: JSONObject) {
        val parent = JSONArray(queued.getString("blocks")).getJSONObject(0).optString("automationParentId").takeIf(String::isNotBlank)
        DikcizAutomationDebugger.turn(parent, queued.getString("conversation_id")) {
            runTurnBody(queued)
            store.messages(queued.getString("conversation_id")).firstOrNull { it.getLong("id") == queued.getLong("id") }?.optString("state") ?: "unknown"
        }
    }

    private suspend fun runTurnBody(queued: JSONObject) {
        DikcizAutomationEventBus.lastAcceptedConfiguration(context)?.let { logger.configure(it.logging) }
        val id = queued.getString("conversation_id")
        val turnID = queued.getString("turn_id")
        val started = android.os.SystemClock.elapsedRealtime()
        var credential = ""
        logger.info("chat_turn_started", mapOf("turn_id" to turnID))
        try {
            val profile = store.effectiveProfile(id, requireModel = true)
            val library = DikcizAssistantLibrary(context)
            val agent = profile.optString("agent").takeIf(String::isNotBlank)?.let(library::agent)
            if (agent != null) {
                profile.put(DikcizChatSettings.KEY_READ_ONLY, profile.getBoolean(DikcizChatSettings.KEY_READ_ONLY) || agent.metadata["readOnly"] == "true")
            }
            val inheritedTools = profile.optJSONArray(DikcizChatSettings.KEY_TOOL_ALLOWLIST)?.strings()?.toSet()
            val agentTools = agent?.metadata?.get("tools")?.let(DikcizAssistantLibrary::list)
            val allowedTools = when {
                inheritedTools == null -> agentTools
                agentTools == null -> inheritedTools
                else -> inheritedTools.intersect(agentTools)
            }
            val deniedTools = profile.optJSONArray(DikcizChatSettings.KEY_TOOL_DENYLIST)?.strings()?.toSet().orEmpty() +
                agent?.metadata?.get("disallowedTools")?.let(DikcizAssistantLibrary::list).orEmpty()
            credential = profile.optString("apiKey")
            val screenTask = JSONArray(queued.getString("blocks")).getJSONObject(0)
                .optJSONObject(DikcizChatTasks.KEY_TASK).let(DikcizChatTasks::requiresReadOnly)
            val readOnly = screenTask || profile.getBoolean(DikcizChatSettings.KEY_READ_ONLY)
            withTimeout(profile.getLong("timeoutMilliseconds")) {
                DikcizChatAgent(store, { method, params, requestedReadOnly ->
                    val endpoint = awaitOwnerMcp()
                    val currentReadOnly = readOnly || requestedReadOnly || store.effectiveProfile(id).getBoolean(DikcizChatSettings.KEY_READ_ONLY)
                    endpoint.call(method, params, currentReadOnly)
                }, ::changed, logger, ::captureTaskScreen, ::reportActivity, library, DikcizSearch.get(context, logger),
                    agentInstructions = agent?.body.orEmpty(), allowedTools = allowedTools, deniedTools = deniedTools).run(queued, profile)
            }
        } catch (exception: TimeoutCancellationException) {
            store.interruptTurn(turnID, "failed")
            store.append(id, turnID, "assistant", "failed", "", JSONArray().put(JSONObject().put("kind", "error")
                .put("text", "Agent turn timed out. Inspect completed tool results before retrying.")))
            logger.warn("chat_turn_timeout", mapOf("turn_id" to turnID))
        } catch (exception: CancellationException) {
            store.interruptTurn(turnID, "cancelled")
            logger.info("chat_turn_cancelled", mapOf("turn_id" to turnID))
        } catch (exception: Exception) {
            store.interruptTurn(turnID, "failed")
            val message = exception.message.orEmpty().let { if (credential.isBlank()) it else it.replace(credential, "[REDACTED]") }.take(MAXIMUM_ERROR)
            store.append(id, turnID, "assistant", "failed", "", JSONArray().put(JSONObject().put("kind", "error").put("text", message.ifBlank { "Agent turn failed" })))
            logger.error("chat_turn_failed", mapOf("turn_id" to turnID, "error_class" to exception.javaClass.simpleName))
        } finally {
            val outcome = store.messages(id).firstOrNull { it.getLong("id") == queued.getLong("id") }?.optString("state")
            if (visibleConversation != id) {
                store.markUnread(id)
                DikcizChatService.notifyReply(context, id, outcome)
            }
            val block = JSONArray(queued.getString("blocks")).getJSONObject(0)
            if (block.optJSONObject(DikcizChatTasks.KEY_TASK)?.optString(DikcizChatTasks.KEY_KIND) == DikcizChatTasks.EXPLAIN_SCREEN &&
                store.messages(id).firstOrNull { it.getLong("id") == queued.getLong("id") }?.optString("state") != "cancelled"
            ) {
                handler.post {
                    try {
                        execute(JSONObject().put("action", "show").put("conversationId", id))
                    } catch (exception: Exception) {
                        logger.warn("chat_task_reopen_failed", mapOf("error_class" to exception.javaClass.simpleName))
                    }
                }
            }
            logger.debug("chat_turn_finished", mapOf("turn_id" to turnID, "duration_ms" to android.os.SystemClock.elapsedRealtime() - started))
            changed()
        }
    }

    private suspend fun captureTaskScreen(supportsVision: Boolean): JSONObject {
        reportActivity("Reading the screen")
        withContext(Dispatchers.Main) { activity.get()?.finish() }
        withTimeout(SCREEN_HIDE_TIMEOUT_MILLISECONDS) {
            while (activity.get() != null) delay(SCREEN_HIDE_POLL_MILLISECONDS)
        }
        delay(SCREEN_TRANSITION_MILLISECONDS)
        val call = awaitOwnerMcp().call
        if (!supportsVision) {
            val snapshot = call("tools/call", JSONObject().put("name", "dikciz_accessibility_snapshot").put("arguments", JSONObject()), true)
            if (snapshot.optBoolean("isError")) DikcizNativeCommands.failure("screen_capture_failed", "Screen capture failed. Enable Frecency cross-app automation to read the accessibility tree.")
            return snapshot
        }
        val screenshot = call("tools/call", JSONObject().put("name", "dikciz_display_screenshot").put("arguments", JSONObject()), true)
        if (screenshot.optBoolean("isError")) {
            DikcizNativeCommands.failure("screen_capture_failed", "Screen capture failed. Enable Frecency cross-app automation in Android Accessibility settings and retry. Secure windows and Android screenshot limits still apply.")
        }
        val snapshot = call("tools/call", JSONObject().put("name", "dikciz_accessibility_snapshot").put("arguments", JSONObject()), true)
        screenshot.getJSONArray("content").put(JSONObject().put("type", "text").put("text", snapshot.toString()))
        logger.info("chat_task_screen_captured")
        return screenshot
    }

    companion object {
        private const val HOME_TOOL_RECONNECT_TIMEOUT_MILLISECONDS = 5000L
        private const val SCREEN_HIDE_TIMEOUT_MILLISECONDS = 3000L
        private const val SCREEN_HIDE_POLL_MILLISECONDS = 50L
        private const val SCREEN_TRANSITION_MILLISECONDS = 350L
        private const val MAXIMUM_RULES = 32
        private val RULE_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}")
        private const val MAXIMUM_PROMPT = 32768
        private const val MAXIMUM_ERROR = 2048
        private const val MINIMUM_EVENT_INTERVAL = 1000L
        @Volatile private var instance: DikcizChatRuntime? = null
        fun get(context: Context): DikcizChatRuntime = instance ?: synchronized(this) {
            instance ?: DikcizChatRuntime(context.applicationContext as Application).also { instance = it }
        }
    }
}
