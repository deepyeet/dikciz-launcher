package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SURF-T persisted-state validation (§8): strict decode,
 * stale/corrupt discard, size trim, prune, write debounce,
 * backup exclusion. State can never brick Home.
 */
class DikcizSurfaceStateStoreTest {

    private val now = 1_800_000_000_000L

    private fun state(
        savedAtMs: Long = now - 60_000L,
    ) = DikcizSurfaceStateStore.State(
        savedAtMs = savedAtMs,
        taskbar = mapOf(
            8 to TaskbarState(
                recency = listOf("com.a", null, "com.b"),
                smart = listOf("com.c", null),
                slotHome = mapOf("com.a" to 0, "com.old" to 2),
            ),
            7 to TaskbarState(
                recency = listOf("com.b"),
                smart = emptyList(),
                slotHome = emptyMap(),
            ),
        ),
        frequent = mapOf(
            "widget-1" to FrequentState(
                cells = listOf("com.d", null),
                homeCell = mapOf("com.d" to 0),
                tenure = mapOf("com.d" to 3),
                enteredAtMs = mapOf("com.d" to now - 1_000L),
            ),
        ),
    )

    @Test
    fun roundTripPreservesTaskbarAndFrequent() {
        val original = state()
        val decoded = DikcizSurfaceStateStore.decode(
            DikcizSurfaceStateStore.encode(original), now,
        )
        assertEquals(original, decoded)
    }

    @Test
    fun corruptForeignAndStaleDocumentsDiscardWhole() {
        val good = DikcizSurfaceStateStore.encode(state())
        assertNull(DikcizSurfaceStateStore.decode("{nope", now))
        assertNull(
            DikcizSurfaceStateStore.decode(
                good.replace("\"schema\":1", "\"schema\":2"), now,
            ),
        )
        assertNull(
            DikcizSurfaceStateStore.decode(
                good.replace("\"frequent\"", "\"surprise\""), now,
            ),
        )
        // Older than 7 days, and future-dated.
        assertNull(
            DikcizSurfaceStateStore.decode(
                DikcizSurfaceStateStore.encode(
                    state(now - DikcizSurfaceStateStore.MAXIMUM_AGE_MS - 1),
                ),
                now,
            ),
        )
        assertNull(
            DikcizSurfaceStateStore.decode(
                DikcizSurfaceStateStore.encode(state(now + 1)), now,
            ),
        )
        // Exactly 7 days old still loads.
        assertTrue(
            DikcizSurfaceStateStore.decode(
                DikcizSurfaceStateStore.encode(
                    state(now - DikcizSurfaceStateStore.MAXIMUM_AGE_MS),
                ),
                now,
            ) != null,
        )
    }

    @Test
    fun invalidSlotsPackagesAndDuplicatesDiscard() {
        fun mutated(transform: (String) -> String): String =
            transform(DikcizSurfaceStateStore.encode(state()))
        // Duplicate app in one bar.
        assertNull(
            DikcizSurfaceStateStore.decode(
                mutated { it.replace("\"com.c\"", "\"com.a\"") }, now,
            ),
        )
        // Invalid package name.
        assertNull(
            DikcizSurfaceStateStore.decode(
                mutated { it.replace("\"com.a\"", "\"not a pkg\"") },
                now,
            ),
        )
        // Slot-home index out of range.
        assertNull(
            DikcizSurfaceStateStore.decode(
                mutated {
                    it.replace("\"com.old\":2", "\"com.old\":99")
                },
                now,
            ),
        )
        // Wrong-typed slot.
        assertNull(
            DikcizSurfaceStateStore.decode(
                mutated { it.replace("\"com.b\"", "42") }, now,
            ),
        )
        // Oversized document.
        assertNull(
            DikcizSurfaceStateStore.decode(
                " ".repeat(DikcizSurfaceStateStore.MAXIMUM_BYTES + 1),
                now,
            ),
        )
    }

