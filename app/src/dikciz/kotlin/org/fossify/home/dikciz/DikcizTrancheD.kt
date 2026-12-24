package org.fossify.home.dikciz

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.CalendarContract
import java.io.File
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tranche D (0.58.0, backlog items 13-16 feasible subset):
 * charging/Bluetooth context, calendar next-event chip, unlock
 * page auto-selection with hysteresis, negative signals,
 * cold-start grace, travel/project freeze, seasonal
 * reactivation, transliteration/pinyin/typo-tolerant matching,
 * tags/notes, smart groups/saved searches, provider conditional
 * ranking, and MCP simulate/propose diffs.
 *
 * Privacy posture: every new context signal is opt-in
 * (default-off in [DikcizFrecencyConfiguration]); calendar and
 * contacts reuse the existing data-surface enrolment plus the
 * Android permission, never either alone; Bluetooth is read only
 * as a connected-audio-device bucket hash (no device name, no
 * new manifest permission, no Bluetooth control surface — the
 * 0.53 removal stands); charging needs no permission. Deferred
 * with reasons: notification search and message/OCR search
 * (privacy design), GPS place profiles (permission + tracking
 * design), command palette (approval design), global overlay
 * (SYSTEM_ALERT_WINDOW design).
 */

/** Named smart group: membership is a saved query, evaluated live. */
internal data class DikcizSmartGroup(
    val name: String,
    val query: String,
)

/** Named saved search: a query the owner can re-run by name. */
internal data class DikcizSavedSearch(
    val name: String,
    val query: String,
)

/**
 * Unlock page rule (opt-in): when the phone is unlocked inside
 * the hour window (and charging state, if set), [pageId] is the
 * candidate page. Hysteresis in [DikcizUnlockPage] decides
 * whether the candidate actually replaces the current page.
 */
internal data class DikcizUnlockPageRule(
    val pageId: String,
    val hourStart: Int,
    val hourEnd: Int,
    val charging: Boolean? = null,
    val priority: Int = 0,
)

/**
 * Shared whitespace split, compiled once: the matcher runs per
 * label per keystroke and provider classification per query, so
 * neither may recompile this per call.
 */
private val WHITESPACE_REGEX = Regex("\\s+")

/**
 * Transliteration + pinyin + typo tolerance for the matcher.
 *
 * - Latin diacritics fold (café -> cafe, Straße -> strasse), so
 *   an ASCII query matches an accented label and vice versa.
 * - CJK labels transliterate to pinyin syllables for the common
 *   characters in [PINYIN]; both the full syllable string
 *   ("weixin") and the initials string ("wx") are match targets.
 *   Characters outside the table simply do not transliterate;
 *   the original label still matches directly.
 * - Typo tolerance: a query term within edit distance 1
 *   (length >= 4) or 2 (length >= 8) of a label word matches at
 *   a fixed low score, so a typo never outranks a real match.
 */
internal object DikcizTextMatcher {
    /** Score for a typo-only match: below any subsequence match. */
    const val TYPO_SCORE = 12

    /** Handicap for transliteration-only matches vs direct. */
    const val TRANSLITERATION_PENALTY = 8

    // Compiled once (see WHITESPACE_REGEX): fold() and
    // typoMatches() run per target on the search hot path.
    private val COMBINING_MARKS = Regex("\\p{Mn}+")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

