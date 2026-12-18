(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("dataProjection", {kind: "frecency", limit: 12});
            const items = Array.isArray(result.items) ? result.items : [];
            const grid = byId("apps");
            grid.replaceChildren();
            for (const item of items) {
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
                            await dikciz.command("appAction", {action: "launch", component: item.component});
                        } catch (error) {
                            byId("status").textContent = "Could not open " + label + ".";
                        } finally {
                            button.disabled = false;
                        }
                    });
                } else {
                    button.disabled = true;
                }
                grid.append(button);
                if (item.component) {
                    dikciz.command("appIcon", {component: item.component, sizePixels: 96})
                        .then(icon => {
                            const image = document.createElement("img");
                            image.alt = "";
                            image.width = image.height = 48;
                            image.src = "data:image/png;base64," + icon.pngBase64;
                            initial.replaceWith(image);
                        })
                        .catch(() => {});
                }
            }
            byId("status").textContent =
                result.state === "unavailable"
                    ? "Unavailable (" + (result.reason || "no data") + ")."
                    : (items.length ? "" : "No frequent apps yet.");
        } catch (error) {
            byId("status").textContent = "Unavailable: consent this widget for the frecency projection in Data surface settings. Editing the widget source suspends consent.";
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
