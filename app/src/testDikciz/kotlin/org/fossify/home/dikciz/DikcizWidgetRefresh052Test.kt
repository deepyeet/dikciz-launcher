package org.fossify.home.dikciz

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.52.0 widgets overhaul: bundled seeding refresh identity,
 * consent carry-over, weather parsing, next-step card detection,
 * agenda scroll-region precedence, dock sizing, and shared-CSS
 * drift. Pure logic; live WebView/Open-Meteo behaviour is not
 * exercised here.
 */
class DikcizWidgetRefresh052Test {

    private fun library(): File =
        File("src/dikciz/assets/widget-library")
            .takeIf { it.isDirectory }
            ?: File("app/src/dikciz/assets/widget-library")

    private fun assetSource(packageId: String) =
        DikcizBundledWidgetRefresh.BundledSource(
            packageId,
            File(library(), "$packageId/index.html").readText(),
            File(library(), "$packageId/style.css").readText(),
            File(library(), "$packageId/script.js").readText(),
        )

    private fun configuration(widgets: List<HomeWidget>) =
        HomeConfiguration(
            version = 1,
            limits = DikcizLimits(
                maxConfigBytes = 1_000_000,
                maxComponentCharacters = 512,
                maxHtmlWidgetDocumentBytes = 262_144,
                maxHtmlWidgetsPerPage = 8,
                maxIdentifierCharacters = 64,
                maxPages = 16,
                maxTextCharacters = 4096,
                maxTitleCharacters = 128,
                maxWidgetsPerPage = 64,
            ),
            logging = DikcizLoggingConfiguration(
                DikcizLogLevel.Info, 7, 16 * 1024 * 1024,
            ),
            rootNamespaces = JSONObject(),
            launcherNamespaces = JSONObject(),
            pages = listOf(
                HomePage(
                    "home", "home", PagePosition(0, 0), widgets,
                ),
            ),
            homePageID = "home",
            selectedPageID = "home",
        )

    // ---- library seeding decision --------------------------------

    @Test
    fun libraryRefreshOnlyOverwritesShippedSource() {
        val current = assetSource("agenda")
        // Absent: seed.
        assertTrue(
            DikcizBundledWidgetRefresh.libraryShouldWrite(
                "agenda", null, current,
            ),
        )
        // Current: write path (manifest may differ).
        assertTrue(
            DikcizBundledWidgetRefresh.libraryShouldWrite(
                "agenda", current, current,
            ),
        )
        // Owner-edited: never overwritten.
        val edited = current.copy(html = current.html + "<!-- mine -->")
        assertFalse(
            DikcizBundledWidgetRefresh.libraryShouldWrite(
                "agenda", edited, current,
            ),
        )
        // A shipped source of another package is not agenda's.
        val clock = assetSource("clock-alarm")
        assertFalse(
            DikcizBundledWidgetRefresh.libraryShouldWrite(
                "agenda", clock, current,
            ),
        )
    }

    // ---- placed refresh + consent migration ----------------------