    fun fold(value: String): String {
        // ASCII is already folded: no replacement below applies
        // to it, NFD leaves it unchanged, and it contains no
        // combining marks to strip.
        if (value.all { it < '\u0080' }) return value
        val replaced = buildString(value.length) {
            for (character in value) {
                append(
                    when (character) {
                        'ß', 'ẞ' -> "ss"
                        'æ', 'Æ' -> "ae"
                        'œ', 'Œ' -> "oe"
                        'ø', 'Ø' -> "o"
                        'đ', 'Đ' -> "d"
                        'ł', 'Ł' -> "l"
                        'þ', 'Þ' -> "th"
                        'ð', 'Ð' -> "d"
                        else -> character.toString()
                    },
                )
            }
        }
        return Normalizer.normalize(replaced, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
    }

    /** Pinyin syllables for [value], or null if none transliterate. */
    fun pinyin(value: String): String? {
        val syllables = value.mapNotNull { PINYIN[it] }
        return if (syllables.isEmpty()) null else syllables.joinToString("")
    }

    /** Pinyin initials ("微信" -> "wx"), or null. */
    fun pinyinInitials(value: String): String? {
        val syllables = value.mapNotNull { PINYIN[it] }
        return if (syllables.isEmpty()) {
            null
        } else {
            syllables.joinToString("") { it.first().toString() }
        }
    }

    /**
     * Extra match targets for a label: folded form, pinyin, and
     * pinyin initials. Empty when they add nothing.
     */
    fun extraTargets(label: String): List<String> {
        val targets = mutableListOf<String>()
        val folded = fold(label)
        if (folded != label) targets += folded
        // One syllable pass feeds both pinyin targets (the
        // pinyin()/pinyinInitials() helpers each redo it).
        val syllables = label.mapNotNull { PINYIN[it] }
        if (syllables.isNotEmpty()) {
            targets += syllables.joinToString("")
            targets += syllables.joinToString("") {
                it.first().toString()
            }
        }
        return targets.distinct()
    }

    /** True when [value] has any non-ASCII character. */
    internal fun hasNonAscii(value: String): Boolean {
        for (character in value) {
            if (character >= '\u0080') return true
        }
        return false
    }

    /**
     * Fallback score when the direct match failed: folded query
     * against extra targets (handicapped and minimum-score
     * gated), then whole-word typo tolerance at [TYPO_SCORE].
     * Null when nothing matches. The query-side-diacritics case
     * (folded query against an ASCII label itself) is handled by
     * `DikcizFuzzySearch.PreparedQuery`, which knows whether the
     * original query had non-ASCII characters.
     */
    fun fallbackScore(query: String, label: String): Int? {
        val foldedQuery = fold(query.trim().lowercase())
        if (foldedQuery.isEmpty()) return null
        return fallbackScorePrepared(
            DikcizFuzzySearch.terms(foldedQuery), label,
        )
    }

    /**
     * [fallbackScore] with the query side already folded and
     * split ([foldedTerms] is `DikcizFuzzySearch.terms` of the
     * non-empty folded query), so scoring many labels against
     * one query folds/splits it once. Same score as
     * [fallbackScore] on the unfolded query.
     */
    internal fun fallbackScorePrepared(
        foldedTerms: List<String>,
        label: String,
    ): Int? {
        val minimumScore = foldedTerms.sumOf {
            DikcizFuzzySearch.minTermScore(it.length)
        }
        var best: Int? = null
        for (target in extraTargets(label)) {
            val score = DikcizFuzzySearch.scoreTerms(
                foldedTerms, target,
            ) ?: continue
            val adjusted = score - TRANSLITERATION_PENALTY
            if (adjusted >= minimumScore &&
                (best == null || adjusted > best)
            ) {
                best = adjusted
            }
        }
        if (best != null) return best
        return if (wholeWordTypoMatchesPrepared(foldedTerms, label)) {
            TYPO_SCORE
        } else {
            null
        }
    }

    /**
     * Last-resort unweighted whole-word Damerau-Levenshtein
     * check: every folded term (length >= 4) within edit
     * distance 1 (2 for length >= 8) of a full label word.
     * Catches non-keyboard cognitive substitutions the
     * keyboard-aware channel rejects; the caller grants the
     * flat [TYPO_SCORE], exempt from the minimum-score floor.
     */
    internal fun wholeWordTypoMatchesPrepared(
        foldedTerms: List<String>,
        label: String,
    ): Boolean {
        // Typo tolerance needs every term to allow an edit, so
        // any term under 4 characters (or no terms) can never
        // typo-match: skip folding/splitting the label at all.
        if (foldedTerms.isEmpty() ||
            foldedTerms.any { it.length < 4 }
        ) {
            return false
        }
        return typoMatchesTerms(
            foldedTerms, fold(label.lowercase()),
        )
    }

    fun typoMatches(query: String, label: String): Boolean {
        val terms = query.split(WHITESPACE_REGEX)
            .filter { it.isNotEmpty() }
        // As in fallbackScorePrepared: a term under 4
        // characters allows no edits and fails the all-terms
        // check, so the label split is skipped entirely.
        if (terms.isEmpty() || terms.any { it.length < 4 }) {
            return false
        }
        return typoMatchesTerms(terms, label)
    }

    private fun typoMatchesTerms(
        terms: List<String>,
        label: String,
    ): Boolean {
        // ASCII labels (almost all) scan words in place.
        if (!hasNonAscii(label)) {
            return terms.all { asciiWordWithinTypo(it, label) }
        }
        val words = label.split(NON_WORD)
            .filter { it.isNotEmpty() }
        return terms.all { term ->
            val allowed = when {
                term.length >= 8 -> 2
                term.length >= 4 -> 1
                else -> 0
            }
            // Words under 4 chars are too ambiguous for
            // unweighted typo tolerance (`camz` -> Cam).
            allowed > 0 && words.any { word ->
                word.length >= 4 &&
                    editDistance(term, word, allowed) <= allowed
            }
        }
    }

    /**
     * The regex path of [typoMatchesTerms] for one [term] over
     * an ASCII [label], without the split: in ASCII the words
     * between [NON_WORD] runs are the letter/digit runs. Words
     * that provably exceed the edit budget skip the DP: the
     * length gap, or more term chars absent from the word than
     * edits (an absent char costs one substitution or deletion;
     * a transposition only moves chars that are present).
     */
    private fun asciiWordWithinTypo(
        term: String,
        label: String,
    ): Boolean {
        val allowed = when {
            term.length >= 8 -> 2
            term.length >= 4 -> 1
            else -> 0
        }
        if (allowed == 0) return false
        var start = 0
        while (start < label.length) {
            var end = start
            var mask = 0L
            while (end < label.length && label[end].isLetterOrDigit()) {
                mask = mask or DikcizKeyboardDistance.charBit(label[end])
                end++
            }
            val length = end - start
            if (length >= 4 &&
                kotlin.math.abs(length - term.length) <= allowed &&
                absentChars(term, mask) <= allowed &&
                editDistance(
                    term, label.substring(start, end), allowed,
                ) <= allowed
            ) {
                return true
            }
            start = end + 1
        }
        return false
    }

    /** Term positions whose alphanumeric char [mask] lacks. */
    private fun absentChars(term: String, mask: Long): Int {
        var absent = 0
        for (character in term) {
            val bit = DikcizKeyboardDistance.charBit(character)
            if (bit != 0L && mask and bit == 0L) absent++
        }
        return absent
    }

    /** Damerau-Levenshtein distance, early-out above [limit]. */
    fun editDistance(first: String, second: String, limit: Int): Int {
        if (kotlin.math.abs(first.length - second.length) > limit) {
            return limit + 1
        }
        var previousPrevious = IntArray(second.length + 1) { it }
        var previous = IntArray(second.length + 1) { it }
        for (i in 1..first.length) {
            val current = IntArray(second.length + 1)
            current[0] = i
            var rowMinimum = current[0]
            for (j in 1..second.length) {
                val substitution = previous[j - 1] +
                    if (first[i - 1] == second[j - 1]) 0 else 1
                var value = min(
                    substitution,
                    min(previous[j] + 1, current[j - 1] + 1),
                )
                if (i > 1 && j > 1 &&
                    first[i - 1] == second[j - 2] &&
                    first[i - 2] == second[j - 1]
                ) {
                    value = min(value, previousPrevious[j - 2] + 1)
                }
                current[j] = value
                rowMinimum = min(rowMinimum, value)
            }
            if (rowMinimum > limit) return limit + 1
            previousPrevious = previous
            previous = current
        }
        return previous[second.length]
    }

    /**
     * Common-character pinyin table (app-name vocabulary). Not a
     * dictionary: coverage is deliberately the characters that
     * appear in launcher labels, and a miss degrades to direct
     * matching only.
     */
    private val PINYIN: Map<Char, String> = mapOf(
        '微' to "wei", '信' to "xin", '支' to "zhi", '付' to "fu",
        '宝' to "bao", '淘' to "tao", '京' to "jing", '东' to "dong",
        '美' to "mei", '团' to "tuan", '饿' to "e", '了' to "le",
        '么' to "me", '抖' to "dou", '音' to "yin", '快' to "kuai",
        '手' to "shou", '小' to "xiao", '红' to "hong", '书' to "shu",
        '博' to "bo", '知' to "zhi", '乎' to "hu",
        '哔' to "bi", '哩' to "li", '网' to "wang", '易' to "yi",
        '云' to "yun", '乐' to "le", '高' to "gao", '德' to "de",
        '地' to "di", '图' to "tu", '百' to "bai", '度' to "du",
        '滴' to "di", '出' to "chu", '行' to "xing", '银' to "yin",
        '中' to "zhong", '国' to "guo", '建' to "jian", '设' to "she",
        '农' to "nong", '业' to "ye", '工' to "gong", '商' to "shang",
        '交' to "jiao", '通' to "tong", '招' to "zhao", '平' to "ping",
        '安' to "an", '保' to "bao", '险' to "xian", '医' to "yi",
        '院' to "yuan", '学' to "xue", '校' to "xiao", '公' to "gong",
        '司' to "si", '作' to "zuo", '日' to "ri", '历' to "li",
        '相' to "xiang", '册' to "ce", '机' to "ji", '设' to "she",
        '置' to "zhi", '文' to "wen", '件' to "jian", '电' to "dian",
        '话' to "hua", '息' to "xi", '邮' to "you", '浏' to "liu",
        '览' to "lan", '器' to "qi", '新' to "xin", '闻' to "wen",
        '天' to "tian", '气' to "qi", '时' to "shi", '钟' to "zhong",
        '计' to "ji", '算' to "suan", '笔' to "bi", '记' to "ji",
        '备' to "bei", '忘' to "wang", '录' to "lu", '钱' to "qian",
        '包' to "bao", '购' to "gou", '物' to "wu", '车' to "che",
        '票' to "piao", '酒' to "jiu", '店' to "dian", '旅' to "lv",
        '游' to "you", '健' to "jian", '康' to "kang", '运' to "yun",
        '动' to "dong", '读' to "du", '视' to "shi", '频' to "pin",
        '照' to "zhao", '片' to "pian", '聊' to "liao", '天' to "tian",
        '箱' to "xiang", '闹' to "nao", '翻' to "fan",
        '译' to "yi", '词' to "ci", '典' to "dian", '家' to "jia",
        '庭' to "ting", '孩' to "hai", '子' to "zi", '父' to "fu",
        '母' to "mu", '朋' to "peng", '友' to "you", '群' to "qun",
        '会' to "hui", '议' to "yi", '任' to "ren", '务' to "wu",
        '清' to "qing", '单' to "dan", '菜' to "cai",
        '食' to "shi", '谱' to "pu", '厨' to "chu", '房' to "fang",
        '卫' to "wei", '生' to "sheng", '间' to "jian", '卧' to "wo",
        '室' to "shi", '客' to "ke", '厅' to "ting", '阳' to "yang",
        '台' to "tai", '灯' to "deng", '空' to "kong", '调' to "tiao",
        '门' to "men", '锁' to "suo", '窗' to "chuang", '帘' to "lian",
        '扫' to "sao", '拖' to "tuo", '洗' to "xi", '衣' to "yi",
        '烘' to "hong", '干' to "gan", '冰' to "bing", '热' to "re",
        '水' to "shui", '电' to "dian", '池' to "chi", '充' to "chong",
        '蓝' to "lan", '牙' to "ya", '耳' to "er", '麦' to "mai",
        '响' to "xiang", '投' to "tou", '屏' to "ping",
        '打' to "da", '印' to "yin", '描' to "miao",
        '份' to "fen", '恢' to "hui", '复' to "fu",
        '更' to "geng", '升' to "sheng", '级' to "ji", '版' to "ban",
        '本' to "ben", '账' to "zhang", '户' to "hu", '密' to "mi",
        '码' to "ma", '验' to "yan", '证' to "zheng", '指' to "zhi",
        '纹' to "wen", '面' to "mian", '部' to "bu", '识' to "shi",
        '别' to "bie", '隐' to "yin", '私' to "si", '权' to "quan",
        '限' to "xian", '勿' to "wu",
        '扰' to "rao", '模' to "mo", '式' to "shi", '夜' to "ye",
        '晚' to "wan", '早' to "zao", '上' to "shang", '下' to "xia",
        '午' to "wu", '周' to "zhou", '末' to "mo", '节' to "jie",
        '假' to "jia", '纪' to "ji", '念' to "nian",
        '礼' to "li", '花' to "hua", '店' to "dian",
        '餐' to "can", '咖' to "ka", '啡' to "fei",
        '茶' to "cha", '吧' to "ba", '超' to "chao",
        '市' to "shi", '商' to "shang", '场' to "chang", '药' to "yao",
        '房' to "fang", '诊' to "zhen", '所' to "suo", '牙' to "ya",
        '科' to "ke", '眼' to "yan", '镜' to "jing", '理' to "li",
        '发' to "fa", '容' to "rong", '健' to "jian",
        '身' to "shen", '瑜' to "yu", '伽' to "jia", '跑' to "pao",
        '步' to "bu", '骑' to "qi", '泳' to "yong",
        '登' to "deng", '山' to "shan", '露' to "lu", '营' to "ying",
        '钓' to "diao", '鱼' to "yu", '宠' to "chong", '物' to "wu",
        '猫' to "mao", '狗' to "gou", '鸟' to "niao", '植' to "zhi",
        '园' to "yuan", '艺' to "yi", '木' to "mu", '工' to "gong",
        '具' to "ju", '螺' to "luo", '丝' to "si", '刀' to "dao",
        '钻' to "zuan", '锯' to "ju", '尺' to "chi", '锤' to "chui",
    )
}

/**
 * Negative signals + cold-start grace + seasonal reactivation:
 * one bounded adjustment multiplier per package, with labels.
 *
 * Negative evidence (each capped, total floor 0.5):
 * - correction launches: launching B within 60s of A (A was a
 *   mistake or a dead end) counts against A;
 * - search bypass: the owner typed a search and picked another
 *   app while A sat in the predicted top-8 (rankShown is the
 *   picked app's rank; bypass is inferred when a search pick
 *   lands outside the top-8 repeatedly — the surface failed,
 *   so top-8 incumbents earn a small penalty share);
 * - short dwell: median foreground dwell far below the app's
 *   own baseline suggests accidental opens.
 *
 * Cold-start grace: an app first seen within 14 days gets a
 * decaying exploration bonus (max 1.25x) so new apps can earn
 * a rank before the model has evidence; the exploration slot
 * guarantees one cold app a visible position.
 *
 * Seasonal reactivation: month-of-year launch counts (private
 * aggregate, [DikcizSeasonalMemory]) boost an app in months it
 * was historically used, capped at 1.3x.
 */
internal object DikcizSignalAdjustments {
    const val MINIMUM_MULTIPLIER = 0.5
    const val MAXIMUM_MULTIPLIER = 1.4
    const val CORRECTION_WINDOW_MILLISECONDS = 60_000L
    const val COLD_START_DAYS = 14.0

