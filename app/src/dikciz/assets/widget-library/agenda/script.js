(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("dataProjection", {kind: "agenda", limit: 8, hours: 48});
            const items = Array.isArray(result.items) ? result.items : [];
            byId("count").textContent = String(items.length);
            const list = byId("items");
            list.replaceChildren();
            for (const item of items) {
                const row = document.createElement("li");
                const title = document.createElement("strong");
                const detail = document.createElement("span");
                title.textContent = item.title || "Event";
                const when = item.allDay ? "All day" :
                    new Date(item.beginMilliseconds).toLocaleString();
                detail.textContent = when + (item.location ? " · " + item.location : "");
                row.append(title, detail);
                list.append(row);
            }
            byId("status").textContent =
                result.state === "unavailable"
                    ? "Unavailable (" + (result.reason || "not enrolled") +
                      "): enrol the domain and grant the Android permission."
                    : (items.length ? "" : "No upcoming events.");
        } catch (error) {
            byId("count").textContent = "—";
            byId("status").textContent = "Unavailable: consent this widget for the agenda projection in Data surface settings. Editing the widget source suspends consent.";
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
