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
assert.match(css, /\.group-chip\.selected\{/);
assert.match(css, /\.radial-centre\{/);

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
    get parentNode() { return this.parent; }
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
            if (type === "appIcon") return Promise.resolve({pngBase64: "iVBORw0KGgo="});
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
// Sector centres, west to east: A-D 167, E-H 141, I-L 116,
// M-P 90, Q-T 64, U-X 39, Y-Z 13 degrees.
const SECTOR = {"A-D": 167, "E-H": 141, "I-L": 116, "M-P": 90,
    "Q-T": 64, "U-X": 39, "Y-Z": 13};
function pointer(w, type, x, y) {
    w.byId.gesture.dispatch(type, {
        pointerId: 1, clientX: x, clientY: y,
        preventDefault() {},
    });
}
const down = w => pointer(w, "pointerdown", 670, 34);
const moveTo = (w, point) => pointer(w, "pointermove", point.x, point.y);
const up = (w, point) => pointer(w, "pointerup", point.x, point.y);
const labels = w => w.byId.apps.children.map(tile => tile.children[1].textContent);

// --- Plain hold selects nothing and changes nothing.
{
    const w = await loadedWidget();
    down(w);
    up(w, {x: 670, y: 34});
    assert.equal(labels(w).length, 4, "plain hold keeps the full grid");
    assert.equal(w.byId.search.value, "", "no query string is built");
    assert.equal(w.byId.clear.hidden, true, "no filter chip after a plain hold");
}

// --- One swipe direction live-narrows by letter group;
//     release keeps the filter; the chip clears it.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, direction(SECTOR["E-H"]));
    assert.deepEqual(labels(w), ["Google Maps", "Gmail"], "E-H narrows live during the swipe");
    moveTo(w, direction(SECTOR["A-D"]));
    assert.deepEqual(labels(w), ["Calendar", "Camera"],
        "sweeping to A-D re-narrows live");
    up(w, direction(SECTOR["A-D"]));
    assert.deepEqual(labels(w), ["Calendar", "Camera"],
        "release keeps the group filter");
    assert.equal(w.byId.search.value, "", "filter is not a query string");
    assert.equal(w.byId.clear.hidden, false, "filter chip visible");
    assert.match(w.byId.clear.textContent, /A-D/, "chip names the group");
    w.byId.clear.dispatch("click");
    assert.equal(labels(w).length, 4, "chip clears the filter");
}

// --- Returning to the centre clears the selection before
//     release; north of the semicircle selects nothing.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, direction(SECTOR["M-P"]));
    assert.equal(w.byId.empty.hidden, false, "M-P matches nothing, panel shows");
    moveTo(w, CENTRE);
    assert.equal(labels(w).length, 4, "centre clears the selection");
    moveTo(w, direction(-90));
    assert.equal(labels(w).length, 4, "north selects no group");
    up(w, direction(-90));
    assert.equal(w.byId.clear.hidden, true, "no filter kept");
}

// --- Cancel restores the filter from before the gesture.
{
    const w = await loadedWidget();
    down(w);
    moveTo(w, direction(SECTOR["A-D"]));
    up(w, direction(SECTOR["A-D"]));
    assert.deepEqual(labels(w), ["Calendar", "Camera"], "A-D kept");
    down(w);
    moveTo(w, direction(SECTOR["Y-Z"]));
    assert.equal(w.byId.empty.hidden, false, "Y-Z matches nothing, panel shows");
    pointer(w, "pointercancel", 670, 34);
    assert.deepEqual(labels(w), ["Calendar", "Camera"],
        "cancel restores the previous filter");
}

console.log("frecency-apps widget tests passed");
