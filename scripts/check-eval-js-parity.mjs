#!/usr/bin/env node
// P5a eval JS parity cross-check (expansion spec section 2).
//
// Pure-text ASCII label/package matching is governed by the
// single-scorer Kotlin==JS parity contract. This script runs the
// frecency-apps JS scorer over every jsParityRequired eval case
// (Cats A + B + C, dev + held-out) and compares match/no-match,
// top-1, target-matched and forbidden-present outcomes against
// the Kotlin outcomes locked in search-eval-baseline-v1.json.
// Divergences must exactly equal the committed
// jsParityDivergenceLedger, which is strictly [] (AN-F1 B3):
// the one by-design catalog-only divergence
// (garb-c3-09-cmr, cmr -> camera) is a
// CATALOG_ALIAS_KOTLIN_ONLY exclusion verified mechanically
// below, never a permanent ledger entry. Any divergence
// fails immediately.
//
// Privacy: pure ASCII label/package strings only; no frecency,
// aliases, install times or graph data cross to JS. Held-out
// firewall (B2): the baseline file carries dev Kotlin outcomes
// in plaintext and held-out Kotlin outcomes ONLY as a SHA-256
// of canonical outcome tuples (jsParityHeldOutSummary). This
// script proves held-out parity by hashing its own JS tuples:
// hash equality means zero held-out divergences. A held-out
// divergence can never be ledgered (that would leak the id);
// it fails aggregate-only and must be fixed or E6-rotated.
// Held-out queries/ids/top1s are never printed.
//
// Usage:
//   node scripts/check-eval-js-parity.mjs
//   node scripts/check-eval-js-parity.mjs --update-ledger
import {createHash} from "node:crypto";
import {readFileSync, writeFileSync} from "node:fs";
import {dirname, join} from "node:path";
import {fileURLToPath} from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const resDir = join(root, "app/src/testDikcizDebug/resources");
const scriptPath = join(
    root,
    "app/src/dikciz/assets/widget-library/frecency-apps/script.js",
);

function extractScorer() {
    const source = readFileSync(scriptPath, "utf8");
    const beginMarker = "// === search-ranking scorer begin ===";
    const endMarker = "// === search-ranking scorer end ===";
    const begin = source.indexOf(beginMarker);
    const end = source.indexOf(endMarker);
    if (begin < 0 || end < 0 || end <= begin) {
        throw new Error(
            "search-ranking scorer markers not found in script.js",
        );
    }
    const block = source.slice(source.indexOf("\n", begin) + 1, end);
    return new Function(`${block}\nreturn SearchScorer;`)();
}

// Byte-identical replica of EvalPrng + generateCore512 in
// DikcizSearchEvalCorpus.kt (64-bit LCG, same draw/check order).
function makePrng(seed) {
    let state = BigInt(seed) & ((1n << 64n) - 1n);
    return (bound) => {
        state = (state * 6364136223846793005n +
            1442695040888963407n) & ((1n << 64n) - 1n);
        return Number((state >> 33n) % BigInt(bound));
    };
}

function isSubsequence(needle, haystack) {
    let index = 0;
    for (const ch of haystack) {
        if (index < needle.length && ch === needle[index]) index++;
    }
    return index >= needle.length;
}

function generateCore512(dev) {
    const core = dev.pools["core-124"];
    const spec = dev.pools["core-512"];
    const c1 = dev.cases
        .filter(c => c.category === "garbage-c1")
        .map(c => c.query.toLowerCase());
    const seen = new Set(core.map(a => a.label.toLowerCase()));
    const next = makePrng(spec.syntheticSeed);
    const out = [...core];
    let guard = 0;
    while (out.length < core.length + spec.syntheticCount) {
        if (++guard > 100000) throw new Error("core-512 no converge");
        const noun1 = spec.nouns[next(spec.nouns.length)];
        const noun2 = spec.nouns[next(spec.nouns.length)];
        if (noun1 === noun2) continue;
        const label = `${noun1} ${noun2}`;
        const lower = label.toLowerCase();
        if (seen.has(lower)) continue;
        if (c1.some(q => isSubsequence(q, lower))) continue;
        const index = out.length - core.length;
        const pkg = `com.synth${index}.${noun1.toLowerCase()}.` +
            noun2.toLowerCase();
        // P5a-F1 widened hygiene: C1 non-subsequence of package
        // name too (xyz/.xyz TLD leak), mirroring Kotlin.
        if (c1.some(q => isSubsequence(q, pkg))) continue;
        const initials = (noun1[0] + noun2[0]).toUpperCase();
        if (spec.bannedInitialisms.includes(initials)) continue;
        seen.add(lower);
        out.push({
            label,
            packageName: pkg,
            component: `${pkg}/.Main`,
            category: "Synthetic",
        });
    }
    return out;
}

