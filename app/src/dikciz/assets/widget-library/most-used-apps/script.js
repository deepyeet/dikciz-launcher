(() => {
    const MAX_APPS = 8, ICON_SIZE = 64, REFRESH_MS = 60000;
    const PACKAGE_EVENT = "packageChanged";
    const PACKAGE_REMOVED = "removed";
    const removedPackages = new Set();
    let packageRevision = 0, refreshQueued = false;
    const byId = id => document.getElementById(id);
    let ready = false, busy = false, lastLoaded = 0;
    const visible = () => ready && selfWidget.visible && !document.hidden;
    const delay = milliseconds => new Promise(resolve => setTimeout(resolve, milliseconds));
    async function refresh() {
        if (!visible() || busy || Date.now() - lastLoaded < REFRESH_MS) return;
        busy = true;
        const revision = packageRevision;
        try {
            const result = await dikciz.command("appCatalogue");
            const seen = new Set();
            const apps = (Array.isArray(result.apps) ? result.apps : []).filter(app => {
                if (seen.has(app.packageName) || removedPackages.has(app.packageName)) return false;
                seen.add(app.packageName);
                return true;
            }).sort((a, b) => (result.usageAvailable ? b.foregroundMilliseconds - a.foregroundMilliseconds : 0) || a.label.localeCompare(b.label)).slice(0, MAX_APPS);
            const used = result.usageAvailable && apps.some(app => app.foregroundMilliseconds > 0);
            byId("title").textContent = used ? "Most used" : "Your apps";
            byId("count").textContent = used ? "Last 7 days" : "On this phone";
            byId("access").hidden = result.usageAvailable;
            byId("apps").replaceChildren();
            for (const app of apps) {
                if (removedPackages.has(app.packageName)) continue;
                const button = document.createElement("button");
                button.type = "button";
                button.dataset.packageName = app.packageName;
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
                        const launched = await dikciz.command("appAction", {action:"launch", component:app.component});
                        byId("status").textContent = launched.outcome === "launched" ? app.label + " opened." : "Open requested. " + (launched.reason || "Check Android.");
                    } catch (error) { byId("status").textContent = "Could not open app: " + error.message; }
                    finally { button.disabled = false; }
                });
                byId("apps").append(button);
                try {
                    const icon = await dikciz.command("appIcon", {component:app.component, sizePixels:ICON_SIZE});
                    const image = document.createElement("img");
                    image.alt = ""; image.width = image.height = ICON_SIZE;
                    image.src = "data:image/png;base64," + icon.pngBase64;
                    initial.replaceWith(image);
                } catch (error) { button.title = "Icon unavailable: " + error.message; }
                if (!visible()) return;
            }
            byId("status").textContent = used ? "Your most-used apps, ranked on this phone." : result.usageAvailable ? "No recent usage yet. Your apps are ready." : "Allow app history to rank your favourites.";
            lastLoaded = revision === packageRevision ? Date.now() : 0;
        } catch (error) { byId("status").textContent = "App list failed: " + error.message; }
        finally {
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
        if (event.type !== PACKAGE_EVENT || typeof event.payload?.packageName !== "string") return;
        const packageName = event.payload.packageName;
        packageRevision++;
        lastLoaded = 0;
        if (event.payload.change !== PACKAGE_REMOVED) {
            removedPackages.delete(packageName);
            return;
        }
        removedPackages.add(packageName);
        for (const button of byId("apps").querySelectorAll("button")) {
            if (button.dataset.packageName === packageName) button.remove();
        }
    }
    byId("access").addEventListener("click", async () => {
        try {
            await dikciz.command("requestDeviceAccess", {requirementId:"usageAccess"});
            lastLoaded = 0;
            byId("status").textContent = "Allow Usage access in Android, then return here.";
        } catch (error) { byId("status").textContent = "Access request failed: " + error.message; }
    });
    function visibilityChanged() {
        if (visible()) {
            lastLoaded = 0;
            if (busy) refreshQueued = true;
            else refresh();
            return;
        }
    }
    window.addEventListener("dikciz-ready", async () => {
        dikciz.onEvent(onPackageChanged);
        try {
            const widget = await selfWidget.get();
            const subscriptions = widget.eventSubscriptions || [];
            if (!subscriptions.some(subscription => subscription.event === PACKAGE_EVENT)) {
                const result = await selfWidget.patch({eventSubscriptions:[...subscriptions, {event:PACKAGE_EVENT, minimumIntervalMilliseconds:0}]});
                if (result.actions?.[0]?.outcome !== "executed") {
                    console.warn("package_event_subscription_failed", result.actions?.[0]?.outcome || "invalid_response");
                }
            }
        } catch (error) {
            console.warn("package_event_subscription_failed", error.code || "unknown");
        }
        ready = true;
        refresh();
    });
    window.addEventListener("dikciz-visibility", visibilityChanged);
    document.addEventListener("visibilitychange", visibilityChanged);
    window.addEventListener("pagehide", visibilityChanged);
    setInterval(refresh, REFRESH_MS);
})();

(() => {
    const card = document.querySelector(".card");
    const reduced = matchMedia("(prefers-reduced-motion: reduce)");
    const visibility = () => { document.body.dataset.visible = String(!document.hidden && window.selfWidget?.visible !== false); };
    card?.addEventListener("pointermove", event => {
        if (reduced.matches || event.pointerType === "touch") return;
        const bounds = card.getBoundingClientRect();
        card.style.setProperty("--ry", ((event.clientX - bounds.left) / bounds.width * 6 - 3) + "deg");
        card.style.setProperty("--rx", (3 - (event.clientY - bounds.top) / bounds.height * 6) + "deg");
    });
    card?.addEventListener("pointerleave", () => {
        card.style.setProperty("--rx", "0deg");
        card.style.setProperty("--ry", "0deg");
    });
    document.addEventListener("visibilitychange", visibility);
    window.addEventListener("dikciz-visibility", visibility);
    visibility();
})();