    data class Adjustment(
        val multiplier: Double = 1.0,
        val labels: List<String> = emptyList(),
    )

    /** Per-package aggregates for [adjustments]; one pass. */
    private class Aggregate {
        var ownCount = 0
        var firstSeen = Long.MAX_VALUE
        var corrections = 0
        var ownBypasses = 0
    }

    fun adjustment(
        packageName: String,
        events: List<DikcizLaunchEvent>,
        nowMilliseconds: Long,
        monthCounts: Map<Int, Int> = emptyMap(),
        currentMonth: Int = -1,
        dwellMedianMilliseconds: Long? = null,
        dwellBaselineMilliseconds: Long? = null,
        negativeSignalsEnabled: Boolean = true,
        coldStartEnabled: Boolean = true,
        seasonalEnabled: Boolean = true,
    ): Adjustment = adjustments(
        listOf(packageName), events, nowMilliseconds,
        monthCountsByPackage = mapOf(packageName to monthCounts),
        currentMonth = currentMonth,
        dwellMedianByPackage =
            mapOf(packageName to dwellMedianMilliseconds),
        dwellBaselineByPackage =
            mapOf(packageName to dwellBaselineMilliseconds),
        negativeSignalsEnabled = negativeSignalsEnabled,
        coldStartEnabled = coldStartEnabled,
        seasonalEnabled = seasonalEnabled,
    ).getValue(packageName)

