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
assert.match(html, /Loading frequent apps/);
assert.match(html, /id="apps" class="app-grid"[^>]*hidden/);
assert.match(css, /\.app-grid\{flex:1 1 auto;min-height:0/);
assert.match(css, /\.app-grid\[hidden\]\{display:none\}/);
assert.match(css, /\.letter\.pending\{/);
assert.match(css, /\.letter\.trail\{/);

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
    setAttribute(name, value) { this[name] = value; }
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

function loadWidget() {
    const byId = {};
    for (const id of ["search", "clear", "gesture", "letter-pad", "letters",
        "gesture-query", "apps", "empty", "empty-title", "empty-hint", "status"]) {
        byId[id] = new El();
        byId[id]._root = true;
    }
    byId.apps.hidden = true;
    byId["letter-pad"].hidden = true;
    byId.clear.hidden = true;
    // Letter pad geometry: 7x4 cells of 100x100 CSS px.
    byId.letters.rect = {left: 0, top: 40, right: 700, bottom: 440, width: 700, height: 400};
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

function mockBridge(items) {
    const calls = [];
    return {
        calls,
        command: (type, fields) => {
            calls.push({type, fields});
            if (type === "dataProjection") {
                return Promise.resolve({state: "available", items});
            }
            if (type === "appIcon") return Promise.resolve({pngBase64: ""});
            return Promise.resolve({declared: true});
        },
    };
}

const ITEMS = [
    {label: "Google Maps", component: "com.google.maps/.Main"},
    {label: "Gmail", component: "com.google.gm/.Main"},
    {label: "Calendar", component: "com.cal/.Main"},
    {label: "Camera", component: "com.cam/.Main"},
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
    assert.ok(w.byId.apps.children.length >= 4, "tiles rendered");
    const first = w.byId.apps.children[0];
    assert.equal(first.children[0].textContent, "G", "initial fallback visible");
    assert.equal(first.children[1].textContent, "Google Maps", "label visible");
    const types = w.sandbox.frecency.calls.map(c => c.type);
    assert.ok(types.includes("dataProjection"), "projection fetched");
    assert.ok(types.includes("gestureRegion"), "gesture region declared");
}

// --- Full-page cell: more rows/apps, rows fill the height,
//     and the projection request covers a full page (the
//     native side already omits predictive-dock duplicates).
{
    const many = Array.from({length: 48}, (_, i) => ({
        label: "App " + i, component: "com.example.a" + i + "/.Main",
    }));
    const w = loadWidget();
    w.card.clientHeight = 900;
    w.sandbox.frecency = mockBridge(many);
    w.fireWindow("frecency-ready");
    await flush();
    assert.ok(w.byId.apps.children.length > 24,
        "tall cell shows more than the starter 24 apps");
    assert.match(w.byId.apps.style.gridTemplateRows, /repeat\(\d+,minmax\(0,1fr\)\)/,
        "rows stretch to fill the tall cell");
    const projection = w.sandbox.frecency.calls
        .find(c => c.type === "dataProjection");
    assert.equal(projection.fields.limit, 48, "requests a full page");
}

// Gesture helpers. Cell centres: index -> (col*100+50, 40+row*100+50).
const KEYS = "abcdefghijklmnopqrstuvwxyz".split("").concat(["del", "clr"]);
function centre(key) {
    const index = KEYS.indexOf(key);
    return {x: (index % 7) * 100 + 50, y: 40 + Math.floor(index / 7) * 100 + 50};
}
function pointer(w, type, x, y) {
    w.byId.gesture.dispatch(type, {
        pointerId: 1, clientX: x, clientY: y,
        timeStamp: w.now(), preventDefault() {},
    });
}
const down = (w, x, y) => pointer(w, "pointerdown", x, y);
const move = (w, x, y) => pointer(w, "pointermove", x, y);
const up = (w, x, y) => pointer(w, "pointerup", x, y);
const queryText = w => w.byId.search.value;

// --- Plain hold and pointerdown register nothing.
{
    const w = await loadedWidget();
    const g = centre("g");
    down(w, g.x, g.y);
    w.advance(1000);
    up(w, g.x, g.y);
    assert.equal(queryText(w), "", "plain hold changes nothing");
    down(w, g.x, g.y);
    move(w, g.x + 5, g.y + 5); // pending, never dwells or exits
    up(w, g.x + 5, g.y + 5);
    assert.equal(queryText(w), "", "release applies only committed letters");
}

// --- Dwell commits; pending and committed shown distinctly.
{
    const w = await loadedWidget();
    down(w, 650, 30);
    const g = centre("g");
    move(w, g.x, g.y);
    const shown = w.byId["gesture-query"].children;
    assert.equal(shown[0].classList.contains("committed"), true);
    assert.equal(shown[1].classList.contains("pending"), true);
    assert.equal(shown[1].textContent, "g", "pending letter distinct");
    w.advance(180);
    const m = centre("m");
    move(w, m.x, m.y);
    w.advance(180);
    const cells = w.byId.letters.children;
    assert.equal(cells[KEYS.indexOf("g")].classList.contains("trail"), true,
        "committed letter leaves a trail");
    up(w, m.x, m.y);
    assert.equal(queryText(w), "gm", "dwell commits both letters");
    assert.equal(w.byId.apps.children.length, 2, "gm fuzzy-filters the grid");
}

// --- Swipe-through: entering a centre then leaving the
//     cell commits, with no dwell.
{
    const w = await loadedWidget();
    down(w, 650, 30);
    const g = centre("g");
    const m = centre("m");
    move(w, g.x, g.y);
    move(w, m.x, m.y); // exits g -> commits g, pends m
    move(w, m.x, 460); // exits m below the letters -> commits m
    up(w, m.x, 460);
    assert.equal(queryText(w), "gm", "exit after centre entry commits");
}

// --- Jitter: outer-ring crossings and boundary oscillation
//     add nothing; re-entering the same centre does not
//     duplicate the letter.
{
    const w = await loadedWidget();
    down(w, 650, 30);
    for (const key of ["a", "b", "c", "d", "e", "f", "g"]) {
        const c = centre(key);
        move(w, c.x - 45, c.y - 45); // outer ring only
    }
    up(w, 50, 85);
    assert.equal(queryText(w), "", "outer-ring crossings register nothing");

    const g = centre("g");
    down(w, 650, 30);
    move(w, g.x, g.y);            // pend g
    move(w, g.x + 60, g.y);       // exit into h outer ring -> commit g
    move(w, g.x, g.y);            // re-enter g centre -> pend g again
    move(w, g.x + 60, g.y);       // exit again -> deduped
    up(w, g.x + 60, g.y);
    assert.equal(queryText(w), "g", "boundary oscillation does not duplicate");
}

// --- Delete: Del cell by dwell, left-edge swipe once per
//     exit; deleting everything clears the search.
{
    const w = await loadedWidget();
    down(w, 650, 30);
    for (const key of ["g", "m"]) {
        const c = centre(key);
        move(w, c.x, c.y);
        w.advance(180);
    }
    const del = centre("del");
    move(w, del.x, del.y);
    w.advance(180); // deletes m
    move(w, -10, del.y); // left exit deletes g
    move(w, -30, del.y); // still out: no second delete
    up(w, -30, del.y);
    assert.equal(queryText(w), "", "delete-all applies an empty search");
    assert.equal(w.byId.apps.children.length, 4, "grid unfiltered again");
}

// --- Dwell-committing Del, then sliding off its cell,
//     deletes once, not twice.
{
    const w = await loadedWidget();
    down(w, 650, 30);
    for (const key of ["g", "m"]) {
        const c = centre(key);
        move(w, c.x, c.y);
        w.advance(180);
    }
    const del = centre("del");
    move(w, del.x, del.y);
    w.advance(180); // dwell deletes m, re-pends Del
    move(w, del.x, 460); // slide off Del: no second delete
    up(w, del.x, 460);
    assert.equal(queryText(w), "g", "dwell delete does not repeat on exit");
}

// --- Cancel discards committed letters.
{
    const w = await loadedWidget();
    down(w, 650, 30);
    const g = centre("g");
    move(w, g.x, g.y);
    w.advance(180);
    pointer(w, "pointercancel", g.x, g.y);
    assert.equal(queryText(w), "", "cancel discards");
}

console.log("frecency-apps widget tests passed");
