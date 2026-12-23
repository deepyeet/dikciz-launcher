(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    const searchInput = byId("search");
    const clearButton = byId("clear");
    const clearSearchButton = byId("clear-search");
    const gestureButton = byId("gesture");
    const letterPad = byId("letter-pad");
    const lettersBox = byId("letters");
    const gestureQuery = byId("gesture-query");
    // Search row height (36px) + its bottom margin (10px);
    // fit() subtracts it so the grid still fits the cell.
    const SEARCH_ROW_HEIGHT = 46;
    let items = [];
    let query = "";
    // Linear semantic pre-filter (0.94.0; radial 0.82.0):
    // vertical thumb displacement picks a list row anchored
    // by a representative
    // app you recognize (icon + name), not a letter to
    // decode. The row pre-filters the WHOLE pool —
    // before the page-sized top-N cut — to apps related to
    // the representative: same category, or same starting
    // letter. The filtered pool stays frecency-sorted and
    // render() then picks its top-N and categorizes those,
    // exactly like search. {label, category, initial}
    // persists after release until cleared; it is not a
    // query string.
    let groupFilter = null;
    // loading | ready | empty | consent | error. The widget
    // always paints one of these states; it is never a blank
    // box while data is on its way.
    let loadState = "loading";
    // Last load failure as {code, message}, shown verbatim
    // in the error panel (0.76.0): a bare "Couldn't load"
    // hid a schema rejection for a whole release.
    let lastLoadError = null;
    let refreshInFlight = false;
    const iconCache = new Map();
    // The bridge API (window.frecency) is injected by the host
    // after the page finishes loading, so it does not exist
    // when this inline script first runs. Every host call
    // goes through here: before the bridge is ready it
    // rejects with code "not_ready" instead of throwing a
    // ReferenceError that would abort the rest of init
    // (that abort is what left the 0.72 grid blank: the
    // init-time gesture-region declaration threw before
    // refresh() and the retry interval were reached).
    function hostCommand(type, fields) {
        const api = globalThis.frecency;
        if (!api || typeof api.command !== "function") {
            const error = new Error("bridge not ready");
            error.code = "not_ready";
            return Promise.reject(error);
        }
        try {
            return Promise.resolve(api.command(type, fields));
        } catch (error) {
            return Promise.reject(error);
        }
    }
    // Unified keyboard-aware search ranking: a pure-JS port of
    // the launcher scorer (SEARCH-RANKING-PLAN.md v1.1 section
    // 3-4.6, tiers section 5.1) over the projected label +
    // packageName, so this widget ranks exactly like the drawer
    // and the native categorized widget. QWERTY key distance
    // (never alphabet distance) prices typo substitutions;
    // segment initialisms ("AGV" -> AdGuard VPN) are a second
    // channel; package matches are exact-subsequence only with
    // a 24-point handicap and a minimum-score floor, so weak
    // package noise ("sgv" inside googlevoice) cannot surface.
    // Deliberately NOT ported, because the projection withholds
    // them: raw frecency counts (list index is the tiebreak),
    // context multipliers, owner aliases/notes, and the
    // diacritic/pinyin/whole-word fallback channel. Parity is
    // pinned by search-ranking-parity-corpus.json; the scorer
    // block between the markers below is self-contained so
    // scripts/check-search-ranking-parity.mjs can extract and
    // exercise it directly. Per-keystroke cost over the whole
    // 512-app pool is held down by the section 4.5 neighbor-
    // mask/subsequence label pre-filter plus per-item cached
    // lowercase/bonuses/initials (the pool is stable between
    // refreshes); --bench on the parity runner records it.
    // === search-ranking scorer begin ===
    const SearchScorer = (() => {
        const NO_MATCH = -1000000000;
        const SCORE_MATCH = 16;
        const PACKAGE_PENALTY = 24;
        const BONUS_EXACT = 32;
        const MAX_QUERY_TERMS = 8;
        const MAX_QUERY_TERM_LENGTH = 32;
        // Phone QWERTY geometry: number row + three staggered
        // letter rows, x offsets (0, 0, 0.5, 1.25), y = row.
        const KEY_ROWS = [
            ["1234567890", 0],
            ["qwertyuiop", 0],
            ["asdfghjkl", 0.5],
            ["zxcvbnm", 1.25],
        ];
        const KEY_POS = {};
        KEY_ROWS.forEach(([keys, xOffset], y) => {
            [...keys].forEach((key, col) => {
                KEY_POS[key] = [xOffset + col, y];
            });
        });
        // Kotlin Char.isLetterOrDigit is L* + Nd only.
        const LETTER_OR_DIGIT = /[\p{L}\p{Nd}]/u;
        const LETTER = /\p{L}/u;
        const DIGIT = /\p{Nd}/u;
        const WHITESPACE = /\s/;
        const lowerChar = character =>
            character.toLowerCase().charAt(0);
        const isUpper = character =>
            character.toLowerCase() !== character;
        const isLower = character =>
            character.toUpperCase() !== character;
        function keyDistance(first, second) {
            const a = KEY_POS[first];
            const b = KEY_POS[second];
            if (!a || !b) return Infinity;
            return Math.hypot(a[0] - b[0], a[1] - b[1]);
        }
        // Precomputed layout tables indexed by ASCII code,
        // mirroring DikcizKeyboardDistance: substitution
        // penalty round(9 + 5d) (-1 when identical, off-layout,
        // or beyond the tight 1.65 / wide 1.85 cap) and
        // neighbor masks (the key itself plus every key within
        // the cap) over the 36 layout keys, split into lo/hi
        // int32 halves (bits 0-30 / 31-35; digits 0-9, then
        // a-z at 10-35) for the label pre-filter.
        const SUB_TIGHT = new Int8Array(128 * 128).fill(-1);
        const SUB_WIDE = new Int8Array(128 * 128).fill(-1);
        // Window channel (P5b Add 5) tables at the tighter
        // 1.25 / 1.45 caps, mirroring DikcizKeyboardDistance
        // WINDOW_TIGHT/WIDE_MAX_DIST_X100.
        const WIN_SUB_TIGHT = new Int8Array(128 * 128).fill(-1);
        const WIN_SUB_WIDE = new Int8Array(128 * 128).fill(-1);
        const WIN_NEIGHBOR_TIGHT_LO = new Int32Array(128);
        const WIN_NEIGHBOR_TIGHT_HI = new Int32Array(128);
        const WIN_NEIGHBOR_WIDE_LO = new Int32Array(128);
        const WIN_NEIGHBOR_WIDE_HI = new Int32Array(128);
        const NEIGHBOR_TIGHT_LO = new Int32Array(128);
        const NEIGHBOR_TIGHT_HI = new Int32Array(128);
        const NEIGHBOR_WIDE_LO = new Int32Array(128);
        const NEIGHBOR_WIDE_HI = new Int32Array(128);
        const charBitLo = code => {
            const bit = code >= 48 && code <= 57 ? code - 48
                : code >= 97 && code <= 122 ? code - 87 : -1;
            return bit >= 0 && bit < 31 ? 1 << bit : 0;
        };
        const charBitHi = code => {
            const bit = code >= 48 && code <= 57 ? code - 48
                : code >= 97 && code <= 122 ? code - 87 : -1;
            return bit >= 31 ? 1 << (bit - 31) : 0;
        };
        for (const first of Object.keys(KEY_POS)) {
            const firstCode = first.charCodeAt(0);
            let tightLo = charBitLo(firstCode);
            let tightHi = charBitHi(firstCode);
            let wideLo = tightLo;
            let wideHi = tightHi;
            let winTightLo = tightLo;
            let winTightHi = tightHi;
            let winWideLo = tightLo;
            let winWideHi = tightHi;
            for (const second of Object.keys(KEY_POS)) {
                const secondCode = second.charCodeAt(0);
                const distance = keyDistance(first, second);
                if (!(distance > 0)) continue;
                const penalty = Math.round(9 + 5 * distance);
                if (distance <= 1.65) {
                    SUB_TIGHT[firstCode * 128 + secondCode] =
                        penalty;
                    tightLo |= charBitLo(secondCode);
                    tightHi |= charBitHi(secondCode);
                }
                if (distance <= 1.85) {
                    SUB_WIDE[firstCode * 128 + secondCode] =
                        penalty;
                    wideLo |= charBitLo(secondCode);
                    wideHi |= charBitHi(secondCode);
                }
                if (distance <= 1.25) {
                    WIN_SUB_TIGHT[firstCode * 128 + secondCode] =
                        penalty;
                    winTightLo |= charBitLo(secondCode);
                    winTightHi |= charBitHi(secondCode);
                }
                if (distance <= 1.45) {
                    WIN_SUB_WIDE[firstCode * 128 + secondCode] =
                        penalty;
                    winWideLo |= charBitLo(secondCode);
                    winWideHi |= charBitHi(secondCode);
                }
            }
            NEIGHBOR_TIGHT_LO[firstCode] = tightLo;
            NEIGHBOR_TIGHT_HI[firstCode] = tightHi;
            NEIGHBOR_WIDE_LO[firstCode] = wideLo;
            NEIGHBOR_WIDE_HI[firstCode] = wideHi;
            WIN_NEIGHBOR_TIGHT_LO[firstCode] = winTightLo;
            WIN_NEIGHBOR_TIGHT_HI[firstCode] = winTightHi;
            WIN_NEIGHBOR_WIDE_LO[firstCode] = winWideLo;
            WIN_NEIGHBOR_WIDE_HI[firstCode] = winWideHi;
        }
        function boundaryBonus(target, index, isPackage) {
            if (index === 0) return isPackage ? 0 : 10;
            const previous = target[index - 1];
            const current = target[index];
            if (WHITESPACE.test(previous)) return 10;
            if ("/,:;".includes(previous)) return 9;
            if (!LETTER_OR_DIGIT.test(previous)) return 8;
            if ((isLower(previous) && isUpper(current)) ||
                    (!DIGIT.test(previous) && DIGIT.test(current)) ||
                    (DIGIT.test(previous) && LETTER.test(current))) {
                return 7;
            }
            if (isUpper(previous) && isUpper(current) &&
                    index + 1 < target.length &&
                    isLower(target[index + 1])) return 7;
            return 0;
        }
        const leadingGapPenalty = skipped => skipped === 0
            ? 0 : Math.max(-9, -3 - (skipped - 1));
        const minTermScore = length =>
            [0, 6, 14, 20, 24][length] ?? 28;
        function maxEditsFor(length, isPackage) {
            if (isPackage || length <= 2) return 0;
            return length <= 6 ? 1 : 2;
        }
        // Soft smart-case: a single leading uppercase (mobile
        // auto-cap) is neutral; multi-upper or non-initial
        // uppercase earns +3 for UPPER==UPPER (multi-upper
        // only) and -3 for upper query over lower target.
        // Per-term constants the DP would otherwise recompute
        // per cell (case flags, leading-slip and fat-finger
        // key-distance gates) are resolved once here.
        function prepareTerm(term) {
            const upperCount = [...term].filter(isUpper).length;
            const lower = [...term].map(lowerChar).join("");
            const m = term.length;
            const fatFingerOk = new Uint8Array(m);
            if (m >= 5) {
                for (let i = 2; i <= m; i += 1) {
                    const prevDistance = keyDistance(
                        lower[i - 1], lower[i - 2]);
                    const nextDistance = i < m
                        ? keyDistance(lower[i - 1], lower[i])
                        : Infinity;
                    fatFingerOk[i - 1] =
                        (prevDistance > 0 &&
                            prevDistance <= 1.65) ||
                        (nextDistance > 0 &&
                            nextDistance <= 1.65) ? 1 : 0;
                }
            }
            return {
                term,
                lower,
                multiUpper: upperCount >= 2,
                activeCase: upperCount >= 2 ||
                    (upperCount === 1 && !isUpper(term[0])),
                upperFlags: Uint8Array.from(
                    {length: m},
                    (_, i) => isUpper(term[i]) ? 1 : 0),
                slipOk: m >= 5 &&
                    keyDistance(lower[0], lower[1]) <= 1.65,
                fatFingerOk,
                // Upper bounds used to skip a channel that
                // cannot beat the score already in hand:
                // initialism gains are 36 then 19/char plus at
                // most +3 case/char; a 0-edit package term is
                // 16 + 2*10 + 3 first, then 16 + 10 + 3.
                initialismMax: 36 + 19 * (m - 1) + 3 * m,
                // Window gains cap at 36 then 26/char plus
                // +3 case/char; start/tail terms are <= 0.
                windowMax: 36 + 26 * (m - 1) + 3 * m,
                packageTermMax: 39 + 29 * (m - 1),
            };
        }
        // Case delta split by target class, resolved per
        // query char: [delta vs upper target, vs lower].
        function caseDeltas(prepared, index) {
            if (!prepared.activeCase ||
                    !prepared.upperFlags[index]) {
                return [0, 0];
            }
            return [prepared.multiUpper ? 3 : 0, -3];
        }
        // Per-target data cached across keystrokes (the pool
        // is stable between refreshes): per-char lowercase,
        // boundary bonuses, upper/lower flags, the layout-key
        // presence mask for the pre-filter, and (label only)
        // segment initials. Building this once per item is
        // what keeps a keystroke off the regex/alloc path.
        function prepareTarget(text, isPackage) {
            const n = text.length;
            const lower = [...text].map(lowerChar).join("");
            const bonuses = new Uint8Array(n);
            const upper = new Uint8Array(n);
            const lowerFlag = new Uint8Array(n);
            let maskLo = 0;
            let maskHi = 0;
            for (let j = 0; j < n; j += 1) {
                bonuses[j] = boundaryBonus(text, j, isPackage);
                upper[j] = isUpper(text[j]) ? 1 : 0;
                lowerFlag[j] = isLower(text[j]) ? 1 : 0;
                const code = lower.charCodeAt(j);
                maskLo |= charBitLo(code);
                maskHi |= charBitHi(code);
            }
            let initials = null;
            let initialsLower = "";
            let initialsUpper = null;
            let initialsLowerFlag = null;
            if (!isPackage) {
                initials = [];
                const upperFlags = [];
                const lowerFlags = [];
                for (let j = 0; j < n; j += 1) {
                    if (bonuses[j] > 0 &&
                            LETTER_OR_DIGIT.test(text[j])) {
                        initials.push(text[j]);
                        upperFlags.push(upper[j]);
                        lowerFlags.push(lowerFlag[j]);
                    }
                }
                initialsLower = initials.map(lowerChar).join("");
                initialsUpper = Uint8Array.from(upperFlags);
                initialsLowerFlag = Uint8Array.from(lowerFlags);
            }
            return {
                text, lower, bonuses, upper, lowerFlag,
                maskLo, maskHi, initials, initialsLower,
                initialsUpper, initialsLowerFlag,
            };
        }
        // O(n) pre-filter, score-identical to running the DP:
        // zero-edit terms need a plain subsequence; edit terms
        // count query chars with no keyboard neighbor (or
        // exact off-layout presence) in the target — each such
        // miss must be consumed by an edit operation, so more
        // misses than the budget cannot match. Mirrors the
        // Kotlin passesPrefilter (plan section 4.5).
        function passesPrefilter(prepared, target, maxEdits) {
            const {lower} = prepared;
            const m = prepared.term.length;
            const targetLower = target.lower;
            if (maxEdits === 0) {
                let index = 0;
                for (let j = 0;
                        j < targetLower.length && index < m;
                        j += 1) {
                    if (targetLower[j] === lower[index]) {
                        index += 1;
                    }
                }
                return index >= m;
            }
            const tight = m === 3;
            const neighborLo = tight
                ? NEIGHBOR_TIGHT_LO : NEIGHBOR_WIDE_LO;
            const neighborHi = tight
                ? NEIGHBOR_TIGHT_HI : NEIGHBOR_WIDE_HI;
            let misses = 0;
            for (let i = 0; i < m; i += 1) {
                const queryLower = lower[i];
                const code = lower.charCodeAt(i);
                const nearLo = code < 128 ? neighborLo[code] : 0;
                const nearHi = code < 128 ? neighborHi[code] : 0;
                if (((nearLo & target.maskLo) |
                        (nearHi & target.maskHi)) === 0 &&
                        !(queryLower &&
                            targetLower.includes(queryLower))) {
                    misses += 1;
                    if (misses > maxEdits) return false;
                }
            }
            return true;
        }
        // Reused DP scratch: six flat layers (prev2/prev/cur x
        // matched/best), grown on demand, never reallocated
        // per item or keystroke. scoreSequence is not
        // reentrant, so sharing across calls is safe.
        const scratch = [];
        function scratchLayers(size) {
            while (scratch.length < 6) {
                scratch.push(new Int32Array(size));
            }
            for (let i = 0; i < 6; i += 1) {
                if (scratch[i].length < size) {
                    scratch[i] = new Int32Array(size);
                }
                scratch[i].fill(NO_MATCH, 0, size);
            }
            return scratch;
        }
        // Channel A: keyboard-aware sequence alignment DP over
        // (term chars x edit layers x target chars). matched
        // ends aligned at target[j]; best carries gap
        // extensions. Returns the raw score or null; the
        // minTermScore gate lives in the callers.
        function scoreSequence(prepared, target, isPackage) {
            const {term, lower} = prepared;
            const m = term.length;
            const n = target.text.length;
            const maxEdits = maxEditsFor(m, isPackage);
            if (n === 0 || m - maxEdits > n) return null;
            if (!passesPrefilter(prepared, target, maxEdits)) {
                return null;
            }
            const targetLower = target.lower;
            const bonuses = target.bonuses;
            const subTable = m === 3 ? SUB_TIGHT : SUB_WIDE;
            const layers = scratchLayers((maxEdits + 1) * n);
            let prev2Matched = layers[0];
            let prev2Best = layers[1];
            let prevMatched = layers[2];
            let prevBest = layers[3];
            let curMatched = layers[4];
            let curBest = layers[5];
            for (let i = 1; i <= m; i += 1) {
                const queryLower = lower[i - 1];
                const queryCode = lower.charCodeAt(i - 1);
                const [deltaUpper, deltaLower] =
                    caseDeltas(prepared, i - 1);
                const [prevDeltaUpper, prevDeltaLower] = i >= 2
                    ? caseDeltas(prepared, i - 2) : [0, 0];
                curMatched.fill(NO_MATCH, 0, (maxEdits + 1) * n);
                curBest.fill(NO_MATCH, 0, (maxEdits + 1) * n);
                for (let e = 0; e <= maxEdits; e += 1) {
                    const row = e * n;
                    const prevRow = (e - 1) * n;
                    for (let j = 0; j < n; j += 1) {
                        const targetLowerChar = targetLower[j];
                        const delta = target.upper[j]
                            ? deltaUpper
                            : target.lowerFlag[j] ? deltaLower : 0;
                        let best = NO_MATCH;
                        if (queryLower === targetLowerChar) {
                            if (i === 1 && e === 0) {
                                const value = leadingGapPenalty(j) +
                                    SCORE_MATCH + 2 * bonuses[j] +
                                    delta;
                                if (value > best) best = value;
                            }
                            // Leading fat-finger slip: an extra
                            // neighbouring key before the real
                            // first character ("21pass").
                            if (i === 2 && e === 1 && !isPackage &&
                                    prepared.slipOk) {
                                const value = leadingGapPenalty(j) +
                                    SCORE_MATCH + 2 * bonuses[j] -
                                    12 + delta;
                                if (value > best) best = value;
                            }
                            if (i > 1 && j > 0) {
                                const consec = prevMatched[row + j - 1];
                                if (consec > NO_MATCH / 2) {
                                    const value = consec +
                                        SCORE_MATCH +
                                        Math.max(bonuses[j], 4) +
                                        delta;
                                    if (value > best) best = value;
                                }
                                // 3-char typo matches must be
                                // contiguous runs, never
                                // scattered after a gap.
                                if (!(m === 3 && e > 0)) {
                                    const afterGap =
                                        prevBest[row + j - 1];
                                    if (afterGap > NO_MATCH / 2) {
                                        const value = afterGap - 3 +
                                            SCORE_MATCH + bonuses[j] +
                                            delta;
                                        if (value > best) {
                                            best = value;
                                        }
                                    }
                                }
                            }
                        } else if (e >= 1) {
                            const targetCode =
                                targetLower.charCodeAt(j);
                            const penalty = queryCode < 128 &&
                                    targetCode < 128
                                ? subTable[queryCode * 128 +
                                    targetCode]
                                : -1;
                            if (penalty > 0) {
                                const credit = SCORE_MATCH - penalty;
                                if (i === 1 && e === 1) {
                                    const value =
                                        leadingGapPenalty(j) +
                                        credit + bonuses[j] + delta;
                                    if (value > best) best = value;
                                }
                                if (i > 1 && j > 0) {
                                    const consec =
                                        prevMatched[prevRow + j - 1];
                                    if (consec > NO_MATCH / 2) {
                                        const value = consec +
                                            credit +
                                            Math.floor(Math.max(
                                                bonuses[j], 4) / 2) +
                                            delta;
                                        if (value > best) {
                                            best = value;
                                        }
                                    }
                                    // Substitution after a gap:
                                    // 1.15 radius only, and never
                                    // onto a word initial
                                    // (mirrors Kotlin; keeps
                                    // `camz` off Camera et al).
                                    if (m > 3 && bonuses[j] < 7 &&
                                            keyDistance(
                                                queryLower,
                                                targetLowerChar) <=
                                                1.15) {
                                        const afterGap =
                                            prevBest[prevRow + j - 1];
                                        if (afterGap > NO_MATCH / 2) {
                                            const value = afterGap -
                                                3 + credit +
                                                Math.floor(
                                                    bonuses[j] / 2) +
                                                delta;
                                            if (value > best) {
                                                best = value;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // Adjacent transposition ("Chorme").
                        if (e >= 1 && i >= 2 && j >= 1 &&
                                queryLower === targetLower[j - 1] &&
                                lower[i - 2] === targetLowerChar &&
                                queryLower !== lower[i - 2]) {
                            const caseTotal = (target.upper[j]
                                    ? prevDeltaUpper
                                    : target.lowerFlag[j]
                                        ? prevDeltaLower : 0) +
                                (target.upper[j - 1]
                                    ? deltaUpper
                                    : target.lowerFlag[j - 1]
                                        ? deltaLower : 0);
                            const second = SCORE_MATCH +
                                Math.max(bonuses[j], 4);
                            if (i === 2 && e === 1) {
                                const value =
                                    leadingGapPenalty(j - 1) +
                                    SCORE_MATCH +
                                    2 * bonuses[j - 1] + second - 10 +
                                    caseTotal;
                                if (value > best) best = value;
                            }
                            if (i >= 3 && j >= 2) {
                                const consec =
                                    prev2Matched[prevRow + j - 2];
                                if (consec > NO_MATCH / 2) {
                                    const value = consec +
                                        SCORE_MATCH +
                                        Math.max(bonuses[j - 1], 4) +
                                        second - 10 + caseTotal;
                                    if (value > best) best = value;
                                }
                                const afterGap =
                                    prev2Best[prevRow + j - 2];
                                if (afterGap > NO_MATCH / 2) {
                                    const value = afterGap - 3 +
                                        SCORE_MATCH +
                                        bonuses[j - 1] + second - 10 +
                                        caseTotal;
                                    if (value > best) best = value;
                                }
                            }
                        }
                        // Extra query keystroke staying at
                        // target[j]: a duplication ("geminii",
                        // -6) or a fat-finger neighbour slip
                        // (-12, gated on the next query char
                        // matching the next target char so
                        // insertion+omission cannot bypass
                        // keyboard distance).
                        if (e >= 1 && i >= 2) {
                            const staying =
                                prevMatched[prevRow + j];
                            if (staying > NO_MATCH / 2) {
                                if (queryLower === lower[i - 2]) {
                                    const value = staying - 6;
                                    if (value > best) best = value;
                                } else if (prepared
                                        .fatFingerOk[i - 1] &&
                                        (i === m ||
                                            (j + 1 < n &&
                                                lower[i] ===
                                                    targetLower[j + 1]))) {
                                    const value = staying - 12;
                                    if (value > best) best = value;
                                }
                            }
                        }
                        curMatched[row + j] = best;
                        const skipped = j === 0
                            ? NO_MATCH : curBest[row + j - 1] - 1;
                        curBest[row + j] =
                            best > skipped ? best : skipped;
                    }
                }
                const oldPrev2Matched = prev2Matched;
                const oldPrev2Best = prev2Best;
                prev2Matched = prevMatched;
                prev2Best = prevBest;
                prevMatched = curMatched;
                prevBest = curBest;
                curMatched = oldPrev2Matched;
                curBest = oldPrev2Best;
            }
            let result = NO_MATCH;
            const cells = (maxEdits + 1) * n;
            for (let cell = 0; cell < cells; cell += 1) {
                if (prevMatched[cell] > result) {
                    result = prevMatched[cell];
                }
            }
            return result > NO_MATCH / 2 ? result : null;
        }
        // Channel B: contiguous segment-initialism scorer over
        // the cached segment initials (alphanumeric chars at a
        // boundary: start, after space/punctuation, camel/digit
        // hump): "AdGuard VPN" -> "AGV", "1Password" -> "1P".
        function scoreInitialism(prepared, target) {
            const {term, lower} = prepared;
            const m = term.length;
            const initials = target.initials;
            const k = initials.length;
            if (m < 2 || m > k || k < 2) return null;
            const initialsLower = target.initialsLower;
            const subTable = m === 3 ? SUB_TIGHT : SUB_WIDE;
            const maxEdits = m === 2 ? 0 : 1;
            let result = null;
            for (let start = 0; start + m <= k; start += 1) {
                const dp = Array.from({length: m + 1}, () =>
                    new Array(maxEdits + 1).fill(NO_MATCH));
                dp[0][0] = -4 * start;
                for (let idx = 0; idx < m; idx += 1) {
                    const [deltaUpper, deltaLower] =
                        caseDeltas(prepared, idx);
                    const delta = target.initialsUpper[start + idx]
                        ? deltaUpper
                        : target.initialsLowerFlag[start + idx]
                            ? deltaLower : 0;
                    for (let e = 0; e <= maxEdits; e += 1) {
                        const value = dp[idx][e];
                        if (value <= NO_MATCH / 2) continue;
                        const exactGain = SCORE_MATCH +
                            (idx === 0 && start === 0 ? 20 : 3);
                        if (lower[idx] ===
                                initialsLower[start + idx]) {
                            dp[idx + 1][e] = Math.max(dp[idx + 1][e],
                                value + exactGain + delta);
                        } else if (e + 1 <= maxEdits) {
                            const queryCode = lower.charCodeAt(idx);
                            const targetCode = initialsLower
                                .charCodeAt(start + idx);
                            const penalty = queryCode < 128 &&
                                    targetCode < 128
                                ? subTable[queryCode * 128 +
                                    targetCode]
                                : -1;
                            if (penalty > 0) {
                                const actual =
                                    (SCORE_MATCH - penalty) +
                                    (idx === 0 && start === 0
                                        ? 10 : 1);
                                dp[idx + 1][e + 1] = Math.max(
                                    dp[idx + 1][e + 1],
                                    value + actual + delta);
                            }
                        }
                        if (e + 1 <= maxEdits && idx + 1 < m &&
                                lower[idx] ===
                                    initialsLower[start + idx + 1] &&
                                lower[idx + 1] ===
                                    initialsLower[start + idx] &&
                                lower[idx] !== lower[idx + 1]) {
                            const [nextUpper, nextLower] =
                                caseDeltas(prepared, idx + 1);
                            const caseTotal = (target
                                    .initialsUpper[start + idx + 1]
                                    ? deltaUpper
                                    : target.initialsLowerFlag[
                                        start + idx + 1]
                                        ? deltaLower : 0) +
                                (target.initialsUpper[start + idx]
                                    ? nextUpper
                                    : target.initialsLowerFlag[
                                        start + idx]
                                        ? nextLower : 0);
                            dp[idx + 2][e + 1] = Math.max(
                                dp[idx + 2][e + 1],
                                value + exactGain + 19 - 10 +
                                    caseTotal);
                        }
                    }
                }
                for (let e = 0; e <= maxEdits; e += 1) {
                    if (dp[m][e] > NO_MATCH / 2) {
                        result = result === null
                            ? dp[m][e] : Math.max(result, dp[m][e]);
                    }
                }
            }
            return result;
        }
        // Channel B2: contiguous-window alignment, mirroring
        // DikcizFuzzySearch.scoreWindow exactly. Slides a
        // length-m window over each non-whitespace word
        // segment; inside a window only exact matches,
        // tight-radius (1.25 for m=3, 1.45 for m>=4) keyboard
        // substitutions, and at most one adjacent
        // transposition, consuming >= 2 edits in total.
        // Per-length substitution caps, minimum exact counts,
        // the 3-char word-anchor gate with exact-initial
        // anchor radius, tight-radius requirement for
        // 3-substitution windows,
        // a mid-word start handicap of 2, and a bounded
        // word-coverage tail penalty keep keyboard-walk
        // garbage out. Label targets only, never packages.
        const windowDp = new Int32Array(
            (MAX_QUERY_TERM_LENGTH + 1) * 30);
        function scoreWindow(prepared, target) {
            const {term, lower} = prepared;
            const m = term.length;
            const text = target.text;
            const n = text.length;
            if (m < 3 || m > n) return null;
            const tight = m === 3;
            const neighborLo = tight
                ? WIN_NEIGHBOR_TIGHT_LO : WIN_NEIGHBOR_WIDE_LO;
            const neighborHi = tight
                ? WIN_NEIGHBOR_TIGHT_HI : WIN_NEIGHBOR_WIDE_HI;
            const targetLower = target.lower;
            for (let i = 0; i < m; i += 1) {
                const code = lower.charCodeAt(i);
                const nearLo = code < 128 ? neighborLo[code] : 0;
                const nearHi = code < 128 ? neighborHi[code] : 0;
                if (((nearLo & target.maskLo) |
                        (nearHi & target.maskHi)) === 0 &&
                        !targetLower.includes(lower[i])) {
                    return null;
                }
            }
            const bonuses = target.bonuses;
            const subTable = tight ? WIN_SUB_TIGHT : WIN_SUB_WIDE;
            const maxSubs = m <= 4 ? 2
                : m <= 6 ? 3 : Math.min(4, Math.floor(m / 2));
            const maxTransps = m === 3 ? 0 : 1;
            const minExact = m === 3 ? 1
                : m <= 6 ? 2 : Math.floor((m + 1) / 2);
            const dp = windowDp;
            const index = (k, subs, transps, wide) =>
                ((k * 5) + subs) * 6 + transps * 3 + wide;
            const winPenalty = (queryCode, targetCode) =>
                queryCode < 128 && targetCode < 128
                    ? subTable[queryCode * 128 + targetCode]
                    : -1;
            const subGain = (k, penalty, start) => k === 0
                ? SCORE_MATCH - penalty + bonuses[start]
                : SCORE_MATCH - penalty + Math.floor(
                    Math.max(bonuses[start + k], 4) / 2);
            // Radius class: m=3 counts substitutions beyond
            // 1.00 (capped 2, exact-initial anchor gate);
            // longer terms flag any substitution beyond
            // the tight window radius.
            const wideAfter = (wide, queryChar, targetChar) => {
                if (m === 3) {
                    return Math.min(2, wide +
                        (keyDistance(queryChar, targetChar) > 1
                            ? 1 : 0));
                }
                const queryCode = queryChar.charCodeAt(0);
                const targetCode = targetChar.charCodeAt(0);
                return wide > 0 || WIN_SUB_TIGHT[
                    queryCode * 128 + targetCode] < 0 ? 1 : 0;
            };
            let result = null;
            for (let start = 0; start + m <= n; start += 1) {
                if (m === 3 && bonuses[start] < 7) continue;
                let hasWhitespace = false;
                for (let k = 0; k < m; k += 1) {
                    if (WHITESPACE.test(text[start + k])) {
                        hasWhitespace = true;
                        break;
                    }
                }
                if (hasWhitespace) continue;
                let wordStart = start;
                while (wordStart > 0 &&
                        !WHITESPACE.test(text[wordStart - 1])) {
                    wordStart -= 1;
                }
                let wordEnd = start + m;
                while (wordEnd < n &&
                        !WHITESPACE.test(text[wordEnd])) {
                    wordEnd += 1;
                }
                const tailPenalty = -Math.min(
                    2, Math.floor((wordEnd - wordStart - m) / 3));
                const startBase = leadingGapPenalty(start) -
                    (bonuses[start] < 7 ? 2 : 0);
                dp.fill(NO_MATCH, 0, (m + 1) * 30);
                dp[0] = startBase;
                for (let k = 0; k < m; k += 1) {
                    const queryLower = lower[k];
                    const targetLowerChar = targetLower[start + k];
                    const [deltaUpper, deltaLower] =
                        caseDeltas(prepared, k);
                    const delta = target.upper[start + k]
                        ? deltaUpper
                        : target.lowerFlag[start + k]
                            ? deltaLower : 0;
                    const consecutiveBonus = Math.max(
                        bonuses[start + k], 4);
                    const exactGain = k === 0
                        ? SCORE_MATCH + bonuses[start] * 2
                        : SCORE_MATCH + consecutiveBonus;
                    for (let subs = 0; subs <= maxSubs; subs += 1) {
                        for (let transps = 0;
                                transps <= maxTransps;
                                transps += 1) {
                            for (let wide = 0; wide <= 2;
                                    wide += 1) {
                                const current = dp[index(
                                    k, subs, transps, wide)];
                                if (current <= NO_MATCH / 2) {
                                    continue;
                                }
                                if (queryLower ===
                                        targetLowerChar) {
                                    const slot = index(
                                        k + 1, subs, transps, wide);
                                    dp[slot] = Math.max(
                                        dp[slot],
                                        current + exactGain + delta);
                                } else if (subs < maxSubs) {
                                    const queryCode =
                                        lower.charCodeAt(k);
                                    const targetCode = targetLower
                                        .charCodeAt(start + k);
                                    const penalty = winPenalty(
                                        queryCode, targetCode);
                                    if (penalty > 0) {
                                        const gain = subGain(
                                            k, penalty, start);
                                        const nextWide = wideAfter(
                                            wide, queryLower,
                                            targetLowerChar);
                                        const slot = index(
                                            k + 1, subs + 1, transps,
                                            nextWide);
                                        dp[slot] = Math.max(
                                            dp[slot],
                                            current + gain + delta);
                                    }
                                }
                                if (transps < maxTransps &&
                                        k + 1 < m &&
                                        queryLower ===
                                            targetLower[start + k + 1] &&
                                        lower[k + 1] ===
                                            targetLowerChar &&
                                        queryLower !== lower[k + 1]) {
                                    const [nextUpper, nextLower] =
                                        caseDeltas(prepared, k + 1);
                                    const caseTotal = (target
                                            .upper[start + k + 1]
                                            ? deltaUpper
                                            : target.lowerFlag[
                                                start + k + 1]
                                                ? deltaLower : 0) +
                                        (target.upper[start + k]
                                            ? nextUpper
                                            : target.lowerFlag[
                                                start + k]
                                                ? nextLower : 0);
                                    const secondGain = SCORE_MATCH +
                                        Math.max(
                                            bonuses[start + k + 1],
                                            4);
                                    const slot = index(
                                        k + 2, subs, transps + 1,
                                        wide);
                                    dp[slot] = Math.max(
                                        dp[slot],
                                        current + exactGain +
                                            secondGain - 10 +
                                            caseTotal);
                                }
                                // Transposition with one
                                // substitution on the swapped
                                // pair (mirrors Kotlin).
                                if (transps < maxTransps &&
                                        subs < maxSubs &&
                                        k + 1 < m) {
                                    const nextTargetLower =
                                        targetLower[start + k + 1];
                                    const nextQueryLower =
                                        lower[k + 1];
                                    const nextExactGain =
                                        SCORE_MATCH + Math.max(
                                            bonuses[start + k + 1],
                                            4);
                                    const [nextUpper, nextLower] =
                                        caseDeltas(prepared, k + 1);
                                    const caseTotal = (target
                                            .upper[start + k + 1]
                                            ? deltaUpper
                                            : target.lowerFlag[
                                                start + k + 1]
                                                ? deltaLower : 0) +
                                        (target.upper[start + k]
                                            ? nextUpper
                                            : target.lowerFlag[
                                                start + k]
                                                ? nextLower : 0);
                                    if (nextQueryLower ===
                                            targetLowerChar &&
                                            queryLower !==
                                                nextTargetLower) {
                                        const queryCode = lower
                                            .charCodeAt(k);
                                        const targetCode =
                                            targetLower.charCodeAt(
                                                start + k + 1);
                                        const penalty = winPenalty(
                                            queryCode, targetCode);
                                        if (penalty > 0) {
                                            const slot = index(
                                                k + 2, subs + 1,
                                                transps + 1,
                                                wideAfter(
                                                    wide, queryLower,
                                                    nextTargetLower));
                                            dp[slot] = Math.max(
                                                dp[slot],
                                                current + subGain(
                                                    k, penalty,
                                                    start) +
                                                    nextExactGain -
                                                    10 + caseTotal);
                                        }
                                    }
                                    if (queryLower ===
                                            nextTargetLower &&
                                            nextQueryLower !==
                                                targetLowerChar) {
                                        const queryCode = lower
                                            .charCodeAt(k + 1);
                                        const targetCode =
                                            targetLower.charCodeAt(
                                                start + k);
                                        const penalty = winPenalty(
                                            queryCode, targetCode);
                                        if (penalty > 0) {
                                            const slot = index(
                                                k + 2, subs + 1,
                                                transps + 1,
                                                wideAfter(
                                                    wide, nextQueryLower,
                                                    targetLowerChar));
                                            dp[slot] = Math.max(
                                                dp[slot],
                                                current + exactGain +
                                                    subGain(
                                                        k + 1,
                                                        penalty,
                                                        start) - 10 +
                                                    caseTotal);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                for (let subs = 0; subs <= maxSubs; subs += 1) {
                    for (let transps = 0; transps <= maxTransps;
                            transps += 1) {
                        if (subs + transps < 2) continue;
                        if (m - subs < minExact) {
                            continue;
                        }
                        for (let wide = 0; wide <= 2; wide += 1) {
                            if (m >= 5 && m <= 6 && subs === 3 &&
                                    (bonuses[start] < 7 ||
                                        wide > 0 ||
                                        transps > 0)) {
                                continue;
                            }
                            // Exact-initial 3-char windows:
                            // at most one substitution beyond
                            // 1.00 (keyboard-walk shape).
                            if (m === 3 && wide >= 2 &&
                                    lower[0] ===
                                        targetLower[start]) {
                                continue;
                            }
                            const value = dp[index(
                                m, subs, transps, wide)];
                            if (value <= NO_MATCH / 2) continue;
                            const candidate = value + tailPenalty;
                            if (result === null ||
                                    candidate > result) {
                                result = candidate;
                            }
                        }
                    }
                }
            }
            return result;
        }
        function prepareQuery(query) {
            const trimmed = String(query || "").trim();
            const terms = trimmed.split(/\s+/).filter(Boolean)
                .slice(0, MAX_QUERY_TERMS)
                .map(term => prepareTerm(
                    term.slice(0, MAX_QUERY_TERM_LENGTH)));
            return {
                trimmed,
                trimmedLower: trimmed.toLowerCase(),
                terms,
                minimumScore: terms.reduce((sum, prepared) =>
                    sum + minTermScore(prepared.term.length), 0),
                packageScoreMax: terms.reduce((sum, prepared) =>
                    sum + prepared.packageTermMax, 0) -
                    PACKAGE_PENALTY,
            };
        }
        // App text score over prepared targets: label channel
        // (per-term max of sequence/initialism/window, each
        // gated by minTermScore, +32 for an exact full-label
        // match)
        // against the handicapped package channel; null when
        // neither clears its floor. Empty query scores 0. A
        // channel is skipped only when its theoretical maximum
        // cannot beat the score already in hand.
        // Strong/weak Tier 2 split mirroring Kotlin
        // PreparedQuery.isStrongLiteral: literal fuzzy at
        // 64+ (or an anchored window match at 52+) ranks
        // above Tier 2.5 catalog aliases; weak subsequence
        // hits rank below them. JS has no catalog, but the
        // strong-before-weak literal order must match.
        const STRONG_LITERAL_MIN_SCORE = 64;
        const WINDOW_STRONG_MIN_SCORE = 52;
        function appScorePreparedDetail(preparedQuery, cached) {
            const {terms, trimmedLower, minimumScore} =
                preparedQuery;
            if (!terms.length) return {score: 0, strong: false};
            let labelScore = 0;
            let anyWindow = false;
            let anyInitialism = false;
            for (const prepared of terms) {
                // Per-term winning-channel flags mirroring
                // Kotlin scoreTerm: initialism wins only over
                // sequence, window wins only over the current
                // best and resets the initialism flag, so a
                // window that beats an initialism on the same
                // term classifies as LABEL_WINDOW (strong in
                // the 52..63 band), not initialism.
                let termInitialism = false;
                let termWindow = false;
                let termScore = scoreSequence(
                    prepared, cached.labelTarget, false);
                if (termScore === null ||
                        termScore < prepared.initialismMax) {
                    const initialism = scoreInitialism(
                        prepared, cached.labelTarget);
                    if (initialism !== null &&
                            (termScore === null ||
                                initialism > termScore)) {
                        termScore = initialism;
                        termInitialism = true;
                    }
                }
                if (termScore === null ||
                        termScore < prepared.windowMax) {
                    const windowScore = scoreWindow(
                        prepared, cached.labelTarget);
                    if (windowScore !== null &&
                            (termScore === null ||
                                windowScore > termScore)) {
                        termScore = windowScore;
                        termInitialism = false;
                        termWindow = true;
                    }
                }
                anyInitialism = anyInitialism ||
                    termInitialism;
                anyWindow = anyWindow || termWindow;
                if (termScore === null ||
                        termScore < minTermScore(
                            prepared.term.length)) {
                    labelScore = null;
                    break;
                }
                labelScore += termScore;
            }
            if (labelScore !== null &&
                    cached.labelFullLower === trimmedLower) {
                labelScore += BONUS_EXACT;
            }
            const labelStrong = labelScore !== null &&
                (labelScore >= STRONG_LITERAL_MIN_SCORE ||
                    (anyWindow && !anyInitialism &&
                        labelScore >= WINDOW_STRONG_MIN_SCORE));
            if (labelScore !== null &&
                    labelScore >= preparedQuery.packageScoreMax) {
                return {score: labelScore, strong: labelStrong};
            }
            let packageScore = 0;
            for (const prepared of terms) {
                const termScore = scoreSequence(
                    prepared, cached.packageTarget, true);
                if (termScore === null ||
                        termScore < minTermScore(
                            prepared.term.length)) {
                    packageScore = null;
                    break;
                }
                packageScore += termScore;
            }
            if (packageScore !== null) {
                packageScore -= PACKAGE_PENALTY;
                // Package matches for 4+ char terms must
                // clear the floor by 4: a scattered
                // reverse-DNS subsequence is not evidence of
                // intent (mirrors Kotlin PACKAGE_GATE_MARGIN).
                if (packageScore < minimumScore +
                        (terms.some(
                            prepared =>
                                prepared.term.length >= 4)
                            ? 4 : 0)) {
                    packageScore = null;
                }
            }
            if (labelScore === null) {
                return packageScore === null ? null : {
                    score: packageScore,
                    strong: packageScore >=
                        STRONG_LITERAL_MIN_SCORE,
                };
            }
            if (packageScore === null ||
                    labelScore >= packageScore) {
                return {score: labelScore, strong: labelStrong};
            }
            return {
                score: packageScore,
                strong: packageScore >= STRONG_LITERAL_MIN_SCORE,
            };
        }
        function appScorePrepared(preparedQuery, cached) {
            const detail = appScorePreparedDetail(
                preparedQuery, cached);
            return detail === null ? null : detail.score;
        }
        function appScore(preparedQuery, label, packageName) {
            return appScorePrepared(preparedQuery, {
                labelTarget: prepareTarget(label, false),
                packageTarget: prepareTarget(packageName, true),
                labelFullLower: label.toLowerCase(),
            });
        }
        // Drawer tiers: 0 exact label, 1 literal label prefix,
        // 2 everything else. Empty query is tier 2 (pure
        // frecency order, untouched).
        function tierForLower(preparedQuery, labelFullLower) {
            const normalized = preparedQuery.trimmedLower;
            if (!normalized) return 2;
            if (labelFullLower === normalized) return 0;
            return labelFullLower.startsWith(normalized) ? 1 : 2;
        }
        function tierFor(preparedQuery, label) {
            return tierForLower(
                preparedQuery, label.toLowerCase());
        }
        // Kotlin decoratedSort order class for literal rows:
        // 0 exact, 1 prefix, 2 strong fuzzy, 4 weak fuzzy
        // (3 is the Kotlin-only catalog Tier 2.5).
        function orderClassFor(preparedQuery, label, packageName) {
            const tier = tierFor(preparedQuery, label);
            if (tier <= 1) return tier;
            if (!preparedQuery.terms.length) return 2;
            const detail = appScorePreparedDetail(preparedQuery, {
                labelTarget: prepareTarget(label, false),
                packageTarget: prepareTarget(packageName, true),
                labelFullLower: label.toLowerCase(),
            });
            return detail !== null && detail.strong ? 2 : 4;
        }
        function packageOf(item) {
            if (item.package) return item.package;
            if (item.packageName) return item.packageName;
            const component = String(item.component || "");
            const slash = component.indexOf("/");
            return slash > 0 ? component.slice(0, slash) : "";
        }
        // Prepared label/package targets cached per item
        // object; the pool array is stable between refreshes,
        // so a keystroke reuses them instead of rebuilding
        // lowercase/bonus/initials data for all 512 apps.
        // Label/package identity is revalidated so a mutated
        // item rebuilds instead of scoring stale text.
        const itemCache = new WeakMap();
        function preparedItem(item) {
            const label = item.label || "";
            const packageName = packageOf(item);
            let cached = itemCache.get(item);
            if (!cached || cached.label !== label ||
                    cached.packageName !== packageName) {
                cached = {
                    label,
                    packageName,
                    labelTarget: prepareTarget(label, false),
                    packageTarget: prepareTarget(
                        packageName, true),
                    labelFullLower: label.toLowerCase(),
                };
                itemCache.set(item, cached);
            }
            return cached;
        }
        // Rank {item, index} entries (index = frecency list
        // position) by tier, score, frecency index, label.
        // Non-matches drop out.
        function rankEntries(entries, preparedQuery) {
            const ranked = [];
            for (const entry of entries) {
                const cached = preparedItem(entry.item);
                const detail = appScorePreparedDetail(
                    preparedQuery, cached);
                if (detail === null) continue;
                const tier = tierForLower(
                    preparedQuery, cached.labelFullLower);
                ranked.push({
                    item: entry.item,
                    index: entry.index,
                    score: detail.score,
                    tier,
                    orderClass: tier <= 1 ? tier
                        : !preparedQuery.terms.length ? 2
                        : detail.strong ? 2 : 4,
                    labelLower: cached.labelFullLower,
                });
            }
            ranked.sort((a, b) =>
                a.orderClass - b.orderClass ||
                b.score - a.score ||
                a.index - b.index ||
                a.labelLower.localeCompare(b.labelLower) ||
                String(a.item.component || "")
                    .localeCompare(String(b.item.component || "")));
            return ranked;
        }
        return {prepareQuery, appScore, tierFor, packageOf,
            orderClassFor, rankEntries};
    })();
    // === search-ranking scorer end ===
    function initialOf(label) {
        return String(label || "").trim().slice(0, 1).toUpperCase();
    }
    function inGroup(item, group) {
        if (!group) return true;
        // A sector covers its category set (one category, or
        // several merged into "More" past the sector cap);
        // the Ungrouped sector covers category-less apps.
        // The representative's starting letter is the second
        // relation, so e.g. like-WhatsApp also catches
        // W-initial apps outside Social.
        if (group.ungrouped && !item.category) return true;
        if (group.categories && item.category &&
            group.categories.includes(item.category)) return true;
        return !!group.initial &&
            initialOf(item.label) === group.initial;
    }
    // The pool is every launchable app (0.75.0), so search
    // and letter filtering never miss an app for ranking
    // below a page-sized cut. Predictive-dock apps are in
    // the pool flagged dock: hidden only in the unfiltered
    // view (the dock already shows them), included the
    // moment a search or swipe filter is active.
    function visibleItems() {
        if (query.trim()) {
            // Active search: score the whole pool (dock apps
            // included, swipe group still applied) and return
            // strict relevance order; render() shows it as a
            // flat ranked grid.
            const prepared = SearchScorer.prepareQuery(query);
            const entries = items
                .map((item, index) => ({item, index}))
                .filter(entry => inGroup(entry.item, groupFilter));
            return SearchScorer.rankEntries(entries, prepared)
                .map(entry => entry.item);
        }
        // Unfiltered / swipe-filtered only: frecency order
        // untouched, dock apps hidden unless a swipe filter
        // is active.
        return items.filter(item =>
            (groupFilter || !item.dock) &&
            inGroup(item, groupFilter));
    }
    // Category grouping for a tall cell, one cluster per
    // category: the shown top-N (already frecency-ordered)
    // is partitioned by category, clusters are ordered by
    // their best-ranked member, and frecency order holds
    // inside each cluster. So the top of the grid is still
    // the most-used apps' categories first, each category
    // appears exactly once with one divider, and no
    // category repeats down the page (the old lookahead
    // clustering repeated Social/Finance/Dev/... per
    // window). Ungrouped is one cluster like any other.
    function weaklyGrouped(visible) {
        const categoryOf = item => item.category || "Ungrouped";
        const clusters = [];
        const byCategory = new Map();
        for (const item of visible) {
            const category = categoryOf(item);
            let cluster = byCategory.get(category);
            if (!cluster) {
                cluster = {category, items: []};
                byCategory.set(category, cluster);
                clusters.push(cluster);
            }
            cluster.items.push(item);
        }
        return clusters;
    }
    // Unified widget options (0.75.0): widgetManage patch
    // {options:{columns, iconSizeDp, showLabels}} merges
    // into state.options; the edit dialog writes the same
    // keys. Sanitized here exactly like the native codec:
    // out-of-range/mistyped values mean auto. dp ~= CSS px
    // in the widget viewport.
    function widgetOptions() {
        const raw = (globalThis.selfWidget &&
            selfWidget.state && selfWidget.state.options) || {};
        const intIn = (value, low, high) =>
            Number.isInteger(value) && value >= low && value <= high
                ? value : null;
        return {
            columns: intIn(raw.columns, 2, 8),
            iconSizeDp: intIn(raw.iconSizeDp, 24, 96),
            showLabels: raw.showLabels !== false,
        };
    }
    // Fit-to-cell: the grid never scrolls. Four columns at
    // full width, matching the launcher's own four-across
    // lattice (narrower cells step down); icons step
    // 56 -> 48 -> 40px before a row is dropped. A tall
    // (grouped, scrolling) cell defaults to the smaller
    // 44px icon so more of the pool is on screen; explicit
    // options override columns/icon, and showLabels=false
    // drops the label line for denser rows.
    // A zero/unmeasured cell (first paint, offscreen page)
    // falls back to the viewport so the first render still
    // lays out a real grid instead of collapsing.
    const GROUPED_MIN_HEIGHT = 430;
    function fit() {
        const options = widgetOptions();
        const cardWidth = card.clientWidth || globalThis.innerWidth || 360;
        const cardHeight = card.clientHeight || globalThis.innerHeight || 270;
        const pad = cardHeight < 180 ? 24 : 32;
        const width = Math.max(0, cardWidth - pad);
        const height = Math.max(0, cardHeight - pad - SEARCH_ROW_HEIGHT);
        // Gesture-filtered view packs denser (0.83.0): the
        // swipe pre-filter is not typing, so the filtered
        // top-N can be much larger than the unfiltered page
        // — six columns of smaller icons, still one page,
        // still categorized. Explicit options still win.
        const gestureFiltered = !!groupFilter &&
            cardHeight >= GROUPED_MIN_HEIGHT;
        const cols = options.columns || (gestureFiltered
            ? Math.max(4, Math.min(6, Math.floor((width + 8) / 58)))
            : Math.max(2, Math.min(4, Math.floor((width + 8) / 84))));
        // FQ1: a tile is icon + 5px gap + 15px label +
        // 4px padding = icon + 24 (icon + 6 icon-only,
        // the CSS min-height). Reserving only 18px made
        // the 1fr row track shorter than the tile, so
        // centred content overflowed: labels painted
        // over the next row's icons and the first row
        // slid under the search bar. The status line
        // below the grid also owns its height.
        const status = byId("status");
        const statusHeight = status.textContent
            ? Math.ceil(status.clientHeight || 18) + 8 : 0;
        const labelHeight = options.showLabels ? 24 : 6;
        const rowHeight = icon => icon + labelHeight + 14;
        let icon = options.iconSizeDp ||
            (gestureFiltered ? 36
                : cardHeight >= GROUPED_MIN_HEIGHT ? 44 : 56);
        let rows = Math.floor((height - statusHeight + 14) / rowHeight(icon));
        if (!options.iconSizeDp && rows < 2) {
            icon = 48;
            rows = Math.floor((height - statusHeight + 14) / rowHeight(icon));
        }
        if (!options.iconSizeDp && rows < 1) {
            icon = 40;
            rows = Math.floor((height - statusHeight + 14) / rowHeight(icon));
        }
        rows = Math.max(1, rows);
        // A full-page cell fits many more rows than the
        // starter 8x3; cap only guards the projection size.
        return {
            cols, rows, icon,
            showLabels: options.showLabels,
            count: Math.min(gestureFiltered ? 96 : 64, cols * rows),
        };
    }
    function showPanel(title, hint, retryable) {
        byId("empty-title").textContent = title;
        byId("empty-hint").textContent = hint || "";
        byId("retry").hidden = !retryable;
        byId("empty").hidden = false;
        byId("apps").hidden = true;
    }
    // Plain-language reason for a load failure, with the
    // machine code kept: enough for the owner to say what
    // broke instead of screenshotting a shrug.
    function loadErrorHint() {
        if (!lastLoadError) return "Tap Try again.";
        const plain = {
            validation_failed:
                "The launcher rejected the widget's request",
            remote_permission_denied:
                "The launcher denied the widget access",
            data_projection_no_consent:
                "This widget has no current data consent",
        }[lastLoadError.code];
        const detail = [lastLoadError.code, lastLoadError.message]
            .filter(Boolean).join(": ");
        return (plain ? plain + ". " : "") +
            (detail ? "(" + detail + ") " : "") +
            "Tap Try again.";
    }
    // Icon cache values are either a full data URI (batch
    // WebP fetch, 0.85.0) or raw PNG base64 (single-icon
    // fallback). Every consumer must go through here: the
    // radial chips prefixed cached WebP URIs with
    // "data:image/png;base64," and rendered broken images.
    function iconSrc(encoded) {
        return encoded.startsWith("data:")
            ? encoded
            : "data:image/png;base64," + encoded;
    }
    // One app tile; icon swap/cache mechanics unchanged
    // from 0.74 (see comments inside).
    function tile(item, icon, showLabels, clusterCategory) {
        const label = item.label || "App";
        const button = document.createElement("button");
        button.type = "button";
        button.setAttribute("aria-label", "Open " + label);
        if (clusterCategory) {
            // Overlay edge marker (CSS ::before rail in the
            // column gap + ::after label chip over the tile
            // top): marks where a weak category cluster
            // starts without consuming a grid slot or
            // shifting any tile.
            button.className = "cluster-start";
            button.dataset.category = clusterCategory;
            button.title = clusterCategory;
        }
        const initial = document.createElement("span");
        initial.className = "initial";
        initial.textContent = label.slice(0, 1).toUpperCase();
        initial.setAttribute("aria-hidden", "true");
        if (showLabels) {
            const text = document.createElement("span");
            text.className = "label";
            text.textContent = label;
            button.append(initial, text);
        } else {
            // Icon only; the aria-label still names the app.
            button.append(initial);
        }
        if (item.component) {
            button.dataset.frecencyPackage = item.packageName || item.package ||
                String(item.component).split("/")[0];
            button.dataset.frecencyComponent = item.component;
            // P2.2: 350ms long-press opens the native app menu
            // (window.frecency.openAppMenu; native side gates on
            // the real touch, clamps the rect, validates the app).
            // Movement past slop cancels; the trailing click is
            // suppressed so the menu press never also launches.
            let menuTimer = null;
            let menuFiredAt = 0;
            let pressX = 0;
            let pressY = 0;
            const cancelMenuPress = () => {
                if (menuTimer !== null) clearTimeout(menuTimer);
                menuTimer = null;
            };
            button.addEventListener("pointerdown", event => {
                pressX = event.clientX || 0;
                pressY = event.clientY || 0;
                cancelMenuPress();
                menuTimer = setTimeout(() => {
                    menuTimer = null;
                    const rect = button.getBoundingClientRect();
                    const opened = globalThis.frecency?.openAppMenu?.({
                        packageName: button.dataset.frecencyPackage,
                        componentName: item.component,
                        rect: {
                            left: rect.left, top: rect.top,
                            right: rect.right, bottom: rect.bottom,
                        },
                    });
                    if (opened) menuFiredAt = Date.now();
                }, 350);
            });
            button.addEventListener("pointermove", event => {
                if (Math.abs((event.clientX || 0) - pressX) > 10 ||
                    Math.abs((event.clientY || 0) - pressY) > 10) {
                    cancelMenuPress();
                }
            });
            button.addEventListener("pointerup", cancelMenuPress);
            button.addEventListener("pointercancel", cancelMenuPress);
            button.addEventListener("contextmenu", event => {
                event.preventDefault();
            });
            button.addEventListener("click", async () => {
                if (Date.now() - menuFiredAt < 700) return;
                button.disabled = true;
                try {
                    await hostCommand("appAction",
                        {action: "launch", component: item.component});
                    byId("status").textContent = "";
                } catch (error) {
                    byId("status").textContent = "Could not open " + label + ".";
                } finally {
                    button.disabled = false;
                }
            });
            const showIcon = pngBase64 => {
                if (typeof pngBase64 !== "string" || !pngBase64) return;
                const image = document.createElement("img");
                image.alt = "";
                image.width = image.height = icon;
                image.addEventListener("error", () => {
                    if (image.parentNode) image.replaceWith(initial);
                });
                image.src = iconSrc(pngBase64);
                // Replace even while detached (0.73 bug).
                if (initial.parentNode) initial.replaceWith(image);
            };
            if (iconCache.has(item.component)) {
                showIcon(iconCache.get(item.component));
            } else if (typeof IntersectionObserver === "function") {
                // Lazy: only fetch when the tile nears the
                // viewport, so the whole grouped pool or a
                // broad filter never queues every icon
                // ahead of the icons actually on screen.
                const observer = new IntersectionObserver(entries => {
                    if (entries.some(entry => entry.isIntersecting)) {
                        observer.disconnect();
                        queueIcon(item.component, showIcon, icon);
                    }
                }, {root: byId("apps"), rootMargin: "240px"});
                observer.observe(button);
            } else {
                queueIcon(item.component, showIcon, icon);
            }
        } else {
            button.disabled = true;
        }
        return button;
    }
    // Tall cells weakly group by category and scroll inside
    // the widget; short cells keep the flat fit-to-cell grid.
    let declaredScroll = "";
    function declareScrollRegion(grid, grouped) {
        const canUp = grouped && grid.scrollTop > 1;
        const canDown = grouped &&
            grid.scrollTop + grid.clientHeight < grid.scrollHeight - 1;
        const key = canUp + "/" + canDown;
        if (key === declaredScroll) return;
        declaredScroll = key;
        hostCommand("scrollRegion", {
            axis: "vertical", canScrollUp: canUp, canScrollDown: canDown,
        }).catch(() => { declaredScroll = ""; });
    }
    function render() {
        const grid = byId("apps");
        const {cols, rows, icon, count, showLabels} = fit();
        const cardHeight = card.clientHeight || globalThis.innerHeight || 270;
        card.classList.toggle("compact", cardHeight < 180);
        card.classList.toggle("no-labels", !showLabels);
        card.style.setProperty("--icon", icon + "px");
        clearButton.hidden = !query && !groupFilter;
        clearButton.textContent = groupFilter
            ? groupFilter.label + " \u00d7" : "Clear";
        // The × clears only the search text (0.95.0); the chip
        // above clears query and swipe filter together. × is
        // visible exactly when there is text to clear.
        clearSearchButton.hidden = !query;
        const visible = visibleItems();
        if (!visible.length) {
            grid.replaceChildren();
            grid.classList.remove("grouped");
            if (loadState === "loading") {
                showPanel("Loading apps…", "");
            } else if (loadState === "consent") {
                showPanel("Waiting for your OK…", "");
            } else if (loadState === "error") {
                showPanel("Couldn't load apps", loadErrorHint(), true);
            } else if ((query || groupFilter) && items.length) {
                showPanel("No apps match " +
                    (groupFilter ? groupFilter.label
                        : "\u201c" + query + "\u201d") + ".",
                    "Clear the filter to see them all.");
            } else {
                showPanel("Apps you use most will appear here.", "");
            }
            declareGestureRegion();
            declareScrollRegion(grid, false);
            return;
        }
        byId("empty").hidden = true;
        grid.hidden = false;
        if (byId("status").textContent.startsWith("No ")) {
            byId("status").textContent = "";
        }
        const scrollBefore = grid.scrollTop || 0;
        const filtering = !!query || !!groupFilter;
        // Tall cell: top-N by frecency that fits one page,
        // weakly categorized, strict grid (see below).
        const grouped = cardHeight >= GROUPED_MIN_HEIGHT;
        grid.classList.toggle("grouped", grouped);
        grid.replaceChildren();
        if (grouped) {
            // Strict grid, top-N fits one page, no scroll:
            // take the top `count` apps by frecency (the
            // filtered set when searching / swipe-filtering,
            // so search picks its own top-N), weakly
            // categorize exactly those, and mark cluster
            // starts with overlay edge markers. Dividers
            // never occupy a slot, so every row holds
            // exactly `cols` tiles, aligned. The rest of
            // the pool is reachable by searching/filtering,
            // which re-picks and re-categorizes its top-N.
            grid.classList.add("fit");
            grid.style.gridTemplateColumns =
                "repeat(" + cols + ",minmax(0,1fr))";
            grid.style.gridTemplateRows =
                "repeat(" + rows + ",minmax(calc(var(--icon) + " +
                (showLabels ? 24 : 6) + "px),1fr))";
            const shown = visible.slice(0, count);
            if (query.trim()) {
                // Active search bypasses category grouping:
                // a flat ranked grid, so relevance order
                // #1..#N is exactly what the owner sees.
                for (const item of shown) {
                    grid.append(tile(item, icon, showLabels));
                }
            } else {
                for (const cluster of weaklyGrouped(shown)) {
                    cluster.items.forEach((item, index) => {
                        grid.append(tile(item, icon, showLabels,
                            index === 0 ? cluster.category : null));
                    });
                }
            }
        } else {
            grid.classList.remove("fit");
            grid.style.gridTemplateColumns =
                "repeat(" + cols + ",minmax(0,1fr))";
            // Rows share the full cell height so a tall widget
            // fills its page instead of packing at the top.
            grid.style.gridTemplateRows =
                "repeat(" + rows + ",minmax(calc(var(--icon) + " +
                (showLabels ? 24 : 6) + "px),1fr))";
            for (const item of visible.slice(0, count)) {
                grid.append(tile(item, icon, showLabels));
            }
        }
        if (grouped && scrollBefore) grid.scrollTop = scrollBefore;
        // Clear appearing/disappearing shifts the Aa button.
        declareGestureRegion();
        declareScrollRegion(grid, false);
    }
    const iconQueue = [];
    const iconWaiters = new Map();
    const iconFailedAt = new Map();
    let iconBatchInFlight = false;
    function queueIcon(component, showIcon, icon) {
        // Dedupe queued/in-flight jobs, but fan the result
        // out to every waiter: a tile and a sector-list row
        // for the same app both need the icon, and dropping
        // the second callback left rows on letter tiles.
        // Failures back off for five minutes.
        if (iconCache.has(component)) {
            showIcon(iconCache.get(component));
            return;
        }
        const waiters = iconWaiters.get(component);
        if (waiters) {
            waiters.push(showIcon);
            // A larger waiter (grid tile joining a
            // preview-queued icon) raises the queued
            // job's size so the cached image is not
            // stuck at the smaller request.
            const queued = iconQueue.find(
                job => job.component === component);
            if (queued) {
                queued.icon = Math.max(queued.icon || 0, icon || 0);
            }
            return;
        }
        const failedAt = iconFailedAt.get(component) || 0;
        if (Date.now() - failedAt < 300000) return;
        iconWaiters.set(component, [showIcon]);
        iconQueue.push({component, icon});
        pumpIcons();
    }
    // One bridge round trip per batch of up to 24 icons
    // (WebP, host disk/memory cached) instead of one
    // PNG round trip per tile; tiles trickling in was
    // mostly round-trip + encode latency. Falls back to
    // single-icon requests if the host rejects batching.
    function pumpIcons() {
        if (iconBatchInFlight) return;
        const jobs = [];
        while (iconQueue.length && jobs.length < 24) {
            const job = iconQueue.shift();
            if (iconCache.has(job.component)) {
                for (const show of iconWaiters.get(job.component) || []) {
                    show(iconCache.get(job.component));
                }
                iconWaiters.delete(job.component);
                continue;
            }
            jobs.push(job);
        }
        if (!jobs.length) return;
        iconBatchInFlight = true;
        // Size the batch from its largest job, not its
        // first: the cache is keyed by component only,
        // so a small first job (18px preview) would
        // otherwise cache a 48px image that later
        // serves 44px grid tiles.
        const sizePixels = Math.min(96, Math.max(48,
            Math.max(...jobs.map(job => job.icon || 48)) * 2));
        const finish = () => {
            iconBatchInFlight = false;
            for (const job of jobs) {
                iconWaiters.delete(job.component);
            }
            pumpIcons();
        };
        hostCommand("appIcon", {
            components: jobs.map(job => job.component),
            sizePixels, format: "webp",
        }).then(result => {
            const icons = (result && result.icons) || {};
            for (const job of jobs) {
                const entry = icons[job.component];
                const encoded = entry && entry.pngBase64;
                if (typeof encoded === "string" && encoded) {
                    const uri = "data:" +
                        (entry.mimeType || "image/webp") +
                        ";base64," + encoded;
                    iconCache.set(job.component, uri);
                    iconFailedAt.delete(job.component);
                    for (const show of iconWaiters.get(job.component) || []) {
                        show(uri);
                    }
                } else {
                    iconFailedAt.set(job.component, Date.now());
                }
            }
        }).catch(() => {
            // Older host without batch support: one
            // request per icon, as before.
            return Promise.all(jobs.map(job =>
                hostCommand("appIcon", {
                    component: job.component, sizePixels,
                }).then(iconResult => {
                    const png = iconResult &&
                        iconResult.pngBase64;
                    if (typeof png === "string" && png) {
                        iconCache.set(job.component, png);
                        iconFailedAt.delete(job.component);
                        for (const show of
                            iconWaiters.get(job.component) || []) {
                            show(png);
                        }
                    } else {
                        iconFailedAt.set(
                            job.component, Date.now());
                    }
                }).catch(() => {
                    iconFailedAt.set(job.component, Date.now());
                })));
        }).finally(finish);
    }
    function applyQuery(value) {
        query = value;
        if (searchInput.value !== value) searchInput.value = value;
        render();
    }
    byId("apps").addEventListener("scroll", () => {
        declareScrollRegion(byId("apps"),
            byId("apps").classList.contains("grouped"));
    }, {passive: true});
    searchInput.addEventListener("input", () => applyQuery(searchInput.value));
    searchInput.addEventListener("keydown", event => {
        // Enter has no launch-first-result here (that is the
        // drawer), so Enter and Escape both clear the search
        // text; the swipe filter, if any, stays.
        if (event.key === "Escape" || event.key === "Enter") {
            event.preventDefault();
            applyQuery("");
        }
    });
    clearSearchButton.addEventListener("click", () => {
        applyQuery("");
        // Keep the keyboard/focus where the owner left it:
        // clearing is not dismissing.
        searchInput.focus();
    });
    clearButton.addEventListener("click", () => {
        groupFilter = null;
        applyQuery("");
    });
    // Semantic pre-filter: hold Filter and the row list
    // opens down the left side, clear of the thumb.
    // Rows are semantic neighborhoods anchored by a
    // representative app: EVERY category in
    // the pool earns a row, alphabetical by category
    // so rows stay put as usage shifts — muscle
    // memory survives even if the representative changes.
    // (0.82 capped sectors at the seven highest-usage
    // categories, which made whole categories — Finance,
    // AI, Productivity — unreachable by swipe: 1Password,
    // digit initial and Finance, matched no sector at
    // all.) Past twelve sectors the lowest-usage
    // categories merge into one "More" sector, and
    // category-less apps get an Ungrouped sector, so
    // every app in the pool is reachable by some swipe.
    // Sliding to a representative's row pre-filters the
    // whole pool to its category set or its starting
    // letter; the grid behind the list live-narrows to
    // that set's frecency top-N, categorized, denser
    // than the unfiltered page. Sweeping re-narrows,
    // centre clears, release keeps the filter (search-row
    // chip clears it). No query string is built; plain
    // hold changes nothing; cancel restores.
    let groups = [];
    const MAX_SECTORS = 12;
    // CF1 category preview: up to four tiny (18px
    // group-mini) icons per row, start-aligned under the
    // category name, replacing the single representative
    // icon (owner: it gave no information, and the thumb
    // covers the right side). Members are the category's
    // own apps in pool frecency order, computed once per
    // list build from the existing icon cache/queue; no
    // extra host round trip beyond the queued icons.
    const PREVIEW_ICONS = 4;
    // Preview icons render at 18px but queue at 30
    // (the old representative size, 60px fetched):
    // the icon cache is size-blind, so a preview-first
    // fetch at 18 would cache a 48px image and serve
    // it soft to 44px grid tiles. 60px downscales
    // cleanly to the row.
    const PREVIEW_ICON_QUEUE_PX = 30;
    function previewLabel(group) {
        const names = group.preview.slice(0, 3)
            .map(item => item.label).filter(Boolean);
        const apps = group.memberCount === 1
            ? "1 app" : group.memberCount + " apps";
        return group.category + ", " + apps +
            (names.length
                ? ", including " + names.join(", ") : "");
    }
    function computeGroups() {
        const categories = new Map();
        let ungrouped = null;
        // Hidden/archived never preview (or anchor) a row.
        // The projection already excludes hidden apps;
        // this is the second line if flags ever ride it.
        const pool = items.filter(item =>
            !item.hidden && !item.archived);
        pool.forEach((item, rank) => {
            if (!item.category) {
                if (!ungrouped) {
                    ungrouped = {category: "Ungrouped",
                        representative: item, score: 0, count: 0,
                        ungrouped: true};
                }
                ungrouped.score += 1 / (rank + 1);
                ungrouped.count += 1;
                return;
            }
            let entry = categories.get(item.category);
            if (!entry) {
                entry = {category: item.category,
                    representative: item, score: 0, count: 0};
                categories.set(item.category, entry);
            }
            entry.score += 1 / (rank + 1);
            entry.count += 1;
        });
        let entries = [...categories.values()]
            .sort((a, b) => a.category.localeCompare(b.category));
        if (ungrouped) entries.push(ungrouped);
        if (entries.length > MAX_SECTORS) {
            // Merge the lowest-usage entries into "More"
            // (kept last, eastmost) until the cap fits;
            // coverage is preserved, only granularity goes.
            const byScore = [...entries]
                .sort((a, b) => a.score - b.score);
            const merged = byScore.slice(0,
                entries.length - MAX_SECTORS + 1);
            const mergedSet = new Set(merged);
            const more = {
                category: "More",
                categories: merged.filter(e => !e.ungrouped)
                    .map(e => e.category),
                ungrouped: merged.some(e => e.ungrouped),
                representative: merged.reduce((best, e) =>
                    e.score > best.score ? e : best).representative,
                score: merged.reduce((sum, e) => sum + e.score, 0),
                count: 0,
            };
            entries = entries.filter(e => !mergedSet.has(e));
            entries.push(more);
        }
        const sectors = entries.map(entry => ({
            label: entry.representative.label,
            category: entry.category,
            categories: entry.categories ||
                (entry.ungrouped ? [] : [entry.category]),
            ungrouped: !!entry.ungrouped,
            initial: initialOf(entry.representative.label),
            representative: entry.representative,
        }));
        for (const sector of sectors) {
            sector.count = pool.filter(item =>
                inGroup(item, sector)).length;
            sector.detail = sector.category + " / " + sector.initial;
            // Preview members: this category's own apps
            // only (not the representative-initial second
            // relation), frecency order = pool order,
            // deduped by component.
            const seen = new Set();
            const members = pool.filter(item =>
                ((item.category &&
                    sector.categories.includes(item.category)) ||
                    (sector.ungrouped && !item.category)) &&
                !seen.has(item.component) &&
                seen.add(item.component));
            sector.memberCount = members.length;
            sector.preview = members.slice(0, PREVIEW_ICONS);
        }
        return sectors;
    }
    // Linear list geometry (0.94.0): rows render down the
    // LEFT side, clear of the thumb, and selection is the
    // same shape — vertical displacement from the hold
    // point steps through the rows top to bottom. The
    // 0.90 list kept the old semicircle's angular mapping
    // (west=first, south=middle, south-east=last), which
    // felt wrong: display was a list, selection was a fan.
    // Horizontal movement is ignored entirely.
    //
    // Scrubbing anchors at the filter held when the gesture
    // starts (or just above the first row when none): slide
    // down to step to later rows, up for earlier ones, so
    // re-entering with a filter set adjusts from that row
    // instead of restarting. Returning to the centre after
    // an excursion clears; a plain hold changes nothing.
    // Ends clamp, never wrap.
    const FILTER_DEAD_ZONE = 20;
    const FILTER_STEP = 30;
    const FILTER_HYSTERESIS = 7;
    const FILTER_CENTRE = 12;
    let groupChips = [];
    // The rows are options in a listbox so the
    // aria-label (category, count, first members) is
    // name-bearing for TalkBack; on a role-less span
    // it is name-prohibited and may never be spoken.
    lettersBox.setAttribute("role", "listbox");
    lettersBox.setAttribute("aria-label", "Categories");
    function rebuildChips() {
        groups = computeGroups();
        for (const chip of groupChips) {
            if (chip.parentNode) chip.parentNode.removeChild(chip);
        }
        groupChips = groups.map(group => {
            const chip = document.createElement("span");
            chip.className = "group-chip";
            chip.dataset.group = group.label;
            chip.setAttribute("role", "option");
            chip.setAttribute("aria-selected", "false");
            // List row (CF1): category name first, then a
            // start-aligned row of up to four tiny member
            // icons. Representative/count detail stays on
            // the gesture-query line; the row's TalkBack
            // label names category, member count and the
            // first preview apps.
            const name = document.createElement("span");
            name.className = "chip-name";
            name.textContent = group.category;
            const preview = document.createElement("span");
            preview.className = "chip-preview";
            preview.setAttribute("aria-hidden", "true");
            for (const member of group.preview) {
                const iconBox = document.createElement("span");
                iconBox.className = "chip-icon";
                iconBox.textContent =
                    initialOf(member.label) || "?";
                preview.append(iconBox);
                const component = member.component;
                if (!component) continue;
                const showIcon = encoded => {
                    if (typeof encoded !== "string" || !encoded) return;
                    const image = document.createElement("img");
                    image.alt = "";
                    image.width = image.height = 18;
                    image.className = "chip-icon-img";
                    image.addEventListener("error", () => {
                        if (image.parentNode) image.replaceWith(iconBox);
                    });
                    image.src = iconSrc(encoded);
                    if (iconBox.parentNode) iconBox.replaceWith(image);
                };
                if (iconCache.has(component)) {
                    showIcon(iconCache.get(component));
                } else {
                    queueIcon(component, showIcon,
                        PREVIEW_ICON_QUEUE_PX);
                }
            }
            chip.title = "Like " + group.label + " (" +
                group.detail + ", " + group.count + " apps)";
            chip.setAttribute("aria-label", previewLabel(group));
            chip.append(name, preview);
            lettersBox.append(chip);
            return chip;
        });
        lettersBox.append(thumbMarker);
    }
    // Tick beside the thumb showing scrub displacement; it
    // extends left from the hold column so it stays visible
    // instead of hiding under the thumb pad.
    const thumbMarker = document.createElement("span");
    thumbMarker.className = "filter-thumb";
    thumbMarker.setAttribute("aria-hidden", "true");
    lettersBox.append(thumbMarker);
    let gesturePointerId = null;
    let gestureOrigin = null;
    let selectedGroup = null;
    let selectedIndex = -1;
    let anchorIndex = -1;
    let gestureMoved = false;
    let thumbDy = 0;
    let filterBeforeGesture = null;
    // Native carve-out: declare the Aa button's rect as a
    // gesture region ahead of any touch (like agenda's
    // scrollRegion), so a hold-and-swipe starting there is
    // filter input — native paging and long-press edit
    // actions yield. Re-declared when layout moves the
    // button (resize, Clear appearing) and with active=true
    // while swiping. Coordinates are CSS pixels in the
    // widget viewport. Safe before the bridge is ready:
    // hostCommand rejects and the next render/ready event
    // re-declares.
    let declaredGestureRegion = "";
    let gestureRegionActive = false;
    function declareGestureRegion(active) {
        if (active !== undefined) gestureRegionActive = !!active;
        const rect = gestureButton.getBoundingClientRect();
        const region = {
            left: rect.left, top: rect.top,
            right: rect.right, bottom: rect.bottom,
            active: gestureRegionActive,
        };
        const key = [region.left, region.top, region.right,
            region.bottom, region.active].join("/");
        if (key === declaredGestureRegion) return;
        declaredGestureRegion = key;
        hostCommand("gestureRegion", region)
            .catch(() => { declaredGestureRegion = ""; });
    }
    function layoutFilterList() {
        const pad = gestureOrigin.pad;
        const top = Math.min(96, Math.max(64, pad.height * 0.14));
        const bottom = Math.max(top, pad.height - 36);
        const step = groups.length > 1
            ? Math.min(52, (bottom - top) / (groups.length - 1))
            : 0;
        // CF1: rows hug the start edge (8px), preview
        // first under the name, clear of the thumb on the
        // right; RTL mirrors to the right edge.
        const rtl = ((document.documentElement &&
            document.documentElement.dir) || document.dir) === "rtl";
        groupChips.forEach((chip, index) => {
            chip.style.left = rtl ? "auto" : "8px";
            chip.style.right = rtl ? "8px" : "auto";
            chip.style.top = (top + index * step) + "px";
            const selected = index === selectedIndex;
            chip.classList.toggle("selected", selected);
            chip.dataset.selected = selected ? "true" : "false";
            chip.setAttribute("aria-selected",
                selected ? "true" : "false");
        });
        thumbMarker.style.left = (gestureOrigin.x - 18) + "px";
        thumbMarker.style.top = Math.max(8, Math.min(
            pad.height - 8, gestureOrigin.y + thumbDy)) + "px";
        thumbMarker.classList.toggle("selected", selectedIndex >= 0);
        gestureQuery.textContent = selectedGroup
            ? "Like " + selectedGroup.label + " (" + selectedGroup.detail +
                ", " + selectedGroup.count + " apps)"
            : "Slide down the list";
    }
    // Displacement boundary between row k-1 and row k,
    // relative to the anchor row: the first step away from
    // the anchor sits at the dead zone, each further row
    // one FILTER_STEP beyond. Pure geometry, pinned by
    // harness.
    function filterBoundary(k) {
        return k > anchorIndex
            ? FILTER_DEAD_ZONE + (k - anchorIndex - 1) * FILTER_STEP
            : -(FILTER_DEAD_ZONE + (anchorIndex - k) * FILTER_STEP);
    }
    // Row for a vertical displacement, stateful only through
    // selectedIndex: crossing a boundary takes the boundary
    // plus hysteresis in the direction of travel, crossing
    // back takes it minus hysteresis, so a thumb resting on
    // a boundary does not jitter between rows. Clamps at
    // both ends; above the first row is no selection.
    function indexForDisplacement(dy) {
        let index = selectedIndex;
        while (index < groups.length - 1 &&
                dy >= filterBoundary(index + 1) + FILTER_HYSTERESIS) {
            index += 1;
        }
        while (index >= 0 &&
                dy <= filterBoundary(index) - FILTER_HYSTERESIS) {
            index -= 1;
        }
        return index;
    }
    function gestureTrack(event) {
        const dy = event.clientY - gestureOrigin.pad.top - gestureOrigin.y;
        thumbDy = dy;
        if (Math.abs(dy) >= FILTER_DEAD_ZONE + FILTER_HYSTERESIS) {
            gestureMoved = true;
        }
        // A held filter whose row vanished from the fresh
        // groups stays until a real excursion replaces or
        // clears it; small wobble must not drop it.
        if (selectedGroup && selectedIndex < 0 && !gestureMoved) {
            layoutFilterList();
            return;
        }
        let nextIndex;
        if (gestureMoved && Math.abs(dy) <= FILTER_CENTRE) {
            // Back at the centre after an excursion: clear,
            // and re-anchor above the first row so sliding
            // down again starts from the top of the list.
            anchorIndex = -1;
            nextIndex = -1;
        } else {
            nextIndex = indexForDisplacement(dy);
        }
        const next = nextIndex >= 0 ? groups[nextIndex] : null;
        selectedIndex = nextIndex;
        if (next === selectedGroup) {
            layoutFilterList();
            return;
        }
        selectedGroup = next;
        // Live-narrow the grid behind the list as the row
        // changes; release simply keeps this.
        groupFilter = selectedGroup;
        layoutFilterList();
        render();
    }
    function gestureEnd(apply) {
        declareGestureRegion(false);
        letterPad.hidden = true;
        gesturePointerId = null;
        if (!apply) {
            groupFilter = filterBeforeGesture;
            render();
        }
        selectedGroup = null;
        selectedIndex = -1;
        anchorIndex = -1;
        gestureMoved = false;
        thumbDy = 0;
        filterBeforeGesture = null;
        gestureQuery.textContent = "";
    }
    gestureButton.addEventListener("pointerdown", event => {
        event.preventDefault();
        declareGestureRegion(true);
        gesturePointerId = event.pointerId;
        filterBeforeGesture = groupFilter;
        rebuildChips();
        selectedGroup = null;
        selectedIndex = -1;
        if (groupFilter) {
            const fresh = groups.find(group =>
                group.category === groupFilter.category &&
                group.initial === groupFilter.initial);
            if (fresh) groupFilter = fresh;
            selectedGroup = groupFilter;
            selectedIndex = groups.indexOf(selectedGroup);
        }
        anchorIndex = selectedIndex;
        gestureMoved = false;
        thumbDy = 0;
        letterPad.hidden = false;
        const pad = letterPad.getBoundingClientRect();
        gestureOrigin = {
            x: event.clientX - pad.left,
            y: event.clientY - pad.top,
            pad,
        };
        try {
            gestureButton.setPointerCapture(event.pointerId);
        } catch (error) { /* capture is best-effort */ }
        // Deliberately no gestureTrack(event) here: the hold
        // point itself must not select a group.
        layoutFilterList();
    });
    gestureButton.addEventListener("pointermove", event => {
        if (event.pointerId === gesturePointerId) gestureTrack(event);
    });
    gestureButton.addEventListener("pointerup", event => {
        if (event.pointerId === gesturePointerId) gestureEnd(true);
    });
    gestureButton.addEventListener("pointercancel", event => {
        if (event.pointerId === gesturePointerId) gestureEnd(false);
    });
    let refreshQueued = false;
    async function refresh() {
        if (refreshInFlight) {
            // Never drop a refresh request (frecency-ready
            // can land while the initial not-ready attempt is
            // still settling); rerun once it finishes.
            refreshQueued = true;
            return;
        }
        refreshInFlight = true;
        try {
            // Whole launchable pool in frecency order, with
            // category + dock flags: filtering must never
            // miss an app below a page-sized cut.
            const result = await hostCommand("dataProjection",
                {kind: "frecency", limit: 512});
            lastLoadError = null;
            items = Array.isArray(result.items) ? result.items : [];
            loadState = result.state === "unavailable" || !items.length
                ? "empty" : "ready";
            if (loadState === "ready") {
                byId("status").textContent = result.truncated
                    ? "Showing " + items.length + " of " +
                        result.total + " apps."
                    : "";
            }
            // Keep the current search filter across refreshes;
            // render() re-applies it to the fresh items.
            render();
        } catch (error) {
            if (error && error.code === "not_ready") {
                // Bridge not injected yet: stay in the visible
                // loading state; frecency-ready re-runs this.
                if (!items.length) loadState = "loading";
                render();
            } else {
                lastLoadError = {
                    code: error && error.code
                        ? String(error.code).slice(0, 64) : "",
                    message: error && error.message
                        ? String(error.message).slice(0, 160) : "",
                };
                loadState =
                    lastLoadError.code === "data_projection_no_consent"
                    ? "consent" : "error";
                render();
            }
        } finally {
            refreshInFlight = false;
            if (refreshQueued) {
                refreshQueued = false;
                refresh();
            }
        }
    }
    byId("retry").addEventListener("click", () => {
        if (!items.length) loadState = "loading";
        render();
        refresh();
    });
    // Paint the loading state immediately, then load. The
    // interval and listeners are registered unconditionally
    // and nothing above can throw before them.
    render();
    let lastCardSize = "";
    new ResizeObserver(() => {
        declareGestureRegion();
        // Re-render on every real size change, including
        // before items arrive (loading/empty state refits
        // too); the size key stops render->resize loops.
        const size = card.clientWidth + "x" + card.clientHeight;
        if (size === lastCardSize) return;
        lastCardSize = size;
        render();
    }).observe(card);
    window.addEventListener("frecency-ready", () => {
        declaredGestureRegion = "";
        declareGestureRegion();
        refresh();
    });
    window.addEventListener("frecency-state", () => {
        // Options (columns/icon/labels) ride state.options;
        // a widgetManage patch lands here without a reload.
        render();
    });
    window.addEventListener("frecency-visibility", event => {
        if (event.detail && event.detail.visible) {
            render();
            refresh();
        } else {
            // Page switch away: drop search focus so
            // returning to this page does not restore it
            // and pop the keyboard unasked. Keyboard only
            // on an explicit tap in the search box.
            searchInput.blur();
        }
    });
    window.addEventListener("frecency-home-return", () => {
        // Home return clears the search and swipe filter:
        // returning to Home must show the frequent grid,
        // not the last query typed before leaving.
        groupFilter = null;
        searchInput.blur();
        applyQuery("");
    });
    window.addEventListener("frecency-package-change", () => {
        // Install/uninstall/update: re-read the pool now
        // instead of waiting for visibility or the 60s
        // interval. The current query is preserved and
        // re-applied to the fresh pool by refresh().
        refresh();
    });
    document.addEventListener("visibilitychange", () => {
        if (!document.hidden) {
            render();
            refresh();
        } else {
            searchInput.blur();
        }
    });
    declareGestureRegion();
    refresh();
    setInterval(refresh, 60000);
})();