    /**
     * Batch form of [adjustment]: every requested package from
     * one pass over [events] plus at most one (stable) sort,
     * instead of a filter + sort + scan per package. Results
     * are identical to calling [adjustment] per package: the
     * correction count reads the same sorted adjacency pairs,
     * a package's bypass count is the global search-bypass
     * total minus its own bypass events (exactly the events
     * the single form counts with `packageName != package`),
     * and own count / first-seen are order-independent
     * aggregates. Returns one entry per distinct requested
     * package, in first-request order, including packages
     * with no events (seasonal-only adjustments still apply).
     */
    fun adjustments(
        packageNames: Collection<String>,
        events: List<DikcizLaunchEvent>,
        nowMilliseconds: Long,
        monthCountsByPackage: Map<String, Map<Int, Int>> = emptyMap(),
        currentMonth: Int = -1,
        dwellMedianByPackage: Map<String, Long?> = emptyMap(),
        dwellBaselineByPackage: Map<String, Long?> = emptyMap(),
        negativeSignalsEnabled: Boolean = true,
        coldStartEnabled: Boolean = true,
        seasonalEnabled: Boolean = true,
    ): Map<String, Adjustment> {
        val aggregates = LinkedHashMap<String, Aggregate>()
        for (packageName in packageNames) {
            aggregates.putIfAbsent(packageName, Aggregate())
        }
        var totalBypasses = 0
        for (event in events) {
            if (negativeSignalsEnabled &&
                event.source == DikcizLaunchSource.Search &&
                event.rankShown >= 8
            ) {
                totalBypasses += 1
                aggregates[event.packageName]?.let {
                    it.ownBypasses += 1
                }
            }
            val aggregate = aggregates[event.packageName] ?: continue
            aggregate.ownCount += 1
            if (event.timestampMilliseconds < aggregate.firstSeen) {
                aggregate.firstSeen = event.timestampMilliseconds
            }
        }
        // Corrections need global time adjacency, but only
        // when negative signals are on and some requested
        // package has events — the same condition under which
        // the single form sorted. sortedBy is stable, so
        // equal-timestamp adjacency matches the single form.
        if (negativeSignalsEnabled &&
            aggregates.values.any { it.ownCount > 0 }
        ) {
            val sorted = events.sortedBy { it.timestampMilliseconds }
            for (index in 0 until sorted.lastIndex) {
                val event = sorted[index]
                val next = sorted[index + 1]
                if (next.packageName != event.packageName &&
                    next.timestampMilliseconds -
                    event.timestampMilliseconds in
                    1..CORRECTION_WINDOW_MILLISECONDS
                ) {
                    aggregates[event.packageName]?.let {
                        it.corrections += 1
                    }
                }
            }
        }
        val result = LinkedHashMap<String, Adjustment>(aggregates.size)
        for ((packageName, aggregate) in aggregates) {
            result[packageName] = adjustmentFor(
                aggregate,
                totalBypasses - aggregate.ownBypasses,
                nowMilliseconds,
                monthCountsByPackage[packageName].orEmpty(),
                currentMonth,
                dwellMedianByPackage[packageName],
                dwellBaselineByPackage[packageName],
                negativeSignalsEnabled,
                coldStartEnabled,
                seasonalEnabled,
            )
        }
        return result
    }