    @Test
    fun withTaskbarKeepsTwoMostRecentVariants() {
        var current = state()
        current = current.withTaskbar(
            6, TaskbarState(listOf("com.x"), emptyList(), emptyMap()),
            now,
        )
        assertEquals(listOf(6, 8), current.taskbar.keys.toList())
        current = current.withTaskbar(
            8, TaskbarState(listOf("com.y"), emptyList(), emptyMap()),
            now,
        )
        assertEquals(listOf(8, 6), current.taskbar.keys.toList())
        assertEquals(now, current.savedAtMs)
        // Frequent state survives taskbar commits (SURF-F).
        assertEquals(setOf("widget-1"), current.frequent.keys)
    }

    @Test
    fun pruneRemovesPackageAndWidgetEverywhere() {
        val pruned = state().withoutPackage("com.b")
            .withoutPackage("com.d")
        assertEquals(
            listOf("com.a", null, null),
            pruned.taskbar.getValue(8).recency,
        )
        assertEquals(
            listOf(null),
            pruned.taskbar.getValue(7).recency,
        )
        val frequent = pruned.frequent.getValue("widget-1")
        assertEquals(listOf(null, null), frequent.cells)
        assertTrue(frequent.homeCell.isEmpty())
        assertTrue(frequent.tenure.isEmpty())
        assertTrue(frequent.enteredAtMs.isEmpty())
        assertTrue(
            state().withoutWidget("widget-1").frequent.isEmpty(),
        )
    }

    @Test
    fun trimDropsHomesThenSecondVariantNeverSlots() {
        val homes = (0 until 256).associate {
            "com.example.app$it" to (it % 16)
        }
        val big = DikcizSurfaceStateStore.State(
            savedAtMs = now,
            taskbar = mapOf(
                8 to TaskbarState(
                    recency = listOf("com.a", "com.b"),
                    smart = listOf("com.c"),
                    slotHome = homes,
                ),
                7 to TaskbarState(
                    recency = listOf("com.b"),
                    smart = emptyList(),
                    slotHome = homes,
                ),
            ),
        )
        val trimmed = DikcizSurfaceStateStore.trimmed(big)
        val bytes = DikcizSurfaceStateStore.encode(trimmed)
            .toByteArray(Charsets.UTF_8).size
        assertTrue(
            "trimmed $bytes > cap",
            bytes <= DikcizSurfaceStateStore.MAXIMUM_BYTES,
        )
        // Current slots survive the trim.
        assertEquals(
            listOf("com.a", "com.b"),
            trimmed.taskbar.values.first().recency,
        )
        assertEquals(
            listOf("com.c"),
            trimmed.taskbar.values.first().smart,
        )
    }


    @Test
    fun over256HomesRoundTripThroughTrimAndDecode() {
        // 300 homes is ~7 KB, under the byte trim, but over
        // the decoder bound: the written document must cap
        // homes instead of rejecting itself next start.
        val homes = (0 until 300).associate {
            "com.p$it" to (it % 16)
        }
        val big = DikcizSurfaceStateStore.State(
            savedAtMs = now,
            taskbar = mapOf(
                8 to TaskbarState(
                    recency = listOf("com.p299"),
                    smart = emptyList(),
                    slotHome = homes,
                ),
            ),
            frequent = mapOf(
                "widget-1" to FrequentState(
                    cells = listOf("com.p298"),
                    homeCell = (0 until 300).associate {
                        "com.p$it" to (it % 8)
                    },
                    tenure = (0 until 300).associate {
                        "com.p$it" to it
                    },
                    enteredAtMs = (0 until 300).associate {
                        "com.p$it" to 1_000L + it
                    },
                ),
            ),
        )
        val trimmed = DikcizSurfaceStateStore.trimmed(big)
        val decoded = DikcizSurfaceStateStore.decode(
            DikcizSurfaceStateStore.encode(trimmed), now,
        )
        assertTrue(decoded != null)
        val taskbar = decoded!!.taskbar.getValue(8)
        assertTrue(
            taskbar.slotHome.size <=
                DikcizSurfaceStateStore.MAXIMUM_SLOT_HOMES,
        )
        // Current occupant's home survives the cap.
        assertTrue("com.p299" in taskbar.slotHome)
        val frequent = decoded.frequent.getValue("widget-1")
        assertTrue(
            frequent.homeCell.size <=
                DikcizSurfaceStateStore.MAXIMUM_SLOT_HOMES,
        )
        assertTrue(
            frequent.tenure.size <=
                DikcizSurfaceStateStore.MAXIMUM_SLOT_HOMES,
        )
        assertTrue(
            frequent.enteredAtMs.size <=
                DikcizSurfaceStateStore.MAXIMUM_SLOT_HOMES,
        )
    }