    @Test
    fun placedRefreshPreservesPlacementAndState() {
        // Simulate a stale placed copy: current source is the
        // "new" asset, the placed widget carries an older shipped
        // hash by using another package's current source as the
        // stand-in old version of itself.
        val current = assetSource("agenda")
        val stale = assetSource("clock-alarm")
        val placed = HtmlHomeWidget(
            id = "w1",
            title = "My agenda",
            html = stale.html,
            css = stale.css,
            javascript = stale.javascript,
            state = JSONObject().put("city", "Sammamish"),
            showTitle = true,
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 8, 3),
        )
        val result = DikcizBundledWidgetRefresh.refreshPlaced(
            configuration(listOf(placed)),
            mapOf("clock-alarm" to current.copy(packageId = "clock-alarm")),
        )
        val refreshed = result.configuration.pages.single()
            .widgets.single() as HtmlHomeWidget
        assertEquals(current.html, refreshed.html)
        assertEquals(current.css, refreshed.css)
        assertEquals(current.javascript, refreshed.javascript)
        assertEquals("w1", refreshed.id)
        assertEquals("My agenda", refreshed.title)
        assertTrue(refreshed.showTitle)
        assertEquals(
            "Sammamish", refreshed.state.getString("city"),
        )
        assertEquals(DikcizGridRectangle(0, 0, 8, 3), refreshed.cell)
        assertEquals(1, result.migrations.size)
        assertEquals("clock-alarm", result.migrations.single().packageId)
    }

    @Test
    fun placedOwnerEditedSourceIsUntouched() {
        val current = assetSource("agenda")
        val edited = HtmlHomeWidget(
            id = "w1",
            title = "Agenda",
            html = current.html + "<!-- owner edit -->",
            css = current.css,
            javascript = current.javascript,
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 8, 3),
        )
        val result = DikcizBundledWidgetRefresh.refreshPlaced(
            configuration(listOf(edited)),
            mapOf("agenda" to current),
        )
        assertFalse(result.changed)
        val kept = result.configuration.pages.single()
            .widgets.single() as HtmlHomeWidget
        assertEquals(edited.html, kept.html)
    }

    @Test
    fun consentMigrationRequiresSameFieldsVersion() {
        val migration = DikcizBundledWidgetRefresh.ConsentMigration(
            widgetAddress = "1H1V-w1",
            packageId = "agenda",
            oldConsentHash = "sha256:old",
            newConsentHash = "sha256:new",
        )
        val state = DikcizDataSurface.State(
            widgetConsents = listOf(
                DikcizDataSurface.WidgetConsent(
                    "1H1V-w1", "agenda", "sha256:old",
                    DikcizDataSurface.PROJECTION_FIELDS_VERSION,
                ),
                DikcizDataSurface.WidgetConsent(
                    "1H1V-w1", "contacts", "sha256:other",
                    DikcizDataSurface.PROJECTION_FIELDS_VERSION,
                ),
                DikcizDataSurface.WidgetConsent(
                    "1H1V-w2", "agenda", "sha256:old",
                    DikcizDataSurface.PROJECTION_FIELDS_VERSION,
                ),
            ),
        )
        val migrated = DikcizBundledWidgetRefresh.migrateConsents(
            state, listOf(migration),
        )
        assertEquals(
            "sha256:new", migrated.widgetConsents[0].sourceHash,
        )
        assertEquals(
            "sha256:other", migrated.widgetConsents[1].sourceHash,
        )
        assertEquals(
            "sha256:old", migrated.widgetConsents[2].sourceHash,
        )
        // A fields-version bump does not carry consent over: the
        // owner re-approves the new field set.
        val bumped = DikcizBundledWidgetRefresh.migrateConsents(
            state, listOf(migration),
            fieldsVersion =
                DikcizDataSurface.PROJECTION_FIELDS_VERSION + 1,
        )
        assertEquals(
            "sha256:old", bumped.widgetConsents[0].sourceHash,
        )
    }

    // ---- weather --------------------------------------------------

    @Test
    fun weatherConditionCodesAndGeocode() {
        assertEquals("clear", DikcizWeatherProvider.conditionForCode(0))
        assertEquals(
            "partlyCloudy", DikcizWeatherProvider.conditionForCode(2),
        )
        assertEquals("rain", DikcizWeatherProvider.conditionForCode(63))
        assertEquals("snow", DikcizWeatherProvider.conditionForCode(73))
        assertEquals(
            "thunderstorm", DikcizWeatherProvider.conditionForCode(95),
        )
        assertEquals(
            "unknown", DikcizWeatherProvider.conditionForCode(42),
        )
        val place = DikcizWeatherProvider.parseGeocode(
            JSONObject().put(
                "results",
                JSONArray().put(
                    JSONObject()
                        .put("name", "Sammamish")
                        .put("admin1", "Washington")
                        .put("country", "United States")
                        .put("latitude", 47.616)
                        .put("longitude", -122.035),
                ),
            ),
        )
        assertNotNull(place)
        assertEquals("Sammamish", place!!.name)
        assertNull(
            DikcizWeatherProvider.parseGeocode(JSONObject()),
        )
    }

    @Test
    fun weatherForecastShape() {
        val document = JSONObject()
            .put("utc_offset_seconds", -28_800)
            .put(
                "current",
                JSONObject()
                    .put("temperature_2m", 52.0)
                    .put("apparent_temperature", 50.0)
                    .put("relative_humidity_2m", 70)
                    .put("weather_code", 3)
                    .put("is_day", 1)
                    .put("wind_speed_10m", 6.0)
                    .put("precipitation", 0.0),
            )
            .put(
                "hourly",
                JSONObject()
                    .put(
                        "time",
                        JSONArray().put("2026-12-18T10:00"),
                    )
                    .put(
                        "temperature_2m",
                        JSONArray().put(52.0),
                    )
                    .put("weather_code", JSONArray().put(3))
                    .put(
                        "precipitation_probability",
                        JSONArray().put(10),
                    ),
            )
            .put(
                "daily",
                JSONObject()
                    .put("time", JSONArray().put("2026-12-18"))
                    .put("weather_code", JSONArray().put(3))
                    .put(
                        "temperature_2m_max",
                        JSONArray().put(55.0),
                    )
                    .put(
                        "temperature_2m_min",
                        JSONArray().put(44.0),
                    )
                    .put(
                        "precipitation_probability_max",
                        JSONArray().put(20),
                    )
                    .put(
                        "sunrise",
                        JSONArray().put("2026-12-18T07:55"),
                    )
                    .put(
                        "sunset",
                        JSONArray().put("2026-12-18T16:20"),
                    ),
            )
        val result = DikcizWeatherProvider.parseForecast(
            document, "Sammamish", "Washington", "United States",
            "fahrenheit", 1_700_000_000_000L,
        )
        assertEquals("available", result.getString("state"))
        assertEquals(
            "Sammamish",
            result.getJSONObject("place").getString("name"),
        )
        assertEquals(
            "cloudy",
            result.getJSONObject("current").getString("condition"),
        )
        assertEquals(
            55.0,
            result.getJSONObject("today").getDouble("high"),
            0.001,
        )
        assertTrue(result.has("hourly"))
        assertTrue(result.has("daily"))
        assertEquals(
            1_700_000_000_000L,
            result.getLong("fetchedAtMilliseconds"),
        )
    }

    // ---- next-step card -------------------------------------------

    private fun projectionRequest(kind: String) = JSONObject()
        .put(
            DikcizAutomationControlPlane.KEY_TYPE,
            DikcizDataSurface.TYPE_PROJECTION,
        )
        .put("kind", kind)

    private fun unavailableResponse(reason: String) = JSONObject()
        .put(
            DikcizAutomationControlPlane.KEY_TYPE,
            DikcizAutomationControlPlane.TYPE_RESULT,
        )
        .put(
            "result",
            JSONObject()
                .put("state", "unavailable")
                .put("reason", reason),
        )

    @Test
    fun nextStepDetectionIsClosedSet() {
        val enrolment = DikcizDataConsentPrompt.unavailableNextStep(
            projectionRequest("agenda"),
            unavailableResponse("enrolment_required"),
        )
        assertNotNull(enrolment)
        assertEquals(
            DikcizDataConsentPrompt.NextStepTarget.DataSurface,
            enrolment!!.target,
        )
        assertTrue(
            DikcizDataConsentPrompt.nextStepMessage(enrolment)
                .contains("Calendar"),
        )
        val listener = DikcizDataConsentPrompt.unavailableNextStep(
            projectionRequest("notifications"),
            unavailableResponse("notification_listener_unavailable"),
        )
        assertEquals(
            DikcizDataConsentPrompt.NextStepTarget.Privileged,
            listener!!.target,
        )
        // Reasons with no settings fix stay in-widget.
        assertNull(
            DikcizDataConsentPrompt.unavailableNextStep(
                projectionRequest("weather"),
                unavailableResponse("network_unavailable"),
            ),
        )
        assertNull(
            DikcizDataConsentPrompt.unavailableNextStep(
                projectionRequest("notifications"),
                unavailableResponse("grant_suspended"),
            ),
        )
    }

    // ---- agenda scroll precedence ---------------------------------

    @Test
    fun scrollableWidgetOwnsVerticalDragsUntilEdge() {
        fun resolve(
            gesture: DikcizGesture,
            context: DikcizGestureContext,
        ) = DikcizGesturePrecedence.resolve(
            gesture, DikcizGesturesConfiguration(), context,
        )
        val scrollable = DikcizGestureContext(
            startOnWidget = true,
            startOnScrollableWidget = true,
            widgetCanScrollUp = true,
            widgetCanScrollDown = true,
            hasPageAbove = true,
            hasPageBelow = true,
            hasPageToRight = true,
        )
        assertEquals(
            DikcizGestureDecision.Ignore("widget_scroll"),
            resolve(DikcizGesture.SwipeUp, scrollable),
        )
        assertEquals(
            DikcizGestureDecision.Ignore("widget_scroll"),
            resolve(DikcizGesture.SwipeDown, scrollable),
        )
        // Horizontal always pages.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Right),
            resolve(DikcizGesture.SwipeLeft, scrollable),
        )
        // At the scroll edge the same drag pages.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Down),
            resolve(
                DikcizGesture.SwipeUp,
                scrollable.copy(widgetCanScrollDown = false),
            ),
        )
        // Edge strips always page.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Down),
            resolve(
                DikcizGesture.SwipeUp,
                scrollable.copy(startInWidgetEdgeStrip = true),
            ),
        )
    }

    // ---- dock sizing ----------------------------------------------

    @Test
    fun dockIconMatchesGridAndRowStaysUnlabeled() {
        // No label band is reserved at any height: dockShowLabels
        // scopes to the chrome shortcut row, never this row.
        assertEquals(48, DikcizDockView.iconSizeDp(64))
        assertEquals(36, DikcizDockView.iconSizeDp(48))
        assertTrue(DikcizDockView.buttonWidthDp(64) >= 52)
        assertEquals(16, DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT)
        assertFalse(DikcizChromeConfiguration().dockShowLabels)
    }

    // ---- shared CSS drift ------------------------------------------

    @Test
    fun bundledStyleCssMatchesSharedSources() {
        val shared = File(library(), "_shared")
        val core = File(shared, "card.css").readText()
        for (packageId in listOf(
            "agenda", "clock-alarm", "frecency-apps",
            "most-used-apps", "device-status", "contacts-quick",
            "notifications-important", "weather",
        )) {
            val delta = File(shared, "$packageId.css").readText()
            val shipped = File(library(), "$packageId/style.css")
                .readText()
            assertEquals(
                "$packageId style.css drifted from _shared; " +
                    "run scripts/sync-widget-css.py",
                core.trimEnd('\n') + "\n" + delta, shipped,
            )
        }
    }
}
