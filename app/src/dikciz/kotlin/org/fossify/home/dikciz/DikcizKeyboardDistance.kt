package org.fossify.home.dikciz

import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Physical phone QWERTY keyboard geometry (number row + 3 staggered
 * letter rows) and O(1) precomputed substitution penalty / neighbor
 * bitmask tables. Alphabet distance is intentionally never used:
 * `a <-> b` are 4.85 keys apart while `n <-> m` are 1.00, and only
 * the physical distance decides whether a substitution is a
 * plausible fat-finger slip.
 *
 * Coordinates (key units, half-key stagger preserved):
 * row 0 digits at y=0 xOffset=0, row 1 `qwertyuiop` at y=1
 * xOffset=0, row 2 `asdfghjkl` at y=2 xOffset=0.5, row 3
 * `zxcvbnm` at y=3 xOffset=1.25.
 *
 * Tables are populated once per process from the 36x36 layout-key
 * pairs (~66 KB): tight/wide substitution penalties as
 * [ByteArray], distance x100 as [ShortArray], neighbor bitmasks
 * as [LongArray]. Runtime lookup is one array index
 * `(qCode shl 7) or tCode` with zero floating-point math and zero
 * allocation. Characters outside `0..9` / `a..z` (case-folded)
 * are off-layout: punctuation in app names matches exactly in the
 * sequence channel but never participates in keyboard-proximity
 * substitution.
 */
internal object DikcizKeyboardDistance {
    /** 1.65 key units: 3-char queries and fat-finger slips. */
    const val TIGHT_MAX_DISTANCE_X100 = 165

    /** 1.85 key units: 4+ char queries. */
    const val WIDE_MAX_DISTANCE_X100 = 185

    /**
     * Window channel (P5b Add 5) tight cap: 1.25 key units.
     * Applies to 3-char windows and 3-substitution 5-6
     * char windows. (Dev-measured: 1.15 rejected the common
     * row-stagger 1.25 slips; the exact-initial anchor gate
     * in scoreWindow carries the garbage load instead.)
     */
    const val WINDOW_TIGHT_MAX_DIST_X100 = 125

    /** Window channel wide cap: 1.45 key units (4+ chars). */
    const val WINDOW_WIDE_MAX_DIST_X100 = 145

    const val NO_SUBSTITUTION: Int = -1

    private const val TABLE_SIZE = 128 * 128

    // Row keys left to right; row index is y, stagger is xOffset.
    private val ROW_KEYS = arrayOf(
        "1234567890",
        "qwertyuiop",
        "asdfghjkl",
        "zxcvbnm",
    )
    private val ROW_OFFSETS = doubleArrayOf(0.0, 0.0, 0.5, 1.25)

    // Substitution penalty round(9 + 5 * d), or NO_SUBSTITUTION.
    private val SUB_PENALTY_TIGHT = ByteArray(TABLE_SIZE) {
        NO_SUBSTITUTION.toByte()
    }
    private val SUB_PENALTY_WIDE = ByteArray(TABLE_SIZE) {
        NO_SUBSTITUTION.toByte()
    }

    // Euclidean distance * 100 rounded, or -1 when off-layout.
    private val DIST_X100 = ShortArray(TABLE_SIZE) { -1 }

    // Window-channel substitution penalties / neighbor masks
    // at the tighter 1.25 / 1.45 caps.
    private val WINDOW_SUB_PENALTY_TIGHT = ByteArray(TABLE_SIZE) {
        NO_SUBSTITUTION.toByte()
    }
    private val WINDOW_SUB_PENALTY_WIDE = ByteArray(TABLE_SIZE) {
        NO_SUBSTITUTION.toByte()
    }
    private val WINDOW_NEIGHBOR_MASK_TIGHT = LongArray(128)
    private val WINDOW_NEIGHBOR_MASK_WIDE = LongArray(128)

    // Neighbor masks including the key itself.
    private val NEIGHBOR_MASK_TIGHT = LongArray(128)
    private val NEIGHBOR_MASK_WIDE = LongArray(128)

