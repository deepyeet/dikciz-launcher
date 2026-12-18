(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    const phone = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><path d="M5 4h4l2 5-2.5 1.5a12 12 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2z"/></svg>';
    let items = [];
    function fitCount() {
        const pad = card.clientHeight < 180 ? 24 : 32;
        return Math.max(1, Math.min(8,
            Math.floor((card.clientHeight - pad) / 50)));
    }
    function render() {
        card.classList.toggle("compact", card.clientHeight < 180);
        const list = byId("items");
        list.replaceChildren();
        for (const item of items.slice(0, fitCount())) {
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
            if (item.starred) {
                const star = document.createElement("span");
                star.className = "star";
                star.textContent = "★";
                star.setAttribute("aria-label", "Starred");
                title.append(star);
            }
            main.append(title);
            row.append(avatar, main);
            if (item.hasPhone) {
                const glyph = document.createElement("span");
                glyph.className = "phone";
                glyph.innerHTML = phone;
                row.append(glyph);
            }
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
                {kind: "contacts", limit: 12});
            if (result.state === "unavailable") {
                if (result.reason === "permission_required") {
                    showEmpty("Frecency needs permission to read your contacts",
                        "Grant contacts permission in Data surface settings.");
                } else {
                    showEmpty("Contacts aren't turned on for widgets yet",
                        "Turn on contacts reading in Data surface settings.");
                }
                return;
            }
            items = Array.isArray(result.items) ? result.items : [];
            if (!items.length) {
                showEmpty("Star contacts in your Contacts app and they'll show here.", "");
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
