package org.fossify.home.dikciz

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Version-aware crash-loop guard (P1-T4, NB3).
 *
 * Records uncaught crashes in app-private
 * `filesDir/crash-loop-state.json` (zero storage permission, zero
 * storage-mode resolution, so it works exactly when shared
 * storage is the thing that is broken). Three crashes within ten
 * minutes arm a one-shot auto Safe Mode for the next process
 * start; the ring then clears so Safe Mode itself cannot
 * re-trigger forever. The ring and any armed Safe Mode reset
 * automatically when `versionCode`/`lastUpdateTime` changes (an
 * update must not inherit the old build's crash loop) and when an
 * intentional `frecency_restart` executes.
 *
 * Pure Kotlin with an injectable clock for JVM tests; all state
 * IO is fail-safe (a corrupt/unwritable state file means normal
 * boot, never a crash in the crash path).
 */
internal class DikcizCrashLoopGuard(
    private val stateFile: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class State(
        val versionCode: Long,
        val lastUpdateTime: Long,
        val crashes: List<Long>,
        val autoSafeModePending: Boolean,
    )

    /** Record one uncaught crash; true when Safe Mode just armed. */
    @Synchronized
    fun recordCrash(versionCode: Long, lastUpdateTime: Long): Boolean {
        val now = clock()
        val previous = load(versionCode, lastUpdateTime)
        val recent = previous.crashes.filter { now - it in 0..WINDOW_MILLISECONDS }
        val crashes = recent + now
        val armed = crashes.size >= CRASH_THRESHOLD
        save(
            State(
                versionCode = versionCode,
                lastUpdateTime = lastUpdateTime,
                crashes = if (armed) emptyList() else crashes,
                autoSafeModePending = previous.autoSafeModePending || armed,
            ),
        )
        return armed
    }

    /**
     * One-shot: true exactly once after the guard armed, for the
     * next process start. A version/install change disarms.
     */
    @Synchronized
    fun consumeAutoSafeMode(versionCode: Long, lastUpdateTime: Long): Boolean {
        val state = load(versionCode, lastUpdateTime)
        if (!state.autoSafeModePending) return false
        save(state.copy(autoSafeModePending = false))
        return true
    }

    /** Intentional restart: the owner/agent asked for this cycle. */
    @Synchronized
    fun reset(versionCode: Long, lastUpdateTime: Long) {
        save(
            State(
                versionCode = versionCode,
                lastUpdateTime = lastUpdateTime,
                crashes = emptyList(),
                autoSafeModePending = false,
            ),
        )
    }

    private fun load(versionCode: Long, lastUpdateTime: Long): State {
        val empty = State(versionCode, lastUpdateTime, emptyList(), false)
        if (!DikcizAtomicFiles.exists(stateFile)) return empty
        val parsed = runCatching {
            val document = JSONObject(
                DikcizAtomicFiles.readBounded(stateFile, MAXIMUM_STATE_BYTES)
                    .toString(Charsets.UTF_8),
            )
            val crashes = document.optJSONArray(KEY_CRASHES) ?: JSONArray()
            State(
                versionCode = document.optLong(KEY_VERSION_CODE, -1L),
                lastUpdateTime = document.optLong(KEY_LAST_UPDATE_TIME, -1L),
                crashes = (0 until crashes.length()).map { crashes.optLong(it) },
                autoSafeModePending = document.optBoolean(KEY_AUTO_SAFE_MODE),
            )
        }.getOrNull() ?: return empty
        // NB3: an update/reinstall starts with a clean ring.
        return if (parsed.versionCode != versionCode ||
            parsed.lastUpdateTime != lastUpdateTime
        ) {
            empty
        } else {
            parsed
        }
    }

    private fun save(state: State) {
        runCatching {
            val document = JSONObject()
                .put(KEY_VERSION_CODE, state.versionCode)
                .put(KEY_LAST_UPDATE_TIME, state.lastUpdateTime)
                .put(KEY_CRASHES, JSONArray(state.crashes))
                .put(KEY_AUTO_SAFE_MODE, state.autoSafeModePending)
            DikcizAtomicFiles.write(
                stateFile,
                document.toString().toByteArray(Charsets.UTF_8),
            )
        }
    }

    companion object {
        const val CRASH_THRESHOLD = 3
        const val WINDOW_MILLISECONDS = 600_000L
        const val STATE_FILE_NAME = "crash-loop-state.json"
        private const val MAXIMUM_STATE_BYTES = 16_384
        private const val KEY_VERSION_CODE = "versionCode"
        private const val KEY_LAST_UPDATE_TIME = "lastUpdateTime"
        private const val KEY_CRASHES = "crashes"
        private const val KEY_AUTO_SAFE_MODE = "autoSafeModePending"

        // Process-wide holder attached by DikcizApplication before
        // any subsystem starts, so the crash handler can record
        // from the first possible crash.
        @Volatile
        private var processGuard: DikcizCrashLoopGuard? = null

        @Volatile
        private var processVersionCode: Long = -1L

        @Volatile
        private var processLastUpdateTime: Long = -1L

        @Volatile
        private var autoSafeModePending: Boolean = false

        fun attach(filesDir: File, versionCode: Long, lastUpdateTime: Long) {
            val guard = DikcizCrashLoopGuard(File(filesDir, STATE_FILE_NAME))
            processGuard = guard
            processVersionCode = versionCode
            processLastUpdateTime = lastUpdateTime
            autoSafeModePending =
                guard.consumeAutoSafeMode(versionCode, lastUpdateTime)
        }

        /** Called from the uncaught-exception handler; never throws. */
        fun recordProcessCrash() {
            runCatching {
                processGuard?.recordCrash(
                    processVersionCode,
                    processLastUpdateTime,
                )
            }
        }

        /** One-shot for the first Home activity in this process. */
        fun consumeAutoSafeModePending(): Boolean {
            val pending = autoSafeModePending
            autoSafeModePending = false
            return pending
        }

        /** Intentional frecency_restart resets the ring (NB3). */
        fun resetForIntentionalRestart() {
            runCatching {
                processGuard?.reset(processVersionCode, processLastUpdateTime)
            }
            autoSafeModePending = false
        }
    }
}