    @Test
    fun sanitizedCapsHomesToMostRecentOccupants() {
        val packages = (0 until 300).map { "com.example.app$it" }
        val state = DikcizSurfaceStateStore.State(
            savedAtMs = now,
            taskbar = mapOf(
                8 to TaskbarState(
                    // Occupant is the oldest by last-used; it
                    // still keeps its home ahead of recency.
                    recency = listOf("com.example.app0"),
                    smart = emptyList(),
                    slotHome = packages.associateWith { 0 },
                ),
            ),
        )
        val lastUsed = packages.mapIndexed { index, pkg ->
            pkg to (now - (300 - index) * 60_000L)
        }.toMap()
        val sanitized = state.sanitized(
            packages.toSet(), lastUsed,
        )
        val homes = sanitized.taskbar.getValue(8).slotHome
        assertEquals(
            DikcizSurfaceStateStore.MAXIMUM_SLOT_HOMES,
            homes.size,
        )
        assertTrue("com.example.app0" in homes)
        // Most recent kept, least recent (non-occupant) cut.
        assertTrue("com.example.app299" in homes)
        assertFalse("com.example.app1" in homes)
        // Ineligible packages drop even under the cap.
        val filtered = state.sanitized(
            setOf("com.example.app0"), lastUsed,
        )
        assertEquals(
            setOf("com.example.app0"),
            filtered.taskbar.getValue(8).slotHome.keys,
        )
    }

    @Test
    fun writeDebounceCoalescesToLastChangeAfterTwoSeconds() {
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
        val cancelled = mutableListOf<Int>()
        val written = mutableListOf<DikcizSurfaceStateStore.State>()
        val debouncer = DikcizSurfaceWriteDebouncer(
            schedule = { delayMs, action ->
                val index = scheduled.size
                scheduled += delayMs to action
                val cancel: () -> Unit = { cancelled += index }
                cancel
            },
            write = { state, _ -> written += state },
        )
        val first = state(now - 2_000L)
        val second = state(now - 1_000L)
        debouncer.offer(first, DikcizLearnedEpoch.current())
        debouncer.offer(second, DikcizLearnedEpoch.current())
        assertEquals(2, scheduled.size)
        assertTrue(
            scheduled.all {
                it.first == DikcizSurfaceWriteDebouncer.DELAY_MS
            },
        )
        assertEquals(listOf(0), cancelled)
        scheduled[1].second()
        assertEquals(listOf(second), written)
    }

    @Test
    fun writeDebounceCancelDropsPendingWrite() {
        // B1: reset cancels the pending write so the
        // pre-reset state cannot rewrite the deleted file.
        val scheduled = mutableListOf<() -> Unit>()
        val cancelled = mutableListOf<Int>()
        val written = mutableListOf<DikcizSurfaceStateStore.State>()
        val debouncer = DikcizSurfaceWriteDebouncer(
            schedule = { _, action ->
                val index = scheduled.size
                scheduled += action
                val cancel: () -> Unit = { cancelled += index }
                cancel
            },
            write = { state, _ -> written += state },
        )
        debouncer.offer(
            state(now - 1_000L), DikcizLearnedEpoch.current(),
        )
        debouncer.cancel()
        assertEquals(listOf(0), cancelled)
        // Even if the scheduled action still runs, no write.
        scheduled[0]()
        assertTrue(written.isEmpty())
    }

    @Test
    fun surfaceStateIsExcludedFromBackup() {
        assertTrue(
            DikcizBackups.isVolatileArchivePath(
                DikcizSurfaceStateStore.RELATIVE_PATH,
            ),
        )
        assertTrue(
            DikcizBackups.isVolatileArchivePath(
                "frecency/surface-state-v1.json",
            ),
        )
        assertEquals(
            "frecency/surface-state-v1.json",
            DikcizSurfaceStateStore.RELATIVE_PATH,
        )
    }
}
