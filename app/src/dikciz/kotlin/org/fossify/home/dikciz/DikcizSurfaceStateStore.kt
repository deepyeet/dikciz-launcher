package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persisted surface state (SURF-T, amendment §8):
 * `filesDir/frecency/surface-state-v1.json`, schema 1,
 * `{schema, savedAtMs, taskbar: {"<V>": state},
 * frequent: {"<widgetId>": state}}`.
 *
 * Package names, slots and times only. It stays on the
 * device: `allowBackup` is false and the backup collector
 * only archives the public home roots, so this file is
 * never backed up (explicit exclusion in
 * [DikcizBackups.isVolatileArchivePath] as a second line),
 * and it never enters an MCP result (§3.4).
 *
 * Validation is strict and total: a corrupt, foreign-schema,
 * stale (older than 7 days), future-dated or oversized
 * document is discarded whole and the first commit starts
 * fresh. Persisted state can never brick Home: every read
 * failure is "no state", every write failure is silent.
 */
internal object DikcizSurfaceStateStore {

    const val SCHEMA = 1
    const val RELATIVE_PATH = "frecency/surface-state-v1.json"
    const val MAXIMUM_BYTES = 16 * 1024
    const val MAXIMUM_AGE_MS = 7L * 24 * 60 * 60 * 1000

    /** Taskbar state is kept for the two most recent V (§2.2 G-3). */
    const val MAXIMUM_TASKBAR_VARIANTS = 2
    private const val MAXIMUM_SLOTS = 16

    /** Decoder bound for every index map; writes cap here. */
    internal const val MAXIMUM_SLOT_HOMES = 256
    private const val MAXIMUM_FREQUENT_WIDGETS = 32

    /**
     * Whole document. [taskbar] keys are visible-slot counts
     * in most-recent-first order; [frequent] is carried for
     * SURF-F and preserved verbatim by SURF-T commits.
     */
    internal data class State(
        val savedAtMs: Long = 0L,
        val taskbar: Map<Int, TaskbarState> = emptyMap(),
        val frequent: Map<String, FrequentState> = emptyMap(),
    ) {
        fun taskbarFor(visibleSlots: Int): TaskbarState? =
            taskbar[visibleSlots]

        /**
         * Record a committed taskbar state for [visibleSlots]
         * as the most recent variant, dropping variants past
         * the two most recent V values.
         */
        fun withTaskbar(
            visibleSlots: Int,
            state: TaskbarState,
            nowMs: Long,
        ): State {
            val variants = LinkedHashMap<Int, TaskbarState>()
            variants[visibleSlots] = state
            for ((slots, existing) in taskbar) {
                if (slots != visibleSlots &&
                    variants.size < MAXIMUM_TASKBAR_VARIANTS
                ) {
                    variants[slots] = existing
                }
            }
            return copy(savedAtMs = nowMs, taskbar = variants)
        }

        /** Drop every trace of [packageName] (CT-4 prune). */
        fun withoutPackage(packageName: String): State = copy(
            taskbar = taskbar.mapValues { (_, state) ->
                TaskbarState(
                    recency = state.recency.map {
                        it?.takeIf { pkg -> pkg != packageName }
                    },
                    smart = state.smart.map {
                        it?.takeIf { pkg -> pkg != packageName }
                    },
                    slotHome = state.slotHome - packageName,
                )
            },
            frequent = frequent.mapValues { (_, state) ->
                FrequentState(
                    cells = state.cells.map {
                        it?.takeIf { pkg -> pkg != packageName }
                    },
                    homeCell = state.homeCell - packageName,
                    tenure = state.tenure - packageName,
                    enteredAtMs = state.enteredAtMs - packageName,
                )
            },
        )

        /**
         * Record committed Frequent state (SURF-F),
         * dropping entries for widgets no longer in the
         * configuration (§8: removed widgets drop their
         * entry) and capping the widget count at the
         * decoder bound so a write never rejects itself.
         */
        fun withFrequent(
            committed: Map<String, FrequentState>,
            keepWidgetIds: Set<String>,
            nowMs: Long,
        ): State {
            val kept = LinkedHashMap<String, FrequentState>()
            for ((widgetId, state) in committed) {
                if (widgetId in keepWidgetIds &&
                    kept.size < MAXIMUM_FREQUENT_WIDGETS
                ) {
                    kept[widgetId] = state
                }
            }
            // Widgets in the configuration but not committed
            // this round (disabled, suggestions off) keep
            // their carried state.
            for ((widgetId, state) in frequent) {
                if (widgetId in keepWidgetIds &&
                    widgetId !in kept &&
                    kept.size < MAXIMUM_FREQUENT_WIDGETS
                ) {
                    kept[widgetId] = state
                }
            }
            return copy(savedAtMs = nowMs, frequent = kept)
        }

        /** Drop a removed widget's Frequent entry (§8). */
        fun withoutWidget(widgetId: String): State =
            copy(frequent = frequent - widgetId)

        /**
         * Persistable form (§3.4): only [eligible] packages
         * anywhere — slots, homes, Frequent cells/maps —
         * and every index map capped at the decoder bound,
         * most recent occupants first (current slots, then
         * [lastUsedMs] descending, then package order), so
         * a written document can never reject itself.
         */
        fun sanitized(
            eligible: Set<String>,
            lastUsedMs: Map<String, Long>,
        ): State {
            fun <T> capped(
                map: Map<String, T>,
                occupants: List<String>,
            ): Map<String, T> {
                val kept = map.filterKeys { it in eligible }
                if (kept.size <= MAXIMUM_SLOT_HOMES) return kept
                val rank = occupants.distinct()
                    .mapIndexed { index, pkg -> pkg to index }
                    .toMap()
                return kept.entries
                    .sortedWith(
                        compareBy<Map.Entry<String, T>> {
                            rank[it.key] ?: Int.MAX_VALUE
                        }.thenByDescending {
                            lastUsedMs[it.key] ?: Long.MIN_VALUE
                        }.thenBy { it.key },
                    )
                    .take(MAXIMUM_SLOT_HOMES)
                    .associate { it.key to it.value }
            }
            fun slots(
                values: List<String?>,
            ): List<String?> = values.map {
                it?.takeIf { pkg -> pkg in eligible }
            }
            return copy(
                taskbar = taskbar.mapValues { (_, state) ->
                    TaskbarState(
                        recency = slots(state.recency),
                        smart = slots(state.smart),
                        slotHome = capped(
                            state.slotHome,
                            state.recency.filterNotNull() +
                                state.smart.filterNotNull(),
                        ),
                    )
                },
                frequent = frequent.mapValues { (_, state) ->
                    val occupants = state.cells.filterNotNull()
                    FrequentState(
                        cells = slots(state.cells),
                        homeCell = capped(
                            state.homeCell, occupants,
                        ),
                        tenure = capped(state.tenure, occupants),
                        enteredAtMs = capped(
                            state.enteredAtMs, occupants,
                        ),
                    )
                },
            )
        }
    }

