(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("dataProjection", {kind: "clock"});
            // Clock projection fields are top-level, not items.
            const item = result;
            byId("big").textContent = item.nowMilliseconds
                ? new Date(item.nowMilliseconds).toLocaleTimeString([], {hour: "2-digit", minute: "2-digit"})
                : "—";
            byId("count").textContent = item.timeZone || "";
            byId("status").textContent = item.nextAlarmAtMilliseconds
                ? "Next alarm " + new Date(item.nextAlarmAtMilliseconds).toLocaleString()
                : "No alarm set.";
        } catch (error) {
            byId("status").textContent = "Unavailable: consent this widget for the clock projection in Data surface settings. Editing the widget source suspends consent.";
        }
    }
    refresh();
    setInterval(refresh, 30000);
})();
