package org.fossify.home.dikciz

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/**
 * Presence / in-hand signal + wake leases (design §3.7, §10.2).
 * In-hand detection is a heuristic over existing sensors
 * (proximity/accelerometer/gravity — no permission for these) plus
 * screen state and recent interaction. It reports confidence, never
 * certainty. Sampling is on demand over a short window, not
 * always-on: the battery budget is a stated design constraint, so
 * there is no continuous sensor registration outside a sample or an
 * explicitly held keep-awake lease.
 */
internal object DikcizPresence {
    const val TYPE_GET = "presenceGet"
    const val TYPE_WAKE = "wake"
    const val TYPE_KEEP_AWAKE = "keepAwake"
    const val TYPE_KEEP_AWAKE_RELEASE = "keepAwakeRelease"
    val TYPES = setOf(TYPE_GET, TYPE_WAKE, TYPE_KEEP_AWAKE, TYPE_KEEP_AWAKE_RELEASE)

    private const val SAMPLE_MILLISECONDS = 350L
    // Main-thread callers wait at most this long: the work itself
    // is bounded (350 ms sample, 1.5 s wake poll), so 2 s covers
    // it without approaching ANR territory. The old 10 s wait
    // could freeze the UI, and a lease created after that timeout
    // was a side effect the caller was told had failed.
    private const val EXECUTE_TIMEOUT_MILLISECONDS = 2000L
    private const val MAXIMUM_LEASE_SECONDS = 1800
    private const val MAXIMUM_LEASES_PER_ACTOR = 4
    private const val MAXIMUM_LEASES = 16
    private const val WAKE_LIMIT_PER_MINUTE = 6
    private const val NOTIFICATION_ID = DikcizNotificationIds.KEEP_AWAKE
    private const val CHANNEL_ID = "dikciz-keep-awake"

    @Volatile private var lastUserPresentAt: Long = 0
    @Volatile private var lastScreenOnAt: Long = 0
    @Volatile private var lastInteractionAt: Long = 0
    @Volatile private var receiverRegistered = false

    private data class Lease(
        val id: String,
        val actorLabel: String,
        val reason: String,
        val expiresAt: Long,
        val wakeLock: PowerManager.WakeLock,
    )

    /** Guards leases, wakeHistory, expiry scheduling and attach state. */
    private val lock = Any()
    private val leases = LinkedHashMap<String, Lease>()
    private val wakeHistory = ArrayDeque<Long>()
    @Volatile private var attached = false
    @Volatile private var applicationContext: Context? = null
    private var expiryTimer: ScheduledExecutorService? = null
    private var expiryFuture: ScheduledFuture<*>? = null

