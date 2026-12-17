(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("dataProjection", {kind: "device"});
            // Device projection fields are top-level, not items.
            const item = result;
            byId("big").textContent =
                item.batteryPercent == null ? "—" : item.batteryPercent + "%";
            byId("count").textContent = item.charging ? "charging" : "battery";
            const list = byId("items");
            list.replaceChildren();
            const rows = [
                ["Network", item.wifi ? "wifi" :
                    item.cellular ? "cellular" :
                    item.networkAvailable ? "connected" : "none"],
                ["Power save", item.powerSaveMode ? "on" : "off"],
                ["Storage free", item.storageFreeBytes == null ? "—" :
                    Math.round(item.storageFreeBytes / 1073741824) + " GB"],
            ];
            for (const [name, value] of rows) {
                const row = document.createElement("li");
                const title = document.createElement("strong");
                title.textContent = name;
                const detail = document.createElement("span");
                detail.textContent = String(value);
                row.append(title, detail);
                list.append(row);
            }
            byId("status").textContent = "";
        } catch (error) {
            byId("status").textContent = "Unavailable: consent this widget for the device projection in Data surface settings. Editing the widget source suspends consent.";
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