    // detekt: private batch helper, single call site, named arguments
    @Suppress("LongParameterList")
    private fun adjustmentFor(
        aggregate: Aggregate,
        bypasses: Int,
        nowMilliseconds: Long,
        monthCounts: Map<Int, Int>,
        currentMonth: Int,
        dwellMedianMilliseconds: Long?,
        dwellBaselineMilliseconds: Long?,
        negativeSignalsEnabled: Boolean,
        coldStartEnabled: Boolean,
        seasonalEnabled: Boolean,
    ): Adjustment {
        var multiplier = 1.0
        val labels = mutableListOf<String>()
        if (negativeSignalsEnabled && aggregate.ownCount > 0) {
            if (aggregate.corrections >= 3) {
                val penalty = min(0.25, aggregate.corrections * 0.03)
                multiplier -= penalty
                labels += "Often corrected away from"
            }
            // Search bypass share: search picks landing outside
            // the predicted top-8 while this app was a frequent
            // incumbent (own events >= 8) — small, shared blame.
            if (bypasses >= 10 && aggregate.ownCount >= 8) {
                multiplier -= min(0.1, bypasses * 0.005)
                labels += "Search often bypasses the suggestions"
            }
            if (dwellMedianMilliseconds != null &&
                dwellBaselineMilliseconds != null &&
                dwellBaselineMilliseconds > 0 &&
                dwellMedianMilliseconds <
                dwellBaselineMilliseconds / 4 &&
                dwellMedianMilliseconds < 15_000
            ) {
                multiplier -= 0.1
                labels += "Usually closed immediately"
            }
        }
        if (coldStartEnabled && aggregate.ownCount > 0) {
            val ageDays = (nowMilliseconds - aggregate.firstSeen)
                .toDouble() / DikcizFrecencyScoring.DAY_MILLISECONDS
            if (ageDays in 0.0..COLD_START_DAYS &&
                aggregate.ownCount < 20
            ) {
                val grace = 0.25 * (1.0 - ageDays / COLD_START_DAYS)
                multiplier += grace
                labels += "New app, still learning"
            }
        }
        if (seasonalEnabled && currentMonth in 0..11 &&
            monthCounts.isNotEmpty()
        ) {
            val total = monthCounts.values.sum()
            if (total >= 12) {
                val inSeason = (monthCounts[currentMonth] ?: 0) +
                    (monthCounts[(currentMonth + 11) % 12] ?: 0) / 2 +
                    (monthCounts[(currentMonth + 1) % 12] ?: 0) / 2
                val share = inSeason.toDouble() / total
                // Uniform use gives share ~1/6; only a clear
                // seasonal concentration boosts.
                if (share > 0.35) {
                    multiplier += min(0.3, (share - 0.35) * 0.6)
                    labels += "Used around this time of year"
                }
            }
        }
        return Adjustment(
            multiplier.coerceIn(MINIMUM_MULTIPLIER, MAXIMUM_MULTIPLIER),
            labels,
        )
    }

    /**
     * Exploration slot: if no cold-start package sits in the
     * first [window] positions, the best cold package takes the
     * last window slot (additive, never displacing pins — the
     * caller passes pin count as [protectedPrefix]).
     */
    fun explorationSlot(
        ranked: List<String>,
        coldPackages: Set<String>,
        window: Int = 8,
        protectedPrefix: Int = 0,
    ): List<String> {
        if (ranked.size <= window || coldPackages.isEmpty()) return ranked
        if (ranked.take(window).any { it in coldPackages }) return ranked
        val candidate = ranked.drop(window)
            .firstOrNull { it in coldPackages } ?: return ranked
        val slot = max(protectedPrefix, window - 1)
        if (slot >= window) return ranked
        val result = ranked.toMutableList()
        result.remove(candidate)
        result.add(slot, candidate)
        return result
    }
}

/**
 * Travel/project freeze: while frozen, the model neither learns
 * (launches are not recorded) nor decays (scores evaluate as of
 * the freeze start), so a trip's app mix does not overwrite the
 * home ranking and home apps do not decay away during travel.
 */
internal object DikcizFreeze {
    fun isFrozen(
        configuration: DikcizFrecencyConfiguration,
        nowMilliseconds: Long,
    ): Boolean = configuration.freezeUntilEpochMilliseconds
        ?.let { it > nowMilliseconds } == true

