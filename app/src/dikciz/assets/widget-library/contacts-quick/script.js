(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("dataProjection", {kind: "contacts", limit: 8});
            const items = Array.isArray(result.items) ? result.items : [];
            const list = byId("items");
            list.replaceChildren();
            for (const item of items) {
                const name = item.displayName || "Contact";
                const row = document.createElement("li");
                const avatar = document.createElement("span");
                avatar.className = "avatar";
                avatar.textContent = name.slice(0, 1);
                avatar.setAttribute("aria-hidden", "true");
                const main = document.createElement("div");
                main.className = "main";
                const title = document.createElement("strong");
                title.textContent = name;
                main.append(title);
                row.append(avatar, main);
                list.append(row);
            }
            byId("status").textContent =
                result.state === "unavailable"
                    ? "Unavailable (" + (result.reason || "not enrolled") +
                      "): enrol the domain and grant the Android permission."
                    : (items.length ? "" : "No starred contacts.");
        } catch (error) {
            byId("status").textContent = "Unavailable: consent this widget for the contacts projection in Data surface settings. Editing the widget source suspends consent.";
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
