(() => {
    const byId = id => document.getElementById(id);
    function whenText(item) {
        if (item.allDay) return "All day";
        const begin = new Date(item.beginMilliseconds);
        const today = new Date();
        const sameDay = begin.toDateString() === today.toDateString();
        const time = begin.toLocaleTimeString([], {hour: "numeric", minute: "2-digit"});
        return sameDay ? time
            : begin.toLocaleDateString([], {weekday: "short"}) + " " + time;
    }
    async function refresh() {
        try {
            const result = await dikciz.command("dataProjection", {kind: "agenda", limit: 8, hours: 48});
            const items = Array.isArray(result.items) ? result.items : [];
            const list = byId("items");
            list.replaceChildren();
            for (const item of items) {
                const row = document.createElement("li");
                const when = document.createElement("span");
                when.className = "when";
                when.textContent = whenText(item);
                const main = document.createElement("div");
                main.className = "main";
                const title = document.createElement("strong");
                title.textContent = item.title || "Event";
                main.append(title);
                if (item.location) {
                    const detail = document.createElement("span");
                    detail.textContent = item.location;
                    main.append(detail);
                }
                row.append(when, main);
                list.append(row);
            }
            byId("status").textContent =
                result.state === "unavailable"
                    ? "Unavailable (" + (result.reason || "not enrolled") +
                      "): enrol the domain and grant the Android permission."
                    : (items.length ? "" : "No upcoming events.");
        } catch (error) {
            byId("status").textContent = "Unavailable: consent this widget for the agenda projection in Data surface settings. Editing the widget source suspends consent.";
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
