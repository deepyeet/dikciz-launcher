(() => {
    const byId = id => document.getElementById(id);
    async function refresh() {
        try {
            const result = await dikciz.command("dataProjection", {kind: "device"});
            // Device projection fields are top-level, not items.
            const item = result;
            byId("big").textContent =
                item.batteryPercent == null ? "—" : item.batteryPercent + "%";
            byId("charge").textContent = item.charging ? "Charging" : "Battery";
            const list = byId("items");
            list.replaceChildren();
            const rows = [
                ["Network", item.wifi ? "Wi-Fi" :
                    item.cellular ? "Cellular" :
                    item.networkAvailable ? "Connected" : "None"],
                ["Power save", item.powerSaveMode ? "On" : "Off"],
                ["Storage free", item.storageFreeBytes == null ? "—" :
                    Math.round(item.storageFreeBytes / 1073741824) + " GB"],
            ];
            for (const [name, value] of rows) {
                const row = document.createElement("li");
                const label = document.createElement("span");
                label.className = "when";
                label.textContent = name;
                const main = document.createElement("div");
                main.className = "main";
                const detail = document.createElement("strong");
                detail.textContent = String(value);
                main.append(detail);
                row.append(label, main);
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
