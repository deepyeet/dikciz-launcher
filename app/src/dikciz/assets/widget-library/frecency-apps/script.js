(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    const searchInput = byId("search");
    const clearButton = byId("clear");
    const gestureButton = byId("gesture");
    const letterPad = byId("letter-pad");
    const lettersBox = byId("letters");
    const gestureQuery = byId("gesture-query");
    // Search row height (36px) + its bottom margin (10px);
    // fit() subtracts it so the grid still fits the cell.
    const SEARCH_ROW_HEIGHT = 46;
    const LETTER_COLUMNS = 7;
    // A letter commits only after the finger dwells this long
    // in its cell, or leaves the cell after entering the
    // cell's centre region (see the gesture section below).
    const DWELL_MS = 180;
    let items = [];
    let query = "";
    // loading | ready | empty | consent | error. The widget
    // always paints one of these states; it is never a blank
    // box while data is on its way.
    let loadState = "loading";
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
    // Fuzzy subsequence: every query character appears in the
    // label in order (case/space/punctuation-insensitive), so
    // "gm" matches "Google Maps" and "ggl" matches "Google".
    // Order stays frecency order; this only filters.
    function normalize(value) {
        return String(value || "").toLowerCase().replace(/[^a-z0-9]/g, "");
    }
    function fuzzyMatches(label, rawQuery) {
        const needle = normalize(rawQuery);
        if (!needle) return true;
        const haystack = normalize(label);
        let index = 0;
        for (const character of haystack) {
            if (character === needle[index]) index += 1;
            if (index === needle.length) return true;
        }
        return false;
    }
    function visibleItems() {
        return items.filter(item => fuzzyMatches(item.label, query));
    }
    // Fit-to-cell: the grid never scrolls. Columns and rows
    // come from the measured cell minus the search row;
    // icons step 48 -> 40 -> 32px before a row is dropped.
    // A zero/unmeasured cell (first paint, offscreen page)
    // falls back to the viewport so the first render still
    // lays out a real grid instead of collapsing.
    function fit() {
        const cardWidth = card.clientWidth || globalThis.innerWidth || 360;
        const cardHeight = card.clientHeight || globalThis.innerHeight || 270;
        const pad = cardHeight < 180 ? 24 : 32;
        const width = Math.max(0, cardWidth - pad);
        const height = Math.max(0, cardHeight - pad - SEARCH_ROW_HEIGHT);
        const cols = Math.max(3, Math.min(8, Math.floor((width + 8) / 72)));
        let icon = 48;
        let rows = Math.floor((height + 14) / (icon + 18 + 14));
        if (rows < 2) {
            icon = 40;
            rows = Math.floor((height + 14) / (icon + 18 + 14));
        }
        if (rows < 1) {
            icon = 32;
            rows = Math.floor((height + 14) / (icon + 18 + 14));
        }
        rows = Math.max(1, rows);
        // A full-page cell fits many more rows than the
        // starter 8x3; cap only guards the projection size.
        return {cols, rows, icon, count: Math.min(48, cols * rows)};
    }
    function showPanel(title, hint) {
        byId("empty-title").textContent = title;
        byId("empty-hint").textContent = hint || "";
        byId("empty").hidden = false;
        byId("apps").hidden = true;
    }
    function render() {
        const grid = byId("apps");
        const {cols, rows, icon, count} = fit();
        card.classList.toggle("compact",
            (card.clientHeight || globalThis.innerHeight || 270) < 180);
        card.style.setProperty("--icon", icon + "px");
        grid.style.gridTemplateColumns = "repeat(" + cols + ",minmax(0,1fr))";
        // Rows share the full cell height so a tall widget
        // fills its page instead of packing tiles at the top
        // over empty space.
        grid.style.gridTemplateRows = "repeat(" + rows + ",minmax(0,1fr))";
        clearButton.hidden = !query;
        const visible = visibleItems();
        if (!visible.length) {
            grid.replaceChildren();
            if (loadState === "loading") {
                showPanel("Loading frequent apps…", "");
            } else if (loadState === "consent") {
                showPanel("Waiting for your OK…", "");
            } else if (loadState === "error") {
                showPanel("Couldn't load just now", "It'll retry on its own.");
            } else if (query && items.length) {
                showPanel("No frequent apps match \u201c" + query + "\u201d.",
                    "Clear the search to see them all.");
            } else {
                showPanel("Apps you use most will appear here.", "");
            }
            declareGestureRegion();
            return;
        }
        byId("empty").hidden = true;
        grid.hidden = false;
        if (byId("status").textContent.startsWith("No frequent")) {
            byId("status").textContent = "";
        }
        grid.replaceChildren();
        for (const item of visible.slice(0, count)) {
            const label = item.label || "App";
            const button = document.createElement("button");
            button.type = "button";
            button.setAttribute("aria-label", "Open " + label);
            // The initial-letter tile is the visible fallback:
            // it stays until a real icon image has loaded, and
            // comes back if the image fails, so a tile is
            // never an empty hole in the grid.
            const initial = document.createElement("span");
            initial.className = "initial";
            initial.textContent = label.slice(0, 1).toUpperCase();
            initial.setAttribute("aria-hidden", "true");
            const text = document.createElement("span");
            text.className = "label";
            text.textContent = label;
            button.append(initial, text);
            if (item.component) {
                button.addEventListener("click", async () => {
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
                        if (image.isConnected) image.replaceWith(initial);
                    });
                    image.src = "data:image/png;base64," + pngBase64;
                    if (initial.isConnected) initial.replaceWith(image);
                };
                // Cache icons: search typing re-renders per
                // keystroke and must not refetch every icon.
                if (iconCache.has(item.component)) {
                    showIcon(iconCache.get(item.component));
                } else {
                    hostCommand("appIcon", {component: item.component, sizePixels: 96})
                        .then(iconResult => {
                            const png = iconResult && iconResult.pngBase64;
                            if (typeof png === "string" && png) {
                                iconCache.set(item.component, png);
                            }
                            showIcon(png);
                        })
                        .catch(() => {});
                }
            } else {
                button.disabled = true;
            }
            grid.append(button);
        }
        // Clear appearing/disappearing shifts the Aa button.
        declareGestureRegion();
    }
    function applyQuery(value) {
        query = value;
        if (searchInput.value !== value) searchInput.value = value;
        render();
    }
    searchInput.addEventListener("input", () => applyQuery(searchInput.value));
    searchInput.addEventListener("keydown", event => {
        if (event.key === "Escape") applyQuery("");
    });
    clearButton.addEventListener("click", () => applyQuery(""));
    // Gesture search: hold the Aa button and a letter pad
    // overlays the card. Nothing registers on pointerdown
    // (the Aa button sits over a letter cell, and a plain
    // hold must change nothing). A letter becomes pending
    // only when the finger enters the centre region of its
    // cell — the outer ring is a transit/jitter zone, so
    // crossing corners and boundary wobble add nothing —
    // and commits when the finger dwells DWELL_MS in the
    // cell or leaves the cell after entering its centre
    // (swipe-through / direction change). Committed letters
    // and the pending letter are shown distinctly; release
    // applies only committed letters. The Del cell deletes
    // the last committed letter, as does swiping off the
    // left edge of the pad (once per exit). Cancel discards.
    const LETTER_KEYS = "abcdefghijklmnopqrstuvwxyz".split("")
        .concat(["del", "clr"]);
    const letterCells = [];
    for (const key of LETTER_KEYS) {
        const cell = document.createElement("span");
        cell.className = key.length > 1 ? "letter action" : "letter";
        cell.textContent = key === "del" ? "Del" : key === "clr" ? "Clear" : key;
        cell.dataset.key = key;
        lettersBox.append(cell);
        letterCells.push(cell);
    }
    let gesturePointerId = null;
    let committed = "";
    let pendingKey = null;
    let pendingCell = -1;
    let pendingSince = 0;
    // True once the current pending key has dwell-committed:
    // leaving the cell afterwards must not commit it again
    // (that would delete twice for the Del cell).
    let pendingDwellCommitted = false;
    let hoverCell = -1;
    let gestureTouched = false;
    let leftExitArmed = true;
    let dwellTimer = null;
    // Native carve-out: declare the Aa button's rect as a
    // gesture region ahead of any touch (like agenda's
    // scrollRegion), so a hold-and-swipe starting there is
    // letter input — native paging and long-press edit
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
    function gestureCellAt(clientX, clientY) {
        const rect = lettersBox.getBoundingClientRect();
        if (!rect.width || !rect.height ||
            clientX < rect.left || clientX >= rect.right ||
            clientY < rect.top || clientY >= rect.bottom) {
            return null;
        }
        const rows = Math.ceil(LETTER_KEYS.length / LETTER_COLUMNS);
        const columnFraction =
            (clientX - rect.left) / rect.width * LETTER_COLUMNS;
        const rowFraction =
            (clientY - rect.top) / rect.height * rows;
        const column = Math.floor(columnFraction);
        const row = Math.floor(rowFraction);
        const index = row * LETTER_COLUMNS + column;
        if (index >= LETTER_KEYS.length) return null;
        // Centre region: the middle half of the cell on both
        // axes. Only entering it makes a letter pending.
        const innerX = columnFraction - column;
        const innerY = rowFraction - row;
        return {
            index,
            key: LETTER_KEYS[index],
            inner: innerX >= 0.25 && innerX <= 0.75 &&
                innerY >= 0.25 && innerY <= 0.75,
        };
    }
    function gestureDisplay() {
        gestureQuery.replaceChildren();
        const done = document.createElement("span");
        done.className = "committed";
        done.textContent = committed;
        gestureQuery.append(done);
        if (pendingKey) {
            const pending = document.createElement("span");
            pending.className = "pending";
            pending.textContent =
                pendingKey === "del" ? "\u232b" :
                pendingKey === "clr" ? "\u00d7" : pendingKey;
            gestureQuery.append(pending);
        }
        letterCells.forEach((cell, index) => {
            cell.classList.toggle("pending", index === pendingCell);
            cell.classList.toggle("hover",
                index === hoverCell && index !== pendingCell);
            cell.classList.toggle("trail",
                cell.dataset.key.length === 1 &&
                committed.includes(cell.dataset.key));
        });
    }
    function clearDwellTimer() {
        if (dwellTimer !== null) {
            clearTimeout(dwellTimer);
            dwellTimer = null;
        }
    }
    function commitKey(key, via) {
        if (key === "del") {
            if (committed) {
                committed = committed.slice(0, -1);
                gestureTouched = true;
            }
            return;
        }
        if (key === "clr") {
            if (committed) gestureTouched = true;
            committed = "";
            return;
        }
        // Exit-commit dedupes a consecutive repeat (boundary
        // oscillation re-entering the same cell); a dwell
        // commit is deliberate, so holding still can still
        // spell a double letter.
        if (via === "exit" &&
            committed[committed.length - 1] === key) {
            return;
        }
        committed += key;
        gestureTouched = true;
    }
    function dwellElapsed() {
        dwellTimer = null;
        if (gesturePointerId === null || pendingKey === null) return;
        commitKey(pendingKey, "dwell");
        pendingDwellCommitted = true;
        // Still dwelling in the same cell: re-pend so a
        // longer hold commits again (double letter, or
        // repeated delete). Leaving the cell exits in
        // gestureTrack, which clears this timer.
        pendingSince = Date.now();
        dwellTimer = setTimeout(dwellElapsed, DWELL_MS);
        gestureDisplay();
    }
    function setPending(cell, now) {
        pendingKey = cell.key;
        pendingCell = cell.index;
        pendingSince = now;
        pendingDwellCommitted = false;
        clearDwellTimer();
        dwellTimer = setTimeout(dwellElapsed, DWELL_MS);
    }
    function clearPending() {
        pendingKey = null;
        pendingCell = -1;
        pendingDwellCommitted = false;
        clearDwellTimer();
    }
    function gestureTrack(event) {
        // Date.now(), not event.timeStamp: the latter is
        // relative to the time origin and cannot be compared
        // with the dwell timer's clock.
        const now = Date.now();
        const padRect = letterPad.getBoundingClientRect();
        // Swipe off the left edge deletes the last committed
        // letter, once per exit; the pending letter is
        // discarded, not committed. Re-arm on re-entry.
        if (event.clientX < padRect.left) {
            if (leftExitArmed) {
                leftExitArmed = false;
                clearPending();
                hoverCell = -1;
                commitKey("del", "exit");
                gestureDisplay();
            }
            return;
        }
        leftExitArmed = true;
        const cell = gestureCellAt(event.clientX, event.clientY);
        hoverCell = cell ? cell.index : -1;
        if (pendingKey !== null &&
            (!cell || cell.index !== pendingCell)) {
            // Left the pending cell after entering its
            // centre: commit it (swipe-through), unless it
            // already dwell-committed in place.
            if (!pendingDwellCommitted) {
                commitKey(pendingKey, "exit");
            }
            clearPending();
        }
        if (cell && cell.inner && pendingKey === null) {
            setPending(cell, now);
        } else if (cell && pendingKey !== null &&
            cell.index === pendingCell &&
            now - pendingSince >= DWELL_MS) {
            // Dwell reached between timer ticks (coarse
            // pointermove stream): commit and re-pend.
            commitKey(pendingKey, "dwell");
            setPending(cell, now);
            pendingDwellCommitted = true;
        }
        gestureDisplay();
    }
    function gestureEnd(apply) {
        declareGestureRegion(false);
        letterPad.hidden = true;
        gesturePointerId = null;
        clearPending();
        hoverCell = -1;
        letterCells.forEach(cell =>
            cell.classList.remove("pending", "hover", "trail"));
        // Release applies only committed letters. A plain
        // hold (nothing committed or deleted) changes
        // nothing; deleting/clearing everything applies an
        // empty search.
        if (apply && gestureTouched) applyQuery(committed);
        committed = "";
        gestureTouched = false;
        gestureQuery.replaceChildren();
    }
    gestureButton.addEventListener("pointerdown", event => {
        event.preventDefault();
        declareGestureRegion(true);
        gesturePointerId = event.pointerId;
        committed = "";
        gestureTouched = false;
        leftExitArmed = true;
        clearPending();
        hoverCell = -1;
        letterPad.hidden = false;
        try {
            gestureButton.setPointerCapture(event.pointerId);
        } catch (error) { /* capture is best-effort */ }
        // Deliberately no gestureTrack(event) here: the
        // starting cell must not register.
        gestureDisplay();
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
            // 48: a full-page Frequent widget shows far more
            // than the starter grid, and the projection
            // already omits predictive-dock duplicates, so
            // this is a full page of other apps.
            const result = await hostCommand("dataProjection",
                {kind: "frecency", limit: 48});
            items = Array.isArray(result.items) ? result.items : [];
            loadState = result.state === "unavailable" || !items.length
                ? "empty" : "ready";
            if (loadState === "ready") byId("status").textContent = "";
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
                loadState = error &&
                    error.code === "data_projection_no_consent"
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
    window.addEventListener("frecency-visibility", event => {
        if (event.detail && event.detail.visible) {
            render();
            refresh();
        }
    });
    document.addEventListener("visibilitychange", () => {
        if (!document.hidden) {
            render();
            refresh();
        }
    });
    declareGestureRegion();
    refresh();
    setInterval(refresh, 60000);
})();
