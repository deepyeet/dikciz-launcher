(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    let items = [];
    // Fit-to-cell: the grid never scrolls. Columns and rows come
    // from the measured cell; icons step 48 -> 40px before a row
    // is dropped.
    function fit() {
        const pad = card.clientHeight < 180 ? 24 : 32;
        const width = card.clientWidth - pad;
        const height = card.clientHeight - pad;
        const cols = Math.max(3, Math.min(6, Math.floor((width + 8) / 72)));
        let icon = 48;
        let rows = Math.floor((height + 14) / (icon + 18 + 14));
        if (rows < 2) {
            icon = 40;
            rows = Math.floor((height + 14) / (icon + 18 + 14));
        }
        rows = Math.max(1, rows);
        return {cols, rows, icon, count: Math.min(24, cols * rows)};
    }
    function render() {
        const grid = byId("apps");
        const {cols, icon, count} = fit();
        card.classList.toggle("compact", card.clientHeight < 180);
        card.style.setProperty("--icon", icon + "px");
        grid.style.gridTemplateColumns = "repeat(" + cols + ",minmax(0,1fr))";
        grid.replaceChildren();
        for (const item of items.slice(0, count)) {
            const label = item.label || "App";
            const button = document.createElement("button");
            button.type = "button";
            button.setAttribute("aria-label", "Open " + label);
            const initial = document.createElement("span");
            initial.className = "initial";
            initial.textContent = label.slice(0, 1);
            initial.setAttribute("aria-hidden", "true");
            const text = document.createElement("span");
            text.className = "label";
            text.textContent = label;
            button.append(initial, text);
            if (item.component) {
                button.addEventListener("click", async () => {
                    button.disabled = true;
                    try {
                        await frecency.command("appAction",
                            {action: "launch", component: item.component});
                        byId("status").textContent = "";
                    } catch (error) {
                        byId("status").textContent = "Could not open " + label + ".";
                    } finally {
                        button.disabled = false;
                    }
                });
                frecency.command("appIcon", {component: item.component, sizePixels: 96})
                    .then(iconResult => {
                        const image = document.createElement("img");
                        image.alt = "";
                        image.width = image.height = icon;
                        image.src = "data:image/png;base64," + iconResult.pngBase64;
                        initial.replaceWith(image);
                    })
                    .catch(() => {});
            } else {
                button.disabled = true;
            }
            grid.append(button);
        }
    }
    function showEmpty(title, hint) {
        byId("empty-title").textContent = title;
        byId("empty-hint").textContent = hint || "";
        byId("empty").hidden = false;
        byId("apps").hidden = true;
    }
    new ResizeObserver(() => { if (items.length) render(); }).observe(card);
    async function refresh() {
        try {
            const result = await frecency.command("dataProjection",
                {kind: "frecency", limit: 24});
            items = Array.isArray(result.items) ? result.items : [];
            if (result.state === "unavailable" || !items.length) {
                showEmpty("Apps you use most will appear here.", "");
                return;
            }
            byId("empty").hidden = true;
            byId("apps").hidden = false;
            byId("status").textContent = "";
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
