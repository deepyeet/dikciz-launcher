(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    const bell = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><path d="M6 16v-5a6 6 0 0 1 12 0v5l1.5 3h-15z"/><path d="M10 21a2.2 2.2 0 0 0 4 0"/></svg>';
    new ResizeObserver(() => {
        card.classList.toggle("compact", card.clientHeight < 180);
        card.classList.toggle("wide", card.clientWidth > 420);
    }).observe(card);
    let timer = 0;
    async function refresh() {
        clearTimeout(timer);
        try {
            const item = await frecency.command("dataProjection", {kind: "clock"});
            const now = item.nowMilliseconds ? new Date(item.nowMilliseconds) : null;
            const zone = item.timeZone ? {timeZone: item.timeZone} : {};
            byId("big").textContent = now
                ? now.toLocaleTimeString([], {hour: "numeric", minute: "2-digit", ...zone})
                : "—";
            byId("date").textContent = now
                ? now.toLocaleDateString([], {weekday: "long", month: "long", day: "numeric", ...zone})
                : "";
            const alarm = byId("alarm");
            if (item.nextAlarmAtMilliseconds) {
                alarm.classList.remove("none");
                alarm.innerHTML = bell;
                alarm.append("Alarm " + new Date(item.nextAlarmAtMilliseconds)
                    .toLocaleString([], {weekday: "short", hour: "numeric", minute: "2-digit"}));
            } else {
                alarm.classList.add("none");
                alarm.innerHTML = bell;
                alarm.append("No alarm set");
            }
            byId("status").textContent = "";
        } catch (error) {
            byId("status").textContent =
                error && error.code === "data_projection_no_consent"
                    ? "Waiting for your OK…"
                    : "Couldn't load just now. It'll retry on its own.";
        }
        // Tick on the minute boundary so the minute never lags.
        const delay = 60000 - (Date.now() % 60000) + 250;
        timer = setTimeout(refresh, delay);
    }
    refresh();
})();
