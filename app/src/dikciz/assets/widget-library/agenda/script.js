(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    const scroll = byId("scroll");
    let declared = "";
    function declareScroll() {
        const canUp = scroll.scrollTop > 1;
        const canDown =
            scroll.scrollTop + scroll.clientHeight < scroll.scrollHeight - 1;
        const key = canUp + "/" + canDown;
        if (key === declared) return;
        declared = key;
        frecency.command("scrollRegion", {
            axis: "vertical", canScrollUp: canUp, canScrollDown: canDown,
        }).catch(() => { declared = ""; });
    }
    scroll.addEventListener("scroll", declareScroll, {passive: true});
    new ResizeObserver(() => {
        card.classList.toggle("compact", card.clientHeight < 180);
        declareScroll();
    }).observe(card);
    function showEmpty(title, hint) {
        byId("empty-title").textContent = title;
        byId("empty-hint").textContent = hint || "";
        byId("empty").hidden = false;
        scroll.hidden = true;
    }
    function whenText(item, now) {
        if (item.allDay) return "All day";
        const begin = new Date(item.beginMilliseconds);
        const time = begin.toLocaleTimeString([], {hour: "numeric", minute: "2-digit"});
        return begin.toDateString() === now.toDateString() ? time
            : begin.toLocaleDateString([], {weekday: "short"}) + " " + time;
    }
    function relativeText(item, now) {
        if (item.allDay) return "";
        const minutes = Math.round((item.beginMilliseconds - now.getTime()) / 60000);
        if (minutes <= 0 || minutes >= 120) return "";
        return minutes < 60 ? "in " + minutes + " min"
            : "in " + Math.floor(minutes / 60) + "h " + (minutes % 60) + "m";
    }
    async function refresh() {
        try {
            const result = await frecency.command("dataProjection",
                {kind: "agenda", limit: 20, hours: 72});
            if (result.state === "unavailable") {
                if (result.reason === "permission_required") {
                    showEmpty("Frecency needs permission to read your calendar",
                        "Grant calendar permission in Data surface settings.");
                } else {
                    showEmpty("Calendar isn't turned on for widgets yet",
                        "Turn on calendar reading in Data surface settings.");
                }
                return;
            }
            const items = Array.isArray(result.items) ? result.items : [];
            if (!items.length) {
                showEmpty("Nothing on your calendar in the next 3 days.", "");
                return;
            }
            byId("empty").hidden = true;
            scroll.hidden = false;
            const now = new Date();
            const list = byId("items");
            list.replaceChildren();
            for (const item of items) {
                const row = document.createElement("li");
                if (item.endMilliseconds && item.endMilliseconds < now.getTime()) {
                    row.className = "past";
                }
                const when = document.createElement("span");
                when.className = "when";
                when.textContent = whenText(item, now);
                const rel = relativeText(item, now);
                if (rel) {
                    const relEl = document.createElement("span");
                    relEl.className = "rel";
                    relEl.textContent = rel;
                    when.append(relEl);
                }
                const main = document.createElement("div");
                main.className = "main";
                const title = document.createElement("strong");
                title.textContent = item.title || "Event";
                main.append(title);
                if (item.location) {
                    const detail = document.createElement("span");
                    detail.className = "detail";
                    detail.textContent = item.location;
                    main.append(detail);
                }
                row.append(when, main);
                list.append(row);
            }
            declareScroll();
        } catch (error) {
            if (error && error.code === "data_projection_no_consent") {
                showEmpty("Waiting for your OK…", "");
            } else {
                showEmpty("Couldn't load just now", "It'll retry on its own.");
            }
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
