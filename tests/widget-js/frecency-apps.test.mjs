// Node harness for the frecency-apps widget script.
//
// Run: node tests/widget-js/frecency-apps.test.mjs
//
// The regression this pins: the widget script is inline in
// the document and runs before the host injects the bridge
// API (window.frecency) on page-finish. In 0.72 an
// init-time gesture-region declaration touched the
// undefined bridge, threw, and aborted the script before
// refresh() and the retry interval — the grid never loaded
// and the card stayed a blank box. The harness therefore
// loads the script with no frecency global first, then
// delivers frecency-ready, and drives the gesture pad with
// synthetic pointer events and fake timers.
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";
import {fileURLToPath} from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const script = fs.readFileSync(path.join(root,
    "app/src/dikciz/assets/widget-library/frecency-apps/script.js"), "utf8");
const html = fs.readFileSync(path.join(root,
    "app/src/dikciz/assets/widget-library/frecency-apps/index.html"), "utf8");
const css = fs.readFileSync(path.join(root,
    "app/src/dikciz/assets/widget-library/frecency-apps/style.css"), "utf8");

// Static guarantees: visible loading state in the markup
// itself, and CSS that cannot collapse or stack the grid.
assert.match(html, /Loading apps/);
assert.match(html, /id="apps" class="app-grid"[^>]*hidden/);
assert.match(css, /\.app-grid\{flex:1 1 auto;min-height:0/);
assert.match(css, /\.app-grid\[hidden\]\{display:none\}/);
assert.match(css, /\.group-chip\.selected\{/);
assert.match(css, /\.filter-thumb\{/);
// Strict grid always: grouped is display:grid (never
// flex-wrap, which gave variable tiles per line), fit
// class hides overflow (top-N fits one page, no scroll),
// and dividers are overlay markers on cluster-start
// tiles (::before rail in the gap, ::after label chip),
// never layout elements consuming a slot.
assert.match(css, /\.app-grid\.grouped\{display:grid;/);
assert.doesNotMatch(css, /\.app-grid\.grouped\{display:flex/);
assert.match(css, /\.app-grid\.grouped\.fit\{overflow:hidden/);
// D30-3: chip sits in a reserved top band (top >= 0,
// never clipped on row 1), rail in the 6px inline-start
// gutter (visible in column 1, RTL-safe logical inset).
assert.match(css, /\.app-grid\.grouped\{[^}]*padding-inline-start:6px/);
assert.match(css, /button\.cluster-start::before\{[^}]*position:absolute;inset-inline-start:-5px;top:var\(--cluster-top/);
assert.match(css, /button\.cluster-start::after\{content:attr\(data-category\);position:absolute;top:1px;inset-inline-start:2px;max-width:var\(--chip-max-px/);
assert.doesNotMatch(css, /cluster-start::after\{[^}]*top:-/);
assert.match(css, /\.app-grid\.grouped button\{[^}]*padding-top:var\(--cluster-top/);
assert.doesNotMatch(css, /\.category-divider\{/);
assert.doesNotMatch(script, /category-divider/);
// No separate category sections or collapsed index remain.
assert.doesNotMatch(css, /category-row|section-header|section-grid/);
assert.doesNotMatch(script, /category-row|expandedCategories|sectionsOf/);
// D29-5: no search bar in the Frequent widget at all:
// no input element, no search row, no scorer. Filter is
// the last grid tile. Labels are in-flow below icons and
// fit() reserves icon + labelBlockHeight(fontScale,
// lines) so a row track is never shorter than its tile
// at any font scale (labels cut off was the bug).
assert.doesNotMatch(html, /<input/);
assert.doesNotMatch(html, /search-row/);
assert.doesNotMatch(script, /SEARCH_ROW_HEIGHT|SearchScorer/);
assert.doesNotMatch(css, /\.app-grid \.label\{[^}]*position:absolute/);
assert.match(css,
    /\.app-grid button\{min-height:calc\(var\(--icon\) \+ var\(--label-block/);
assert.match(script,
    /function labelBlockHeight\(fontScale, lines\)/);
assert.match(script, /available \+ 14/);
assert.match(script, /minmax\(calc\(var\(--icon\) \+ /);
assert.doesNotMatch(script,
    /gridTemplateRows =\s*"repeat\(" \+ rows \+ ",minmax\(0/);
// CF1 tiny-icon preview: name then start-aligned row of
// up to four 18px icons (4px gap), row at least 48px,
// anchored at the start edge clear of the thumb.
assert.match(css, /\.group-chip\{[^}]*flex-direction:column;align-items:flex-start/);
assert.match(css, /\.group-chip\{[^}]*min-height:48px/);
assert.match(css, /\.chip-preview\{display:flex;flex-direction:row;justify-content:flex-start;gap:4px\}/);
assert.match(css, /\.chip-icon-img\{width:18px;height:18px/);
assert.doesNotMatch(css, /\.chip-icon\{[^}]*width:26px/);
// CF1 review fix: preview icons queue at 30px (60px
// fetched), not their 18px render size, and a batch
// is sized from its largest job — the size-blind
// cache must not serve a 48px preview fetch to 44px
// grid tiles.
assert.match(script, /const PREVIEW_ICON_QUEUE_PX = 30;/);
assert.match(script,
    /queueIcon\(component, showIcon,\s*PREVIEW_ICON_QUEUE_PX\)/);
assert.match(script,
    /Math\.max\(\.\.\.jobs\.map\(job => job\.icon \|\| 48\)\)/);

class El {
    constructor(tag = "div") {
        this.tagName = tag;
        this.children = [];
        this.parent = null;
        this.dataset = {};
        this.style = {setProperty(k, v) { this[k] = v; }};
        this.textContent = "";
        this.hidden = false;
        this.value = "";
        this.disabled = false;
        this.clientWidth = 0;
        this.scrollTop = 0;
        this.scrollHeight = 0;
        this.clientHeight = 0;
        this.rect = {left: 0, top: 0, right: 0, bottom: 0, width: 0, height: 0};
        this.listeners = new Map();
        const classes = new Set();
        this.classList = {
            add: (...names) => names.forEach(n => classes.add(n)),
            remove: (...names) => names.forEach(n => classes.delete(n)),
            toggle: (name, force) => {
                if (force === undefined) {
                    classes.has(name) ? classes.delete(name) : classes.add(name);
                } else if (force) classes.add(name); else classes.delete(name);
            },
            contains: name => classes.has(name),
        };
        this._classes = classes;
        Object.defineProperty(this, "className", {
            get: () => [...classes].join(" "),
            set: value => {
                classes.clear();
                String(value).split(/\s+/).filter(Boolean)
                    .forEach(name => classes.add(name));
            },
        });
    }
    get isConnected() { return this.parent !== null || this._root === true; }
    get parentNode() { return this.parent; }
    setAttribute(name, value) { this[name] = value; }
    removeChild(node) {
        this.children = this.children.filter(c => c !== node);
        node.parent = null;
    }
    append(...nodes) {
        for (const node of nodes) {
            node.parent = this;
            node._root = true;
            this.children.push(node);
        }
    }
    replaceChildren(...nodes) {
        this.children = [];
        this.append(...nodes);
    }
    replaceWith(node) {
        if (!this.parent) return;
        const index = this.parent.children.indexOf(this);
        node.parent = this.parent;
        node._root = true;
        this.parent.children[index] = node;
        this.parent = null;
        this._root = false;
    }
    addEventListener(type, fn) {
        if (!this.listeners.has(type)) this.listeners.set(type, []);
        this.listeners.get(type).push(fn);
    }
    focus() { this.focused = true; }
    blur() { this.focused = false; }
    dispatch(type, event = {}) {
        for (const fn of this.listeners.get(type) || []) fn(event);
    }
    getBoundingClientRect() { return this.rect; }
    setPointerCapture() {}
}

function loadWidget(options, fontScale = 1) {
    const byId = {};
    for (const id of ["gesture", "letter-pad", "letters",
        "gesture-query", "apps", "empty", "empty-title", "empty-hint",
        "retry", "status"]) {
        byId[id] = new El();
        byId[id]._root = true;
    }
    byId.apps.hidden = true;
    byId["letter-pad"].hidden = true;
    // Letter pad geometry: 7x4 cells of 100x100 CSS px.
    byId.letters.rect = {left: 0, top: 0, right: 716, bottom: 480, width: 716, height: 480};
    byId["letter-pad"].rect = {left: 0, top: 0, right: 716, bottom: 480, width: 716, height: 480};
    byId.gesture.rect = {left: 640, top: 16, right: 700, bottom: 52, width: 60, height: 36};
    const card = new El();
    card._root = true;
    card.clientWidth = 412;
    card.clientHeight = 270;

    let now = 0;
    const timers = [];
    const intervals = [];
    const windowListeners = new Map();
    let resizeCallback = null;
    const sandbox = {
        console,
        document: {
            hidden: false,
            documentElement: {},
            getElementById: id => byId[id],
            querySelector: () => card,
            createElement: tag => new El(tag),
            addEventListener() {},
        },
        ResizeObserver: class {
            constructor(cb) { resizeCallback = cb; }
            observe() {}
        },
        setTimeout: (fn, ms) => {
            const timer = {fn, due: now + ms, id: timers.length + 1};
            timers.push(timer);
            return timer.id;
        },
        clearTimeout: id => {
            const index = timers.findIndex(t => t.id === id);
            if (index >= 0) timers.splice(index, 1);
        },
        setInterval: (fn, ms) => { intervals.push({fn, ms}); return intervals.length; },
        innerWidth: 412,
        innerHeight: 270,
        getComputedStyle: () => ({
            getPropertyValue: name =>
                name === "--fr-font-scale" ? String(fontScale) : "",
        }),
        documentElement: {},
    };
    if (options !== undefined) {
        sandbox.selfWidget = {state: {options}};
    }
    sandbox.window = {
        addEventListener: (type, fn) => {
            if (!windowListeners.has(type)) windowListeners.set(type, []);
            windowListeners.get(type).push(fn);
        },
    };
    sandbox.globalThis = sandbox;
    vm.createContext(sandbox);
    // No sandbox.frecency: exactly the parse-time state.
    vm.runInContext(script, sandbox);
    return {
        byId, card, sandbox, intervals,
        resize: () => resizeCallback && resizeCallback(),
        fireWindow: (type, event = {}) => {
            for (const fn of windowListeners.get(type) || []) fn(event);
        },
        advance: ms => {
            now += ms;
            for (;;) {
                const due = timers.filter(t => t.due <= now)
                    .sort((a, b) => a.due - b.due)[0];
                if (!due) break;
                timers.splice(timers.indexOf(due), 1);
                due.fn();
            }
        },
        now: () => now,
    };
}

const flush = async () => { for (let i = 0; i < 5; i++) await Promise.resolve(); };
const labels = w => {
    const out = [];
    const walk = node => {
        if (node.tagName === "button" && node.children[1] &&
            node !== w.byId.gesture) {
            out.push(node.children[1].textContent);
        }
        for (const child of node.children || []) walk(child);
    };
    walk(w.byId.apps);
    return out;
};
const filterLabel = w => w.byId.gesture.children[1].textContent;
// The grouped flow as tokens: "|Category" before the
// first tile of each cluster (overlay marker, no slot),
// the label for each tile, in strict grid order.
const flow = w => w.byId.apps.children
    .filter(node => node !== w.byId.gesture)
    .flatMap(node =>
        node.className === "cluster-start"
            ? ["|" + node.dataset.category,
                node.children[1].textContent]
            : [node.children[1].textContent]);

function mockBridge(items) {
    const calls = [];
    return {
        calls,
        command: (type, fields) => {
            calls.push({type, fields});
            if (type === "dataProjection") {
                return Promise.resolve({state: "available", items});
            }
            if (type === "appIcon" && fields.components) {
                const icons = {};
                for (const component of fields.components) {
                    icons[component] = {
                        pngBase64: "UklGRg==",
                        mimeType: "image/webp",
                    };
                }
                return Promise.resolve({icons});
            }
            if (type === "appIcon") return Promise.resolve({pngBase64: "iVBORw0KGgo="});
            return Promise.resolve({declared: true});
        },
    };
}

const ITEMS = [
    {label: "Google Maps", component: "com.google.maps/.Main", category: "Travel"},
    {label: "Gmail", component: "com.google.gm/.Main", category: "Productivity"},
    {label: "Calendar", component: "com.cal/.Main", category: "Productivity"},
    {label: "Camera", component: "com.cam/.Main", category: "Media", dock: true},
];

// --- Init without the bridge: no throw, loading visible,
//     interval registered, resize re-renders before items.
{
    const w = loadWidget();
    assert.equal(w.intervals.length, 1, "retry interval registered at init");
    assert.equal(w.byId.empty.hidden, false, "loading panel visible");
    assert.match(w.byId["empty-title"].textContent, /Loading/);
    assert.equal(w.byId.apps.hidden, true, "grid hidden while loading");
    w.card.clientWidth = 360;
    w.resize();
    assert.match(w.byId["empty-title"].textContent, /Loading/,
        "resize before items re-renders the loading state");
    await flush();
    assert.match(w.byId["empty-title"].textContent, /Loading/,
        "not-ready refresh stays in loading, not error");
}

// --- Bridge arrives: frecency-ready loads and renders the
//     grid with visible label + initial fallback (empty
//     icon payload must not blank the tile).
async function loadedWidget() {
    const w = loadWidget();
    w.sandbox.frecency = mockBridge(ITEMS);
    w.fireWindow("frecency-ready");
    await flush();
    return w;
}
{
    const w = await loadedWidget();
    assert.equal(w.byId.apps.hidden, false, "grid visible after load");
    assert.equal(w.byId.empty.hidden, true, "panel hidden after load");
    assert.equal(labels(w).length, 3, "dock app hidden in unfiltered view");
    const first = w.byId.apps.children[0];
    assert.equal(first.children[0].tagName, "img", "real icon replaces the letter tile");
    assert.match(first.children[0].src, /^data:image\/webp;base64,/, "icon is a WebP data URI");
    const iconCalls = w.sandbox.frecency.calls
        .filter(c => c.type === "appIcon");
    assert.equal(iconCalls.length, 1,
        "visible icons fetched in one batch round trip");
    assert.ok(Array.isArray(iconCalls[0].fields.components),
        "batch request carries components");
    assert.equal(iconCalls[0].fields.format, "webp");
    assert.equal(first.children[1].textContent, "Google Maps", "label visible");
    assert.match(w.byId.apps.style.gridTemplateColumns, /repeat\(4,/,
        "four columns at full width");
    // Cached-icon re-render: icons must still swap in even
    // though the tile is detached when showIcon runs (the
    // 0.73 all-letter-tiles screenshot).
    w.fireWindow("frecency-visibility", {detail: {visible: true}});
    await flush();
    assert.equal(w.byId.apps.children[0].children[0].tagName, "img",
        "cached icon still replaces the letter tile on re-render");
    const types = w.sandbox.frecency.calls.map(c => c.type);
    assert.ok(types.includes("dataProjection"), "projection fetched");
    assert.ok(types.includes("gestureRegion"), "gesture region declared");
}

// --- Tall cell: one most-used grid, frecency first, with
//     weak category grouping — divider chips inline in the
//     flow, no separate sections or collapsed index, whole
//     pool in the one scrolling grid.
async function tallWidget(items) {
    const w = loadWidget();
    w.card.clientHeight = 900;
    w.sandbox.frecency = mockBridge(items);
    w.fireWindow("frecency-ready");
    await flush();
    return w;
}
{
    const many = Array.from({length: 60}, (_, i) => ({
        label: "App " + i, component: "com.example.a" + i + "/.Main",
        category: i % 2 ? "Odd" : "Even",
    }));
    const w = await tallWidget(many);
    assert.equal(w.byId.apps.classList.contains("grouped"), true,
        "tall cell weakly categorizes");
    assert.equal(w.byId.apps.classList.contains("fit"), true,
        "top-N fits one page");
    // 900px cell, two-line labels reserved (D29-5) plus
    // the D30-3 cluster chip band: 7 rows x 4 cols - 1
    // Filter tile = top 27 by frecency, categorized; the
    // rest is reachable by filtering, not a scroll.
    assert.equal(labels(w).length, 27,
        "condensed to the top-N that fits the page");
    assert.equal(w.byId.apps.children.length, 28,
        "27 app tiles plus the Filter tile");
    assert.equal(w.byId.apps.children.at(-1), w.byId.gesture,
        "Filter is the last grid tile");
    assert.equal(filterLabel(w), "Filter");
    assert.match(w.byId.apps.style.gridTemplateColumns, /repeat\(4,/,
        "strict four-column grid");
    assert.match(w.byId.apps.style.gridTemplateRows, /repeat\(7,/,
        "strict rows fill the page");
    // One cluster per category: Even (best member App 0)
    // first with all its top-N members in frecency order,
    // then Odd. No category repeats down the page.
    assert.deepEqual(flow(w).slice(0, 9),
        ["|Even", "App 0", "App 2", "App 4", "App 6", "App 8",
            "App 10", "App 12", "App 14"],
        "single Even cluster, frecency order inside");
    const dividers = flow(w).filter(token => token.startsWith("|"));
    assert.deepEqual(dividers, ["|Even", "|Odd"],
        "exactly one divider per category");
    assert.equal(w.byId.apps.children
        .some(c => c.className === "category-row"), false,
        "no collapsed category index");
    const projection = w.sandbox.frecency.calls
        .find(c => c.type === "dataProjection");
    assert.equal(projection.fields.limit, 512, "requests whole pool");
}

// --- Grouping mechanics: one cluster per category
//     (ungrouped under its own), clusters ordered by best
//     member, frecency order inside each cluster.
{
    const mix = [
        ["Travel One", "Travel"], ["Work One", "Work"],
        ["Travel Two", "Travel"], ["Loose One", null],
        ["Work Two", "Work"], ["Travel Three", "Travel"],
        ["Loose Two", null],
    ].map(([label, category], i) => ({
        label, category, component: "com.example.m" + i + "/.Main",
    }));
    const w = await tallWidget(mix);
    assert.deepEqual(flow(w),
        ["|Travel", "Travel One", "Travel Two", "Travel Three",
            "|Work", "Work One", "Work Two",
            "|Ungrouped", "Loose One", "Loose Two"],
        "stable local clusters, every run labelled");
}
{
    // Alpha Two sits behind twelve singleton categories:
    // single-cluster grouping pulls it into the one Alpha
    // cluster at the top (best member Alpha One), instead
    // of a second Alpha divider where it lands.
    const far = [
        {label: "Alpha One", category: "Alpha",
            component: "com.example.alpha1/.Main"},
        ...Array.from({length: 12}, (_, i) => ({
            label: "Solo " + i, category: "Cat " + i,
            component: "com.example.solo" + i + "/.Main",
        })),
        {label: "Alpha Two", category: "Alpha",
            component: "com.example.alpha2/.Main"},
    ];
    const w = await tallWidget(far);
    assert.deepEqual(labels(w).slice(0, 2),
        ["Alpha One", "Alpha Two"],
        "far member joins the single Alpha cluster");
    assert.deepEqual(flow(w).filter(token => token === "|Alpha"),
        ["|Alpha"], "exactly one Alpha divider");
    assert.deepEqual(labels(w).slice(2),
        far.slice(1, 13).map(item => item.label),
        "singleton clusters keep frecency order after Alpha");
}

// Filter-list helpers (0.94.0 linear scrub). The pad rect
// is 716x480 and the hold point is the Filter button
// centre (670,34) top-right; vertical displacement from
// there steps through the left-side list rows top to
// bottom, horizontal movement is ignored. Client
// coordinates equal pad coordinates (left/top 0).
const CENTRE = {x: 670, y: 34};
function slide(dy, x = CENTRE.x) {
    return {x, y: CENTRE.y + dy};
}
// ITEMS categories: Media, Productivity, Travel — every
// category earns a row, alphabetical top to bottom. From
// no held filter, row i selects at dy = 27 + 30*i (20px
// dead zone + 7px hysteresis, then 30px per row).
const ROW = {Media: 27, Prod: 57, Travel: 87};
function pointer(w, type, x, y) {
    w.byId.gesture.dispatch(type, {
        pointerId: 1, clientX: x, clientY: y,
        preventDefault() {},
    });
}
const down = w => pointer(w, "pointerdown", 670, 34);
const moveTo = (w, point) => pointer(w, "pointermove", point.x, point.y);
const up = (w, point) => pointer(w, "pointerup", point.x, point.y);

// --- Plain hold selects nothing and changes nothing.
{
    const w = await loadedWidget();
    down(w);
    up(w, {x: 670, y: 34});
    assert.equal(labels(w).length, 3, "plain hold keeps the unfiltered grid");
    assert.equal(filterLabel(w), "Filter", "no filter after a plain hold");
}

// --- Sliding down the list semantic-pre-filters the whole
//     pool: toward Gmail = Productivity or G-initial, in
//     frecency order; release keeps it; dock apps appear
//     while filtering; the chip clears it.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, slide(ROW.Prod));
    assert.deepEqual(labels(w),
        ["Google Maps", "Gmail", "Calendar"],
        "like Gmail: G-initial plus Productivity, frecency order");
    moveTo(w, slide(ROW.Media));
    assert.deepEqual(labels(w), ["Calendar", "Camera"],
        "like Camera: Media plus C-initial, dock app included");
    up(w, slide(ROW.Media));
    assert.deepEqual(labels(w), ["Calendar", "Camera"], "release keeps filter");
    assert.match(filterLabel(w), /^Camera \u00d7/,
        "Filter tile names the held filter and its clear");
    // The scrub's trailing click must not clear what it
    // just kept; a separate tap on the Filter tile does.
    w.byId.gesture.dispatch("click");
    assert.deepEqual(labels(w), ["Calendar", "Camera"],
        "trailing click after scrub keeps the filter");
    down(w);
    up(w, CENTRE);
    w.byId.gesture.dispatch("click");
    assert.equal(labels(w).length, 3, "tap clears back to unfiltered");
    assert.equal(filterLabel(w), "Filter");
}

// --- Returning to the centre clears the selection before
//     release; sliding up from no filter selects nothing
//     (clamp above the first row, never wrap to the last).
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, slide(ROW.Prod));
    assert.equal(labels(w).length, 3, "like-Gmail narrows the pool");
    moveTo(w, CENTRE);
    assert.equal(labels(w).length, 3, "centre clears the selection");
    moveTo(w, slide(-100));
    assert.equal(labels(w).length, 3, "up from centre selects no row");
    up(w, slide(-100));
    assert.equal(filterLabel(w), "Filter", "no filter kept");
}

// --- Linear scrub (0.94.0): displacement steps rows with
//     hysteresis, horizontal movement is ignored, ends
//     clamp, and the selected row is marked. The old fan
//     mapping would pick different rows for these points:
//     far-left at Media's dy was west/first by angle too,
//     but far-right at the same dy was south-east/last.
{
    const w = await loadedWidget();
    down(w);
    const chips = () => w.byId.letters.children
        .filter(c => c.className.includes("group-chip"));
    const selected = () => chips()
        .findIndex(c => c.dataset.selected === "true");
    moveTo(w, slide(26));
    assert.equal(selected(), -1, "dead zone + hysteresis: no row yet");
    moveTo(w, slide(27, 120));
    assert.equal(selected(), 0, "27px down selects first row, x ignored");
    // CF1 review fix: rows are listbox options and
    // aria-selected follows the scrub selection, so
    // TalkBack can speak the row label + state.
    assert.equal(w.byId.letters.role, "listbox",
        "filter list is a listbox");
    assert.ok(chips().every(c => c.role === "option"),
        "every row is an option");
    assert.equal(chips()[0]["aria-selected"], "true",
        "selected row aria-selected");
    assert.equal(chips()[1]["aria-selected"], "false",
        "unselected row not aria-selected");
    moveTo(w, slide(56, 700));
    assert.equal(selected(), 0, "56px still first row (next at 57)");
    moveTo(w, slide(57));
    assert.equal(selected(), 1, "57px selects second row");
    moveTo(w, slide(50));
    assert.equal(selected(), 1, "hysteresis holds second row at 50px");
    moveTo(w, slide(42));
    assert.equal(selected(), 0, "42px crosses back to first row");
    moveTo(w, slide(1000));
    assert.equal(selected(), 2, "far down clamps at last row, no wrap");
    assert.deepEqual(labels(w), ["Google Maps", "Gmail"],
        "last row live-narrows while scrubbing");
    up(w, slide(1000));
    assert.match(filterLabel(w), /^Google Maps/,
        "release keeps the clamped last row");
}

// --- Re-entering with a filter held anchors scrubbing at
//     that row: one step up is the previous row, a plain
//     hold keeps it, centre after an excursion clears it.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, slide(ROW.Travel));
    up(w, slide(ROW.Travel));
    down(w);
    up(w, CENTRE);
    assert.match(filterLabel(w), /^Google Maps/,
        "plain hold keeps the held filter");
    down(w);
    moveTo(w, slide(-27));
    assert.deepEqual(labels(w),
        ["Google Maps", "Gmail", "Calendar"],
        "one step up from Travel is Productivity");
    moveTo(w, CENTRE);
    assert.equal(labels(w).length, 3, "centre clears after excursion");
    moveTo(w, slide(27));
    assert.deepEqual(labels(w), ["Calendar", "Camera"],
        "sliding down again restarts from the first row");
    up(w, slide(27));
}

// --- Cancel restores the filter from before the gesture.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, slide(ROW.Media));
    up(w, slide(ROW.Media));
    assert.deepEqual(labels(w), ["Calendar", "Camera"], "Media kept");
    down(w);
    // Anchored at Media: one 27px step down is Productivity.
    moveTo(w, slide(27));
    assert.deepEqual(labels(w),
        ["Google Maps", "Gmail", "Calendar"], "like-Gmail live");
    pointer(w, "pointercancel", 670, 34);
    assert.deepEqual(labels(w), ["Calendar", "Camera"],
        "cancel restores the previous filter");
}

// --- Swipe filter in a tall cell refills dividers over
//     the pre-filtered set, dock apps included.
{
    const w = await tallWidget(ITEMS);
    assert.deepEqual(flow(w),
        ["|Travel", "Google Maps",
            "|Productivity", "Gmail", "Calendar"],
        "tall unfiltered flow hides the dock app");
    down(w);
    moveTo(w, slide(ROW.Media));
    assert.deepEqual(flow(w),
        ["|Productivity", "Calendar", "|Media", "Camera"],
        "swipe filter regroups with refilled dividers");
    up(w, slide(ROW.Media));
    w.byId.gesture.dispatch("click"); // trailing, suppressed
    down(w);
    up(w, CENTRE);
    w.byId.gesture.dispatch("click"); // tap clears
    assert.deepEqual(flow(w),
        ["|Travel", "Google Maps",
            "|Productivity", "Gmail", "Calendar"],
        "clearing restores the unfiltered grouping");
}

// --- Every category earns a row (0.83.0): twelve
//     categories incl. low-usage Finance/Security, chips
//     are compact icon+category, and 1Password (digit
//     initial) is reachable by swiping to its category —
//     the 0.82 seven-sector cap made it unreachable.
{
    const cats = ["AI", "Dev", "Finance", "Health", "Home",
        "Media", "Productivity", "Security", "Shopping",
        "Social", "System", "Travel"];
    const pool = [];
    // Social dominates usage; Finance/Security are last.
    for (let i = 0; i < 20; i++) pool.push({
        label: "Social " + i, category: "Social",
        component: "com.example.s" + i + "/.Main"});
    for (const cat of cats.filter(c => c !== "Social")) {
        pool.push({label: cat + " App", category: cat,
            component: "com.example." + cat.toLowerCase() + "/.Main"});
    }
    pool.push({label: "1Password", category: "Security",
        component: "com.onepassword.android/.Main"});
    pool.push({label: "Progressive", category: "Finance",
        component: "com.example.prog/.Main"});
    const w = await tallWidget(pool);
    down(w);
    const chips = w.byId.letters.children
        .filter(c => c.className.includes("group-chip"));
    assert.deepEqual(
        chips.map(c => c.children[0].textContent), cats,
        "one compact chip per category, alphabetical");
    assert.equal(chips[0].children.length, 2,
        "chip is category name + preview row only");
    assert.equal(chips[0].children[1].className, "chip-preview",
        "preview row follows the name");
    // Rows stack down the left side, clear of the thumb,
    // evenly spaced, no overlap, labels untruncated rows.
    const tops = chips.map(c => parseFloat(c.style.top));
    assert.ok(chips.every(c => c.style.left === "8px"),
        "sector rows hug the start edge, clear of the thumb");
    assert.ok(tops.every((t, i) => i === 0 || t - tops[i - 1] >= 34),
        "rows do not overlap");
    // Representative icons: batch cache holds WebP data
    // URIs; chips must not re-prefix them as PNG base64
    // (that rendered broken images in 0.89).
    await flush();
    const chipIcon = chips[0].children[1].children[0];
    assert.equal(chipIcon.tagName, "img", "preview icon loaded");
    assert.equal(chipIcon.width, 18, "preview icon is 18px");
    assert.match(chipIcon.src, /^data:image\/webp;base64,/,
        "chip icon src is the cached WebP URI, not double-prefixed");
    // Security is row 8 of 12 (index 7): dy = 27 + 30*7.
    moveTo(w, slide(237));
    assert.ok(labels(w).includes("1Password"),
        "1Password reachable via the Security row");
    assert.ok(labels(w).includes("Security App"),
        "category members included");
    up(w, slide(237));
    assert.match(filterLabel(w), /^Security App/,
        "Filter tile names the representative");
}

// --- Category-less apps get an Ungrouped row, so
//     coverage is total even with no categories at all.
{
    const pool = [
        {label: "Zebra", category: null,
            component: "com.example.z/.Main"},
        {label: "Yak", category: null,
            component: "com.example.y/.Main"},
    ];
    const w = await tallWidget(pool);
    down(w);
    const chips = w.byId.letters.children
        .filter(c => c.className.includes("group-chip"))
        .map(c => c.children[0].textContent);
    assert.deepEqual(chips, ["Ungrouped"], "ungrouped row");
    moveTo(w, slide(27));
    assert.deepEqual(labels(w), ["Zebra", "Yak"],
        "ungrouped row filters to category-less apps");
    up(w, slide(27));
}

// --- Gesture-filtered grid packs denser than the
//     unfiltered page (0.83.0): six columns, smaller
//     icons, larger top-N — the swipe is a pre-filter,
//     not typing, so the page cap can rise.
{
    const pool = Array.from({length: 120}, (_, i) => ({
        label: "App " + i, category: "All",
        component: "com.example.a" + i + "/.Main",
    }));
    const w = await tallWidget(pool);
    const unfiltered = labels(w).length;
    down(w);
    moveTo(w, slide(27));
    assert.ok(labels(w).length > unfiltered,
        "filtered top-N larger than unfiltered page");
    assert.match(w.byId.apps.style.gridTemplateColumns,
        /repeat\(6,/, "six columns while gesture-filtered");
    assert.equal(w.card.style["--icon"], "36px",
        "smaller icons while gesture-filtered");
    up(w, slide(27));
}

// --- Semantic pre-filter, not post-filter: a category
//     member ranked below the unfiltered page cut appears
//     when swiping toward its representative, because the
//     whole pool is filtered before top-N is picked.
{
    const pool = [
        {label: "WhatsApp", category: "Social",
            component: "com.example.wa/.Main"},
        ...Array.from({length: 50}, (_, i) => ({
            label: "Filler " + i, category: "Filler",
            component: "com.example.f" + i + "/.Main",
        })),
        {label: "Messenger", category: "Social",
            component: "com.example.msg/.Main"},
        {label: "WeChat", category: "Social",
            component: "com.example.wc/.Main"},
    ];
    const w = await tallWidget(pool);
    assert.equal(labels(w).includes("Messenger"), false,
        "below the unfiltered top-N cut");
    down(w);
    // Rows alphabetical by category: Filler first,
    // Social second (dy 57 from no held filter).
    moveTo(w, slide(57));
    assert.deepEqual(labels(w), ["WhatsApp", "Messenger", "WeChat"],
        "like WhatsApp pre-filters pool, frecency order");
    assert.deepEqual(flow(w),
        ["|Social", "WhatsApp", "Messenger", "WeChat"],
        "top-N of the filtered set, categorized");
    up(w, slide(57));
    assert.match(filterLabel(w), /^WhatsApp/,
        "Filter tile names the representative");
}

// --- Unified options (0.75.0): columns/iconSizeDp override
//     the fit, showLabels=false is icon-only and denser, a
//     tall grouped cell defaults to the smaller 44px icon,
//     and invalid option values sanitize back to auto.
{
    // Flat default stays 56px / four columns.
    const w = await loadedWidget();
    assert.equal(w.card.style["--icon"], "56px", "flat default icon 56");
}
{
    const many = Array.from({length: 60}, (_, i) => ({
        label: "App " + i, component: "com.example.a" + i + "/.Main",
        category: i % 2 ? "Odd" : "Even",
    }));
    const w = loadWidget();
    w.card.clientHeight = 900;
    w.sandbox.frecency = mockBridge(many);
    w.fireWindow("frecency-ready");
    await flush();
    assert.equal(w.byId.apps.classList.contains("grouped"), true);
    assert.equal(w.card.style["--icon"], "44px",
        "tall default icon is the condensed 44");
}
{
    const w = loadWidget({columns: 6, iconSizeDp: 32});
    w.sandbox.frecency = mockBridge(ITEMS);
    w.fireWindow("frecency-ready");
    await flush();
    assert.match(w.byId.apps.style.gridTemplateColumns, /repeat\(6,/,
        "options.columns overrides fit columns");
    assert.equal(w.card.style["--icon"], "32px",
        "options.iconSizeDp overrides icon size");
    await flush(); await flush();
    assert.equal(w.byId.apps.children[0].children[0].width, 32,
        "tile icon element sized from options");
    assert.equal(labels(w).length, 3, "labels still shown by default");
}
{
    const many = Array.from({length: 40}, (_, i) => ({
        label: "App " + i, component: "com.example.a" + i + "/.Main",
        category: null,
    }));
    const labelled = loadWidget();
    labelled.card.clientHeight = 300;
    labelled.sandbox.frecency = mockBridge(many);
    labelled.fireWindow("frecency-ready");
    await flush();
    const bare = loadWidget({showLabels: false});
    bare.card.clientHeight = 300;
    bare.sandbox.frecency = mockBridge(many);
    bare.fireWindow("frecency-ready");
    await flush();
    assert.ok(bare.byId.apps.children.length >
        labelled.byId.apps.children.length,
        "showLabels=false packs more rows");
    const tile = bare.byId.apps.children[0];
    assert.equal(tile.children.length, 1, "icon-only tile has no label span");
    assert.match(tile["aria-label"], /^Open App /,
        "icon-only tile keeps its accessible name");
    assert.equal(bare.card.classList.contains("no-labels"), true,
        "no-labels class drives the denser CSS");
}
{
    const w = loadWidget({columns: 99, iconSizeDp: 10, showLabels: "no"});
    w.sandbox.frecency = mockBridge(ITEMS);
    w.fireWindow("frecency-ready");
    await flush();
    assert.match(w.byId.apps.style.gridTemplateColumns, /repeat\(4,/,
        "out-of-range columns sanitize to auto");
    assert.equal(w.card.style["--icon"], "56px",
        "out-of-range iconSizeDp sanitizes to auto");
    assert.equal(labels(w).length, 3,
        "non-boolean showLabels keeps labels");
}
{
    // A widgetManage options patch lands as a state change:
    // frecency-state re-renders with the new density.
    const w = loadWidget({});
    w.sandbox.frecency = mockBridge(ITEMS);
    w.fireWindow("frecency-ready");
    await flush();
    assert.match(w.byId.apps.style.gridTemplateColumns, /repeat\(4,/);
    w.sandbox.selfWidget.state.options = {columns: 2, iconSizeDp: 40};
    w.fireWindow("frecency-state");
    assert.match(w.byId.apps.style.gridTemplateColumns, /repeat\(2,/,
        "state options patch re-renders columns");
    assert.equal(w.card.style["--icon"], "40px",
        "state options patch re-renders icon size");
}

// --- Load error surfaces plain reason + code and a
//     tap-to-retry (0.76.0: the 0.75 schema rejection hid
//     behind "Couldn't load just now / It'll retry on its
//     own" for a whole release).
{
    const w = loadWidget();
    let fail = true;
    w.sandbox.frecency = {
        calls: [],
        command: (type, fields) => {
            if (type === "dataProjection" && fail) {
                const error = new Error("limit above maximum");
                error.code = "validation_failed";
                return Promise.reject(error);
            }
            if (type === "dataProjection") {
                return Promise.resolve({state: "available", items: ITEMS});
            }
            if (type === "appIcon" && fields.components) {
                const icons = {};
                for (const component of fields.components) {
                    icons[component] = {
                        pngBase64: "UklGRg==",
                        mimeType: "image/webp",
                    };
                }
                return Promise.resolve({icons});
            }
            if (type === "appIcon") {
                return Promise.resolve({pngBase64: "iVBORw0KGgo="});
            }
            return Promise.resolve({declared: true});
        },
    };
    w.fireWindow("frecency-ready");
    await flush();
    assert.match(w.byId["empty-title"].textContent, /Couldn't load/);
    assert.match(w.byId["empty-hint"].textContent,
        /rejected the widget's request/,
        "plain reason shown");
    assert.match(w.byId["empty-hint"].textContent, /validation_failed/,
        "machine code shown");
    assert.equal(w.byId.retry.hidden, false, "retry button visible");
    fail = false;
    w.byId.retry.dispatch("click");
    await flush();
    assert.equal(w.byId.apps.hidden, false, "tap-to-retry loads the grid");
    assert.equal(labels(w).length, 3, "grid populated after retry");
}

// --- P2.2: app-cell long-press (350ms) calls
//     window.frecency.openAppMenu with the cell rect;
//     movement past slop cancels; trailing click suppressed.
{
    const w = await loadedWidget();
    const menuCalls = [];
    w.sandbox.frecency.openAppMenu = payload => {
        menuCalls.push(payload);
        return true;
    };
    const tile = w.byId.apps.children[0];
    tile.rect = {left: 10, top: 20, right: 110, bottom: 120, width: 100, height: 100};
    assert.equal(tile.dataset.frecencyPackage, "com.google.maps");
    tile.dispatch("pointerdown", {clientX: 50, clientY: 60});
    w.advance(349);
    assert.equal(menuCalls.length, 0, "no menu before 350ms");
    w.advance(1);
    assert.equal(menuCalls.length, 1, "menu fires at 350ms");
    assert.equal(menuCalls[0].packageName, "com.google.maps");
    assert.equal(menuCalls[0].componentName, "com.google.maps/.Main");
    assert.equal(JSON.stringify(menuCalls[0].rect),
        JSON.stringify({left: 10, top: 20, right: 110, bottom: 120}));
    const launchesBefore = w.sandbox.frecency.calls
        .filter(c => c.type === "appAction").length;
    tile.dispatch("click");
    await flush();
    assert.equal(
        w.sandbox.frecency.calls.filter(c => c.type === "appAction").length,
        launchesBefore, "trailing click after menu press does not launch");
    // Movement cancels the pending menu press.
    tile.dispatch("pointerdown", {clientX: 50, clientY: 60});
    tile.dispatch("pointermove", {clientX: 90, clientY: 60});
    w.advance(400);
    assert.equal(menuCalls.length, 1, "movement past slop cancels menu");
    // Early release cancels too.
    tile.dispatch("pointerdown", {clientX: 50, clientY: 60});
    w.advance(100);
    tile.dispatch("pointerup", {clientX: 50, clientY: 60});
    w.advance(400);
    assert.equal(menuCalls.length, 1, "early release cancels menu");
}

// --- Home return clears the swipe filter; package
//     change refreshes the pool preserving the filter.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, slide(ROW.Media));
    up(w, slide(ROW.Media));
    assert.deepEqual(labels(w), ["Calendar", "Camera"]);
    const projectionsBefore = w.sandbox.frecency.calls
        .filter(c => c.type === "dataProjection").length;
    const iconReads = () => w.sandbox.frecency.calls
        .filter(c => c.type === "appIcon").length;
    const iconReadsBefore = iconReads();
    w.fireWindow("frecency-package-change");
    await flush();
    assert.ok(w.sandbox.frecency.calls
        .filter(c => c.type === "dataProjection").length >
        projectionsBefore,
        "package change re-reads the pool immediately");
    assert.ok(iconReads() > iconReadsBefore,
        "package change (update or pause) re-reads icons");
    assert.deepEqual(labels(w), ["Calendar", "Camera"],
        "package change preserves the filter");
    w.fireWindow("frecency-home-return");
    await flush();
    assert.equal(labels(w).length, 3,
        "home return restores the unfiltered grid");
    assert.equal(filterLabel(w), "Filter");
}

// --- CF1: category row preview is up to four tiny member
//     icons in frecency (pool) order under the name;
//     hidden/archived apps are never previewed or counted,
//     even at the top of the pool; TalkBack label names
//     category, member count and first preview apps.
{
    const pool = [
        {label: "Secret Bank", category: "Finance", hidden: true,
            component: "com.example.secret/.Main"},
        {label: "Old Bank", category: "Finance", archived: true,
            component: "com.example.old/.Main"},
        ...["Bank", "Cards", "Tax", "Loans", "Stocks"].map(
            (label, i) => ({label, category: "Finance",
                component: "com.example.fin" + i + "/.Main"})),
        {label: "Maps", category: "Travel",
            component: "com.example.maps/.Main"},
    ];
    const w = await tallWidget(pool);
    down(w);
    await flush();
    const chips = w.byId.letters.children
        .filter(c => c.className.includes("group-chip"));
    assert.deepEqual(chips.map(c => c.children[0].textContent),
        ["Finance", "Travel"], "rows alphabetical, name first");
    const finance = chips[0];
    assert.equal(finance.style.left, "8px",
        "row start-aligned, clear of the thumb");
    const preview = finance.children[1];
    assert.equal(preview.children.length, 4,
        "preview capped at four icons");
    assert.ok(preview.children.every(
        icon => icon.tagName === "img" && icon.width === 18),
        "preview icons are 18px images");
    assert.equal(finance.role, "option",
        "row carries a name-bearing role for TalkBack");
    assert.equal(finance["aria-selected"], "false",
        "row starts unselected");
    assert.equal(finance["aria-label"],
        "Finance, 5 apps, including Bank, Cards, Tax",
        "TalkBack label: category, count, first members");
    assert.equal(chips[1]["aria-label"],
        "Travel, 1 app, including Maps",
        "TalkBack singular");
    up(w, CENTRE);
}

// --- D29-5 label geometry: labelBlockHeight follows the
//     font scale, and total row height never exceeds the
//     available height for card heights 80-700 at the
//     scales owners actually pick. Below 150 the
//     terminal shed (icon, then labels) is what keeps
//     the one remaining row inside the card.
{
    const match = script.match(
        /function labelBlockHeight\(fontScale, lines\) \{[^}]*\}/);
    assert.ok(match, "labelBlockHeight is a pure function");
    const labelBlockHeight = eval("(" + match[0] + ")");
    assert.equal(labelBlockHeight(1.0, 1), 24);
    assert.equal(labelBlockHeight(1.0, 2), 39);
    assert.equal(labelBlockHeight(1.15, 1), 27);
    assert.equal(labelBlockHeight(1.3, 1), 29);
    assert.equal(labelBlockHeight(1.3, 2), 49);
    assert.equal(labelBlockHeight(1.5, 1), 32);
    assert.equal(labelBlockHeight(2.0, 2), 69);
}
for (const fontScale of [1.0, 1.3, 2.0]) {
    const many = Array.from({length: 120}, (_, i) => ({
        label: "App " + i, component: "com.example.a" + i + "/.Main",
        category: "All",
    }));
    const w = loadWidget(undefined, fontScale);
    w.sandbox.frecency = mockBridge(many);
    w.fireWindow("frecency-ready");
    await flush();
    for (let height = 80; height <= 700; height += 10) {
        w.card.clientHeight = height;
        w.fireWindow("frecency-state");
        const rowsMatch = w.byId.apps.style.gridTemplateRows
            .match(/repeat\((\d+),minmax\(calc\(var\(--icon\) \+ (\d+)px\)/);
        assert.ok(rowsMatch, "rows template at height " + height);
        const rows = Number(rowsMatch[1]);
        // D30-3: gridTemplateRows reserves label block
        // plus the grouped cluster chip band.
        const clusterTop = height >= 430
            ? Math.ceil(13 * Math.min(fontScale, 1.35)) + 3 : 0;
        const labelBlock = Number(rowsMatch[2]) - clusterTop;
        assert.equal(w.card.style["--cluster-top"],
            clusterTop + "px",
            "cluster reserve at height " + height);
        const icon = Number(w.card.style["--icon"].replace("px", ""));
        const pad = height < 180 ? 24 : 32;
        const available = height - pad;
        const total = rows * (icon + labelBlock + clusterTop) +
            (rows - 1) * 14;
        assert.ok(total <= available,
            "fontScale " + fontScale + " height " + height +
            ": rows total " + total + " <= available " + available);
        // Label block is always a whole number of lines
        // at this scale; two lines once the cell is tall
        // enough that shedding is not in play.
        const oneLine = 9 + Math.ceil(12 * fontScale * 1.25);
        const twoLines = 9 + 2 * Math.ceil(12 * fontScale * 1.25);
        assert.ok(labelBlock === oneLine ||
            labelBlock === twoLines,
            "whole-line label block at height " + height);
        if (height >= 350) {
            assert.equal(labelBlock, twoLines,
                "two-line label block at height " + height);
        }
        assert.equal(w.byId.apps.children.at(-1), w.byId.gesture,
            "Filter tile last at height " + height);
        assert.ok(labels(w).length <= rows * 4 - 1,
            "capacity reserves the Filter tile");
    }
}

// An explicit oversized icon in a short card at a large
// font still fits one labelled row: the terminal shed
// shrinks the icon rather than clipping the label.
{
    const many = Array.from({length: 40}, (_, i) => ({
        label: "App " + i, component: "com.example.a" + i + "/.Main",
        category: "All",
    }));
    const w = loadWidget({iconSizeDp: 96}, 2.0);
    w.card.clientHeight = 150;
    w.sandbox.frecency = mockBridge(many);
    w.fireWindow("frecency-ready");
    await flush();
    const icon = Number(w.card.style["--icon"].replace("px", ""));
    const rowsMatch = w.byId.apps.style.gridTemplateRows
        .match(/repeat\((\d+),minmax\(calc\(var\(--icon\) \+ (\d+)px\)/);
    assert.ok(rowsMatch, "rows template for explicit icon");
    const total = Number(rowsMatch[1]) *
        (icon + Number(rowsMatch[2])) +
        (Number(rowsMatch[1]) - 1) * 14;
    assert.ok(total <= 150 - 24,
        "explicit icon row total " + total + " fits the card");
    assert.ok(labels(w).length > 0, "labels survive the shed");
}

// --- D30-3 geometry: 360x520 grouped cell, 4 columns.
// PRODUCTIVITY (3 tiles from column 0) gets a chip wide
// enough for 12 chars at 9px/.04em (~68px + padding)
// with no ellipsis; a cluster starting in the last
// column and a single-tile long category keep one
// column and may ellipsis (stated, not overflow).
{
    const items = [
        ...["P1", "P2", "P3"].map((label, i) => ({
            label, category: "Productivity",
            component: "com.example.p" + i + "/.Main"})),
        ...["C1", "C2"].map((label, i) => ({
            label, category: "Communication",
            component: "com.example.c" + i + "/.Main"})),
        {label: "E1", category: "Entertainment",
            component: "com.example.e0/.Main"},
    ];
    const w = loadWidget();
    w.card.clientWidth = 360;
    w.card.clientHeight = 520;
    w.sandbox.frecency = mockBridge(items);
    w.fireWindow("frecency-ready");
    await flush();
    assert.equal(w.card.style["--cluster-top"], "16px");
    // icon 44 + label 39 + cluster 16 in the row track.
    assert.match(w.byId.apps.style.gridTemplateRows,
        /repeat\(4,minmax\(calc\(var\(--icon\) \+ 55px\)/);
    const starts = w.byId.apps.children
        .filter(n => n.className === "cluster-start");
    assert.deepEqual(starts.map(n => n.dataset.category),
        ["Productivity", "Communication", "Entertainment"]);
    const chip = n => Number(
        n.style["--chip-max-px"].replace("px", ""));
    // colWidth = (360-32-6-24)/4 = 74.5; span 3 chip:
    assert.equal(chip(starts[0]), 235);
    assert.ok(chip(starts[0]) > 90,
        "PRODUCTIVITY fits without ellipsis");
    // Last-column start and single-tile cluster: one
    // column (74.5-4), never into the next cluster.
    assert.equal(chip(starts[1]), 70);
    assert.equal(chip(starts[2]), 70);
}
console.log("frecency-apps widget tests passed");