    fun effectiveNow(
        configuration: DikcizFrecencyConfiguration,
        nowMilliseconds: Long,
    ): Long {
        val until = configuration.freezeUntilEpochMilliseconds
            ?: return nowMilliseconds
        val start = configuration.freezeStartedAtEpochMilliseconds
            ?: return nowMilliseconds
        return if (until > nowMilliseconds && start < nowMilliseconds) {
            start
        } else {
            nowMilliseconds
        }
    }

    fun shouldLearn(
        configuration: DikcizFrecencyConfiguration,
        nowMilliseconds: Long,
    ): Boolean = !isFrozen(configuration, nowMilliseconds)
}

/**
 * Unlock page auto-selection with hysteresis (opt-in): a rule
 * candidate replaces the current page only when it outranks the
 * current page's rule priority by [margin] and the cooldown
 * since the last auto-switch has elapsed. Manual selection
 * always wins: the caller only invokes this on USER_PRESENT.
 */
internal object DikcizUnlockPage {
    const val DEFAULT_MARGIN = 1
    const val DEFAULT_COOLDOWN_MILLISECONDS = 30L * 60 * 1000

    data class Decision(
        val pageId: String,
        val switched: Boolean,
        val reason: String,
    )

    fun matchingRule(
        rules: List<DikcizUnlockPageRule>,
        hourOfDay: Int,
        charging: Boolean,
    ): DikcizUnlockPageRule? = rules.filter { rule ->
        val inWindow = if (rule.hourStart <= rule.hourEnd) {
            hourOfDay in rule.hourStart..rule.hourEnd
        } else {
            hourOfDay >= rule.hourStart || hourOfDay <= rule.hourEnd
        }
        inWindow && (rule.charging == null || rule.charging == charging)
    }.maxByOrNull { it.priority }

    fun decide(
        currentPageId: String,
        rules: List<DikcizUnlockPageRule>,
        hourOfDay: Int,
        charging: Boolean,
        lastAutoSwitchMilliseconds: Long,
        nowMilliseconds: Long,
        margin: Int = DEFAULT_MARGIN,
        cooldownMilliseconds: Long = DEFAULT_COOLDOWN_MILLISECONDS,
    ): Decision {
        val candidate = matchingRule(rules, hourOfDay, charging)
            ?: return Decision(currentPageId, false, "no_rule")
        if (candidate.pageId == currentPageId) {
            return Decision(currentPageId, false, "already_selected")
        }
        val currentPriority = rules
            .filter { it.pageId == currentPageId }
            .maxOfOrNull { it.priority } ?: Int.MIN_VALUE / 2
        if (candidate.priority < currentPriority + margin) {
            return Decision(currentPageId, false, "hysteresis_margin")
        }
        if (nowMilliseconds - lastAutoSwitchMilliseconds <
            cooldownMilliseconds
        ) {
            return Decision(currentPageId, false, "cooldown")
        }
        return Decision(candidate.pageId, true, "rule_match")
    }
}

/**
 * Provider conditional ranking by query class: a query that
 * looks like a phone number promotes contacts, a file extension
 * promotes files, date words promote calendar, settings words
 * promote settings. Adjustment is a provider-order offset only;
 * text-match tier still dominates, so an exact app match always
 * beats a promoted provider's substring match.
 */
internal object DikcizProviderRanking {
    enum class QueryClass {
        General, PhoneNumber, FileName, DateLike, SettingsLike,
        PersonLike, UrlLike,
    }

    private val FILE_EXTENSIONS = setOf(
        "pdf", "jpg", "jpeg", "png", "mp3", "mp4", "zip", "doc",
        "docx", "xls", "xlsx", "txt", "md", "apk",
    )
    private val DATE_WORDS = setOf(
        "today", "tomorrow", "meeting", "appointment", "birthday",
        "flight", "dinner", "lunch", "deadline", "schedule",
    )
    private val SETTINGS_WORDS = setOf(
        "wifi", "bluetooth", "brightness", "volume", "battery",
        "settings", "permission", "notification", "wallpaper",
    )

    fun classify(query: String): QueryClass {
        val text = query.trim().lowercase()
        if (text.isEmpty()) return QueryClass.General
        val digits = text.count { it.isDigit() }
        if (digits >= 7 && text.all {
                it.isDigit() || it in "+-() "
            }
        ) {
            return QueryClass.PhoneNumber
        }
        if (text.startsWith("http") || text.contains(".com") ||
            text.contains(".org")
        ) {
            return QueryClass.UrlLike
        }
        val extension = text.substringAfterLast('.', "")
        if ('.' in text && extension in FILE_EXTENSIONS) {
            return QueryClass.FileName
        }
        val words = text.split(WHITESPACE_REGEX).toSet()
        if (words.any { it in DATE_WORDS }) return QueryClass.DateLike
        if (words.any { it in SETTINGS_WORDS }) {
            return QueryClass.SettingsLike
        }
        // Two capitalized words read as a person name.
        val original = query.trim().split(WHITESPACE_REGEX)
        if (original.size == 2 &&
            original.all { it.firstOrNull()?.isUpperCase() == true }
        ) {
            return QueryClass.PersonLike
        }
        return QueryClass.General
    }