    init {
        val keys = CharArray(36)
        val xs = DoubleArray(36)
        val ys = DoubleArray(36)
        var count = 0
        for (row in ROW_KEYS.indices) {
            val rowKeys = ROW_KEYS[row]
            for (col in rowKeys.indices) {
                keys[count] = rowKeys[col]
                xs[count] = ROW_OFFSETS[row] + col
                ys[count] = row.toDouble()
                count++
            }
        }
        for (first in 0 until count) {
            val firstCode = keys[first].code
            var tightMask = charBit(keys[first])
            var wideMask = tightMask
            var windowTightMask = tightMask
            var windowWideMask = tightMask
            for (second in 0 until count) {
                val secondCode = keys[second].code
                val distance = hypot(
                    xs[first] - xs[second],
                    ys[first] - ys[second],
                )
                val index = (firstCode shl 7) or secondCode
                DIST_X100[index] = (distance * 100).roundToInt()
                    .toShort()
                if (distance > 0.0) {
                    val penalty = (9.0 + 5.0 * distance).roundToInt()
                    if (distance * 100 <= TIGHT_MAX_DISTANCE_X100) {
                        SUB_PENALTY_TIGHT[index] = penalty.toByte()
                        tightMask = tightMask or charBit(keys[second])
                    }
                    if (distance * 100 <= WIDE_MAX_DISTANCE_X100) {
                        SUB_PENALTY_WIDE[index] = penalty.toByte()
                        wideMask = wideMask or charBit(keys[second])
                    }
                    if (distance * 100 <=
                        WINDOW_TIGHT_MAX_DIST_X100
                    ) {
                        WINDOW_SUB_PENALTY_TIGHT[index] =
                            penalty.toByte()
                        windowTightMask = windowTightMask or
                            charBit(keys[second])
                    }
                    if (distance * 100 <=
                        WINDOW_WIDE_MAX_DIST_X100
                    ) {
                        WINDOW_SUB_PENALTY_WIDE[index] =
                            penalty.toByte()
                        windowWideMask = windowWideMask or
                            charBit(keys[second])
                    }
                }
            }
            NEIGHBOR_MASK_TIGHT[firstCode] = tightMask
            NEIGHBOR_MASK_WIDE[firstCode] = wideMask
            WINDOW_NEIGHBOR_MASK_TIGHT[firstCode] = windowTightMask
            WINDOW_NEIGHBOR_MASK_WIDE[firstCode] = windowWideMask
        }
    }

    /**
     * Euclidean key distance * 100 (e.g. 100 for 1.00, 0 for the
     * same key), or -1 if either char is off-layout.
     */
    fun distanceX100(first: Char, second: Char): Int {
        val firstCode = foldedCode(first)
        val secondCode = foldedCode(second)
        if (firstCode < 0 || secondCode < 0) return -1
        return DIST_X100[(firstCode shl 7) or secondCode].toInt()
    }

    /**
     * Integer substitution penalty `round(9 + 5 * d)` when
     * `0 < d <= cap` (tight cap 1.65, wide cap 1.85), or
     * [NO_SUBSTITUTION] when identical, off-layout, or beyond cap.
     */
    fun substitutionPenalty(
        first: Char,
        second: Char,
        tight: Boolean,
    ): Int {
        val firstCode = foldedCode(first)
        val secondCode = foldedCode(second)
        if (firstCode < 0 || secondCode < 0) return NO_SUBSTITUTION
        val table = if (tight) SUB_PENALTY_TIGHT else SUB_PENALTY_WIDE
        return table[(firstCode shl 7) or secondCode].toInt()
    }

    /**
     * Window-channel substitution penalty `round(9 + 5 * d)`
     * when `0 < d <= cap` (tight cap 1.25, wide cap 1.45), or
     * [NO_SUBSTITUTION] when identical, off-layout, or beyond
     * cap. Same penalty formula as [substitutionPenalty]; only
     * the radius differs.
     */
    fun windowSubstitutionPenalty(
        first: Char,
        second: Char,
        tight: Boolean,
    ): Int {
        val firstCode = foldedCode(first)
        val secondCode = foldedCode(second)
        if (firstCode < 0 || secondCode < 0) return NO_SUBSTITUTION
        val table = if (tight) {
            WINDOW_SUB_PENALTY_TIGHT
        } else {
            WINDOW_SUB_PENALTY_WIDE
        }
        return table[(firstCode shl 7) or secondCode].toInt()
    }

    /**
     * 64-bit mask of [char] union all layout keys within the
     * window tight (1.25) or wide (1.45) cap; 0 off-layout.
     */
    fun windowNeighborMask(char: Char, tight: Boolean): Long {
        val code = foldedCode(char)
        if (code < 0) return 0L
        return if (tight) {
            WINDOW_NEIGHBOR_MASK_TIGHT[code]
        } else {
            WINDOW_NEIGHBOR_MASK_WIDE[code]
        }
    }

    /** True when `0 < d(first, second) <= 1.65` key units. */
    fun isTightNeighbor(first: Char, second: Char): Boolean =
        substitutionPenalty(first, second, tight = true) !=
            NO_SUBSTITUTION

    /**
     * 64-bit alphanumeric bit: bits 0..9 are `0..9`, bits 10..35
     * are `a..z` (case-folded), anything else is 0.
     */
    fun charBit(char: Char): Long {
        val folded = char.lowercaseChar()
        return when {
            folded in '0'..'9' -> 1L shl (folded - '0')
            folded in 'a'..'z' -> 1L shl (10 + (folded - 'a'))
            else -> 0L
        }
    }

    /**
     * 64-bit mask of [char] union all layout keys within 1.65
     * (tight) or 1.85 (wide) units; 0 for off-layout chars.
     */
    fun neighborMask(char: Char, tight: Boolean): Long {
        val code = foldedCode(char)
        if (code < 0) return 0L
        return if (tight) {
            NEIGHBOR_MASK_TIGHT[code]
        } else {
            NEIGHBOR_MASK_WIDE[code]
        }
    }

    /** Lowercase ASCII code of a layout key, or -1 off-layout. */
    private fun foldedCode(char: Char): Int {
        val folded = char.lowercaseChar()
        return if (folded in '0'..'9' || folded in 'a'..'z') {
            folded.code
        } else {
            -1
        }
    }
}
