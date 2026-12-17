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
import android.os.PowerManager
import android.os.SystemClock
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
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

    private val leases = LinkedHashMap<String, Lease>()
    private val wakeHistory = ArrayDeque<Long>()

    @Synchronized
    fun attach(context: Context) {
        // Leases are private-storage records cleared on restart: a
        // lease never resurrects after process death.
        runCatching { File(context.filesDir, "control/keep-awake-leases.json").delete() }
        if (receiverRegistered) return
        receiverRegistered = true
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
        return when (type) {
            TYPE_GET -> presence(context, actor)
            TYPE_WAKE -> wake(context, request)
            TYPE_KEEP_AWAKE -> keepAwake(context, request, actor)
            TYPE_KEEP_AWAKE_RELEASE -> release(context, request, actor)
            else -> DikcizNativeCommands.invalid()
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
        var proximityNear: Boolean? = null
        val magnitudes = mutableListOf<Double>()
        val latch = CountDownLatch(1)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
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

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        try {
            proximity?.let {
                manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME)
            }
            accelerometer?.let {
                manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME)
            }
            latch.await(SAMPLE_MILLISECONDS, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            manager.unregisterListener(listener)
        }
        val movement = if (magnitudes.size >= 2) {
            val mean = magnitudes.average()
            sqrt(magnitudes.sumOf { (it - mean) * (it - mean) } / magnitudes.size)
        } else {
            null
        }
        return SensorSample(proximityNear, movement)
    }

    @Synchronized
    private fun wake(context: Context, request: JSONObject): JSONObject {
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
        val power = context.getSystemService(PowerManager::class.java)
        val wasInteractive = power.isInteractive
        @Suppress("DEPRECATION")
        val wakeLock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "dikciz:wake",
        )
        wakeLock.setReferenceCounted(false)
        wakeLock.acquire(5000)
        // Honest outcome: requested is not verified. Poll briefly.
        val deadline = SystemClock.elapsedRealtime() + 1500
        while (!power.isInteractive && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(50)
        }
        return JSONObject()
            .put("state", if (power.isInteractive) "screen_on" else "wake_requested")
            .put("screenOn", power.isInteractive)
            .put("wasScreenOn", wasInteractive)
            .put("reason", request.optString("reason").take(120))
    }

    @Synchronized
    private fun keepAwake(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject {
        pruneLeases(context)
        val actorLabel = actor?.effective?.label ?: "system:unknown"
        val leaseSeconds = request.optInt("leaseSeconds", 300)
        if (leaseSeconds !in 1..MAXIMUM_LEASE_SECONDS) {
            DikcizNativeCommands.invalid("leaseSeconds must be 1..$MAXIMUM_LEASE_SECONDS")
        }
        val existingId = request.optString("leaseId").takeIf { it.isNotEmpty() }
        if (existingId != null) {
            val existing = leases[existingId]
            if (existing == null || (existing.actorLabel != actorLabel && actor?.isOwner != true)) {
                DikcizNativeCommands.failure("lease_not_found", "No such keep-awake lease for this actor")
            }
            val renewed = existing.copy(
                expiresAt = System.currentTimeMillis() + leaseSeconds * 1000L,
            )
            leases[existingId] = renewed
            persistLeases(context)
            updateNotification(context)
            return leaseDocument(renewed).put("state", "renewed")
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
        persistLeases(context)
        updateNotification(context)
        return leaseDocument(lease).put("state", "held")
    }

    @Synchronized
    private fun release(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject {
        pruneLeases(context)
        val actorLabel = actor?.effective?.label ?: "system:unknown"
        val id = request.getString("leaseId")
        val lease = leases[id]
        if (lease == null || (lease.actorLabel != actorLabel && actor?.isOwner != true)) {
            DikcizNativeCommands.failure("lease_not_found", "No such keep-awake lease for this actor")
        }
        leases.remove(id)
        if (lease.wakeLock.isHeld) lease.wakeLock.release()
        persistLeases(context)
        updateNotification(context)
        return JSONObject().put("leaseId", id).put("state", "released")
    }

    @Synchronized
    fun leasesDocument(actorLabel: String?): JSONArray {
        val now = System.currentTimeMillis()
        return JSONArray(leases.values
            .filter { it.expiresAt > now && (actorLabel == null || it.actorLabel == actorLabel) }
            .map { leaseDocument(it) })
    }

    private fun leaseDocument(lease: Lease): JSONObject = JSONObject()
        .put("leaseId", lease.id).put("actor", lease.actorLabel)
        .put("reason", lease.reason).put("expiresAt", lease.expiresAt)

    private fun pruneLeases(context: Context) {
        val now = System.currentTimeMillis()
        val expired = leases.values.filter { it.expiresAt <= now }
        expired.forEach { lease ->
            leases.remove(lease.id)
            if (lease.wakeLock.isHeld) lease.wakeLock.release()
        }
        if (expired.isNotEmpty()) {
            persistLeases(context)
            updateNotification(context)
        }
    }

    private fun persistLeases(context: Context) {
        val control = File(context.filesDir, "control").apply { mkdirs() }
        val document = JSONObject().put("leases", leasesDocument(null))
        runCatching {
            File(control, "keep-awake-leases.json")
                .writeText(document.toString())
        }
    }

    private fun updateNotification(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (leases.isEmpty()) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "Keep awake", NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val latest = leases.values.maxByOrNull { it.expiresAt }
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Frecency is keeping the screen awake")
            .setContentText(
                "${leases.size} lease(s); latest expires " +
                    java.text.DateFormat.getTimeInstance().format(
                        java.util.Date(latest?.expiresAt ?: 0),
                    ),
            )
            .setOngoing(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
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
        ),
        DikcizNativeCommands.Definition(
            TYPE_WAKE, "dikciz_wake",
            "Wake the screen with a bounded wake lease and report screen_on only when verified, " +
                "otherwise wake_requested. Rate-limited. Explicit command.wake grant only.",
            mapOf("reason" to text(120).put("description", "Why the screen is being woken; recorded in audit metadata summary only.")),
            readOnly = false,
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
        ),
        DikcizNativeCommands.Definition(
            TYPE_KEEP_AWAKE_RELEASE, "dikciz_keep_awake_release",
            "Release one of your keep-awake leases early. Explicit command.keepAwakeRelease grant only.",
            mapOf("leaseId" to text(36)),
            setOf("leaseId"),
            readOnly = false,
        ),
    )
}