    /** Provider-order offset per kind for this query class. */
    fun orderOffset(
        queryClass: QueryClass,
        kind: DikcizSearchProviderKind,
    ): Int = when (queryClass) {
        QueryClass.General -> 0
        QueryClass.PhoneNumber, QueryClass.PersonLike ->
            if (kind == DikcizSearchProviderKind.Contacts) -2 else 0
        QueryClass.FileName ->
            if (kind == DikcizSearchProviderKind.Files) -2 else 0
        QueryClass.DateLike ->
            if (kind == DikcizSearchProviderKind.Calendar) -2 else 0
        QueryClass.SettingsLike ->
            if (kind == DikcizSearchProviderKind.Settings) -2 else 0
        QueryClass.UrlLike ->
            if (kind == DikcizSearchProviderKind.Web) -2 else 0
    }
}

/**
 * Smart groups + saved searches evaluation. A smart group query
 * uses the search grammar (tag:/in:/-exclude/"exact"/terms)
 * over app label/package/tags; membership is computed live, so
 * tagging an app joins it immediately. Saved searches surface
 * as rows when the typed text matches their name.
 */
internal object DikcizSmartGroups {
    fun members(
        group: DikcizSmartGroup,
        apps: List<DikcizSearchProviders.AppCandidate>,
        tagsByPackage: Map<String, List<String>>,
    ): List<String> {
        val parsed = DikcizSearchGrammar.parse(group.query)
        val groupTitles = tagsByPackage.mapValues { it.value.toSet() }
        return apps.filter { app ->
            !parsed.isExcluded(app.label, app.packageName) &&
                parsed.matchesExact(app.label, app.packageName) &&
                parsed.matchesGroup(app.packageName, groupTitles) &&
                (parsed.text.isBlank() ||
                    // (label, packageName) pairs go through
                    // appMatches so the package handicap/floor
                    // applies; tags are plain label text.
                    DikcizFuzzySearch.appMatches(
                        parsed.text, app.label, app.packageName,
                    ) ||
                    tagsByPackage[app.packageName].orEmpty().any {
                        DikcizFuzzySearch.matches(parsed.text, it)
                    })
        }.map { it.packageName }.distinct()
    }

    fun savedSearchMatches(
        saved: List<DikcizSavedSearch>,
        query: String,
    ): List<DikcizSavedSearch> {
        val text = query.trim()
        if (text.isEmpty()) return saved
        return saved.filter {
            DikcizFuzzySearch.matches(text, it.name)
        }
    }
}

/**
 * MCP simulate/propose: apply a frecency patch to a copy, diff
 * it against the current configuration, and report the ranked
 * top-N movement — without saving. The proposal ID is a hash of
 * the diff, so an approval can name exactly what was proposed;
 * applying remains the existing frecencyUpdate path.
 */
internal object DikcizFrecencySimulate {
    fun diff(
        current: DikcizFrecencyConfiguration,
        proposed: DikcizFrecencyConfiguration,
    ): JSONObject {
        val currentJson = with(DikcizFrecencyCodec) { current.toJson() }
        val proposedJson = with(DikcizFrecencyCodec) { proposed.toJson() }
        val changed = JSONObject()
        val keys = (currentJson.keys().asSequence() +
            proposedJson.keys().asSequence()).toSet()
        for (key in keys.sorted()) {
            val before = currentJson.opt(key)?.toString()
            val after = proposedJson.opt(key)?.toString()
            if (before != after) {
                changed.put(key, JSONObject()
                    .put("before", currentJson.opt(key) ?: JSONObject.NULL)
                    .put("after", proposedJson.opt(key) ?: JSONObject.NULL))
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(changed.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return JSONObject()
            .put("proposalId", digest.take(16))
            .put("changedFields", JSONArray(changed.keys().asSequence().toList()))
            .put("diff", changed)
    }

    fun rankMovement(
        before: List<String>,
        after: List<String>,
        limit: Int = 16,
    ): JSONArray {
        val movement = JSONArray()
        val beforeIndex = before.withIndex().associate { it.value to it.index }
        after.take(limit).forEachIndexed { index, packageName ->
            val previous = beforeIndex[packageName]
            if (previous != index) {
                movement.put(JSONObject()
                    .put("packageName", packageName)
                    .put("beforeRank", previous?.plus(1) ?: JSONObject.NULL)
                    .put("afterRank", index + 1))
            }
        }
        return movement
    }
}

/**
 * Private seasonal aggregate: package -> month (0-11) -> launch
 * count. Counts only, no timestamps; capped packages; deletable
 * derived data like the event log. This is what lets seasonal
 * reactivation work beyond the event log's 90-day retention.
 */
internal object DikcizSeasonalMemory {
    private const val FILE_NAME = "frecency-seasonal.json"
    private const val MAXIMUM_PACKAGES = 512
    private val lock = Any()

    fun record(
        context: Context,
        packageName: String,
        month: Int,
        dontLearn: Set<String> = emptySet(),
    ) {
        if (packageName in dontLearn || month !in 0..11) return
        if (!DikcizFrecencyCodec.isValidPackage(packageName)) return
        DikcizLearnedEpoch.withLock { synchronized(lock) {
            runCatching {
                val all = readLocked(context).toMutableMap()
                val months = (all[packageName] ?: emptyMap())
                    .toMutableMap()
                months[month] = (months[month] ?: 0) + 1
                all[packageName] = months
                val pruned = if (all.size > MAXIMUM_PACKAGES) {
                    all.entries.sortedByDescending {
                        it.value.values.sum()
                    }.take(MAXIMUM_PACKAGES)
                        .associate { it.key to it.value }
                } else {
                    all
                }
                writeLocked(context, pruned)
            }
        } }
    }

    fun read(context: Context): Map<String, Map<Int, Int>> =
        synchronized(lock) {
            runCatching { readLocked(context) }
                .getOrElse { emptyMap() }
        }

    internal fun encode(all: Map<String, Map<Int, Int>>): String {
        val root = JSONObject()
        for ((packageName, months) in all) {
            val row = JSONObject()
            for ((month, count) in months) row.put(month.toString(), count)
            root.put(packageName, row)
        }
        return JSONObject().put("version", 1).put("packages", root)
            .toString()
    }

    internal fun decode(text: String): Map<String, Map<Int, Int>> {
        val document = runCatching { JSONObject(text) }.getOrNull()
            ?: return emptyMap()
        val packages = document.optJSONObject("packages")
            ?: return emptyMap()
        val result = mutableMapOf<String, Map<Int, Int>>()
        val iterator = packages.keys()
        while (iterator.hasNext()) {
            val packageName = iterator.next()
            if (!DikcizFrecencyCodec.isValidPackage(packageName)) continue
            val row = packages.optJSONObject(packageName) ?: continue
            val months = mutableMapOf<Int, Int>()
            for (month in 0..11) {
                val count = row.optInt(month.toString(), 0)
                if (count > 0) months[month] = count
            }
            if (months.isNotEmpty()) result[packageName] = months
        }
        return result
    }

    private fun readLocked(
        context: Context,
    ): Map<String, Map<Int, Int>> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile || file.length() > 512 * 1024) return emptyMap()
        return decode(file.readText())
    }

    private fun writeLocked(
        context: Context,
        all: Map<String, Map<Int, Int>>,
    ) {
        val file = File(context.filesDir, FILE_NAME)
        val temporary = File(context.filesDir, "$FILE_NAME.tmp")
        temporary.writeText(encode(all))
        if (!temporary.renameTo(file)) {
            file.writeText(encode(all))
            temporary.delete()
        }
    }
}

/**
 * Live context snapshot for search ranking (opt-in signals
 * only). Charging reads the sticky battery intent (no
 * permission). Bluetooth is the connected audio output device
 * reduced to a bucket hash: the name never persists, and no
 * Bluetooth permission or control surface is added.
 */
internal object DikcizLiveContext {
    fun charging(context: Context): Boolean = runCatching {
        val intent = context.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        ) ?: return@runCatching false
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }.getOrElse { false }

