(() => {
    const byId = id => document.getElementById(id);
    const card = document.querySelector(".card");
    const BELL = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><path d="M6 16v-5a6 6 0 0 1 12 0v5l1.5 3h-15z"/><path d="M10 21a2.2 2.2 0 0 0 4 0"/></svg>';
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
    const WET_CONDITIONS = ["rain", "drizzle", "thunderstorm", "snow"];

    // Size tiers, re-evaluated on resize; rendering reads the same
    // thresholds so labels/counts and CSS stay in agreement.
    // Default span is 8x2; the base tier fits that cell and
    // the tiers above/below grow/shed sections from there.
    function size() {
        return {
            height: card.clientHeight,
            width: card.clientWidth,
            tall: card.clientHeight >= 300,
            roomy: card.clientHeight >= 255,
            short: card.clientHeight < 195,
            tiny: card.clientHeight < 150,
            narrow: card.clientWidth < 330,
            xnarrow: card.clientWidth < 250,
        };
    }
    function applySize() {
        const s = size();
        card.classList.toggle("tall", s.tall);
        card.classList.toggle("roomy", s.roomy);
        card.classList.toggle("short", s.short);
        card.classList.toggle("tiny", s.tiny);
        card.classList.toggle("narrow", s.narrow);
        card.classList.toggle("xnarrow", s.xnarrow);
    }

    function zoneOption(timeZone) {
        return timeZone ? {timeZone} : {};
    }
    function degree(value) {
        return value == null ? "—" : Math.round(value) + "°";
    }
    function percent(value) {
        return value == null ? null : Math.round(value) + "%";
    }

    // ---- Clock + alarm (own timer, own failure surface) ----
    let lastClock = null;
    let clockTimer = 0;

    function relativeAlarm(alarmMs, nowMs) {
        const minutes = Math.round((alarmMs - nowMs) / 60000);
        if (minutes <= 0) return "now";
        if (minutes < 60) return "in " + minutes + "m";
        const hours = Math.floor(minutes / 60);
        const rest = minutes % 60;
        if (hours < 24) {
            return "in " + hours + "h" + (rest ? " " + rest + "m" : "");
        }
        const days = Math.floor(hours / 24);
        const restHours = hours % 24;
        return "in " + days + "d" + (restHours ? " " + restHours + "h" : "");
    }

    function renderClock() {
        if (!lastClock) return;
        const s = size();
        const zone = zoneOption(lastClock.timeZone);
        const now = new Date(lastClock.nowMilliseconds);
        byId("time").textContent = now.toLocaleTimeString([],
            {hour: "numeric", minute: "2-digit", ...zone});
        byId("date").textContent = now.toLocaleDateString([],
            s.width >= 430
                ? {weekday: "long", month: "long", day: "numeric", ...zone}
                : {weekday: "short", month: "short", day: "numeric",
                    ...zone});
        const alarm = byId("alarm");
        alarm.innerHTML = BELL;
        if (lastClock.nextAlarmAtMilliseconds) {
            alarm.classList.remove("none");
            const at = new Date(lastClock.nextAlarmAtMilliseconds);
            const relative = relativeAlarm(
                lastClock.nextAlarmAtMilliseconds, lastClock.nowMilliseconds);
            const sameDay = at.toLocaleDateString([], zone) ===
                now.toLocaleDateString([], zone);
            const when = at.toLocaleString([], sameDay
                ? {hour: "numeric", minute: "2-digit", ...zone}
                : {weekday: "short", hour: "numeric",
                    minute: "2-digit", ...zone});
            alarm.append(s.narrow ? relative
                : when + " · " + relative);
            alarm.setAttribute("aria-label", "Next alarm " +
                at.toLocaleString([], {weekday: "short",
                    hour: "numeric", minute: "2-digit", ...zone}) +
                ", " + relative + ". Open alarms");
        } else {
            alarm.classList.add("none");
            alarm.append(s.xnarrow ? "None" : "No alarm");
            alarm.setAttribute("aria-label",
                "No alarm set. Open alarms");
        }
    }

    // Alarm tap (0.95.0): open the system Clock app's alarms
    // page. Placed widgets may fire exactly this one intent
    // (activity SHOW_ALARMS, no data; registry cell + pipeline
    // enforce it). If no app handles it, fall back to launching
    // a known clock app through the catalogue, the same route
    // other bundled widgets use to open apps. Only the alarm
    // element is the tap target; clock/weather taps keep their
    // own behaviour.
    const CLOCK_PACKAGES = [
        "com.google.android.deskclock",
        "com.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.oneplus.deskclock",
        "com.coloros.alarmclock",
        "com.miui.clock",
    ];
    let openingAlarms = false;
    async function openAlarms() {
        if (openingAlarms) return;
        openingAlarms = true;
        try {
            await frecency.command("intent", {
                intentType: "activity",
                action: "android.intent.action.SHOW_ALARMS",
            });
            byId("clock-status").textContent = "";
        } catch (intentError) {
            try {
                let clock = null;
                for (const packageName of CLOCK_PACKAGES) {
                    const catalogue = await frecency.command(
                        "appCatalogue", {query: packageName});
                    clock = (catalogue.apps || []).find(app =>
                        app.packageName === packageName);
                    if (clock) break;
                }
                if (!clock) throw new Error("no clock app");
                await frecency.command("appAction", {
                    action: "launch", component: clock.component,
                });
                byId("clock-status").textContent = "";
            } catch (fallbackError) {
                byId("clock-status").textContent =
                    "Couldn't open alarms.";
            }
        } finally {
            openingAlarms = false;
        }
    }
    byId("alarm").addEventListener("click", openAlarms);

    async function refreshClock() {
        clearTimeout(clockTimer);
        try {
            const item = await frecency.command("dataProjection",
                {kind: "clock"});
            lastClock = {
                nowMilliseconds: item.nowMilliseconds || Date.now(),
                timeZone: item.timeZone || null,
                nextAlarmAtMilliseconds:
                    item.nextAlarmAtMilliseconds || null,
            };
            renderClock();
            byId("clock-status").textContent = "";
        } catch (error) {
            // Weather keeps rendering; only the header degrades.
            // A previously rendered time stays up (it may lag a
            // minute) rather than blanking on a transient failure.
            if (!lastClock) {
                byId("time").textContent = "—";
                byId("date").textContent = "";
                const alarm = byId("alarm");
                alarm.classList.add("none");
                alarm.innerHTML = BELL;
                alarm.append("Alarm unknown");
            }
            byId("clock-status").textContent =
                error && error.code === "data_projection_no_consent"
                    ? "Waiting for your OK…"
                    : "Couldn't update the time. Retrying.";
        }
        // Tick on the minute boundary so the minute never lags
        // and the relative alarm stays honest.
        clockTimer = setTimeout(refreshClock,
            60000 - (Date.now() % 60000) + 250);
    }

    // ---- Weather (own timer, own failure surface) ----
    let city = "";
    let units = "fahrenheit";
    let lastWeather = null;
    let weatherStale = false;
    let lastWeatherFetch = 0;
    let configuring = false;
    // Bumped by every weather fetch (and every save) so a slow
    // earlier request can never overwrite a newer one.
    let weatherGeneration = 0;
    // City/units from the latest save, kept until the saved state
    // catches up: patchState can fail, and even on success the
    // state push can lag, so rereading state right after a save
    // would lose the typed city. replaced* is the saved state the
    // save was made against; a saved state matching neither it nor
    // the pending values was changed elsewhere and wins.
    let pendingWeatherState = null;

    function readState() {
        const saved = (window.selfWidget && selfWidget.state) || {};
        const savedCity = typeof saved.city === "string" ? saved.city : "";
        const savedUnits =
            saved.units === "celsius" ? "celsius" : "fahrenheit";
        if (pendingWeatherState) {
            if (savedCity === pendingWeatherState.city &&
                    savedUnits === pendingWeatherState.units) {
                pendingWeatherState = null;
            } else if (savedCity === pendingWeatherState.replacedCity &&
                    savedUnits === pendingWeatherState.replacedUnits) {
                city = pendingWeatherState.city;
                units = pendingWeatherState.units;
                return;
            } else {
                pendingWeatherState = null;
            }
        }
        city = savedCity;
        units = savedUnits;
    }
    function show(id) {
        for (const name of ["config", "body", "empty"]) {
            byId(name).hidden = name !== id;
        }
        configuring = id === "config";
    }
    function showEmpty(title, hint) {
        byId("empty-title").textContent = title;
        byId("empty-hint").textContent = hint || "";
        show("empty");
    }
    function showConfig() {
        byId("city").value = city;
        byId("units-f").setAttribute("aria-pressed",
            String(units === "fahrenheit"));
        byId("units-c").setAttribute("aria-pressed",
            String(units === "celsius"));
        byId("cancel").hidden = !city;
        show("config");
    }

    function hourLabel(atMs, timeZone) {
        return new Date(atMs).toLocaleTimeString([],
            {hour: "numeric", ...zoneOption(timeZone)});
    }

    // One line summarising precipitation over the hourly window,
    // derived from probability + amount. "Wet" needs a likely
    // probability or a real amount; "possible" is the >=20% tier
    // the hourly strip also surfaces.
    function rainLine(result, timeZone) {
        const hours = (Array.isArray(result.hourly) ? result.hourly : [])
            .filter(hour => hour && hour.atMilliseconds);
        const current = result.current || {};
        if (!hours.length) {
            const today = result.today || {};
            const chance = percent(today.precipitationProbabilityPercent);
            return chance
                ? chance + " chance of precipitation today"
                : "";
        }
        const prob = hour => hour.precipitationProbabilityPercent;
        const mm = hour => hour.precipitationMillimeters;
        const wet = hour =>
            (prob(hour) != null && prob(hour) >= 50) ||
            (mm(hour) != null && mm(hour) >= 0.2);
        const possible = hour =>
            (prob(hour) != null && prob(hour) >= 20) ||
            (mm(hour) != null && mm(hour) >= 0.1);
        const word = list => list.some(hour => hour.condition === "snow") &&
            !list.some(hour => hour.condition === "rain" ||
                hour.condition === "thunderstorm")
            ? "Snow" : "Rain";
        const amount = list => {
            if (!list.some(hour => mm(hour) != null)) return "";
            const total = list.reduce(
                (sum, hour) => sum + (mm(hour) || 0), 0);
            if (total < 0.1) return "";
            return units === "celsius"
                ? "≈" + total.toFixed(1) + " mm"
                : "≈" + (total / 25.4).toFixed(2) + " in";
        };
        const join = parts => parts.filter(Boolean).join(" · ");

        const rainingNow = (current.precipitation != null &&
                current.precipitation > 0) ||
            WET_CONDITIONS.includes(current.condition) ||
            wet(hours[0]);
        if (rainingNow) {
            const name = current.condition === "snow" ? "Snow" :
                word(hours.slice(0, 6));
            const easing = hours.findIndex(
                (hour, index) => index > 0 && !possible(hour));
            const total = amount(hours.slice(0, 6));
            if (easing === -1) {
                return join([name + " now · continuing through " +
                    hourLabel(hours[hours.length - 1].atMilliseconds,
                        timeZone) + "+", total]);
            }
            return join([name + " now · easing by " +
                hourLabel(hours[easing].atMilliseconds, timeZone), total]);
        }
        const firstWet = hours.findIndex(wet);
        if (firstWet !== -1) {
            const window = hours.slice(firstWet, firstWet + 6);
            const peak = Math.max(...window
                .map(prob).filter(value => value != null), 0);
            return join([
                word(window) + " likely from " +
                    hourLabel(hours[firstWet].atMilliseconds, timeZone),
                peak ? "peak " + Math.round(peak) + "%" : "",
                amount(window),
            ]);
        }
        const firstPossible = hours.findIndex(possible);
        if (firstPossible !== -1) {
            const window = hours.slice(firstPossible, firstPossible + 6);
            const peak = Math.max(...window
                .map(prob).filter(value => value != null), 0);
            return join([
                "Possible " + word(window).toLowerCase() + " around " +
                    hourLabel(hours[firstPossible].atMilliseconds, timeZone),
                peak ? Math.round(peak) + "%" : "",
            ]);
        }
        return "No precipitation expected in the next " +
            hours.length + " hours";
    }

    function renderWeather() {
        if (!lastWeather) return;
        const result = lastWeather;
        const s = size();
        const place = result.place || {};
        const timeZone = place.timeZone || null;
        const zone = zoneOption(timeZone);
        byId("place").textContent =
            [place.name, place.region].filter(Boolean).join(", ");
        const current = result.current || {};
        byId("glyph").innerHTML =
            GLYPHS[current.condition] || GLYPHS.unknown;
        byId("temp").textContent = degree(current.temperature);
        byId("condition").textContent = WORDS[current.condition] || "";
        const meta = [];
        if (result.today) {
            meta.push("H " + degree(result.today.high) +
                " L " + degree(result.today.low));
        }
        if (current.apparentTemperature != null && !s.xnarrow) {
            meta.push("Feels " + degree(current.apparentTemperature));
        }
        if (s.tall && current.humidityPercent != null) {
            meta.push(Math.round(current.humidityPercent) + "% humidity");
        }
        if (s.tall && current.windSpeed != null) {
            meta.push("Wind " + Math.round(current.windSpeed) +
                (units === "celsius" ? " km/h" : " mph"));
        }
        byId("meta").textContent = meta.join(" · ");
        byId("rain").textContent = rainLine(result, timeZone);

        const hourly = byId("hourly");
        hourly.replaceChildren();
        const hours = Array.isArray(result.hourly) ? result.hourly : [];
        const count = s.width >= 340 ? 8 : s.width >= 280 ? 7 : 6;
        const shown = hours.slice(0, count);
        hourly.hidden = s.tiny || !shown.length;
        hourly.style.gridTemplateColumns =
            "repeat(" + Math.max(shown.length, 1) + ",minmax(0,1fr))";
        const anyPrecip = shown.some(hour =>
            hour.precipitationProbabilityPercent != null &&
            hour.precipitationProbabilityPercent >= 20);
        const nowMs = Date.now();
        for (const hour of shown) {
            const cell = document.createElement("div");
            cell.className = "hour";
            const label = document.createElement("div");
            label.className = "h";
            label.textContent = hour.atMilliseconds <= nowMs &&
                    nowMs < hour.atMilliseconds + 3600000
                ? "Now"
                : hourLabel(hour.atMilliseconds, timeZone);
            const glyph = document.createElement("div");
            glyph.className = "g";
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
                        ? percent(hour.precipitationProbabilityPercent)
                        : "";
                cell.append(precip);
            }
            hourly.append(cell);
        }

        const daily = byId("daily");
        daily.replaceChildren();
        const days = (Array.isArray(result.daily) ? result.daily : [])
            .slice(0, 4);
        daily.hidden = s.short || days.length < 2;
        const todayKey = new Intl.DateTimeFormat("en-CA",
            {year: "numeric", month: "2-digit", day: "2-digit", ...zone})
            .format(new Date());
        for (const day of days) {
            const chip = document.createElement("li");
            chip.className = "chip";
            const name = document.createElement("span");
            name.className = "d-day";
            name.textContent = day.date === todayKey
                ? "Today"
                : new Date(day.date + "T12:00:00Z").toLocaleDateString([],
                    {weekday: s.narrow ? "narrow" : "short",
                        timeZone: "UTC"});
            const range = document.createElement("span");
            range.className = "d-range";
            range.append(degree(day.low) + "/");
            const high = document.createElement("b");
            high.textContent = degree(day.high);
            range.append(high);
            chip.append(name, range);
            const chance = percent(day.precipitationProbabilityPercent);
            if (chance) {
                const precip = document.createElement("span");
                precip.className = "d-precip";
                precip.textContent = chance;
                chip.append(precip);
            }
            daily.append(chip);
        }

        const fetched = result.fetchedAtMilliseconds
            ? new Date(result.fetchedAtMilliseconds)
                .toLocaleTimeString([],
                    {hour: "numeric", minute: "2-digit", ...zone})
            : "";
        byId("attribution").textContent =
            (s.narrow ? "Open-Meteo" : "Weather data: Open-Meteo") +
            (fetched && !s.xnarrow ? " · " + fetched : "") +
            (result.stale ? " (offline copy)" : "") +
            (weatherStale ? " · couldn't refresh" : "");
        show("body");
    }

    // explicit ({city, units}) is passed by save() so the refresh
    // uses the typed values even if patchState failed or the saved
    // state has not caught up yet; other callers reread state.
    async function refreshWeather(explicit) {
        // Never clobber an open config form (or its unsaved units
        // choice) from a timer/visibility refresh.
        if (configuring) return;
        const generation = ++weatherGeneration;
        if (explicit) {
            city = explicit.city;
            units = explicit.units;
        } else {
            readState();
        }
        if (!city) {
            showConfig();
            return;
        }
        const requestCity = city;
        const requestUnits = units;
        try {
            const result = await frecency.command("dataProjection",
                {kind: "weather", city: requestCity, units: requestUnits});
            // A newer fetch/save superseded this one, or the config
            // form was opened while it was in flight: showing or
            // rendering now would clobber the form (and any city
            // typed into it), so drop the result entirely.
            if (generation !== weatherGeneration || configuring) return;
            lastWeatherFetch = Date.now();
            // The form may have toggled units mid-flight; the data
            // being rendered is in requestUnits.
            units = requestUnits;
            if (result.state === "unavailable") {
                if (lastWeather && result.reason !== "city_not_found") {
                    weatherStale = true;
                    renderWeather();
                } else if (result.reason === "city_not_found") {
                    lastWeather = null;
                    showEmpty("Couldn't find \"" + requestCity + "\"",
                        "Check the spelling, or add a state/country. " +
                        "Tap to change city.");
                } else if (result.reason === "network_unavailable") {
                    showEmpty("Weather is unavailable offline",
                        "It'll load when you're back online.");
                } else {
                    showEmpty("Couldn't load weather",
                        "It'll retry on its own.");
                }
                return;
            }
            lastWeather = result;
            weatherStale = false;
            renderWeather();
        } catch (error) {
            if (generation !== weatherGeneration || configuring) return;
            // The clock header is unaffected; keep the last good
            // forecast up when there is one.
            units = requestUnits;
            if (lastWeather) {
                weatherStale = true;
                renderWeather();
            } else {
                showEmpty(
                    error && error.code === "data_projection_no_consent"
                        ? "Waiting for your OK…" : "Couldn't load weather",
                    error && error.code === "data_projection_no_consent"
                        ? "" : "It'll retry on its own.");
            }
        }
    }

    async function save() {
        const value = byId("city").value.trim();
        if (!value) return;
        const savedUnits = units;
        // Invalidate any in-flight fetch for the old city; if a
        // newer save starts while patchState is awaited, this one
        // must not refresh with its now-stale values afterwards.
        const generation = ++weatherGeneration;
        city = value;
        const saved = (window.selfWidget && selfWidget.state) || {};
        pendingWeatherState = {
            city: value,
            units: savedUnits,
            replacedCity: typeof saved.city === "string" ? saved.city : "",
            replacedUnits:
                saved.units === "celsius" ? "celsius" : "fahrenheit",
        };
        try {
            await selfWidget.patchState(
                {...saved, city: value, units: savedUnits});
        } catch (error) {
            // pendingWeatherState keeps the typed city/units in
            // memory, and the explicit refresh below uses them
            // without rereading the (unchanged) saved state.
        }
        if (generation !== weatherGeneration) return;
        configuring = false;
        lastWeather = null;
        refreshWeather({city: value, units: savedUnits});
    }
    byId("save").addEventListener("click", save);
    byId("city").addEventListener("keydown", event => {
        if (event.key === "Enter") save();
    });
    // Units toggle updates pressed state only; re-showing the
    // form would wipe a typed-but-unsaved city.
    function setUnits(next) {
        units = next;
        byId("units-f").setAttribute("aria-pressed",
            String(units === "fahrenheit"));
        byId("units-c").setAttribute("aria-pressed",
            String(units === "celsius"));
    }
    byId("units-f").addEventListener("click",
        () => setUnits("fahrenheit"));
    byId("units-c").addEventListener("click",
        () => setUnits("celsius"));
    byId("cancel").addEventListener("click", () => {
        configuring = false;
        readState();
        if (lastWeather) renderWeather(); else refreshWeather();
    });
    byId("place").addEventListener("click", showConfig);
    byId("empty").addEventListener("click", () => { if (city) showConfig(); });

    // Resize re-renders from cache only; neither projection is
    // refetched just because the cell changed size.
    new ResizeObserver(() => {
        applySize();
        renderClock();
        if (!configuring && lastWeather) renderWeather();
    }).observe(card);
    document.addEventListener("visibilitychange", () => {
        if (document.hidden) return;
        refreshClock();
        if (Date.now() - lastWeatherFetch > 10 * 60000) refreshWeather();
    });
    window.addEventListener("frecency-ready", () => {
        refreshClock();
        refreshWeather();
    });
    applySize();
    refreshClock();
    refreshWeather();
    setInterval(refreshWeather, 30 * 60000);
})();
