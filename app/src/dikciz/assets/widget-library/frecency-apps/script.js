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
    let items = [];
    let query = "";
    // Radial group filter: a letter range ("A-D") chosen by
    // one swipe direction, or null. It narrows the grid by
    // label initial and persists after release until cleared;
    // it is not a query string and never builds one.
    let groupFilter = null;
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
    function inGroup(label, group) {
        if (!group) return true;
        const initial = String(label || "").trim().slice(0, 1).toUpperCase();
        return initial >= group[0] && initial <= group[2];
    }
    function visibleItems() {
        return items.filter(item =>
            inGroup(item.label, groupFilter) &&
            fuzzyMatches(item.label, query));
    }
    // Fit-to-cell: the grid never scrolls. Four columns at
    // full width, matching the launcher's own four-across
    // lattice (narrower cells step down); icons step
    // 56 -> 48 -> 40px before a row is dropped.
    // A zero/unmeasured cell (first paint, offscreen page)
    // falls back to the viewport so the first render still
    // lays out a real grid instead of collapsing.
    function fit() {
        const cardWidth = card.clientWidth || globalThis.innerWidth || 360;
        const cardHeight = card.clientHeight || globalThis.innerHeight || 270;
        const pad = cardHeight < 180 ? 24 : 32;
        const width = Math.max(0, cardWidth - pad);
        const height = Math.max(0, cardHeight - pad - SEARCH_ROW_HEIGHT);
        const cols = Math.max(2, Math.min(4, Math.floor((width + 8) / 84)));
        let icon = 56;
        let rows = Math.floor((height + 14) / (icon + 18 + 14));
        if (rows < 2) {
            icon = 48;
            rows = Math.floor((height + 14) / (icon + 18 + 14));
        }
        if (rows < 1) {
            icon = 40;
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
        clearButton.hidden = !query && !groupFilter;
        clearButton.textContent = groupFilter ? groupFilter + " \u00d7" : "Clear";
        const visible = visibleItems();
        if (!visible.length) {
            grid.replaceChildren();
            if (loadState === "loading") {
                showPanel("Loading frequent apps…", "");
            } else if (loadState === "consent") {
                showPanel("Waiting for your OK…", "");
            } else if (loadState === "error") {
                showPanel("Couldn't load just now", "It'll retry on its own.");
            } else if ((query || groupFilter) && items.length) {
                showPanel("No frequent apps match " +
                    (groupFilter ? groupFilter : "\u201c" + query + "\u201d") + ".",
                    "Clear the filter to see them all.");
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
                        if (image.parentNode) image.replaceWith(initial);
                    });
                    image.src = "data:image/png;base64," + pngBase64;
                    // Replace even while the tile is still
                    // detached: the cached-icon path runs
                    // synchronously before the button is
                    // appended to the grid, so an isConnected
                    // guard here silently kept every tile on
                    // its letter placeholder (0.73 screenshot).
                    if (initial.parentNode) initial.replaceWith(image);
                };
                // Cache icons: search typing re-renders per
                // keystroke and must not refetch every icon.
                // Fetches run through a small queue: the bridge
                // caps outstanding commands at 32, and a
                // full-page grid firing every icon at once
                // overflowed it and lost the tail.
                if (iconCache.has(item.component)) {
                    showIcon(iconCache.get(item.component));
                } else {
                    queueIcon(item.component, showIcon);
                }
            } else {
                button.disabled = true;
            }
            grid.append(button);
        }
        // Clear appearing/disappearing shifts the Aa button.
        declareGestureRegion();
    }
    const iconQueue = [];
    let iconsInFlight = 0;
    function queueIcon(component, showIcon) {
        iconQueue.push({component, showIcon});
        pumpIcons();
    }
    function pumpIcons() {
        while (iconsInFlight < 6 && iconQueue.length) {
            const job = iconQueue.shift();
            if (iconCache.has(job.component)) {
                job.showIcon(iconCache.get(job.component));
                continue;
            }
            iconsInFlight += 1;
            hostCommand("appIcon", {component: job.component, sizePixels: 128})
                .then(iconResult => {
                    const png = iconResult && iconResult.pngBase64;
                    if (typeof png === "string" && png) {
                        iconCache.set(job.component, png);
                    }
                    job.showIcon(png);
                })
                .catch(() => {})
                .finally(() => {
                    iconsInFlight -= 1;
                    pumpIcons();
                });
        }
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
    clearButton.addEventListener("click", () => {
        groupFilter = null;
        applyQuery("");
    });
    // Radial group filter: hold Aa and a semicircle of
    // letter groups (A-D, E-H, ... Y-Z) opens around the
    // hold point, opening downward because Aa sits in the
    // top corner. One swipe direction is the whole input:
    // crossing into a sector live-narrows the grid behind
    // the translucent arc to apps starting with those
    // letters, sweeping across sectors re-narrows live,
    // returning to the centre clears the selection, and
    // release keeps the last group as a standing filter
    // (the search-row chip clears it). No letters are
    // committed and no query string is built; this is a
    // speed filter, not text input. A plain hold changes
    // nothing; cancel restores the previous filter.
    const GROUPS = ["A-D", "E-H", "I-L", "M-P", "Q-T", "U-X", "Y-Z"];
    // Sector geometry, screen angles (atan2, y down): the
    // semicircle runs west (180) through south (90) to east
    // (0), split into equal sectors, A-D at the west end.
    const SECTOR_DEGREES = 180 / GROUPS.length;
    const SELECT_RADIUS = 42;
    const CENTRE_RADIUS = 30;
    const groupChips = GROUPS.map(group => {
        const chip = document.createElement("span");
        chip.className = "group-chip";
        chip.textContent = group;
        chip.dataset.group = group;
        lettersBox.append(chip);
        return chip;
    });
    const centreDot = document.createElement("span");
    centreDot.className = "radial-centre";
    lettersBox.append(centreDot);
    let gesturePointerId = null;
    let radialCentre = null;
    let selectedGroup = null;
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
    // Centre of the semicircle: the hold point, shifted
    // inward so the arc fits the card (Aa is in the corner,
    // so an unshifted arc would clip east and north).
    function computeRadialCentre(clientX, clientY) {
        const pad = letterPad.getBoundingClientRect();
        const clamp = (value, low, high) =>
            Math.max(low, Math.min(high, value));
        return {
            x: clamp(clientX - pad.left, 150, Math.max(150, pad.width - 150)),
            y: clamp(clientY - pad.top, 110, Math.max(110, pad.height - 190)),
            pad,
        };
    }
    function layoutRadial() {
        const radius = 118;
        groupChips.forEach((chip, index) => {
            const degrees = 180 - (index + 0.5) * SECTOR_DEGREES;
            const radians = degrees * Math.PI / 180;
            chip.style.left = (radialCentre.x + radius * Math.cos(radians)) + "px";
            chip.style.top = (radialCentre.y + radius * Math.sin(radians)) + "px";
            chip.classList.toggle("selected", GROUPS[index] === selectedGroup);
        });
        centreDot.style.left = radialCentre.x + "px";
        centreDot.style.top = radialCentre.y + "px";
        centreDot.classList.toggle("selected", selectedGroup === null);
        gestureQuery.textContent = selectedGroup
            ? selectedGroup + " apps"
            : "Swipe a direction";
    }
    // Direction -> group, or null inside the centre / above
    // the semicircle. Pure geometry, pinned by the harness.
    function groupAt(clientX, clientY) {
        const dx = clientX - radialCentre.pad.left - radialCentre.x;
        const dy = clientY - radialCentre.pad.top - radialCentre.y;
        const distance = Math.hypot(dx, dy);
        if (distance < SELECT_RADIUS) return null;
        let degrees = Math.atan2(dy, dx) * 180 / Math.PI;
        if (degrees < 0 || degrees > 180) return null;
        const index = Math.min(GROUPS.length - 1,
            Math.floor((180 - degrees) / SECTOR_DEGREES));
        return GROUPS[index];
    }
    function gestureTrack(event) {
        const dx = event.clientX - radialCentre.pad.left - radialCentre.x;
        const dy = event.clientY - radialCentre.pad.top - radialCentre.y;
        const distance = Math.hypot(dx, dy);
        const next = distance < CENTRE_RADIUS ? null : groupAt(event.clientX, event.clientY);
        if (next === selectedGroup) return;
        selectedGroup = next;
        // Live-narrow the grid behind the arc as the
        // direction changes; release simply keeps this.
        groupFilter = selectedGroup;
        layoutRadial();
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
        filterBeforeGesture = null;
        gestureQuery.textContent = "";
    }
    gestureButton.addEventListener("pointerdown", event => {
        event.preventDefault();
        declareGestureRegion(true);
        gesturePointerId = event.pointerId;
        filterBeforeGesture = groupFilter;
        selectedGroup = groupFilter;
        letterPad.hidden = false;
        radialCentre = computeRadialCentre(event.clientX, event.clientY);
        try {
            gestureButton.setPointerCapture(event.pointerId);
        } catch (error) { /* capture is best-effort */ }
        // Deliberately no gestureTrack(event) here: the hold
        // point itself must not select a group.
        layoutRadial();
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
