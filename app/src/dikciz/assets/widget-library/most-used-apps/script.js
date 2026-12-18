(() => {
    const REFRESH_MS = 60000;
    const PACKAGE_EVENT = "packageChanged";
    const removedPackages = new Set();
    let packageRevision = 0, refreshQueued = false;
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    let ready = false, busy = false, lastLoaded = 0;
    let apps = [];
    const visible = () => ready && selfWidget.visible && !document.hidden;
    // Fit-to-cell: the grid never scrolls.
    function fit() {
        const pad = card.clientHeight < 180 ? 24 : 32;
        const width = card.clientWidth - pad;
        const height = card.clientHeight - pad -
            (byId("access").hidden ? 0 : 40);
        const cols = Math.max(3, Math.min(6, Math.floor((width + 8) / 72)));
        let icon = 48;
        let rows = Math.floor((height + 14) / (icon + 18 + 14));
        if (rows < 2) {
            icon = 40;
            rows = Math.floor((height + 14) / (icon + 18 + 14));
        }
        rows = Math.max(1, rows);
        return {cols, icon, count: Math.min(24, cols * rows)};
    }
    function render() {
        const grid = byId("apps");
        const {cols, icon, count} = fit();
        card.classList.toggle("compact", card.clientHeight < 180);
        card.style.setProperty("--icon", icon + "px");
        grid.style.gridTemplateColumns = "repeat(" + cols + ",minmax(0,1fr))";
        grid.replaceChildren();
        for (const app of apps.slice(0, count)) {
            if (removedPackages.has(app.packageName)) continue;
            const button = document.createElement("button");
            button.type = "button";
            button.dataset.packageName = app.packageName;
            button.setAttribute("aria-label", "Open " + app.label);
            const initial = document.createElement("span");
            initial.className = "initial";
            initial.textContent = app.label.slice(0, 1);
            initial.setAttribute("aria-hidden", "true");
            const label = document.createElement("span");
            label.className = "label";
            label.textContent = app.label;
            button.append(initial, label);
            button.addEventListener("click", async () => {
                button.disabled = true;
                try {
                    await frecency.command("appAction",
                        {action: "launch", component: app.component});
                    byId("status").textContent = "";
                } catch (error) {
                    byId("status").textContent = "Could not open " + app.label + ".";
                } finally {
                    button.disabled = false;
                }
            });
            grid.append(button);
            frecency.command("appIcon", {component: app.component, sizePixels: 96})
                .then(iconResult => {
                    const image = document.createElement("img");
                    image.alt = "";
                    image.width = image.height = icon;
                    image.src = "data:image/png;base64," + iconResult.pngBase64;
                    initial.replaceWith(image);
                })
                .catch(() => {});
        }
    }
    function showEmpty(title, hint) {
        byId("empty-title").textContent = title;
        byId("empty-hint").textContent = hint || "";
        byId("empty").hidden = false;
        byId("apps").hidden = true;
    }
    new ResizeObserver(() => { if (apps.length) render(); }).observe(card);
    async function refresh() {
        if (!visible() || busy || Date.now() - lastLoaded < REFRESH_MS) return;
        busy = true;
        const revision = packageRevision;
        try {
            const result = await frecency.command("appCatalogue");
            const seen = new Set();
            apps = (Array.isArray(result.apps) ? result.apps : []).filter(app => {
                if (seen.has(app.packageName) || removedPackages.has(app.packageName)) return false;
                seen.add(app.packageName);
                return true;
            }).sort((a, b) =>
                (result.usageAvailable
                    ? b.foregroundMilliseconds - a.foregroundMilliseconds : 0) ||
                a.label.localeCompare(b.label));
            byId("access").hidden = result.usageAvailable;
            if (!apps.length) {
                showEmpty("Apps you use most will appear here.", "");
            } else {
                byId("empty").hidden = true;
                byId("apps").hidden = false;
                byId("status").textContent = result.usageAvailable
                    ? "" : "Allow app history to rank your favourites.";
                render();
            }
            lastLoaded = revision === packageRevision ? Date.now() : 0;
        } catch (error) {
            showEmpty("Couldn't load just now", "It'll retry on its own.");
        } finally {
            busy = false;
            if (revision === packageRevision) removedPackages.clear();
            if (refreshQueued) {
                refreshQueued = false;
                lastLoaded = 0;
                refresh();
            }
        }
    }
    function onPackageChanged(event) {
        if (event.type !== PACKAGE_EVENT ||
            typeof event.payload?.packageName !== "string") return;
        const packageName = event.payload.packageName;
        packageRevision++;
        lastLoaded = 0;
        if (event.payload.change !== "removed") {
            removedPackages.delete(packageName);
            return;
        }
        removedPackages.add(packageName);
        apps = apps.filter(app => app.packageName !== packageName);
        render();
    }
    byId("access").addEventListener("click", async () => {
        try {
            await frecency.command("requestDeviceAccess", {requirementId: "usageAccess"});
            lastLoaded = 0;
            byId("status").textContent = "Allow Usage access in Android, then return here.";
        } catch (error) {
            byId("status").textContent = "Couldn't open Android settings.";
        }
    });
    function visibilityChanged() {
        if (visible()) {
            lastLoaded = 0;
            if (busy) refreshQueued = true;
            else refresh();
        }
    }
    window.addEventListener("frecency-ready", async () => {
        dikciz.onEvent(onPackageChanged);
        try {
            const widget = await selfWidget.get();
            const subscriptions = widget.eventSubscriptions || [];
            if (!subscriptions.some(s => s.event === PACKAGE_EVENT)) {
                await selfWidget.patch({eventSubscriptions: [
                    ...subscriptions,
                    {event: PACKAGE_EVENT, minimumIntervalMilliseconds: 0},
                ]});
            }
        } catch (error) {
            console.warn("package_event_subscription_failed", error.code || "unknown");
        }
        ready = true;
        refresh();
    });
    window.addEventListener("dikciz-visibility", visibilityChanged);
    document.addEventListener("visibilitychange", visibilityChanged);
    setInterval(refresh, REFRESH_MS);
})();
