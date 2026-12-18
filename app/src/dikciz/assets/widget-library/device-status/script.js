(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    new ResizeObserver(() => {
        card.classList.toggle("compact", card.clientHeight < 180);
    }).observe(card);
    function gb(bytes) {
        return Math.round(bytes / 1073741824);
    }
    async function refresh() {
        try {
            const item = await frecency.command("dataProjection", {kind: "device"});
            const percent = item.batteryPercent;
            byId("big").textContent = percent == null ? "—" : percent + "%";
            byId("bolt").hidden = !item.charging;
            byId("charge").textContent = item.charging ? "Charging" : "Battery";
            byId("bar-fill").style.width =
                (percent == null ? 0 : Math.max(0, Math.min(100, percent))) + "%";
            byId("battery").classList.toggle("low",
                percent != null && percent < 20 && !item.charging);
            card.classList.toggle("low",
                percent != null && percent < 20 && !item.charging);
            byId("storage").innerHTML = "";
            if (item.storageFreeBytes == null) {
                byId("storage").textContent = "—";
            } else if (item.storageTotalBytes) {
                byId("storage").append(gb(item.storageFreeBytes) + " GB free ");
                const small = document.createElement("small");
                small.textContent = "of " + gb(item.storageTotalBytes) + " GB";
                byId("storage").append(small);
            } else {
                byId("storage").textContent = gb(item.storageFreeBytes) + " GB free";
            }
            byId("network").textContent = item.wifi ? "Wi-Fi"
                : item.cellular ? "Cellular"
                : item.networkAvailable ? "Connected" : "Offline";
            byId("power").textContent = item.powerSaveMode ? "On" : "Off";
            // Absence is the normal state: hide the cell when off
            // and space is tight.
            byId("power-cell").hidden =
                !item.powerSaveMode && card.clientWidth < 340;
            byId("status").textContent = "";
        } catch (error) {
            byId("status").textContent =
                error && error.code === "data_projection_no_consent"
                    ? "Waiting for your OK…"
                    : "Couldn't load just now. It'll retry on its own.";
        }
    }
    refresh();
    setInterval(refresh, 60000);
})();