    private val lock = Any()

    fun file(context: Context): File =
        File(context.filesDir, RELATIVE_PATH)

    /** Read and validate; any failure is fresh state. */
    fun read(context: Context, nowMs: Long): State =
        synchronized(lock) {
            runCatching {
                val file = file(context)
                if (!file.isFile || file.length() > MAXIMUM_BYTES) {
                    return@runCatching State()
                }
                decode(file.readText(), nowMs) ?: State()
            }.getOrElse { State() }
        }

    /**
     * Atomic write, trimmed to [MAXIMUM_BYTES] first. A
     * failed write keeps the previous file (or none); the
     * in-memory state remains authoritative for the process.
     */
    fun write(context: Context, state: State) {
        synchronized(lock) {
            runCatching {
                val file = file(context)
                file.parentFile?.mkdirs()
                val text = encode(trimmed(state))
                val temporary = File(file.parentFile, file.name + ".tmp")
                temporary.writeText(text)
                if (!temporary.renameTo(file)) {
                    file.writeText(text)
                    temporary.delete()
                }
            }
        }
    }

    /**
     * §8 size trim: over 16 KB, drop slot/cell homes of the
     * least recently used apps first (no last-used data is
     * stored, so homes drop in package order — deterministic
     * and never a current slot), then the second V variant.
     * Current slots/cells are never dropped; if those alone
     * exceed the cap (bounded slot counts make this
     * unreachable), the document is written as-is rather
     * than losing the bar.
     */
    internal fun trimmed(state: State): State {
        // Decoder bound first, even under the byte cap: a
        // document with >256 homes would reject itself on
        // the next process start.
        val allPackages = buildSet {
            state.taskbar.values.forEach { taskbar ->
                addAll(taskbar.recency.filterNotNull())
                addAll(taskbar.smart.filterNotNull())
                addAll(taskbar.slotHome.keys)
            }
            state.frequent.values.forEach { frequent ->
                addAll(frequent.cells.filterNotNull())
                addAll(frequent.homeCell.keys)
                addAll(frequent.tenure.keys)
                addAll(frequent.enteredAtMs.keys)
            }
        }
        var current = state.sanitized(allPackages, emptyMap())
        while (encode(current).toByteArray(Charsets.UTF_8).size >
            MAXIMUM_BYTES
        ) {
            val droppedHome = dropOneHome(current)
            if (droppedHome != null) {
                current = droppedHome
                continue
            }
            if (current.taskbar.size > 1) {
                val keep = current.taskbar.keys.first()
                current = current.copy(
                    taskbar = mapOf(keep to current.taskbar.getValue(keep)),
                )
                continue
            }
            if (current.frequent.isNotEmpty()) {
                current = current.copy(
                    frequent = current.frequent.entries.toList()
                        .dropLast(1)
                        .associate { it.key to it.value },
                )
                continue
            }
            return current
        }
        return current
    }

