(() => {
    const byId = id => document.getElementById(id);
    const card = byId("card");
    new ResizeObserver(() => {
        card.classList.toggle("compact", card.clientHeight < 180);
    }).observe(card);
    const headlines = {
        ready: "Ready",
        attention: "Needs you",
        bridge_disabled: "Bridge off",
        not_installed: "Not installed",
    };
    async function refresh() {
        try {
            const item = await frecency.command(
                "dataProjection", {kind: "muse"});
            byId("big").textContent =
                headlines[item.state] || "Muse";
            card.classList.toggle(
                "attention", item.state === "attention");
            byId("sub").textContent =
                item.state === "bridge_disabled"
                    ? "Enable the Muse bridge in Bridges settings"
                    : item.state === "not_installed"
                        ? "Muse app not found on this phone"
                        : item.deepLinkConfigured
                            ? "Chat deep link configured"
                            : "Tap to open Muse";
            byId("alerts").textContent =
                item.museNotificationsPending == null
                    ? "unknown"
                    : String(item.museNotificationsPending);
            byId("approvals").textContent =
                String(item.approvalsPending == null
                    ? 0 : item.approvalsPending);
            launchComponent = item.launchComponent || null;
            byId("bridge").textContent =
                item.bridgeEnabled ? "On" : "Off";
            byId("status").textContent = "";
        } catch (error) {
            byId("status").textContent =
                error && error.code === "data_projection_no_consent"
                    ? "Waiting for your OK…"
                    : "Couldn't load just now. It'll retry on its own.";
        }
    }
    let launchComponent = null;
    card.addEventListener("click", async () => {
        try {
            if (!launchComponent) throw new Error("unavailable");
            await frecency.command("appAction", {
                action: "launch", component: launchComponent});
        } catch (error) {
            byId("status").textContent =
                "Couldn't open Muse. Check the bridge in Settings.";
        }
    });
    refresh();
    setInterval(refresh, 30000);
})();
