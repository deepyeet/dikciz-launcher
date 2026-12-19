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
assert.match(css, /\.radial-centre\{/);
// Strict grid always: grouped is display:grid (never
// flex-wrap, which gave variable tiles per line), fit
// class hides overflow (top-N fits one page, no scroll),
// and dividers are overlay markers on cluster-start
// tiles (::before rail in the gap, ::after label chip),
// never layout elements consuming a slot.
assert.match(css, /\.app-grid\.grouped\{display:grid;/);
assert.doesNotMatch(css, /\.app-grid\.grouped\{display:flex/);
assert.match(css, /\.app-grid\.grouped\.fit\{overflow:hidden/);
assert.match(css, /button\.cluster-start::before\{[^}]*position:absolute;left:-5px/);
assert.match(css, /button\.cluster-start::after\{content:attr\(data-category\);position:absolute/);
assert.doesNotMatch(css, /\.category-divider\{/);
assert.doesNotMatch(script, /category-divider/);
// No separate category sections or collapsed index remain.
assert.doesNotMatch(css, /category-row|section-header|section-grid/);
assert.doesNotMatch(script, /category-row|expandedCategories|sectionsOf/);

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
    dispatch(type, event = {}) {
        for (const fn of this.listeners.get(type) || []) fn(event);
    }
    getBoundingClientRect() { return this.rect; }
    setPointerCapture() {}
}

function loadWidget(options) {
    const byId = {};
    for (const id of ["search", "clear", "gesture", "letter-pad", "letters",
        "gesture-query", "apps", "empty", "empty-title", "empty-hint",
        "retry", "status"]) {
        byId[id] = new El();
        byId[id]._root = true;
    }
    byId.apps.hidden = true;
    byId["letter-pad"].hidden = true;
    byId.clear.hidden = true;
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
        if (node.tagName === "button" && node.children[1]) {
            out.push(node.children[1].textContent);
        }
        for (const child of node.children || []) walk(child);
    };
    walk(w.byId.apps);
    return out;
};
// The grouped flow as tokens: "|Category" before the
// first tile of each cluster (overlay marker, no slot),
// the label for each tile, in strict grid order.
const flow = w => w.byId.apps.children.flatMap(node =>
    node.className === "cluster-start"
        ? ["|" + node.dataset.category, node.children[1].textContent]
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
    assert.match(first.children[0].src, /^data:image\/png;base64,/, "icon is a PNG data URI");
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
    // 900px cell: 11 rows x 4 cols = top 44 by frecency,
    // categorized; the rest is search-reachable, not a
    // several-pages-long scroll.
    assert.equal(labels(w).length, 44,
        "condensed to the top-N that fits the page");
    assert.equal(w.byId.apps.children.length, 44,
        "markers consume no slots: children are tiles only");
    assert.match(w.byId.apps.style.gridTemplateColumns, /repeat\(4,/,
        "strict four-column grid");
    assert.match(w.byId.apps.style.gridTemplateRows, /repeat\(11,/,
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

// --- Filtering a tall cell refills the dividers over the
//     filtered set: search narrows, clusters regroup, and
//     dividers for filtered-out categories disappear.
{
    const pool = [
        ["Alpha One", "Travel"], ["Beta One", "Work"],
        ["Alpha Two", "Travel"], ["Gamma One", "Media"],
        ["Beta Two", "Work"],
    ].map(([label, category], i) => ({
        label, category, component: "com.example.f" + i + "/.Main",
    }));
    const w = await tallWidget(pool);
    assert.deepEqual(flow(w),
        ["|Travel", "Alpha One", "Alpha Two",
            "|Work", "Beta One", "Beta Two",
            "|Media", "Gamma One"],
        "unfiltered grouped flow");
    w.byId.search.value = "two";
    w.byId.search.dispatch("input");
    assert.deepEqual(flow(w),
        ["|Travel", "Alpha Two", "|Work", "Beta Two"],
        "search refills dividers over the filtered set");
    w.byId.search.value = "";
    w.byId.search.dispatch("input");
    assert.equal(flow(w).filter(token => token === "|Media").length, 1,
        "clearing the search restores the full grouping");
}

// Radial group-filter helpers. The pad rect is 716x480 and
// the hold point is the Aa button centre (670,34), so the
// semicircle centre clamps to (566,120) in pad coordinates;
// client coordinates equal pad coordinates here (left/top 0).
const CENTRE = {x: 566, y: 120};
function direction(degrees, radius = 118) {
    const radians = degrees * Math.PI / 180;
    return {
        x: CENTRE.x + radius * Math.cos(radians),
        y: CENTRE.y + radius * Math.sin(radians),
    };
}
// ITEMS categories: Productivity x2 (representative Gmail,
// the most-used), Travel/Media singletons. One category
// sector (Productivity, west 135deg) plus one letter-fill
// sector (C, representative Calendar, east 45deg).
const SECTOR = {Prod: 135, C: 45};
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
    assert.equal(w.byId.search.value, "", "no query string is built");
    assert.equal(w.byId.clear.hidden, true, "no filter chip after a plain hold");
}

// --- One swipe direction semantic-pre-filters the whole
//     pool: toward Gmail = Productivity or G-initial, in
//     frecency order; release keeps it; dock apps appear
//     while filtering; the chip clears it.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, direction(SECTOR.Prod));
    assert.deepEqual(labels(w),
        ["Google Maps", "Gmail", "Calendar"],
        "like Gmail: G-initial plus Productivity, frecency order");
    moveTo(w, direction(SECTOR.C));
    assert.deepEqual(labels(w), ["Calendar", "Camera"],
        "C includes the dock app while filtering");
    up(w, direction(SECTOR.C));
    assert.deepEqual(labels(w), ["Calendar", "Camera"], "release keeps filter");
    assert.equal(w.byId.search.value, "", "filter is not a query string");
    assert.equal(w.byId.clear.hidden, false, "filter chip visible");
    assert.match(w.byId.clear.textContent, /^Calendar/, "chip names the representative app");
    w.byId.clear.dispatch("click");
    assert.equal(labels(w).length, 3, "chip clears back to unfiltered");
}

// --- Returning to the centre clears the selection before
//     release; north of the semicircle selects nothing.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, direction(SECTOR.Prod));
    assert.equal(labels(w).length, 3, "like-Gmail narrows the pool");
    moveTo(w, CENTRE);
    assert.equal(labels(w).length, 3, "centre clears the selection");
    moveTo(w, direction(-90));
    assert.equal(labels(w).length, 3, "north selects no sector");
    up(w, direction(-90));
    assert.equal(w.byId.clear.hidden, true, "no filter kept");
}

// --- Cancel restores the filter from before the gesture.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, direction(SECTOR.C));
    up(w, direction(SECTOR.C));
    assert.deepEqual(labels(w), ["Calendar", "Camera"], "C kept");
    down(w);
    moveTo(w, direction(SECTOR.Prod));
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
    moveTo(w, direction(SECTOR.C));
    assert.deepEqual(flow(w),
        ["|Productivity", "Calendar", "|Media", "Camera"],
        "swipe filter regroups with refilled dividers");
    up(w, direction(SECTOR.C));
    w.byId.clear.dispatch("click");
    assert.deepEqual(flow(w),
        ["|Travel", "Google Maps",
            "|Productivity", "Gmail", "Calendar"],
        "clearing restores the unfiltered grouping");
}

// --- No categories: letter neighborhoods anchored by
//     representative apps fill the seven sectors.
{
    const pool = [];
    const add = (letter, n) => {
        for (let i = 0; i < n; i++) pool.push({
            label: letter + "app" + i,
            component: "com.example." + letter.toLowerCase() + i + "/.Main",
            category: null,
        });
    };
    add("S", 5); add("C", 4); add("M", 4); add("G", 3);
    add("A", 3); add("P", 2); add("T", 2); add("Z", 1); add("Q", 1);
    const w = loadWidget();
    w.sandbox.frecency = mockBridge(pool);
    w.fireWindow("frecency-ready");
    await flush();
    down(w);
    const chips = w.byId.letters.children
        .filter(c => c.className.includes("group-chip"))
        .map(c => c.children[1].children[0].textContent + "|" +
            c.children[1].children[1].textContent);
    assert.deepEqual(chips,
        ["Aapp0|A apps \u00b7 3", "Capp0|C apps \u00b7 4",
            "Gapp0|G apps \u00b7 3", "Mapp0|M apps \u00b7 4",
            "Papp0|P apps \u00b7 2", "Sapp0|S apps \u00b7 5",
            "Tapp0|T apps \u00b7 2"],
        "representative app anchors each letter sector");
    // T is the eastmost (7th) sector, centre ~13 degrees.
    // Q/Z initials have no sector: search reaches them.
    moveTo(w, direction(13));
    assert.deepEqual(labels(w).sort(),
        ["Tapp0", "Tapp1"],
        "eastmost sector pre-filters to T-initial apps");
    up(w, direction(13));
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
    // Sectors alphabetical by category: Filler west,
    // Social east.
    moveTo(w, direction(45));
    assert.deepEqual(labels(w), ["WhatsApp", "Messenger", "WeChat"],
        "like WhatsApp pre-filters pool, frecency order");
    assert.deepEqual(flow(w),
        ["|Social", "WhatsApp", "Messenger", "WeChat"],
        "top-N of the filtered set, categorized");
    up(w, direction(45));
    assert.match(w.byId.clear.textContent, /^WhatsApp/,
        "chip names the representative");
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

console.log("frecency-apps widget tests passed");