    /**
     * Bucket for the connected Bluetooth audio device, or null
     * when none. Hash of the product name, truncated; two
     * headsets are different buckets, the same headset is the
     * same bucket, and the name itself is never stored.
     */
    fun bluetoothBucket(context: Context): String? = runCatching {
        val audio = context.getSystemService(AudioManager::class.java)
            ?: return@runCatching null
        val bluetoothTypes = mutableSetOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        )
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            bluetoothTypes += AudioDeviceInfo.TYPE_BLE_HEADSET
            bluetoothTypes += AudioDeviceInfo.TYPE_BLE_SPEAKER
        }
        val device = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type in bluetoothTypes }
            ?: return@runCatching null
        val name = device.productName?.toString().orEmpty()
        if (name.isEmpty()) return@runCatching "bt:unknown"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(name.toByteArray(Charsets.UTF_8))
        "bt:" + digest.take(4).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }.getOrElse { null }
}

/**
 * Calendar next-event chip data (existing enrolment): the next
 * event starting within 24h, title + start only. Requires the
 * calendar data-surface enrolment AND READ_CALENDAR, and the
 * owner's chip opt-in; any missing gate yields null (no chip),
 * never an error surface.
 */
internal object DikcizCalendarChip {
    data class NextEvent(
        val eventId: Long,
        val title: String,
        val beginMilliseconds: Long,
        val allDay: Boolean,
    )

    fun available(context: Context): Boolean {
        DikcizDataSurface.attach(context)
        return context.checkSelfPermission(
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED &&
            DikcizDataSurface.enrolled("calendar", write = false)
    }

    fun nextEvent(
        context: Context,
        nowMilliseconds: Long = System.currentTimeMillis(),
    ): NextEvent? {
        if (!available(context)) return null
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(nowMilliseconds.toString())
            .appendPath(
                (nowMilliseconds + 24L * 60 * 60 * 1000).toString(),
            ).build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY,
        )
        return runCatching {
            context.contentResolver.query(
                uri, projection, null, null,
                CalendarContract.Instances.BEGIN + " ASC",
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                NextEvent(
                    eventId = cursor.getLong(0),
                    title = cursor.getString(1).orEmpty()
                        .ifBlank { "Calendar event" },
                    beginMilliseconds = cursor.getLong(2),
                    allDay = cursor.getInt(3) != 0,
                )
            }
        }.getOrElse { null }
    }

    /** Chip label: "Dentist · in 2h" / "Flight · tomorrow 07:50". */
    fun label(event: NextEvent, nowMilliseconds: Long): String {
        val title = event.title.take(40)
        val delta = event.beginMilliseconds - nowMilliseconds
        val whenText = when {
            event.allDay -> "today"
            delta <= 0 -> "now"
            delta < 60_000 -> "in <1m"
            delta < 60 * 60_000 -> "in ${delta / 60_000}m"
            delta < 24L * 60 * 60_000 -> {
                val hours = delta / (60 * 60_000)
                val minutes = (delta % (60 * 60_000)) / 60_000
                if (minutes == 0L) "in ${hours}h"
                else "in ${hours}h ${minutes}m"
            }
            else -> "tomorrow"
        }
        return "$title · $whenText"
    }

    fun viewIntent(event: NextEvent): Intent = Intent(
        Intent.ACTION_VIEW,
        CalendarContract.Events.CONTENT_URI.buildUpon()
            .appendPath(event.eventId.toString()).build(),
    )
}

/** Current month (0-11) helper for seasonal wiring. */
internal fun dikcizCurrentMonth(nowMilliseconds: Long): Int =
    Calendar.getInstance().apply { timeInMillis = nowMilliseconds }
        .get(Calendar.MONTH)