    private fun dropOneHome(state: State): State? {
        for ((slots, taskbar) in state.taskbar) {
            val homes = taskbar.slotHome.keys -
                taskbar.recency.filterNotNull().toSet()
            val victim = homes.sorted().firstOrNull() ?: continue
            return state.copy(
                taskbar = state.taskbar + (slots to taskbar.copy(
                    slotHome = taskbar.slotHome - victim,
                )),
            )
        }
        for ((widgetId, frequent) in state.frequent) {
            val homes = frequent.homeCell.keys -
                frequent.cells.filterNotNull().toSet()
            val victim = homes.sorted().firstOrNull() ?: continue
            return state.copy(
                frequent = state.frequent + (widgetId to frequent.copy(
                    homeCell = frequent.homeCell - victim,
                )),
            )
        }
        return null
    }

    internal fun encode(state: State): String {
        val taskbar = JSONObject()
        for ((slots, value) in state.taskbar) {
            taskbar.put(
                slots.toString(),
                JSONObject()
                    .put("recency", encodeSlots(value.recency))
                    .put("smart", encodeSlots(value.smart))
                    .put("slotHome", JSONObject(value.slotHome)),
            )
        }
        val frequent = JSONObject()
        for ((widgetId, value) in state.frequent) {
            frequent.put(
                widgetId,
                JSONObject()
                    .put("cells", encodeSlots(value.cells))
                    .put("homeCell", JSONObject(value.homeCell))
                    .put("tenure", JSONObject(value.tenure))
                    .put("enteredAtMs", JSONObject(value.enteredAtMs)),
            )
        }
        return JSONObject()
            .put("schema", SCHEMA)
            .put("savedAtMs", state.savedAtMs)
            .put("taskbar", taskbar)
            .put("frequent", frequent)
            .toString()
    }

    /**
     * Strict decode. Null on: unparseable JSON, wrong
     * schema, missing/extra-typed fields, stale or
     * future-dated save, invalid package, duplicate app in
     * one bar/grid, slot index out of range, unbounded
     * sizes. Unknown top-level keys are rejected too: this
     * file has exactly one writer.
     */
    internal fun decode(text: String, nowMs: Long): State? {
        if (text.toByteArray(Charsets.UTF_8).size > MAXIMUM_BYTES) {
            return null
        }
        val document = runCatching { JSONObject(text) }.getOrNull()
            ?: return null
        if (document.keys().asSequence().toSet() !=
            setOf("schema", "savedAtMs", "taskbar", "frequent")
        ) {
            return null
        }
        if (document.opt("schema") != SCHEMA) return null
        val savedAtMs = document.opt("savedAtMs") as? Number
            ?: return null
        if (savedAtMs.toLong().toDouble() != savedAtMs.toDouble()) {
            return null
        }
        val saved = savedAtMs.toLong()
        if (saved <= 0L || saved > nowMs ||
            nowMs - saved > MAXIMUM_AGE_MS
        ) {
            return null
        }
        val taskbarJson = document.optJSONObject("taskbar")
            ?: return null
        val frequentJson = document.optJSONObject("frequent")
            ?: return null
        if (taskbarJson.length() > MAXIMUM_TASKBAR_VARIANTS ||
            frequentJson.length() > MAXIMUM_FREQUENT_WIDGETS
        ) {
            return null
        }
        val taskbar = LinkedHashMap<Int, TaskbarState>()
        for (key in taskbarJson.keys()) {
            val slots = key.toIntOrNull() ?: return null
            if (slots !in 1..MAXIMUM_SLOTS ||
                key != slots.toString()
            ) {
                return null
            }
            taskbar[slots] = decodeTaskbar(
                taskbarJson.optJSONObject(key) ?: return null,
            ) ?: return null
        }
        val frequent = LinkedHashMap<String, FrequentState>()
        for (key in frequentJson.keys()) {
            if (key.isBlank() || key.length > 128) return null
            frequent[key] = decodeFrequent(
                frequentJson.optJSONObject(key) ?: return null,
            ) ?: return null
        }
        return State(saved, taskbar, frequent)
    }

    private fun encodeSlots(slots: List<String?>): JSONArray =
        JSONArray().apply {
            slots.forEach { put(it ?: JSONObject.NULL) }
        }