function candidatesFor(testCase, pools) {
    const excluded = new Set(testCase.poolExcludePackages || []);
    const pool = pools[testCase.poolRef]
        .filter(a => !excluded.has(a.packageName))
        .map(a => ({...a}));
    for (const override of testCase.poolOverrides || []) {
        const existing = pool.find(
            a => a.packageName === override.packageName,
        );
        if (existing) Object.assign(existing, override);
        else pool.push({...override});
    }
    return pool;
}

// Kotlin order at zero priors/pins: order class, text score desc,
// label case-insensitive, component.
function rankJs(scorer, candidates, query) {
    const prepared = scorer.prepareQuery(query);
    const rows = [];
    for (const app of candidates) {
        const score = scorer.appScore(
            prepared, app.label, app.packageName,
        );
        if (score === null) continue;
        rows.push({
            pkg: app.packageName,
            labelLower: app.label.toLowerCase(),
            component: app.component,
            score,
            tier: scorer.orderClassFor(
                prepared, app.label, app.packageName),
        });
    }
    rows.sort((a, b) =>
        a.tier - b.tier ||
        b.score - a.score ||
        (a.labelLower < b.labelLower ? -1 :
            a.labelLower > b.labelLower ? 1 : 0) ||
        (a.component < b.component ? -1 :
            a.component > b.component ? 1 : 0));
    return rows;
}

function jsOutcome(scorer, testCase, pools) {
    const rows = rankJs(
        scorer, candidatesFor(testCase, pools), testCase.query,
    );
    const packages = rows.map(r => r.pkg);
    const mustNotAppear = testCase.desired.mustNotAppear || [];
    return {
        top1: packages[0] ?? null,
        anyMatch: packages.length > 0,
        targetMatched: testCase.targetPackage
            ? packages.includes(testCase.targetPackage)
            : null,
        forbiddenPresent: mustNotAppear.length
            ? mustNotAppear.some(p => packages.includes(p))
            : null,
    };
}

function outcomesEqual(a, b) {
    return a.top1 === b.top1 &&
        a.anyMatch === b.anyMatch &&
        a.targetMatched === b.targetMatched &&
        a.forbiddenPresent === b.forbiddenPresent;
}

const scorer = extractScorer();
const dev = JSON.parse(
    readFileSync(join(resDir, "search-eval-corpus-v1.json"), "utf8"),
);
const held = JSON.parse(
    readFileSync(join(resDir, "search-eval-heldout-v1.json"), "utf8"),
);
const baselinePath = join(resDir, "search-eval-baseline-v1.json");
const baseline = JSON.parse(readFileSync(baselinePath, "utf8"));
const pools = {
    "core-124": dev.pools["core-124"],
    "core-512": generateCore512(dev),
};
if (pools["core-512"].length !== 512) {
    throw new Error("core-512 replica size != 512");
}

// Canonical outcome tuple, byte-identical to
// DikcizSearchEvalMetrics.jsOutcomeCanonical in Kotlin.
function jsOutcomeCanonical(id, outcome) {
    return [
        id,
        outcome.top1 ?? "",
        String(outcome.anyMatch),
        outcome.targetMatched === null
            ? "" : String(outcome.targetMatched),
        outcome.forbiddenPresent === null
            ? "" : String(outcome.forbiddenPresent),
    ].join("|");
}

function jsOutcomesSha256(outcomes) {
    const lines = [...outcomes.entries()]
        .sort((a, b) => a[0] < b[0] ? -1 : 1)
        .map(([id, outcome]) => jsOutcomeCanonical(id, outcome));
    return createHash("sha256").update(lines.join("\n"), "utf8")
        .digest("hex");
}

