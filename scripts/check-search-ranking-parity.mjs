#!/usr/bin/env node
// JS/Kotlin search-ranking parity gate.
//
// The HTML frecency-apps widget carries a pure-JS port of the
// launcher search scorer (SEARCH-RANKING-PLAN.md sections
// 3-4.6, tiers 5.1) between the "search-ranking scorer
// begin/end" markers in script.js. The Kotlin unit test
// validates the parity corpus against Kotlin only, so this
// runner extracts the JS scorer block exactly as the corpus
// header (jsScorerExtraction) describes and checks every
// score/tier case plus every ranking case against it, so
// JS/Kotlin drift fails the gate instead of shipping silent.
//
// Usage:
//   node scripts/check-search-ranking-parity.mjs
//   node scripts/check-search-ranking-parity.mjs --bench
//
// --bench additionally times rankEntries over a deterministic
// synthetic 512-app pool (the widget projection cap) for the
// review query set, median of 100 reps after warmup. It is
// evidence for the per-keystroke budget, not a gate: timings
// are printed, never asserted.
import {readFileSync} from "node:fs";
import {dirname, join} from "node:path";
import {fileURLToPath} from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const scriptPath = join(
    root,
    "app/src/dikciz/assets/widget-library/frecency-apps/script.js",
);
const corpusPath = join(
    root,
    "app/src/testDikcizDebug/resources/" +
        "search-ranking-parity-corpus.json",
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
    const block = source.slice(
        source.indexOf("\n", begin) + 1,
        end,
    );
    return new Function(`${block}\nreturn SearchScorer;`)();
}

function checkParity(scorer, corpus) {
    const failures = [];
    for (const testCase of corpus.cases) {
        const prepared = scorer.prepareQuery(testCase.query);
        const score = scorer.appScore(
            prepared,
            testCase.label,
            testCase.packageName,
        );
        const tier = score === null
            ? null
            : scorer.tierFor(prepared, testCase.label);
        if (score !== testCase.expectedScore ||
                tier !== testCase.expectedTier) {
            failures.push(
                `${testCase.id} query=${JSON.stringify(testCase.query)} ` +
                `label=${JSON.stringify(testCase.label)} ` +
                `expected score=${testCase.expectedScore} ` +
                `tier=${testCase.expectedTier}, ` +
                `got score=${score} tier=${tier}`,
            );
        }
    }
    for (const rankingCase of corpus.rankingCases) {
        const prepared = scorer.prepareQuery(rankingCase.query);
        const entries = rankingCase.items.map(item => ({
            item: {
                label: item.label,
                packageName: item.packageName,
                component: `${item.packageName}/.MainActivity`,
            },
            index: item.frecencyIndex,
        }));
        const ranked = scorer.rankEntries(entries, prepared);
        const order = ranked.map(entry => entry.item.label);
        if (JSON.stringify(order) !==
                JSON.stringify(rankingCase.expectedOrder)) {
            failures.push(
                `${rankingCase.id} query=` +
                `${JSON.stringify(rankingCase.query)} expected order ` +
                `${JSON.stringify(rankingCase.expectedOrder)}, ` +
                `got ${JSON.stringify(order)}`,
            );
            continue;
        }
        for (const entry of ranked) {
            const expected = rankingCase.items.find(
                item => item.label === entry.item.label,
            );
            if (entry.score !== expected.expectedScore ||
                    entry.tier !== expected.expectedTier ||
                    (expected.expectedOrderClass !== undefined &&
                        entry.orderClass !==
                            expected.expectedOrderClass)) {
                failures.push(
                    `${rankingCase.id} label=` +
                    `${JSON.stringify(entry.item.label)} expected ` +
                    `score=${expected.expectedScore} ` +
                    `tier=${expected.expectedTier} ` +
                    `orderClass=${expected.expectedOrderClass}, got ` +
                    `score=${entry.score} tier=${entry.tier} ` +
                    `orderClass=${entry.orderClass}`,
                );
            }
        }
    }
    return failures;
}

