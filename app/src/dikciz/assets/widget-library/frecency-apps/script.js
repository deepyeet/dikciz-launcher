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
    // Radial letter filter: one swipe direction picks a
    // sector, or null. Sectors are the most common initials
    // in the pool itself (single letters, e.g. "S") plus an
    // "Other" sector for the rest — no alphabet ranges to
    // decode. {label, letters:Set} narrows the grid by label
    // initial and persists after release until cleared; it
    // is not a query string and never builds one.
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
    function initialOf(label) {
        return String(label || "").trim().slice(0, 1).toUpperCase();
    }
    function inGroup(label, group) {
        if (!group) return true;
        return group.letters.has(initialOf(label));
    }
    // The pool is every launchable app (0.75.0), so search
    // and letter filtering never miss an app for ranking
    // below a page-sized cut. Predictive-dock apps are in
    // the pool flagged dock: hidden only in the unfiltered
    // view (the dock already shows them), included the
    // moment a search or letter filter is active.
    function visibleItems() {
        const filtering = !!query || !!groupFilter;
        return items.filter(item =>
            (filtering || !item.dock) &&
            inGroup(item.label, groupFilter) &&
            fuzzyMatches(item.label, query));
    }
    // Weak category grouping for a tall cell: frecency stays
    // the primary order and category only clusters locally.
    // Each cluster anchors on the highest-ranked remaining
    // app, then pulls same-category apps forward only from
    // the next `lookahead` remaining apps (three grid rows,
    // set by the caller). A same-category app farther down
    // is not pulled across the pool — it anchors or joins a
    // later cluster with its own divider — so no app jumps
    // more than `lookahead` places and the top of the grid
    // is still the most-used apps. Stable throughout:
    // frecency order holds inside a cluster and among the
    // apps a cluster skips. Ungrouped apps cluster under
    // their own divider like any other category, so every
    // run in the flow is labelled.
    function weaklyGrouped(visible, lookahead) {
        const categoryOf = item => item.category || "Ungrouped";
        const remaining = visible.slice();
        const clusters = [];
        while (remaining.length) {
            const first = remaining.shift();
            const category = categoryOf(first);
            const cluster = {category, items: [first]};
            let examined = 0;
            for (let index = 0;
                    index < remaining.length && examined < lookahead;) {
                examined += 1;
                if (categoryOf(remaining[index]) === category) {
                    cluster.items.push(remaining.splice(index, 1)[0]);
                } else {
                    index += 1;
                }
            }
            clusters.push(cluster);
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
        const cols = options.columns ||
            Math.max(2, Math.min(4, Math.floor((width + 8) / 84)));
        const labelHeight = options.showLabels ? 18 : 0;
        const rowHeight = icon => icon + labelHeight + 14;
        let icon = options.iconSizeDp ||
            (cardHeight >= GROUPED_MIN_HEIGHT ? 44 : 56);
        let rows = Math.floor((height + 14) / rowHeight(icon));
        if (!options.iconSizeDp && rows < 2) {
            icon = 48;
            rows = Math.floor((height + 14) / rowHeight(icon));
        }
        if (!options.iconSizeDp && rows < 1) {
            icon = 40;
            rows = Math.floor((height + 14) / rowHeight(icon));
        }
        rows = Math.max(1, rows);
        // A full-page cell fits many more rows than the
        // starter 8x3; cap only guards the projection size.
        return {
            cols, rows, icon,
            showLabels: options.showLabels,
            count: Math.min(64, cols * rows),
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
    // One app tile; icon swap/cache mechanics unchanged
    // from 0.74 (see comments inside).
    function tile(item, icon, showLabels) {
        const label = item.label || "App";
        const button = document.createElement("button");
        button.type = "button";
        button.setAttribute("aria-label", "Open " + label);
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
        // Tall cell: one most-used flow, frecency first, with
        // category as a weak local grouping — slim vertical
        // divider rails sit inline between clusters
        // (|Travel a b c |Work d e), never as separate
        // sections, an index below the grid, or a whole tile
        // slot per label. The whole pool scrolls in the one
        // flow; icons stay lazy, so off-screen clusters
        // fetch nothing. Filtering re-runs the same grouping
        // over the filtered set, so dividers refill to match
        // what is shown; the render stays capped while
        // filtering so a broad letter never builds hundreds
        // of tiles, with a "+N more" note.
        const grouped = cardHeight >= GROUPED_MIN_HEIGHT;
        grid.classList.toggle("grouped", grouped);
        grid.replaceChildren();
        if (grouped) {
            // Flex-wrap flow (see style.css): tile width is
            // derived from --cols with one divider rail's
            // width reserved per row.
            grid.style.gridTemplateColumns = "";
            grid.style.gridTemplateRows = "";
            grid.style.setProperty("--cols", String(cols));
            const shown = filtering ? visible.slice(0, 64) : visible;
            for (const cluster of weaklyGrouped(shown, cols * 3)) {
                const divider = document.createElement("div");
                divider.className = "category-divider";
                divider.textContent = cluster.category;
                divider.title = cluster.category;
                divider.setAttribute("role", "separator");
                divider.setAttribute("aria-label",
                    cluster.category + " apps");
                grid.append(divider);
                for (const item of cluster.items) {
                    grid.append(tile(item, icon, showLabels));
                }
            }
            if (visible.length > shown.length) {
                const more = document.createElement("div");
                more.className = "more-note";
                more.textContent = "+" + (visible.length - shown.length) +
                    " more — keep typing to narrow";
                grid.append(more);
            }
        } else {
            grid.style.gridTemplateColumns =
                "repeat(" + cols + ",minmax(0,1fr))";
            // Rows share the full cell height so a tall widget
            // fills its page instead of packing at the top.
            grid.style.gridTemplateRows =
                "repeat(" + rows + ",minmax(0,1fr))";
            for (const item of visible.slice(0, count)) {
                grid.append(tile(item, icon, showLabels));
            }
        }
        if (grouped && scrollBefore) grid.scrollTop = scrollBefore;
        // Clear appearing/disappearing shifts the Aa button.
        declareGestureRegion();
        declareScrollRegion(grid, grouped);
    }
    const iconQueue = [];
    const iconQueued = new Set();
    const iconFailedAt = new Map();
    let iconsInFlight = 0;
    function queueIcon(component, showIcon, icon) {
        // Dedupe queued/in-flight jobs: re-renders during the
        // initial fill must not re-queue the whole pool
        // behind stale duplicates. Failures back off for
        // five minutes instead of retrying every render.
        if (iconQueued.has(component)) return;
        const failedAt = iconFailedAt.get(component) || 0;
        if (Date.now() - failedAt < 300000) return;
        iconQueued.add(component);
        iconQueue.push({component, showIcon, icon});
        pumpIcons();
    }
    function pumpIcons() {
        while (iconsInFlight < 10 && iconQueue.length) {
            const job = iconQueue.shift();
            if (iconCache.has(job.component)) {
                job.showIcon(iconCache.get(job.component));
                continue;
            }
            iconsInFlight += 1;
            hostCommand("appIcon", {component: job.component,
                    sizePixels: Math.min(96, Math.max(48, (job.icon || 48) * 2))})
                .then(iconResult => {
                    const png = iconResult && iconResult.pngBase64;
                    if (typeof png === "string" && png) {
                        iconCache.set(job.component, png);
                        iconFailedAt.delete(job.component);
                    } else {
                        iconFailedAt.set(job.component, Date.now());
                    }
                    job.showIcon(png);
                })
                .catch(() => {
                    iconFailedAt.set(job.component, Date.now());
                })
                .finally(() => {
                    iconsInFlight -= 1;
                    iconQueued.delete(job.component);
                    pumpIcons();
                });
        }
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
        if (event.key === "Escape") applyQuery("");
    });
    clearButton.addEventListener("click", () => {
        groupFilter = null;
        applyQuery("");
    });
    // Radial letter filter: hold Aa and a semicircle opens
    // around the hold point, opening downward because Aa
    // sits in the top corner. Sectors are computed from the
    // pool: the six most common initials as single letters
    // (you swipe at the letter the app starts with — no
    // alphabet-range decoding), plus "Other" for every
    // remaining initial; with seven or fewer distinct
    // initials each gets its own sector. Chips show the
    // letter and how many apps it holds. One swipe direction
    // is the whole input: crossing into a sector live-narrows
    // the grid behind the translucent arc, sweeping
    // re-narrows, centre clears, release keeps the filter
    // (search-row chip clears it). No query string is built;
    // plain hold changes nothing; cancel restores.
    let groups = [];
    function computeGroups() {
        const counts = new Map();
        for (const item of items) {
            const initial = initialOf(item.label) || "#";
            counts.set(initial, (counts.get(initial) || 0) + 1);
        }
        const letters = [...counts.keys()];
        if (letters.length <= 7) {
            return letters.sort().map(letter => ({
                label: letter, letters: new Set([letter]),
                count: counts.get(letter),
            }));
        }
        // Top sectors are A-Z letters only; digits/accented/
        // CJK initials always land in Other so no app is
        // unreachable by the filter.
        const az = letters.filter(letter =>
            letter >= "A" && letter <= "Z");
        const top = az
            .sort((a, b) => counts.get(b) - counts.get(a) ||
                a.localeCompare(b))
            .slice(0, 6);
        const rest = letters.filter(letter => !top.includes(letter));
        const result = top.sort().map(letter => ({
            label: letter, letters: new Set([letter]),
            count: counts.get(letter),
        }));
        result.push({
            label: "Other", letters: new Set(rest),
            count: rest.reduce((sum, letter) => sum + counts.get(letter), 0),
        });
        return result;
    }
    // Sector geometry, screen angles (atan2, y down): the
    // semicircle runs west (180) through south (90) to east
    // (0), split into equal sectors.
    const SELECT_RADIUS = 42;
    const CENTRE_RADIUS = 30;
    let groupChips = [];
    function rebuildChips() {
        groups = computeGroups();
        for (const chip of groupChips) {
            if (chip.parentNode) chip.parentNode.removeChild(chip);
        }
        groupChips = groups.map(group => {
            const chip = document.createElement("span");
            chip.className = "group-chip";
            chip.textContent = group.label + " " + group.count;
            chip.dataset.group = group.label;
            lettersBox.append(chip);
            return chip;
        });
        lettersBox.append(centreDot);
    }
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
            const degrees = 180 - (index + 0.5) * (180 / Math.max(1, groups.length));
            const radians = degrees * Math.PI / 180;
            chip.style.left = (radialCentre.x + radius * Math.cos(radians)) + "px";
            chip.style.top = (radialCentre.y + radius * Math.sin(radians)) + "px";
            chip.classList.toggle("selected", groups[index] === selectedGroup);
        });
        centreDot.style.left = radialCentre.x + "px";
        centreDot.style.top = radialCentre.y + "px";
        centreDot.classList.toggle("selected", selectedGroup === null);
        gestureQuery.textContent = selectedGroup
            ? selectedGroup.label + " apps (" + selectedGroup.count + ")"
            : "Swipe toward a letter";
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
        if (!groups.length) return null;
        const index = Math.min(groups.length - 1,
            Math.floor((180 - degrees) / (180 / groups.length)));
        return groups[index];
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
        rebuildChips();
        if (groupFilter) {
            const fresh = groups.find(group =>
                group.label === groupFilter.label);
            if (fresh) groupFilter = fresh;
            selectedGroup = groupFilter;
        } else {
            selectedGroup = null;
        }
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
