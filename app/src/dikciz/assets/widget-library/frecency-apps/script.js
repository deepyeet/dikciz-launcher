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
    let items = [];
    let query = "";
    const iconCache = new Map();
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
    // Fit-to-cell: the grid never scrolls. Columns and rows come
    // from the measured cell minus the search row; icons step
    // 48 -> 40px before a row is dropped.
    function fit() {
        const pad = card.clientHeight < 180 ? 24 : 32;
        const width = card.clientWidth - pad;
        const height = card.clientHeight - pad - SEARCH_ROW_HEIGHT;
        const cols = Math.max(3, Math.min(6, Math.floor((width + 8) / 72)));
        let icon = 48;
        let rows = Math.floor((height + 14) / (icon + 18 + 14));
        if (rows < 2) {
            icon = 40;
            rows = Math.floor((height + 14) / (icon + 18 + 14));
        }
        rows = Math.max(1, rows);
        return {cols, rows, icon, count: Math.min(24, cols * rows)};
    }
    function render() {
        const grid = byId("apps");
        const {cols, icon, count} = fit();
        card.classList.toggle("compact", card.clientHeight < 180);
        card.style.setProperty("--icon", icon + "px");
        grid.style.gridTemplateColumns = "repeat(" + cols + ",minmax(0,1fr))";
        grid.replaceChildren();
        clearButton.hidden = !query;
        const visible = visibleItems();
        if (query && items.length && !visible.length) {
            byId("status").textContent =
                "No frequent apps match \u201c" + query + "\u201d.";
        } else if (byId("status").textContent.startsWith("No frequent")) {
            byId("status").textContent = "";
        }
        for (const item of visible.slice(0, count)) {
            const label = item.label || "App";
            const button = document.createElement("button");
            button.type = "button";
            button.setAttribute("aria-label", "Open " + label);
            const initial = document.createElement("span");
            initial.className = "initial";
            initial.textContent = label.slice(0, 1);
            initial.setAttribute("aria-hidden", "true");
            const text = document.createElement("span");
            text.className = "label";
            text.textContent = label;
            button.append(initial, text);
            if (item.component) {
                button.addEventListener("click", async () => {
                    button.disabled = true;
                    try {
                        await frecency.command("appAction",
                            {action: "launch", component: item.component});
                        byId("status").textContent = "";
                    } catch (error) {
                        byId("status").textContent = "Could not open " + label + ".";
                    } finally {
                        button.disabled = false;
                    }
                });
                const showIcon = pngBase64 => {
                    const image = document.createElement("img");
                    image.alt = "";
                    image.width = image.height = icon;
                    image.src = "data:image/png;base64," + pngBase64;
                    initial.replaceWith(image);
                };
                // Cache icons: search typing re-renders per
                // keystroke and must not refetch every icon.
                if (iconCache.has(item.component)) {
                    showIcon(iconCache.get(item.component));
                } else {
                    frecency.command("appIcon", {component: item.component, sizePixels: 96})
                        .then(iconResult => {
                            iconCache.set(item.component, iconResult.pngBase64);
                            showIcon(iconResult.pngBase64);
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
    // Gesture search prototype: hold the Aa button, a letter
    // pad overlays the card, swipe across letters to build a
    // query (consecutive repeats deduped, query shown live),
    // release to apply it as the fuzzy filter. A plain tap
    // with no letters changes nothing; cancel discards.
    const letterCells = [];
    for (const letter of "abcdefghijklmnopqrstuvwxyz") {
        const cell = document.createElement("span");
        cell.className = "letter";
        cell.textContent = letter;
        lettersBox.append(cell);
        letterCells.push(cell);
    }
    let gestureLetters = "";
    let gesturePointerId = null;
    // Native carve-out: declare the Aa button's rect as a
    // gesture region ahead of any touch (like agenda's
    // scrollRegion), so a hold-and-swipe starting there is
    // letter input — native paging and long-press edit actions
    // yield. Re-declared when layout moves the button (resize,
    // Clear appearing) and with active=true while swiping.
    // Coordinates are CSS pixels in the widget viewport.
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
        frecency.command("gestureRegion", region)
            .catch(() => { declaredGestureRegion = ""; });
    }
    function gestureLetterAt(clientX, clientY) {
        const rect = lettersBox.getBoundingClientRect();
        if (clientX < rect.left || clientX >= rect.right ||
            clientY < rect.top || clientY >= rect.bottom) {
            return null;
        }
        const rows = Math.ceil(letterCells.length / LETTER_COLUMNS);
        const column = Math.floor(
            (clientX - rect.left) / rect.width * LETTER_COLUMNS);
        const row = Math.floor(
            (clientY - rect.top) / rect.height * rows);
        const index = row * LETTER_COLUMNS + column;
        return index < letterCells.length
            ? "abcdefghijklmnopqrstuvwxyz"[index] : null;
    }
    function gestureTrack(event) {
        const letter = gestureLetterAt(event.clientX, event.clientY);
        if (!letter) return;
        if (gestureLetters[gestureLetters.length - 1] !== letter) {
            gestureLetters += letter;
            gestureQuery.textContent = gestureLetters;
        }
        letterCells.forEach(cell =>
            cell.classList.toggle("active", cell.textContent === letter));
    }
    function gestureEnd(apply) {
        declareGestureRegion(false);
        letterPad.hidden = true;
        gesturePointerId = null;
        letterCells.forEach(cell => cell.classList.remove("active"));
        if (apply && gestureLetters) applyQuery(gestureLetters);
        gestureLetters = "";
        gestureQuery.textContent = "";
    }
    gestureButton.addEventListener("pointerdown", event => {
        event.preventDefault();
        declareGestureRegion(true);
        gesturePointerId = event.pointerId;
        gestureLetters = "";
        gestureQuery.textContent = "";
        letterPad.hidden = false;
        try {
            gestureButton.setPointerCapture(event.pointerId);
        } catch (error) { /* capture is best-effort */ }
        gestureTrack(event);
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
    function showEmpty(title, hint) {
        byId("empty-title").textContent = title;
        byId("empty-hint").textContent = hint || "";
        byId("empty").hidden = false;
        byId("apps").hidden = true;
    }
    new ResizeObserver(() => {
        declareGestureRegion();
        if (items.length) render();
    }).observe(card);
    declareGestureRegion();
    async function refresh() {
        try {
            const result = await frecency.command("dataProjection",
                {kind: "frecency", limit: 24});
            items = Array.isArray(result.items) ? result.items : [];
            if (result.state === "unavailable" || !items.length) {
                showEmpty("Apps you use most will appear here.", "");
                return;
            }
            byId("empty").hidden = true;
            byId("apps").hidden = false;
            byId("status").textContent = "";
            // Keep the current search filter across refreshes;
            // render() re-applies it to the fresh items.
            render();
        } catch (error) {
            showEmpty(
                error && error.code === "data_projection_no_consent"
                    ? "Waiting for your OK…" : "Couldn't load just now",
                error && error.code === "data_projection_no_consent"
                    ? "" : "It'll retry on its own.");
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
