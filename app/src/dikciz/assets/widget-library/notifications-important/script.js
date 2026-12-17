(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("notificationsImportant", {limit: 5});
            const items = Array.isArray(result.notifications) ? result.notifications : [];
            byId("count").textContent = String(items.length);
            const list = byId("items");
            list.replaceChildren();
            for (const item of items) {
                const row = document.createElement("li");
                const title = document.createElement("strong");
                title.textContent = item.title || item.packageName || "Notification";
                const detail = document.createElement("span");
                detail.textContent = item.text || item.category || item.mode || "";
                row.append(title, detail);
                list.append(row);
            }
            byId("status").textContent = items.length ? "" : "No important notifications.";
        } catch (error) {
            byId("count").textContent = "—";
            byId("status").textContent =
                "Unavailable: enable the notification gate and enrol this widget in Privileged settings.";
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
