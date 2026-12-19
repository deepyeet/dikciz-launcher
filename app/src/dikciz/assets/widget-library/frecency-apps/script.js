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
    // Radial semantic pre-filter (0.82.0): one swipe
    // direction picks a sector anchored by a representative
    // app you recognize (icon + name), not a letter to
    // decode. The sector pre-filters the WHOLE pool —
    // before the page-sized top-N cut — to apps related to
    // the representative: same category, or same starting
    // letter. The filtered pool stays frecency-sorted and
    // render() then picks its top-N and categorizes those,
    // exactly like search. {label, category, initial}
    // persists after release until cleared; it is not a
    // query string.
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
    function inGroup(item, group) {
        if (!group) return true;
        // A sector covers its category set (one category, or
        // several merged into "More" past the sector cap);
        // the Ungrouped sector covers category-less apps.
        // The representative's starting letter is the second
        // relation, so e.g. like-WhatsApp also catches
        // W-initial apps outside Social.
        if (group.ungrouped && !item.category) return true;
        if (group.categories && item.category &&
            group.categories.includes(item.category)) return true;
        return !!group.initial &&
            initialOf(item.label) === group.initial;
    }
    // The pool is every launchable app (0.75.0), so search
    // and letter filtering never miss an app for ranking
    // below a page-sized cut. Predictive-dock apps are in
    // the pool flagged dock: hidden only in the unfiltered
    // view (the dock already shows them), included the
    // moment a search or swipe filter is active.
    function visibleItems() {
        const filtering = !!query || !!groupFilter;
        return items.filter(item =>
            (filtering || !item.dock) &&
            inGroup(item, groupFilter) &&
            fuzzyMatches(item.label, query));
    }
    // Category grouping for a tall cell, one cluster per
    // category: the shown top-N (already frecency-ordered)
    // is partitioned by category, clusters are ordered by
    // their best-ranked member, and frecency order holds
    // inside each cluster. So the top of the grid is still
    // the most-used apps' categories first, each category
    // appears exactly once with one divider, and no
    // category repeats down the page (the old lookahead
    // clustering repeated Social/Finance/Dev/... per
    // window). Ungrouped is one cluster like any other.
    function weaklyGrouped(visible) {
        const categoryOf = item => item.category || "Ungrouped";
        const clusters = [];
        const byCategory = new Map();
        for (const item of visible) {
            const category = categoryOf(item);
            let cluster = byCategory.get(category);
            if (!cluster) {
                cluster = {category, items: []};
                byCategory.set(category, cluster);
                clusters.push(cluster);
            }
            cluster.items.push(item);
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
        // Gesture-filtered view packs denser (0.83.0): the
        // swipe pre-filter is not typing, so the filtered
        // top-N can be much larger than the unfiltered page
        // — six columns of smaller icons, still one page,
        // still categorized. Explicit options still win.
        const gestureFiltered = !!groupFilter &&
            cardHeight >= GROUPED_MIN_HEIGHT;
        const cols = options.columns || (gestureFiltered
            ? Math.max(4, Math.min(6, Math.floor((width + 8) / 58)))
            : Math.max(2, Math.min(4, Math.floor((width + 8) / 84))));
        const labelHeight = options.showLabels ? 18 : 0;
        const rowHeight = icon => icon + labelHeight + 14;
        let icon = options.iconSizeDp ||
            (gestureFiltered ? 36
                : cardHeight >= GROUPED_MIN_HEIGHT ? 44 : 56);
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
            count: Math.min(gestureFiltered ? 96 : 64, cols * rows),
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
    // Icon cache values are either a full data URI (batch
    // WebP fetch, 0.85.0) or raw PNG base64 (single-icon
    // fallback). Every consumer must go through here: the
    // radial chips prefixed cached WebP URIs with
    // "data:image/png;base64," and rendered broken images.
    function iconSrc(encoded) {
        return encoded.startsWith("data:")
            ? encoded
            : "data:image/png;base64," + encoded;
    }
    // One app tile; icon swap/cache mechanics unchanged
    // from 0.74 (see comments inside).
    function tile(item, icon, showLabels, clusterCategory) {
        const label = item.label || "App";
        const button = document.createElement("button");
        button.type = "button";
        button.setAttribute("aria-label", "Open " + label);
        if (clusterCategory) {
            // Overlay edge marker (CSS ::before rail in the
            // column gap + ::after label chip over the tile
            // top): marks where a weak category cluster
            // starts without consuming a grid slot or
            // shifting any tile.
            button.className = "cluster-start";
            button.dataset.category = clusterCategory;
            button.title = clusterCategory;
        }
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
                image.src = iconSrc(pngBase64);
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
        // Tall cell: top-N by frecency that fits one page,
        // weakly categorized, strict grid (see below).
        const grouped = cardHeight >= GROUPED_MIN_HEIGHT;
        grid.classList.toggle("grouped", grouped);
        grid.replaceChildren();
        if (grouped) {
            // Strict grid, top-N fits one page, no scroll:
            // take the top `count` apps by frecency (the
            // filtered set when searching / swipe-filtering,
            // so search picks its own top-N), weakly
            // categorize exactly those, and mark cluster
            // starts with overlay edge markers. Dividers
            // never occupy a slot, so every row holds
            // exactly `cols` tiles, aligned. The rest of
            // the pool is reachable by searching/filtering,
            // which re-picks and re-categorizes its top-N.
            grid.classList.add("fit");
            grid.style.gridTemplateColumns =
                "repeat(" + cols + ",minmax(0,1fr))";
            grid.style.gridTemplateRows =
                "repeat(" + rows + ",minmax(0,1fr))";
            const shown = visible.slice(0, count);
            for (const cluster of weaklyGrouped(shown)) {
                cluster.items.forEach((item, index) => {
                    grid.append(tile(item, icon, showLabels,
                        index === 0 ? cluster.category : null));
                });
            }
        } else {
            grid.classList.remove("fit");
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
        declareScrollRegion(grid, false);
    }
    const iconQueue = [];
    const iconWaiters = new Map();
    const iconFailedAt = new Map();
    let iconBatchInFlight = false;
    function queueIcon(component, showIcon, icon) {
        // Dedupe queued/in-flight jobs, but fan the result
        // out to every waiter: a tile and a sector-list row
        // for the same app both need the icon, and dropping
        // the second callback left rows on letter tiles.
        // Failures back off for five minutes.
        if (iconCache.has(component)) {
            showIcon(iconCache.get(component));
            return;
        }
        const waiters = iconWaiters.get(component);
        if (waiters) { waiters.push(showIcon); return; }
        const failedAt = iconFailedAt.get(component) || 0;
        if (Date.now() - failedAt < 300000) return;
        iconWaiters.set(component, [showIcon]);
        iconQueue.push({component, icon});
        pumpIcons();
    }
    // One bridge round trip per batch of up to 24 icons
    // (WebP, host disk/memory cached) instead of one
    // PNG round trip per tile; tiles trickling in was
    // mostly round-trip + encode latency. Falls back to
    // single-icon requests if the host rejects batching.
    function pumpIcons() {
        if (iconBatchInFlight) return;
        const jobs = [];
        while (iconQueue.length && jobs.length < 24) {
            const job = iconQueue.shift();
            if (iconCache.has(job.component)) {
                for (const show of iconWaiters.get(job.component) || []) {
                    show(iconCache.get(job.component));
                }
                iconWaiters.delete(job.component);
                continue;
            }
            jobs.push(job);
        }
        if (!jobs.length) return;
        iconBatchInFlight = true;
        const sizePixels = Math.min(96, Math.max(48,
            (jobs[0].icon || 48) * 2));
        const finish = () => {
            iconBatchInFlight = false;
            for (const job of jobs) {
                iconWaiters.delete(job.component);
            }
            pumpIcons();
        };
        hostCommand("appIcon", {
            components: jobs.map(job => job.component),
            sizePixels, format: "webp",
        }).then(result => {
            const icons = (result && result.icons) || {};
            for (const job of jobs) {
                const entry = icons[job.component];
                const encoded = entry && entry.pngBase64;
                if (typeof encoded === "string" && encoded) {
                    const uri = "data:" +
                        (entry.mimeType || "image/webp") +
                        ";base64," + encoded;
                    iconCache.set(job.component, uri);
                    iconFailedAt.delete(job.component);
                    for (const show of iconWaiters.get(job.component) || []) {
                        show(uri);
                    }
                } else {
                    iconFailedAt.set(job.component, Date.now());
                }
            }
        }).catch(() => {
            // Older host without batch support: one
            // request per icon, as before.
            return Promise.all(jobs.map(job =>
                hostCommand("appIcon", {
                    component: job.component, sizePixels,
                }).then(iconResult => {
                    const png = iconResult &&
                        iconResult.pngBase64;
                    if (typeof png === "string" && png) {
                        iconCache.set(job.component, png);
                        iconFailedAt.delete(job.component);
                        for (const show of
                            iconWaiters.get(job.component) || []) {
                            show(png);
                        }
                    } else {
                        iconFailedAt.set(
                            job.component, Date.now());
                    }
                }).catch(() => {
                    iconFailedAt.set(job.component, Date.now());
                })));
        }).finally(finish);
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
    // Semantic pre-filter: hold Filter and the sector
    // list opens down the left side, clear of the thumb.
    // Sectors are semantic neighborhoods anchored by a
    // representative app (its icon): EVERY category in
    // the pool earns a direction, alphabetical by category
    // so directions stay put as usage shifts — muscle
    // memory survives even if the representative changes.
    // (0.82 capped sectors at the seven highest-usage
    // categories, which made whole categories — Finance,
    // AI, Productivity — unreachable by swipe: 1Password,
    // digit initial and Finance, matched no sector at
    // all.) Past twelve sectors the lowest-usage
    // categories merge into one "More" sector, and
    // category-less apps get an Ungrouped sector, so
    // every app in the pool is reachable by some swipe.
    // Swiping toward a representative pre-filters the
    // whole pool to its category set or its starting
    // letter; the grid behind the list live-narrows to
    // that set's frecency top-N, categorized, denser
    // than the unfiltered page. Sweeping re-narrows,
    // centre clears, release keeps the filter (search-row
    // chip clears it). No query string is built; plain
    // hold changes nothing; cancel restores.
    let groups = [];
    const MAX_SECTORS = 12;
    function computeGroups() {
        const categories = new Map();
        let ungrouped = null;
        items.forEach((item, rank) => {
            if (!item.category) {
                if (!ungrouped) {
                    ungrouped = {category: "Ungrouped",
                        representative: item, score: 0, count: 0,
                        ungrouped: true};
                }
                ungrouped.score += 1 / (rank + 1);
                ungrouped.count += 1;
                return;
            }
            let entry = categories.get(item.category);
            if (!entry) {
                entry = {category: item.category,
                    representative: item, score: 0, count: 0};
                categories.set(item.category, entry);
            }
            entry.score += 1 / (rank + 1);
            entry.count += 1;
        });
        let entries = [...categories.values()]
            .sort((a, b) => a.category.localeCompare(b.category));
        if (ungrouped) entries.push(ungrouped);
        if (entries.length > MAX_SECTORS) {
            // Merge the lowest-usage entries into "More"
            // (kept last, eastmost) until the cap fits;
            // coverage is preserved, only granularity goes.
            const byScore = [...entries]
                .sort((a, b) => a.score - b.score);
            const merged = byScore.slice(0,
                entries.length - MAX_SECTORS + 1);
            const mergedSet = new Set(merged);
            const more = {
                category: "More",
                categories: merged.filter(e => !e.ungrouped)
                    .map(e => e.category),
                ungrouped: merged.some(e => e.ungrouped),
                representative: merged.reduce((best, e) =>
                    e.score > best.score ? e : best).representative,
                score: merged.reduce((sum, e) => sum + e.score, 0),
                count: 0,
            };
            entries = entries.filter(e => !mergedSet.has(e));
            entries.push(more);
        }
        const sectors = entries.map(entry => ({
            label: entry.representative.label,
            category: entry.category,
            categories: entry.categories ||
                (entry.ungrouped ? [] : [entry.category]),
            ungrouped: !!entry.ungrouped,
            initial: initialOf(entry.representative.label),
            representative: entry.representative,
        }));
        for (const sector of sectors) {
            sector.count = items.filter(item =>
                inGroup(item, sector)).length;
            sector.detail = sector.category + " / " + sector.initial;
        }
        return sectors;
    }
    // Sector geometry: swipe direction from the hold
    // point maps onto left-side list rows (see below).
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
            chip.dataset.group = group.label;
            const iconBox = document.createElement("span");
            iconBox.className = "chip-icon";
            iconBox.textContent =
                initialOf(group.representative.label) || "?";
            // List row: representative icon + full category
            // name; representative/count detail is on the
            // gesture-query line.
            const name = document.createElement("span");
            name.className = "chip-name";
            name.textContent = group.category;
            chip.title = "Like " + group.label + " (" +
                group.detail + ", " + group.count + " apps)";
            chip.append(iconBox, name);
            const component = group.representative.component;
            if (component) {
                const showIcon = encoded => {
                    if (typeof encoded !== "string" || !encoded) return;
                    const image = document.createElement("img");
                    image.alt = "";
                    image.width = image.height = 28;
                    image.className = "chip-icon-img";
                    image.addEventListener("error", () => {
                        if (image.parentNode) image.replaceWith(iconBox);
                    });
                    image.src = iconSrc(encoded);
                    if (iconBox.parentNode) iconBox.replaceWith(image);
                };
                if (iconCache.has(component)) {
                    showIcon(iconCache.get(component));
                } else {
                    queueIcon(component, showIcon, 30);
                }
            }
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
    // Sector list geometry (0.90.0): sectors render as a
    // vertical list down the LEFT side of the card, clear
    // of the thumb, which holds Filter top-right and moves
    // mostly vertically below it. The old arc put chips
    // under the thumb, clipped east at phone width, and
    // piled twelve chips into each other. Swipe direction
    // from the hold point maps onto list rows top to
    // bottom: west (left) is the first row, south (down)
    // the middle rows, south-east (down-right) the last.
    // The usable fan is 185..35 degrees; north selects
    // nothing, centre clears.
    const FAN_WEST = 185;
    const FAN_EAST = 35;
    function computeRadialCentre(clientX, clientY) {
        const pad = letterPad.getBoundingClientRect();
        return {x: clientX - pad.left, y: clientY - pad.top, pad};
    }
    function layoutRadial() {
        const pad = radialCentre.pad;
        const top = Math.min(96, Math.max(64, pad.height * 0.14));
        const bottom = Math.max(top, pad.height - 36);
        const step = groups.length > 1
            ? Math.min(46, (bottom - top) / (groups.length - 1))
            : 0;
        groupChips.forEach((chip, index) => {
            chip.style.left = "70px";
            chip.style.top = (top + index * step) + "px";
            chip.classList.toggle("selected", groups[index] === selectedGroup);
        });
        centreDot.style.left = radialCentre.x + "px";
        centreDot.style.top = radialCentre.y + "px";
        centreDot.classList.toggle("selected", selectedGroup === null);
        gestureQuery.textContent = selectedGroup
            ? "Like " + selectedGroup.label + " (" + selectedGroup.detail +
                ", " + selectedGroup.count + " apps)"
            : "Swipe left, down, or down-right";
    }
    // Direction -> list row, or null inside the centre /
    // north of the fan. Pure geometry, pinned by harness.
    function groupAt(clientX, clientY) {
        const dx = clientX - radialCentre.pad.left - radialCentre.x;
        const dy = clientY - radialCentre.pad.top - radialCentre.y;
        const distance = Math.hypot(dx, dy);
        if (distance < SELECT_RADIUS) return null;
        const degrees = Math.atan2(dy, dx) * 180 / Math.PI;
        if (degrees < 0 || !groups.length) return null;
        const t = (FAN_WEST - degrees) / (FAN_WEST - FAN_EAST);
        const index = Math.max(0, Math.min(groups.length - 1,
            Math.floor(t * groups.length)));
        return groups[index];
    }
    function gestureTrack(event) {
        const dx = event.clientX - radialCentre.pad.left - radialCentre.x;
        const dy = event.clientY - radialCentre.pad.top - radialCentre.y;
        const distance = Math.hypot(dx, dy);
        const next = distance < CENTRE_RADIUS ? null : groupAt(event.clientX, event.clientY);
        if (next === selectedGroup) return;
        selectedGroup = next;
        // Live-narrow the grid behind the list as the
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
                group.category === groupFilter.category &&
                group.initial === groupFilter.initial);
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
        } else {
            // Page switch away: drop search focus so
            // returning to this page does not restore it
            // and pop the keyboard unasked. Keyboard only
            // on an explicit tap in the search box.
            searchInput.blur();
        }
    });
    document.addEventListener("visibilitychange", () => {
        if (!document.hidden) {
            render();
            refresh();
        } else {
            searchInput.blur();
        }
    });
    declareGestureRegion();
    refresh();
    setInterval(refresh, 60000);
})();