function benchPool() {
    const heads = [
        "Google", "Proton", "AdGuard", "Microsoft", "Adobe",
        "Spotify", "Netflix", "Amazon", "Firefox", "Chrome",
        "Calendar", "Camera", "Photos", "Files", "Settings",
        "Clock", "Weather", "Maps", "Mail", "Drive", "Notes",
        "Wallet", "Health", "Fitness", "Bank", "Chat", "Video",
        "Music", "News", "Shop", "Travel", "Food", "Home",
        "Work", "Play", "Read", "Write", "Draw", "Code", "Sync",
        "Cloud", "Vault", "Shield", "Turbo", "Quick", "Smart",
        "Super", "Mega", "Ultra", "Hyper", "Neo", "Pro", "Max",
        "Air", "Go", "My", "The", "One", "All", "Get", "See",
        "Ask", "Buy",
    ];
    const tails = [
        "Maps", "Mail", "Drive", "Photos", "Music", "Video",
        "Chat", "Notes", "Calendar", "Wallet", "Health", "Bank",
        "Shop", "News", "Weather", "Clock", "Files", "Camera",
        "Browser", "Player", "Reader", "Writer", "Editor",
        "Manager", "Tracker", "Finder", "Keeper", "Guard",
        "Shield", "Sync", "Cloud", "Hub", "Box", "Lab",
        "Studio", "Plus", "Pro", "Lite", "Go", "Now", "One",
        "AI", "TV", "FM", "PDF", "VPN", "Pass", "Key", "ID",
        "Pay", "Fit", "Run", "Eat", "Fly", "Stay", "Book",
        "Learn", "Kids", "Pets", "Cars", "Home", "Work", "Life",
        "Care", "Med", "Law", "Tax", "Jobs", "Deals", "Games",
        "Books", "Movies", "Songs", "Radio", "Podcasts",
        "Alerts", "Reminders", "Contacts", "Messages", "Calls",
        "Gallery", "Store", "Market", "Finance", "Crypto",
        "Stocks", "Sports", "Scores",
    ];
    let seed = 123456789;
    const random = () => {
        seed = (seed * 1103515245 + 12345) & 0x7fffffff;
        return seed / 0x7fffffff;
    };
    const items = [];
    const seen = new Set();
    while (items.length < 512) {
        const label =
            `${heads[Math.floor(random() * heads.length)]} ` +
            tails[Math.floor(random() * tails.length)];
        if (seen.has(label)) continue;
        seen.add(label);
        const packageName =
            `com.${label.toLowerCase().replace(/[^a-z]/g, "")}.android`;
        items.push({
            label,
            packageName,
            component: `${packageName}/.MainActivity`,
        });
    }
    const seeded = [
        ["Muse", "com.muse.app"],
        ["AdGuard VPN", "com.adguard.vpn"],
        ["1Password", "com.agilebits.onepassword"],
        ["Google Maps", "com.google.android.apps.maps"],
        ["Calendar", "com.google.android.calendar"],
        ["Gemini", "com.google.android.apps.bard"],
    ];
    seeded.forEach(([label, packageName], index) => {
        items[index] = {
            label,
            packageName,
            component: `${packageName}/.MainActivity`,
        };
    });
    return items;
}

function bench(scorer) {
    const entries = benchPool().map((item, index) => ({item, index}));
    const queries = ["s", "sgv", "2pass", "Nuse", "goo maps", "calender"];
    console.log("bench: rankEntries over 512-app pool, " +
        "median of 100 reps after 30 warmup");
    for (const query of queries) {
        const prepared = scorer.prepareQuery(query);
        let matched = 0;
        for (let i = 0; i < 30; i += 1) {
            matched = scorer.rankEntries(entries, prepared).length;
        }
        const times = [];
        for (let rep = 0; rep < 100; rep += 1) {
            const start = performance.now();
            matched = scorer.rankEntries(entries, prepared).length;
            times.push(performance.now() - start);
        }
        times.sort((a, b) => a - b);
        console.log(
            `  ${query.padEnd(10)} median ` +
            `${times[50].toFixed(3)} ms  p90 ` +
            `${times[90].toFixed(3)} ms  matched ${matched}`,
        );
    }
}

const scorer = extractScorer();
const corpus = JSON.parse(readFileSync(corpusPath, "utf8"));
const failures = checkParity(scorer, corpus);
if (failures.length > 0) {
    console.error(
        `search-ranking parity FAILED: ${failures.length} failure(s)`,
    );
    for (const failure of failures) console.error(`  ${failure}`);
    process.exit(1);
}
console.log(
    `search-ranking parity OK: ${corpus.cases.length} score/tier ` +
    `cases + ${corpus.rankingCases.length} ranking cases, 0 failures`,
);
if (process.argv.includes("--bench")) bench(scorer);
