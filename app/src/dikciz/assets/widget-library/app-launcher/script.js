(() => {
    const SETTINGS_PACKAGE = "com.android.settings";
    const COMMAND_LOGS_TAIL = "launcherLogsTail";

    const STATUS_OPENED = "Android Settings opened.";
    const status = document.getElementById("status");
    const log = document.getElementById("log");

    const latestLogMessage = records => {
        const latest = Array.isArray(records) ? records[0] : undefined;
        if (!latest) return "No launcher log records yet.";
        const level = typeof latest.level === "string" ? latest.level : "info";
        const event = typeof latest.event === "string" ? latest.event : "unknown event";
        const source = typeof latest.component === "string" ? latest.component : "frecency";
        return `Latest ${level}: ${event} (${source})`;
    };

    document.getElementById("open").addEventListener("click", async () => {
        try {
            // Placed widgets may not fire arbitrary activity intents;
            // launch the Settings app through the catalogue instead.
            const catalogue = await window.frecency.command("appCatalogue", {query: SETTINGS_PACKAGE});
            const settings = (catalogue.apps || []).find(app => app.packageName === SETTINGS_PACKAGE);
            if (!settings) throw new Error("Settings app not found");
            await window.frecency.command("appAction", {action: "launch", component: settings.component});
            status.textContent = STATUS_OPENED;
        } catch (error) {
            status.textContent = `App settings failed: ${error.message}`;
        }
    });

    document.getElementById("logs").addEventListener("click", async () => {
        try {
            const result = await window.frecency.command(COMMAND_LOGS_TAIL, {maxLines: 1});
            log.textContent = latestLogMessage(result.records);
        } catch (error) {
            log.textContent = `Log query failed: ${error.message}`;
        }
    });
})();
