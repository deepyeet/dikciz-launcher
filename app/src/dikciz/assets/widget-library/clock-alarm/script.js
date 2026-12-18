(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("dataProjection", {kind: "clock"});
            // Clock projection fields are top-level, not items.
            const item = result;
            const now = item.nowMilliseconds ? new Date(item.nowMilliseconds) : null;
            const zone = item.timeZone ? {timeZone: item.timeZone} : {};
            byId("big").textContent = now
                ? now.toLocaleTimeString([], {hour: "numeric", minute: "2-digit", ...zone})
                : "—";
            byId("date").textContent = now
                ? now.toLocaleDateString([], {weekday: "long", month: "long", day: "numeric", ...zone})
                : "";
            byId("status").textContent = item.nextAlarmAtMilliseconds
                ? "Next alarm " + new Date(item.nextAlarmAtMilliseconds)
                    .toLocaleString([], {weekday: "short", hour: "numeric", minute: "2-digit"})
                : "No alarm set.";
        } catch (error) {
            byId("status").textContent = "Unavailable: consent this widget for the clock projection in Data surface settings. Editing the widget source suspends consent.";
        }
    }
    refresh();
    setInterval(refresh, 30000);
})();
