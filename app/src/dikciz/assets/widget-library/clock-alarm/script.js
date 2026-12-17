(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("dataProjection", {kind: "clock"});
            const item = (result.items || [])[0] || {};
            byId("big").textContent = item.nowMilliseconds
                ? new Date(item.nowMilliseconds).toLocaleTimeString([], {hour: "2-digit", minute: "2-digit"})
                : "—";
            byId("count").textContent = item.timeZone || "";
            byId("status").textContent = item.nextAlarmMilliseconds
                ? "Next alarm " + new Date(item.nextAlarmMilliseconds).toLocaleString()
                : "No alarm set.";
        } catch (error) {
            byId("status").textContent = "Unavailable: consent this widget for the clock projection in Data surface settings. Editing the widget source suspends consent.";
        }
    }
    refresh();
    setInterval(refresh, 30000);
})();