    private fun decodeTaskbar(json: JSONObject): TaskbarState? {
        if (json.keys().asSequence().toSet() !=
            setOf("recency", "smart", "slotHome")
        ) {
            return null
        }
        val recency = decodeSlots(json.optJSONArray("recency"))
            ?: return null
        val smart = decodeSlots(json.optJSONArray("smart"))
            ?: return null
        val slotHome = decodeIndexMap(
            json.optJSONObject("slotHome"),
            maxIndex = MAXIMUM_SLOTS - 1,
        ) ?: return null
        val shown = recency.filterNotNull() + smart.filterNotNull()
        if (shown.size != shown.distinct().size) return null
        return TaskbarState(recency, smart, slotHome)
    }

    private fun decodeFrequent(json: JSONObject): FrequentState? {
        if (json.keys().asSequence().toSet() !=
            setOf("cells", "homeCell", "tenure", "enteredAtMs")
        ) {
            return null
        }
        val cells = decodeSlots(json.optJSONArray("cells"))
            ?: return null
        if (cells.size > 8) return null
        val homeCell = decodeIndexMap(
            json.optJSONObject("homeCell"), maxIndex = 7,
        ) ?: return null
        val tenure = decodeIndexMap(
            json.optJSONObject("tenure"), maxIndex = 10_000,
        ) ?: return null
        val enteredJson = json.optJSONObject("enteredAtMs")
            ?: return null
        if (enteredJson.length() > MAXIMUM_SLOT_HOMES) return null
        val entered = mutableMapOf<String, Long>()
        for (key in enteredJson.keys()) {
            if (!DikcizFrecencyCodec.isValidPackage(key)) return null
            val value = enteredJson.opt(key) as? Number ?: return null
            if (value.toLong().toDouble() != value.toDouble() ||
                value.toLong() < 0L
            ) {
                return null
            }
            entered[key] = value.toLong()
        }
        val shown = cells.filterNotNull()
        if (shown.size != shown.distinct().size) return null
        return FrequentState(cells, homeCell, tenure, entered)
    }

    /** Slot list: package or JSON null per slot, bounded. */
    private fun decodeSlots(array: JSONArray?): List<String?>? {
        if (array == null || array.length() > MAXIMUM_SLOTS) {
            return null
        }
        val slots = mutableListOf<String?>()
        for (index in 0 until array.length()) {
            when (val value = array.opt(index)) {
                JSONObject.NULL -> slots += null
                is String -> {
                    if (!DikcizFrecencyCodec.isValidPackage(value)) {
                        return null
                    }
                    slots += value
                }
                else -> return null
            }
        }
        return slots
    }

    private fun decodeIndexMap(
        json: JSONObject?,
        maxIndex: Int,
    ): Map<String, Int>? {
        if (json == null || json.length() > MAXIMUM_SLOT_HOMES) {
            return null
        }
        val result = mutableMapOf<String, Int>()
        for (key in json.keys()) {
            if (!DikcizFrecencyCodec.isValidPackage(key)) return null
            val value = json.opt(key) as? Number ?: return null
            if (value.toLong().toDouble() != value.toDouble() ||
                value.toLong() !in 0L..maxIndex.toLong()
            ) {
                return null
            }
            result[key] = value.toInt()
        }
        return result
    }
}

/**
 * §8 write debounce: the state file is written 2 s after
 * the last change. Scheduler and writer are injected so
 * the timing is a unit test with a fake clock; production
 * schedules on the main handler and writes on the dock
 * executor. The learned epoch captured at offer rides
 * the pending state to the writer, which re-checks it
 * when the executor write actually runs (P3a re-review
 * B1): cancelling here only drops unstarted work.
 */
internal class DikcizSurfaceWriteDebouncer(
    private val schedule: (delayMs: Long, action: () -> Unit) -> () -> Unit,
    private val write: (
        DikcizSurfaceStateStore.State, Long,
    ) -> Unit,
) {
    private var cancelPending: (() -> Unit)? = null
    private var pending:
        Pair<DikcizSurfaceStateStore.State, Long>? = null

    @Synchronized
    fun offer(
        state: DikcizSurfaceStateStore.State,
        capturedEpoch: Long,
    ) {
        pending = state to capturedEpoch
        cancelPending?.invoke()
        cancelPending = schedule(DELAY_MS) {
            val toWrite = synchronized(this) {
                val current = pending
                pending = null
                cancelPending = null
                current
            }
            toWrite?.let { (state, epoch) -> write(state, epoch) }
        }
    }

    /** Drop any pending write (reset learned history, B1). */
    @Synchronized
    fun cancel() {
        pending = null
        cancelPending?.invoke()
        cancelPending = null
    }

    companion object {
        const val DELAY_MS = 2_000L
    }
}
