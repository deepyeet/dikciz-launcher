(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("notificationsImportant", {limit: 5});
            const items = Array.isArray(result.notifications) ? result.notifications : [];
            const list = byId("items");
            list.replaceChildren();
            for (const item of items) {
                const row = document.createElement("li");
                const main = document.createElement("div");
                main.className = "main";
                const title = document.createElement("strong");
                title.textContent = item.title || "Notification";
                main.append(title);
                if (item.text) {
                    const detail = document.createElement("span");
                    detail.textContent = item.text;
                    main.append(detail);
                }
                row.append(main);
                list.append(row);
            }
            byId("status").textContent = items.length ? "" : "No important notifications.";
        } catch (error) {
            byId("status").textContent =
                "Unavailable: enable the notification gate and enrol this widget in Privileged settings.";
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