const divergences = [];
let checked = 0;
let devChecked = 0;
const heldJsOutcomes = new Map();
for (const testCase of dev.cases) {
    if (!testCase.jsParityRequired) continue;
    checked++;
    devChecked++;
    const kotlin = baseline.jsParityKotlinOutcomes[testCase.id];
    if (!kotlin) {
        throw new Error(
            `baseline missing Kotlin outcome for dev case ` +
            testCase.id,
        );
    }
    const js = jsOutcome(scorer, testCase, pools);
    if (!outcomesEqual(kotlin, js)) {
        divergences.push({
            id: testCase.id,
            kotlin,
            js,
            targetFixUnit: "P5b-Add6-catalog-kotlin-only",
        });
    }
}
// AN-F1 B3 CATALOG_ALIAS_KOTLIN_ONLY verifier. A dev case
// may set jsParityRequired=false with this exclusion class
// only if ALL 4 hold: (1) Kotlin top-1 matched via
// CATALOG_ALIAS at tier 3 (locked evidence exported by the
// Kotlin harness in jsParityCatalogExclusions); (2) with
// catalogAliasesEnabled=false, Kotlin top-1 equals the JS
// top-1 measured here (anti-hiding: no pure-text scorer bug
// can hide behind a catalog exclusion); (3) the desired
// assertion passes on Kotlin (evidence) and on JS (here);
// (4) total exclusions <= 3 (more requires E6 sign-off).
const exclusionCases = dev.cases.filter(
    c => c.jsParityExclusionClass);
const exclusionEvidence = new Map(
    (baseline.jsParityCatalogExclusions || [])
        .map(e => [e.id, e]));
const exclusionFailures = [];
if (exclusionCases.length > 3) {
    exclusionFailures.push(
        `${exclusionCases.length} CATALOG_ALIAS_KOTLIN_ONLY ` +
        "exclusions > 3 (E6 sign-off required)");
}
if (exclusionEvidence.size !== exclusionCases.length ||
        exclusionCases.some(c => !exclusionEvidence.has(c.id))) {
    exclusionFailures.push(
        "jsParityCatalogExclusions evidence ids do not match " +
        "the corpus exclusion cases");
}
for (const testCase of exclusionCases) {
    const evidence = exclusionEvidence.get(testCase.id);
    if (testCase.jsParityRequired ||
            testCase.jsParityExclusionClass !==
                "CATALOG_ALIAS_KOTLIN_ONLY" ||
            !testCase.jsParityExclusionReason) {
        exclusionFailures.push(
            `${testCase.id}: malformed exclusion ` +
            "(jsParityRequired must be false, class " +
            "CATALOG_ALIAS_KOTLIN_ONLY, reason required)");
        continue;
    }
    if (!evidence) continue;
    if (evidence.exclusionClass !==
            "CATALOG_ALIAS_KOTLIN_ONLY" ||
            evidence.kotlinTop1Channel !== "CATALOG_ALIAS" ||
            evidence.kotlinTop1Tier !== 3) {
        exclusionFailures.push(
            `${testCase.id}: condition (1) failed, Kotlin ` +
            `top1=${evidence.kotlinTop1} channel=` +
            `${evidence.kotlinTop1Channel} tier=` +
            `${evidence.kotlinTop1Tier}`);
    }
    const js = jsOutcome(scorer, testCase, pools);
    if (evidence.kotlinCatalogDisabledTop1 !== js.top1) {
        exclusionFailures.push(
            `${testCase.id}: condition (2) failed, ` +
            "catalog-disabled Kotlin top1=" +
            `${evidence.kotlinCatalogDisabledTop1} != JS ` +
            `top1=${js.top1}`);
    }
    const jsDesiredMet =
        (testCase.desired.mustNotAppear || []).every(
            pkg => js.forbiddenPresent === false) &&
        (testCase.desired.top1 === undefined ||
            js.top1 === testCase.desired.top1);
    if (!evidence.kotlinDesiredMet || !jsDesiredMet) {
        exclusionFailures.push(
            `${testCase.id}: condition (3) failed, Kotlin ` +
            `desired=${evidence.kotlinDesiredMet} JS ` +
            `desired=${jsDesiredMet} js=${JSON.stringify(js)}`);
    }
}
if (exclusionFailures.length > 0) {
    console.error(
        "eval JS parity FAILED: CATALOG_ALIAS_KOTLIN_ONLY " +
        "verifier:");
    for (const failure of exclusionFailures) {
        console.error(`  ${failure}`);
    }
    process.exit(1);
}
// Stale-map guard: baseline dev outcome keys exactly the dev
// jsParityRequired ids (no held-out ids, no leftovers).
const devJsIds = new Set(dev.cases
    .filter(c => c.jsParityRequired).map(c => c.id));
