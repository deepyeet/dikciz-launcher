(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    let items = [];
    function appName(packageName) {
        if (!packageName) return "";
        const tail = packageName.split(".").filter(Boolean).pop() || packageName;
        return tail.charAt(0).toUpperCase() + tail.slice(1);
    }
    function whenText(milliseconds) {
        if (!milliseconds) return "";
        const minutes = Math.max(0,
            Math.round((Date.now() - milliseconds) / 60000));
        if (minutes < 1) return "now";
        if (minutes < 60) return minutes + "m";
        if (minutes < 1440) return Math.floor(minutes / 60) + "h";
        return Math.floor(minutes / 1440) + "d";
    }
    function fitCount() {
        const pad = card.clientHeight < 180 ? 24 : 32;
        return Math.max(1, Math.min(8,
            Math.floor((card.clientHeight - pad) / 66)));
    }
    function render() {
        card.classList.toggle("compact", card.clientHeight < 180);
        const list = byId("items");
        list.replaceChildren();
        for (const item of items.slice(0, fitCount())) {
            const row = document.createElement("li");
            const main = document.createElement("div");
            main.className = "main";
            const app = document.createElement("span");
            app.className = "app-name";
            app.textContent = appName(item.packageName);
            const title = document.createElement("strong");
            title.textContent = item.title || "Notification";
            main.append(app, title);
            if (item.text) {
                const detail = document.createElement("span");
                detail.className = "detail";
                detail.textContent = item.text;
                main.append(detail);
            }
            const when = document.createElement("span");
            when.className = "when";
            when.textContent = whenText(item.postTimeMilliseconds);
            row.append(main, when);
            list.append(row);
        }
    }
    function showEmpty(title, hint) {
        byId("empty-title").textContent = title;
        byId("empty-hint").textContent = hint || "";
        byId("empty").hidden = false;
        byId("items").hidden = true;
    }
    new ResizeObserver(() => { if (items.length) render(); }).observe(card);
    async function refresh() {
        try {
            const result = await frecency.command("dataProjection",
                {kind: "notifications", limit: 12});
            if (result.state === "unavailable") {
                if (result.reason === "notification_gate_disabled") {
                    showEmpty("Important notifications are turned off",
                        "Turn this on in Frecency settings › Accessibility, notifications and Shizuku.");
                } else if (result.reason === "grant_suspended") {
                    showEmpty("Waiting for your OK…",
                        "Reaffirm this widget in Frecency settings › Accessibility, notifications and Shizuku.");
                } else {
                    showEmpty("Frecency can't see notifications yet",
                        "Allow notification access in Frecency settings › Accessibility, notifications and Shizuku.");
                }
                return;
            }
            items = Array.isArray(result.items) ? result.items : [];
            if (!items.length) {
                showEmpty("No important notifications.", "");
                return;
            }
            byId("empty").hidden = true;
            byId("items").hidden = false;
            render();
        } catch (error) {
            showEmpty(
                error && error.code === "data_projection_no_consent"
                    ? "Waiting for your OK…" : "Couldn't load just now",
                error && error.code === "data_projection_no_consent"
                    ? "" : "It'll retry on its own.");
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
