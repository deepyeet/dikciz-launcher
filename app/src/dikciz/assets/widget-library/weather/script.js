(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    const GLYPHS = {
        clear: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2.5M12 19.5V22M2 12h2.5M19.5 12H22M4.9 4.9l1.8 1.8M17.3 17.3l1.8 1.8M19.1 4.9l-1.8 1.8M6.7 17.3l-1.8 1.8"/></svg>',
        partlyCloudy: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="8" cy="8" r="3.2"/><path d="M8 2.5v1.6M2.5 8h1.6M4.2 4.2l1.1 1.1M10 20h8a4 4 0 0 0 .5-7.97A5.5 5.5 0 0 0 8 13.5 3.5 3.5 0 0 0 10 20z"/></svg>',
        cloudy: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M7 19h10.5a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.4 11 4 4 0 0 0 7 19z"/></svg>',
        fog: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M7 14h10.5a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.4 6 4 4 0 0 0 7 14zM4 18h16M6 21.5h12"/></svg>',
        drizzle: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M7 14h10.5a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.4 6 4 4 0 0 0 7 14zM8 18h.01M12 19.5h.01M16 18h.01"/></svg>',
        rain: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M7 14h10.5a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.4 6 4 4 0 0 0 7 14zM8 17.5l-1 3M12.5 17.5l-1 3M17 17.5l-1 3"/></svg>',
        snow: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M7 13h10.5a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.4 5 4 4 0 0 0 7 13zM8 17h.01M12 19h.01M16 17h.01M8 21h.01M16 21h.01"/></svg>',
        thunderstorm: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M7 13h10.5a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.4 5 4 4 0 0 0 7 13zM12.5 14 10 19h3l-1.5 4 5-6h-3.2z"/></svg>',
        unknown: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M7 19h10.5a4.5 4.5 0 0 0 .6-8.96A6 6 0 0 0 6.4 11 4 4 0 0 0 7 19z"/></svg>',
    };
    const WORDS = {
        clear: "Clear", partlyCloudy: "Partly cloudy", cloudy: "Cloudy",
        fog: "Fog", drizzle: "Drizzle", rain: "Rain", snow: "Snow",
        thunderstorm: "Thunderstorms", unknown: "",
    };
    let city = "";
    let units = "fahrenheit";
    let lastResult = null;
    function state() {
        const saved = (window.selfWidget && selfWidget.state) || {};
        city = typeof saved.city === "string" ? saved.city : "";
        units = saved.units === "celsius" ? "celsius" : "fahrenheit";
    }
    function show(id) {
        for (const name of ["config", "body", "empty"]) {
            byId(name).hidden = name !== id;
        }
    }
    function showEmpty(title, hint) {
        byId("empty-title").textContent = title;
        byId("empty-hint").textContent = hint || "";
        show("empty");
    }
    function showConfig() {
        byId("city").value = city;
        byId("units-f").setAttribute("aria-pressed", String(units === "fahrenheit"));
        byId("units-c").setAttribute("aria-pressed", String(units === "celsius"));
        show("config");
    }
    function degree(value) {
        return value == null ? "—" : Math.round(value) + "°";
    }
    function render(result) {
        lastResult = result;
        const place = result.place || {};
        byId("place").textContent =
            [place.name, place.region].filter(Boolean).join(", ");
        const current = result.current || {};
        byId("glyph").innerHTML = GLYPHS[current.condition] || GLYPHS.unknown;
        byId("temp").textContent = degree(current.temperature);
        byId("condition").textContent = WORDS[current.condition] || "";
        const meta = [];
        if (result.today) {
            meta.push("H " + degree(result.today.high) +
                "  L " + degree(result.today.low));
        }
        if (current.apparentTemperature != null) {
            meta.push("Feels " + degree(current.apparentTemperature));
        }
        if (result.today && result.today.precipitationProbabilityPercent != null) {
            meta.push(Math.round(result.today.precipitationProbabilityPercent) +
                "% precip");
        }
        byId("meta").textContent = meta.join(" · ");
        const hourly = byId("hourly");
        hourly.replaceChildren();
        const hours = Array.isArray(result.hourly) ? result.hourly : [];
        hourly.hidden = card.clientHeight < 240 || !hours.length;
        const shownHours = hours.slice(0, 6);
        // Precip chance only where it is worth acting on (>=20%);
        // reserve the line for every cell when any hour shows it
        // so temperatures stay aligned.
        const anyPrecip = shownHours.some(hour =>
            hour.precipitationProbabilityPercent != null &&
            hour.precipitationProbabilityPercent >= 20);
        for (const hour of shownHours) {
            const cell = document.createElement("div");
            const label = document.createElement("div");
            label.className = "h";
            label.textContent = new Date(hour.atMilliseconds)
                .toLocaleTimeString([], {hour: "numeric",
                    ...(place.timeZone
                        ? {timeZone: place.timeZone} : {})});
            const glyph = document.createElement("div");
            glyph.innerHTML = GLYPHS[hour.condition] || GLYPHS.unknown;
            const temp = document.createElement("div");
            temp.className = "t";
            temp.textContent = degree(hour.temperature);
            cell.append(label, glyph, temp);
            if (anyPrecip) {
                const precip = document.createElement("div");
                precip.className = "p";
                precip.textContent =
                    hour.precipitationProbabilityPercent != null &&
                    hour.precipitationProbabilityPercent >= 20
                        ? Math.round(
                            hour.precipitationProbabilityPercent) + "%"
                        : "";
                cell.append(precip);
            }
            hourly.append(cell);
        }
        const daily = byId("daily");
        daily.replaceChildren();
        const days = Array.isArray(result.daily) ? result.daily : [];
        daily.hidden = card.clientHeight < 300 || days.length < 2;
        for (const day of days.slice(0, 3)) {
            const row = document.createElement("li");
            const name = document.createElement("span");
            name.className = "day";
            name.textContent = new Date(day.date + "T12:00:00")
                .toLocaleDateString([], {weekday: "short"});
            const glyph = document.createElement("span");
            glyph.innerHTML = GLYPHS[day.condition] || GLYPHS.unknown;
            const range = document.createElement("span");
            range.className = "range";
            range.append(degree(day.low) + "  ");
            const high = document.createElement("b");
            high.textContent = degree(day.high);
            range.append(high);
            row.append(name, glyph);
            if (day.precipitationProbabilityPercent != null) {
                const precip = document.createElement("span");
                precip.className = "precip";
                precip.textContent = Math.round(
                    day.precipitationProbabilityPercent) + "% precip";
                row.append(precip);
            }
            row.append(range);
            daily.append(row);
        }
        const fetched = result.fetchedAtMilliseconds
            ? new Date(result.fetchedAtMilliseconds)
                .toLocaleTimeString([], {hour: "numeric", minute: "2-digit"})
            : "";
        byId("attribution").textContent = "Weather data: Open-Meteo" +
            (fetched ? " · updated " + fetched : "") +
            (result.stale ? " (offline copy)" : "");
        show("body");
    }
    async function refresh() {
        state();
        if (!city) {
            showConfig();
            return;
        }
        try {
            const result = await frecency.command("dataProjection",
                {kind: "weather", city, units});
            if (result.state === "unavailable") {
                if (result.reason === "city_not_found") {
                    showEmpty("Couldn't find \"" + city + "\"",
                        "Check the spelling, or add a state/country. Tap to change city.");
                } else if (result.reason === "network_unavailable") {
                    showEmpty("Weather is unavailable offline",
                        "It'll load when you're back online.");
                } else {
                    showEmpty("Couldn't load just now", "It'll retry on its own.");
                }
                return;
            }
            render(result);
        } catch (error) {
            showEmpty(
                error && error.code === "data_projection_no_consent"
                    ? "Waiting for your OK…" : "Couldn't load just now",
                error && error.code === "data_projection_no_consent"
                    ? "" : "It'll retry on its own.");
        }
    }
    async function save() {
        const value = byId("city").value.trim();
        if (!value) return;
        city = value;
        try {
            await selfWidget.patchState({...(selfWidget.state || {}), city, units});
        } catch (error) { /* refresh still uses the typed city */ }
        refresh();
    }
    byId("save").addEventListener("click", save);
    byId("city").addEventListener("keydown", event => {
        if (event.key === "Enter") save();
    });
    byId("units-f").addEventListener("click", () => { units = "fahrenheit"; showConfig(); });
    byId("units-c").addEventListener("click", () => { units = "celsius"; showConfig(); });
    byId("place").addEventListener("click", showConfig);
    byId("empty").addEventListener("click", () => { if (city) showConfig(); });
    new ResizeObserver(() => {
        card.classList.toggle("compact", card.clientHeight < 180);
        if (lastResult && !byId("body").hidden) render(lastResult);
    }).observe(card);
    document.addEventListener("visibilitychange", () => {
        if (!document.hidden) refresh();
    });
    window.addEventListener("frecency-ready", refresh);
    refresh();
    setInterval(refresh, 30 * 60000);
})();