const mapIds = Object.keys(baseline.jsParityKotlinOutcomes);
if (mapIds.length !== devJsIds.size ||
        mapIds.some(id => !devJsIds.has(id))) {
    console.error(
        "eval JS parity FAILED: jsParityKotlinOutcomes keys are " +
        "not exactly the dev jsParityRequired ids " +
        `(map=${mapIds.length} dev=${devJsIds.size}; ` +
        "held-out ids must never enter the baseline file)",
    );
    process.exit(1);
}
for (const testCase of held.cases) {
    if (!testCase.jsParityRequired) continue;
    checked++;
    heldJsOutcomes.set(
        testCase.id, jsOutcome(scorer, testCase, pools),
    );
}
divergences.sort((a, b) => a.id < b.id ? -1 : 1);
const heldSummary = baseline.jsParityHeldOutSummary;
const heldHashMatches = heldSummary &&
    heldSummary.caseCount === heldJsOutcomes.size &&
    heldSummary.kotlinOutcomeSha256 ===
        jsOutcomesSha256(heldJsOutcomes);

if (process.argv.includes("--update-ledger")) {
    if (!heldHashMatches) {
        console.error(
            "eval JS parity ledger NOT updated: held-out JS " +
            "outcome hash does not match the locked Kotlin " +
            `hash (${heldJsOutcomes.size} held-out cases, ` +
            "details withheld by firewall). A held-out " +
            "divergence cannot be ledgered; fix parity or " +
            "re-lock via writeSnapshot + E6 adjudication.",
        );
        process.exit(1);
    }
    baseline.jsParityDivergenceLedger = divergences;
    writeFileSync(
        baselinePath,
        JSON.stringify(baseline, null, 1) + "\n",
    );
    console.log(
        `eval JS parity ledger updated: ${divergences.length} ` +
        `dev divergence(s) over ${checked} jsParityRequired ` +
        `cases (${devChecked} dev + ${heldJsOutcomes.size} ` +
        "held-out, held-out hash matches)",
    );
    process.exit(0);
}

const ledger = [...baseline.jsParityDivergenceLedger]
    .sort((a, b) => a.id < b.id ? -1 : 1);
const ledgerMatches = ledger.length === 0 &&
    divergences.length === 0 &&
    ledger.length === divergences.length &&
    ledger.every((entry, i) =>
        entry.id === divergences[i].id &&
        outcomesEqual(entry.kotlin, divergences[i].kotlin) &&
        entry.js !== null &&
        outcomesEqual(entry.js, divergences[i].js));
if (!ledgerMatches || !heldHashMatches) {
    console.error(
        "eval JS parity FAILED: measured dev divergences do " +
        "not equal jsParityDivergenceLedger, or held-out " +
        "outcome hash mismatch. Dev divergences:",
    );
    for (const div of divergences) {
        console.error(
            `  ${div.id} kotlin=${JSON.stringify(div.kotlin)} ` +
            `js=${JSON.stringify(div.js)}`,
        );
    }
    console.error(
        "  held-out parity: " +
        (heldHashMatches
            ? "hash matches (0 divergences)"
            : "HASH MISMATCH (details withheld by firewall)"),
    );
    console.error(
        "  ledger ids: " + ledger.map(e => e.id).join(", "),
    );
    process.exit(1);
}
console.log(
    `eval JS parity OK: ${checked} jsParityRequired cases ` +
    `(${devChecked} dev + ${heldJsOutcomes.size} held-out), ` +
    `${divergences.length} ledgered dev divergence(s), ` +
    `${exclusionCases.length} CATALOG_ALIAS_KOTLIN_ONLY ` +
    "exclusion(s) verified (4-condition), " +
    "held-out outcome hash matches (0 held-out divergences), " +
    "0 un-ledgered",
);
for (const div of divergences) {
    console.log(
        `  ledgered ${div.id} kotlin top1=${div.kotlin.top1} ` +
        `js top1=${div.js.top1} targetFix=${div.targetFixUnit}`,
    );
}