    /**
     * Background executor for presence/wake work: these commands are
     * background types, and a caller that happens to be on the main
     * thread (owner UI, a widget bridge) must not run sensor waits
     * or the wake poll there. The synchronous caller still waits for
     * the bounded result; the work itself never runs on main.
     */
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dikciz-presence").apply { isDaemon = true }
    }

    fun attach(context: Context) {
        synchronized(lock) {
            applicationContext = context.applicationContext
            if (attached) {
                // attach() runs on every command; it must not delete
                // the persisted lease record out from under live
                // leases (that made the on-disk record lie). Only the
                // first attach of a process clears the record a dead
                // process left behind: leases never resurrect.
                return
            }
            attached = true
            runCatching {
                File(context.filesDir, "control/keep-awake-leases.json").delete()
            }
            if (receiverRegistered) return
            receiverRegistered = true
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_USER_PRESENT -> {
                        lastUserPresentAt = System.currentTimeMillis()
                        noteInteraction()
                    }
                    Intent.ACTION_SCREEN_ON -> lastScreenOnAt = System.currentTimeMillis()
                }
            }
        }
        context.applicationContext.registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
            },
        )
    }

    fun noteInteraction() {
        lastInteractionAt = System.currentTimeMillis()
    }

    /** Pure heuristic, unit-tested: signals in, state+confidence out. */
    internal fun classify(
        screenOn: Boolean,
        keyguardLocked: Boolean,
        proximityNear: Boolean?,
        movement: Double?,
        recentInteraction: Boolean,
    ): Pair<String, String> {
        if (!screenOn || keyguardLocked) return "unknown" to "low"
        val moving = movement?.let { it > 0.35 }
        return when {
            proximityNear == true && moving == true -> "inHand" to "high"
            proximityNear == true && recentInteraction -> "inHand" to "medium"
            proximityNear == false && moving == false && !recentInteraction ->
                "onSurface" to "medium"
            proximityNear == false && moving == true -> "inHand" to "medium"
            recentInteraction && moving == true -> "inHand" to "medium"
            proximityNear == false && moving == false -> "onSurface" to "low"
            else -> "unknown" to "low"
        }
    }

    fun execute(context: Context, type: String, request: JSONObject, actor: DikcizActor?): JSONObject {
        attach(context)
        if (Looper.myLooper() == Looper.getMainLooper()) {
            // Background command types never execute on main, whoever
            // called: sensor sampling waits and the wake poll would
            // block (and, for main-looper sensor callbacks, starve)
            // the UI thread. Bounded wait for the bounded work.
            // On timeout/interrupt the work is abandoned: the
            // worker checks the flag before any wake/lease side
            // effect, so a caller told "timed out" never finds a
            // lease created behind its back. cancel(true) alone
            // cannot promise that (interrupt does not stop a
            // synchronized lease creation already queued).
            val abandoned = java.util.concurrent.atomic.AtomicBoolean()
            val future = worker.submit<JSONObject> {
                executeOffMain(context, type, request, actor) { abandoned.get() }
            }
            return try {
                future.get(EXECUTE_TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS)
            } catch (exception: java.util.concurrent.ExecutionException) {
                throw exception.cause ?: exception
            } catch (_: java.util.concurrent.TimeoutException) {
                abandoned.set(true)
                future.cancel(true)
                DikcizNativeCommands.failure(
                    "presence_timeout", "Presence/wake work did not finish in time",
                )
            } catch (_: InterruptedException) {
                abandoned.set(true)
                future.cancel(true)
                Thread.currentThread().interrupt()
                DikcizNativeCommands.failure("interrupted", "Presence/wake wait was interrupted")
            }
        }
        return executeOffMain(context, type, request, actor) { false }
    }

    private fun executeOffMain(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
        abandoned: () -> Boolean,
    ): JSONObject = when (type) {
        TYPE_GET -> presence(context, actor)
        TYPE_WAKE -> {
            requireNotAbandoned(abandoned)
            wake(context, request)
        }
        TYPE_KEEP_AWAKE -> keepAwake(context, request, actor, abandoned)
        // Release is the safe direction: honour it even if the
        // caller stopped waiting.
        TYPE_KEEP_AWAKE_RELEASE -> release(context, request, actor)
        else -> DikcizNativeCommands.invalid()
    }

    private fun requireNotAbandoned(abandoned: () -> Boolean) {
        if (abandoned()) {
            DikcizNativeCommands.failure(
                "presence_timeout", "Presence/wake work was abandoned by its caller",
            )
        }
    }

    /**
     * Input-injecting command/action types gated by presence
     * (design §3.7). Accessibility gesture/global-action names are
     * automation action types reached through scripts and
     * automationDispatch, not ordinary commands; every path that
     * can inject input names one of these at the gate.
     */
    val INPUT_INJECTION_TYPES = setOf(
        "tap", "longPress", "setText", "scrollBy", "scrollTo",
        "accessibilityAction", "accessibilityGesture",
        "accessibilityGlobalAction",
    )

    @Volatile
    private var gateSampleAt = 0L

    @Volatile
    private var gateSample: JSONObject? = null

    /**
     * Hard gate for input injection (T2): no injection while the
     * keyguard is locked, and none while the phone is in hand with
     * high confidence — the owner is holding it, so a remote tap
     * fights their fingers. Owner-UI actors are exempt (the physical
     * tap is the owner). Unknown/low-confidence presence allows, so
     * emulator and desk automation keep working. Samples are cached
     * two seconds so input sequences do not pay the sensor window
     * per command.
     */
    fun requireInputAllowed(context: Context, actor: DikcizActor?, type: String) {
        if (type !in INPUT_INJECTION_TYPES) return
        if (actor?.effective?.kind == DikcizActorKind.OwnerUi) return
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        if (keyguard.isKeyguardLocked) {
            throw DikcizAutomationRequestException(
                "presence_gate",
                "Input injection is denied while the keyguard is locked",
            )
        }
        val now = System.currentTimeMillis()
        val sample = gateSample?.takeIf { now - gateSampleAt < 2000 }
            ?: execute(context, TYPE_GET, JSONObject(), actor).also {
                gateSample = it
                gateSampleAt = now
            }
        val inHand = sample.optJSONObject("phoneInHand")
        if (inHand?.optString("state") == "inHand" &&
            inHand.optString("confidence") == "high"
        ) {
            throw DikcizAutomationRequestException(
                "presence_gate",
                "Input injection is denied while the phone is in hand " +
                    "(high confidence); retry when it is set down",
            )
        }
    }

    /**
     * Policy context sample: true/false when the classifier is
     * confident, null when unknown (policy fails closed on null).
     * Shares the input gate's two-second cache so a burst of
     * policy-checked calls pays one sensor window.
     */
    fun inHandForPolicy(context: Context): Boolean? {
        val now = System.currentTimeMillis()
        val sample = gateSample?.takeIf { now - gateSampleAt < 2000 }
            ?: presence(context, null).also {
                gateSample = it
                gateSampleAt = now
            }
        val inHand = sample.optJSONObject("phoneInHand") ?: return null
        return when (inHand.optString("state")) {
            "inHand" -> true
            "onSurface" -> false
            else -> null
        }
    }

    fun presence(context: Context, actor: DikcizActor?): JSONObject {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val screenOn = power.isInteractive
        val locked = keyguard.isKeyguardLocked
        val sample = if (screenOn && !locked) sampleSensors(context) else SensorSample(null, null)
        val now = System.currentTimeMillis()
        val recentInteraction = lastInteractionAt > 0 && now - lastInteractionAt < 30000 ||
            lastUserPresentAt > 0 && now - lastUserPresentAt < 30000
        val (state, confidence) = classify(
            screenOn, locked, sample.proximityNear, sample.movement, recentInteraction,
        )
        val signals = JSONArray()
        if (sample.proximityNear != null) {
            signals.put(if (sample.proximityNear) "proximityNear" else "proximityFar")
        }
        sample.movement?.let { signals.put("movement:${"%.2f".format(it)}") }
        if (recentInteraction) signals.put("recentInteraction")
        if (screenOn) signals.put("screenOn")
        return JSONObject()
            .put("screenOn", screenOn)
            .put("keyguardLocked", locked)
            .put("userPresent", lastUserPresentAt > 0 && now - lastUserPresentAt < 5 * 60000)
            .put("lastUserPresentAt", if (lastUserPresentAt > 0) lastUserPresentAt else JSONObject.NULL)
            .put("lastInteractionAt", if (lastInteractionAt > 0) lastInteractionAt else JSONObject.NULL)
            .put(
                "phoneInHand",
                JSONObject().put("state", state).put("confidence", confidence)
                    .put("signals", signals)
                    .put("heuristic", true),
            )
            // Fail closed: only the owner sees every lease (and its
            // reason text); anyone else sees only their own.
            .put(
                "keepAwakeLeases",
                leasesDocument(
                    actorLabel = if (actor?.effective?.isOwner == true) null
                        else actor?.effective?.label ?: "",
                ),
            )
    }

    private data class SensorSample(val proximityNear: Boolean?, val movement: Double?)

    private fun sampleSensors(context: Context): SensorSample {
        val manager = context.getSystemService(SensorManager::class.java)
            ?: return SensorSample(null, null)
        val proximity = manager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (proximity == null && accelerometer == null) return SensorSample(null, null)
        // Callbacks run on a dedicated handler thread, never the
        // caller's looper: registering without a handler delivers to
        // the main looper, which the sampling wait would then starve.
        // Shared sample state is guarded; the wait below only bounds
        // the window, it is not a happens-before edge by itself.
        val sampleLock = Any()
        var proximityNear: Boolean? = null
        val magnitudes = mutableListOf<Double>()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                synchronized(sampleLock) {
                    when (event.sensor.type) {
                        Sensor.TYPE_PROXIMITY -> {
                            val maximum = event.sensor.maximumRange
                            proximityNear = event.values.firstOrNull()?.let { it < maximum }
                        }
                        Sensor.TYPE_ACCELEROMETER -> {
                            if (event.values.size >= 3) {
                                val (x, y, z) = event.values
                                magnitudes += sqrt(
                                    (x * x + y * y + z * z).toDouble(),
                                )
                            }
                        }
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val thread = HandlerThread("dikciz-presence-sensors").apply { start() }
        try {
            val handler = Handler(thread.looper)
            proximity?.let {
                manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
            accelerometer?.let {
                manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
            Thread.sleep(SAMPLE_MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            manager.unregisterListener(listener)
            thread.quitSafely()
        }
        return synchronized(sampleLock) {
            val movement = if (magnitudes.size >= 2) {
                val mean = magnitudes.average()
                sqrt(magnitudes.sumOf { (it - mean) * (it - mean) } / magnitudes.size)
            } else {
                null
            }
            SensorSample(proximityNear, movement)
        }
    }

    private fun wake(context: Context, request: JSONObject): JSONObject {
        // Rate-limit bookkeeping under lock; the poll sleep is not:
        // holding the lease lock while sleeping would stall every
        // other presence/lease call behind one wake.
        synchronized(lock) {
            val now = SystemClock.elapsedRealtime()
            while (wakeHistory.isNotEmpty() && now - wakeHistory.first() > 60000) {
                wakeHistory.removeFirst()
            }
            if (wakeHistory.size >= WAKE_LIMIT_PER_MINUTE) {
                DikcizNativeCommands.failure(
                    "wake_rate_limited",
                    "Wake is rate-limited to $WAKE_LIMIT_PER_MINUTE per minute",
                )
            }
            wakeHistory.addLast(now)
        }
        val power = context.getSystemService(PowerManager::class.java)
        val wasInteractive = power.isInteractive
        @Suppress("DEPRECATION")
        val wakeLock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "dikciz:wake",
        )
        wakeLock.setReferenceCounted(false)
        wakeLock.acquire(5000)
        // Honest outcome: requested is not verified. Poll briefly,
        // off the main thread (execute() guarantees that; a direct
        // main-thread caller gets the unverified state, not a sleep).
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val deadline = SystemClock.elapsedRealtime() + 1500
            while (!power.isInteractive && SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(50)
            }
        }
        return JSONObject()
            .put("state", if (power.isInteractive) "screen_on" else "wake_requested")
            .put("screenOn", power.isInteractive)
            .put("wasScreenOn", wasInteractive)
            .put("reason", request.optString("reason").take(120))
    }

    /** Effective-actor owner check: wrappers delegate, never widen. */
    internal fun mayManageLease(
        leaseActorLabel: String,
        actorLabel: String,
        effectiveOwner: Boolean,
    ): Boolean = leaseActorLabel == actorLabel || effectiveOwner

    private fun keepAwake(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
        abandoned: () -> Boolean,
    ): JSONObject =
        synchronized(lock) {
            // Checked inside the lock, immediately before any wake
            // lock is acquired: if the caller already timed out,
            // no lease is created or renewed.
            requireNotAbandoned(abandoned)
            pruneLeasesLocked(context)
            val actorLabel = actor?.effective?.label ?: "system:unknown"
            val effectiveOwner = actor?.effective?.isOwner == true
            val leaseSeconds = request.optInt("leaseSeconds", 300)
            if (leaseSeconds !in 1..MAXIMUM_LEASE_SECONDS) {
                DikcizNativeCommands.invalid("leaseSeconds must be 1..$MAXIMUM_LEASE_SECONDS")
            }
            val existingId = request.optString("leaseId").takeIf { it.isNotEmpty() }
            if (existingId != null) {
                val existing = leases[existingId]
                if (existing == null ||
                    !mayManageLease(existing.actorLabel, actorLabel, effectiveOwner)
                ) {
                    DikcizNativeCommands.failure(
                        "lease_not_found", "No such keep-awake lease for this actor",
                    )
                }
                // Renewal must re-acquire the wake lock for the new
                // term: the original timed acquire still expires on
                // its first schedule, so extending only the record
                // would report a held lease over a released lock.
                if (existing.wakeLock.isHeld) existing.wakeLock.release()
                existing.wakeLock.acquire(leaseSeconds * 1000L + 5000)
                val renewed = existing.copy(
                    reason = request.optString("reason").take(120)
                        .ifEmpty { existing.reason },
                    expiresAt = System.currentTimeMillis() + leaseSeconds * 1000L,
                )
                leases[existingId] = renewed
                persistLeasesLocked(context)
                val notified = updateNotificationLocked(context)
                scheduleExpiryLocked()
                return leaseDocument(renewed).put("state", "renewed")
                    .put("notificationPosted", notified)
            }
            if (leases.values.count { it.actorLabel == actorLabel } >= MAXIMUM_LEASES_PER_ACTOR ||
                leases.size >= MAXIMUM_LEASES
            ) {
                DikcizNativeCommands.failure("lease_capacity", "Keep-awake lease capacity reached")
            }
            val power = context.getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            val wakeLock = power.newWakeLock(
                PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "dikciz:keep-awake",
            )
            wakeLock.setReferenceCounted(false)
            wakeLock.acquire(leaseSeconds * 1000L + 5000)
            val lease = Lease(
                id = UUID.randomUUID().toString(),
                actorLabel = actorLabel,
                reason = request.optString("reason").take(120),
                expiresAt = System.currentTimeMillis() + leaseSeconds * 1000L,
                wakeLock = wakeLock,
            )
            leases[lease.id] = lease
            persistLeasesLocked(context)
            val notified = updateNotificationLocked(context)
            scheduleExpiryLocked()
            leaseDocument(lease).put("state", "held")
                .put("notificationPosted", notified)
        }

    private fun release(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject =
        synchronized(lock) {
            pruneLeasesLocked(context)
            val actorLabel = actor?.effective?.label ?: "system:unknown"
            val effectiveOwner = actor?.effective?.isOwner == true
            val id = request.getString("leaseId")
            val lease = leases[id]
            if (lease == null ||
                !mayManageLease(lease.actorLabel, actorLabel, effectiveOwner)
            ) {
                DikcizNativeCommands.failure(
                    "lease_not_found", "No such keep-awake lease for this actor",
                )
            }
            leases.remove(id)
            if (lease.wakeLock.isHeld) lease.wakeLock.release()
            persistLeasesLocked(context)
            updateNotificationLocked(context)
            scheduleExpiryLocked()
            JSONObject().put("leaseId", id).put("state", "released")
        }

    fun leasesDocument(actorLabel: String?): JSONArray = synchronized(lock) {
        leasesDocumentLocked(actorLabel)
    }

    private fun leasesDocumentLocked(actorLabel: String?): JSONArray {
        val now = System.currentTimeMillis()
        return JSONArray(leases.values
            .filter { it.expiresAt > now && (actorLabel == null || it.actorLabel == actorLabel) }
            .map { leaseDocument(it) })
    }

    private fun leaseDocument(lease: Lease): JSONObject = JSONObject()
        .put("leaseId", lease.id).put("actor", lease.actorLabel)
        .put("reason", lease.reason).put("expiresAt", lease.expiresAt)

    /**
     * Expiry is timer-driven, not next-command-driven: at the
     * earliest lease expiry the lock is released, the record
     * rewritten and the ongoing notification updated or cancelled,
     * so neither the notification nor the persisted record claims a
     * lease past its term. Rescheduled on every lease change.
     */
    private fun scheduleExpiryLocked() {
        expiryFuture?.cancel(false)
        expiryFuture = null
        val earliest = leases.values.minOfOrNull { it.expiresAt } ?: return
        val timer = expiryTimer ?: Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "dikciz-keep-awake-expiry").apply { isDaemon = true }
        }.also { expiryTimer = it }
        val delay = (earliest - System.currentTimeMillis()).coerceAtLeast(0)
        expiryFuture = timer.schedule(
            {
                runCatching {
                    synchronized(lock) {
                        applicationContext?.let { context ->
                            pruneLeasesLocked(context)
                            scheduleExpiryLocked()
                        }
                    }
                }
            },
            delay,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun pruneLeasesLocked(context: Context) {
        val now = System.currentTimeMillis()
        val expired = leases.values.filter { it.expiresAt <= now }
        expired.forEach { lease ->
            leases.remove(lease.id)
            if (lease.wakeLock.isHeld) lease.wakeLock.release()
        }
        if (expired.isNotEmpty()) {
            persistLeasesLocked(context)
            updateNotificationLocked(context)
        }
    }

    private fun persistLeasesLocked(context: Context) {
        val control = File(context.filesDir, "control").apply { mkdirs() }
        val document = JSONObject().put("leases", leasesDocumentLocked(null))
        runCatching {
            File(control, "keep-awake-leases.json")
                .writeText(document.toString())
        }
    }

    /**
     * Returns whether a notification is actually posted. Expired
     * leases are pruned by callers first, so the count and latest
     * expiry never describe a lease past its term; a denied
     * notification permission reports false instead of claiming the
     * visible-notification guarantee held.
     */
    private fun updateNotificationLocked(context: Context): Boolean {
        // Channel/build failures report notificationPosted=false;
        // they never throw into a command or the expiry timer.
        return try {
            updateNotificationChecked(context)
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun updateNotificationChecked(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return false
        val now = System.currentTimeMillis()
        val live = leases.values.filter { it.expiresAt > now }
        if (live.isEmpty()) {
            manager.cancel(NOTIFICATION_ID)
            return false
        }
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "Keep awake", NotificationManager.IMPORTANCE_LOW,
            ),
        )
        if (!manager.areNotificationsEnabled()) return false
        val latest = live.maxByOrNull { it.expiresAt }
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Frecency is keeping the screen awake")
            .setContentText(
                "${live.size} lease(s); latest expires " +
                    java.text.DateFormat.getTimeInstance().format(
                        java.util.Date(latest?.expiresAt ?: 0),
                    ),
            )
            .setOngoing(true)
            .build()
        return runCatching {
            manager.notify(NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
    }

    private fun text(maximum: Int) = JSONObject().put("type", "string").put("maxLength", maximum)
    private fun integer(minimum: Int, maximum: Int, default: Int? = null) =
        JSONObject().put("type", "integer").put("minimum", minimum).put("maximum", maximum)
            .apply { default?.let { put("default", it) } }

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            TYPE_GET, "dikciz_presence_get",
            "Read screen/keyguard/user-present state and a heuristic phone-in-hand signal " +
                "(inHand/onSurface/unknown with confidence and the signals used; never certainty). " +
                "Sampling is on demand over a short sensor window, not continuous monitoring. " +
                "Explicit command.presenceGet grant only; not widget-safe.",
            emptyMap(),
            mainThread = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_WAKE, "dikciz_wake",
            "Wake the screen with a bounded wake lease and report screen_on only when verified, " +
                "otherwise wake_requested. Rate-limited. Explicit command.wake grant only.",
            mapOf("reason" to text(120).put("description", "Why the screen is being woken; recorded in audit metadata summary only.")),
            readOnly = false,
            mainThread = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_KEEP_AWAKE, "dikciz_keep_awake",
            "Hold a bounded keep-awake lease (max 1800 seconds, per-actor cap, visible notification, " +
                "auto-expire, cleared on restart). Pass leaseId to renew your own lease. " +
                "Explicit command.keepAwake grant only.",
            mapOf(
                "leaseSeconds" to integer(1, MAXIMUM_LEASE_SECONDS, 300),
                "reason" to text(120),
                "leaseId" to text(36).put("description", "Existing lease to renew."),
            ),
            readOnly = false,
            mainThread = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_KEEP_AWAKE_RELEASE, "dikciz_keep_awake_release",
            "Release one of your keep-awake leases early. Explicit command.keepAwakeRelease grant only.",
            mapOf("leaseId" to text(36)),
            setOf("leaseId"),
            readOnly = false,
            mainThread = false,
        ),
    )
}
