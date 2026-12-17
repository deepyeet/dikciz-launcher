package org.fossify.home.dikciz

import android.view.InputDevice
import android.view.MotionEvent
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.Before

/**
 * T2 review blockers: card self-approval, G1 grant epochs, presence
 * on every input path, anti-spam stamp survival, journal stripping,
 * plus the cheap non-blocking fixes.
 */
class DikcizT2ReviewTest {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    private fun token(id: String, vararg permissions: String): DikcizActor =
        DikcizActor.token(
            DikcizRemoteAccess(
                id = id,
                name = id,
                permissions = permissions.toSet(),
            ) { true },
        )

    private fun card(
        cardId: String,
        actor: String = "script:a",
        state: String = "active",
        priority: String = "normal",
        createdAt: Long = 1_000L,
        expiresAt: Long = 10_000_000L,
        snoozeUntil: Long = 0L,
    ): JSONObject = JSONObject()
        .put("cardId", cardId)
        .put("actor", actor)
        .put("kind", "approval")
        .put("priority", priority)
        .put("title", "Ship?")
        .put("body", "")
        .put("state", state)
        .put("createdAt", createdAt)
        .put("expiresAt", expiresAt)
        .put("snoozeUntil", snoozeUntil)

    private val noQuiet = DikcizAgentCards.Policy(quietHoursEnabled = false)

    // --- Blocker 1: card self-approval --------------------------------

    @Test
    fun realOwnerTouchPredicate() {
        fun touch(
            action: Int = MotionEvent.ACTION_UP,
            toolType: Int = MotionEvent.TOOL_TYPE_FINGER,
            deviceId: Int = 3,
            source: Int = InputDevice.SOURCE_TOUCHSCREEN,
            downTime: Long = 1_000L,
            eventTime: Long = 1_100L,
            x: Float = 50f,
            y: Float = 20f,
        ): Boolean = DikcizAgentCards.isRealOwnerTouch(
            action, toolType, deviceId, source,
            downTime, eventTime, x, y, 100, 48,
        )
        assertTrue(touch())
        assertTrue(touch(action = MotionEvent.ACTION_DOWN, eventTime = 1_000L))
        // Injected/virtual device, mouse, outside bounds, stale press.
        assertFalse(touch(deviceId = -1))
        assertFalse(
            touch(
                toolType = MotionEvent.TOOL_TYPE_MOUSE,
                source = InputDevice.SOURCE_MOUSE,
            ),
        )
        assertFalse(touch(x = 101f))
        assertFalse(touch(eventTime = 20_000L))
        assertFalse(touch(action = MotionEvent.ACTION_MOVE))
    }

    @Test
    fun cardSemanticIdsAreRecognised() {
        assertTrue(
            DikcizAgentCards.isCardSemanticId(
                "launcher:agentCard:card-1:action:yes",
            ),
        )
        assertFalse(DikcizAgentCards.isCardSemanticId("launcher:dock:0"))
    }

    @Test
    fun ownerActVisibilitySetExcludesSnoozedHiddenAndOverflow() {
        val now = 5_000L
        val cards = listOf(
            card("visible", createdAt = 4_000L),
            card("snoozed", state = "snoozed", snoozeUntil = 9_000L),
            card("expired", expiresAt = 4_000L),
            card("resolved", state = "acted"),
            card("overflow1", priority = "urgent", createdAt = 4_100L),
            card("overflow2", priority = "urgent", createdAt = 4_200L),
            card("overflow3", priority = "urgent", createdAt = 4_300L),
        )
        val visible = DikcizAgentCards.sortedVisible(cards, noQuiet, now)
            .take(3).map { it.optString("cardId") }
        assertEquals(listOf("overflow3", "overflow2", "overflow1"), visible)
        assertFalse("snoozed" in visible)
        assertFalse("visible" in visible)
    }

    @Test
    fun snapshotCardReadRequiresAgentCardsGrant() {
        assertFalse(DikcizActorPipeline.mayReadAgentCards(null))
        assertFalse(
            DikcizActorPipeline.mayReadAgentCards(
                DikcizActor.script("ui", setOf("commandUiControl")),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayReadAgentCards(
                DikcizActor.script("cards", setOf("commandAgentCards")),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayReadAgentCards(
                DikcizActor.ownerUi("home"),
            ),
        )
    }

    @Test
    fun onScreenCardReadIsOwnerOnlyEvenWithCardGrant() {
        // Accessibility tree and screenshots render every actor's
        // cards together with no per-card attribution, so the
        // binary agent-cards grant must not unredact/unmask them:
        // a card holder would read other actors' cards. Own cards
        // stay readable via semantic snapshot and agentCardsList.
        val script = DikcizActor.script("cards", setOf("commandAgentCards"))
        assertTrue(DikcizActorPipeline.mayReadAgentCards(script))
        assertFalse(DikcizActorPipeline.mayReadAgentCardsOnScreen(script))
        val scoped = token("cards", "agentCards.post")
        assertTrue(DikcizActorPipeline.mayReadAgentCards(scoped))
        assertFalse(DikcizActorPipeline.mayReadAgentCardsOnScreen(scoped))
        assertFalse(
            DikcizActorPipeline.mayReadAgentCardsOnScreen(
                DikcizActor.script("ui", setOf("commandUiControl")),
            ),
        )
        assertFalse(DikcizActorPipeline.mayReadAgentCardsOnScreen(null))
        assertTrue(
            DikcizActorPipeline.mayReadAgentCardsOnScreen(
                DikcizActor.ownerUi("home"),
            ),
        )
        // A wrapper around a card-grant script gains nothing; a
        // wrapper around the owner keeps owner authority.
        assertFalse(
            DikcizActorPipeline.mayReadAgentCardsOnScreen(
                DikcizActor.job("job-1", script),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayReadAgentCardsOnScreen(
                DikcizActor.job("job-2", DikcizActor.ownerUi("home")),
            ),
        )
    }

    @Test
    fun cardBoundsPublishDecision() {
        // Published from the container's layout-change listener
        // (before draw): visible positive-size container publishes
        // its screen rectangle; hidden or zero-size publishes null
        // so masking/gesture gating clear with the cards.
        assertEquals(
            listOf(24, 120, 1024, 420),
            dikcizAgentCardBoundsToPublish(
                visible = true, width = 1000, height = 300,
                locationX = 24, locationY = 120,
            )?.toList(),
        )
        assertNull(
            dikcizAgentCardBoundsToPublish(
                visible = false, width = 1000, height = 300,
                locationX = 24, locationY = 120,
            ),
        )
        assertNull(
            dikcizAgentCardBoundsToPublish(
                visible = true, width = 0, height = 300,
                locationX = 24, locationY = 120,
            ),
        )
        assertNull(
            dikcizAgentCardBoundsToPublish(
                visible = true, width = 1000, height = 0,
                locationX = 24, locationY = 120,
            ),
        )
    }

    @Test
    fun accessibilityCardSubtreeRedactionPropagates() {
        assertTrue(dikcizIsAgentCardsResourceName("dikciz_agent_cards"))
        assertTrue(
            dikcizIsAgentCardsResourceName(
                "eu.psyb0t.dikciz.launcher:id/dikciz_agent_cards",
            ),
        )
        assertFalse(dikcizIsAgentCardsResourceName("dikciz_dock"))
        assertTrue(
            dikcizAccessibilityNodeAgentCardsRedacted(null, true),
        )
        assertFalse(
            dikcizAccessibilityNodeAgentCardsRedacted(null, false),
        )
    }

    @Test
    fun cardGestureDeniedOnlyInBoundsOnFrecency() {
        val gesture = DikcizAccessibilityGesture.fromFields(
            snapshotID = "snapshot",
            kind = DikcizAccessibilityGestureKind.Tap,
            durationMilliseconds = 60L,
            humanize = false,
            targetWidth = null,
            targetHeight = null,
        ) { field -> mapOf("x" to 400, "y" to 300).getValue(field) }
        val bounds = intArrayOf(100, 200, 700, 500)
        assertTrue(
            dikcizAgentCardGestureDenied(gesture, true, bounds, 10f),
        )
        assertFalse(
            dikcizAgentCardGestureDenied(gesture, false, bounds, 10f),
        )
        assertFalse(
            dikcizAgentCardGestureDenied(gesture, true, null, 10f),
        )
        assertTrue(
            dikcizAgentCardGestureDenied(
                gesture, true, intArrayOf(1, 2), 10f,
            ),
        )
    }

    // --- Blocker 2: G1 grant epochs ------------------------------------

    @Test
    fun legacyEventsReadNeverReceivesNewFeedTypes() {
        val legacy = token("legacy", "events.read")
        assertEquals(
            DikcizEventJournal.FeedAccess.Legacy,
            DikcizEventJournal.feedAccess(legacy),
        )
        for (name in DikcizChangeFeed.NEW_FEED_NAMES) {
            assertFalse(
                DikcizEventJournal.matchesName(
                    DikcizEventJournal.FeedAccess.Legacy, name, emptySet(),
                ),
            )
            assertFalse(
                DikcizChangeFeed.liveDeliveryAllowed(
                    setOf("events.read"), false, name,
                ),
            )
        }
        // Legacy types still flow to the legacy epoch.
        assertTrue(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.Legacy,
                "packageChanged", emptySet(),
            ),
        )
        assertTrue(
            DikcizChangeFeed.liveDeliveryAllowed(
                setOf("events.read"), false, null,
            ),
        )
    }

    @Test
    fun feedEpochCombinations() {
        assertEquals(
            DikcizEventJournal.FeedAccess.ChangeFeedOnly,
            DikcizEventJournal.feedAccess(token("v2", "events.read.v2")),
        )
        // T4: legacy+v2 is FullV2, never T4 types; all three
        // epochs together read the full journal.
        assertEquals(
            DikcizEventJournal.FeedAccess.FullV2,
            DikcizEventJournal.feedAccess(
                token("both", "events.read", "events.read.v2"),
            ),
        )
        assertEquals(
            DikcizEventJournal.FeedAccess.Full,
            DikcizEventJournal.feedAccess(
                token(
                    "all", "events.read", "events.read.v2",
                    "events.read.v3",
                ),
            ),
        )
        assertEquals(
            DikcizEventJournal.FeedAccess.Legacy,
            DikcizEventJournal.feedAccess(
                token("explicit", "command.eventJournalRead"),
            ),
        )
        assertEquals(
            DikcizEventJournal.FeedAccess.Denied,
            DikcizEventJournal.feedAccess(token("none")),
        )
        // Change-feed-only sees journal-always metadata, nothing else.
        assertTrue(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.ChangeFeedOnly,
                "agentCardPosted", emptySet(),
            ),
        )
        assertFalse(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.ChangeFeedOnly,
                "notificationPosted", emptySet(),
            ),
        )
        assertTrue(
            DikcizChangeFeed.liveDeliveryAllowed(
                setOf("events.read.v2"), false, "agentCardPosted",
            ),
        )
        assertFalse(
            DikcizChangeFeed.liveDeliveryAllowed(
                setOf("events.read.v2"), false, null,
            ),
        )
    }

    @Test
    fun scriptJournalEpochsAndConsumerNamespacing() {
        val audit = DikcizActor.script("audit", setOf("commandAudit"))
        val feed = DikcizActor.script("feed", setOf("commandChangeFeed"))
        val both = DikcizActor.script(
            "both", setOf("commandAudit", "commandChangeFeed"),
        )
        assertEquals(
            DikcizEventJournal.FeedAccess.Legacy,
            DikcizEventJournal.feedAccess(audit),
        )
        assertEquals(
            DikcizEventJournal.FeedAccess.ChangeFeedOnly,
            DikcizEventJournal.feedAccess(feed),
        )
        assertEquals(
            DikcizEventJournal.FeedAccess.FullV2,
            DikcizEventJournal.feedAccess(both),
        )
        // Every non-owner consumer is namespaced; owner stays bare;
        // change-feed tokens keep the T2 v2 prefix.
        assertEquals("", DikcizEventJournal.consumerPrefix(
            DikcizActor.ownerUi("home"),
        ))
        assertEquals(
            "v2:v2tok:",
            DikcizEventJournal.consumerPrefix(
                token("v2tok", "events.read.v2"),
            ),
        )
        val auditPrefix = DikcizEventJournal.consumerPrefix(audit)
        val legacyPrefix = DikcizEventJournal.consumerPrefix(
            token("legacy", "events.read"),
        )
        assertTrue(auditPrefix.startsWith("actor:"))
        assertTrue(legacyPrefix.startsWith("actor:"))
        assertFalse(auditPrefix == legacyPrefix)
        // commandChangeFeed is an alternative pipeline grant for
        // journal reads, never for journal configuration.
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                feed, "eventJournalRead", JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                feed, "eventJournalConfigure", JSONObject(),
            ),
        )
    }

    @Test
    fun layoutApplyNeedsDedicatedScriptBucket() {
        val cell = DikcizCommandRegistry.CELLS
            .first { it.type == "layoutApply" }
        assertEquals("LAUNCHER.layoutApply", cell.bucket)
        assertEquals("commandLayoutApply", cell.scriptGrant)
        val launcherOnly = DikcizActor.script(
            "legacy", setOf("commandLauncher"),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                launcherOnly, "layoutApply", JSONObject(),
            ),
        )
        val granted = DikcizActor.script(
            "layout", setOf("commandLayoutApply"),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                granted, "layoutApply", JSONObject(),
            ),
        )
    }

    // --- Blocker 3: presence on every input path -----------------------

    @Test
    fun presenceGateCoversAccessibilityInputPaths() {
        for (type in listOf(
            "tap", "longPress", "setText", "scrollBy", "scrollTo",
            "accessibilityAction", "accessibilityGesture",
            "accessibilityGlobalAction",
        )) {
            assertTrue(type, type in DikcizPresence.INPUT_INJECTION_TYPES)
        }
        assertFalse("snapshot" in DikcizPresence.INPUT_INJECTION_TYPES)
    }

    // --- Blocker 4: anti-spam stamps -----------------------------------

    @Test
    fun stampCountsAreExactBeyond64AndSurvivePrune() {
        val now = 100_000_000L
        val stamps = (1..200).map { now - it * 1_000L }
        val (hour, day) = DikcizAgentCards.stampCounts(stamps, now)
        assertEquals(200, hour)
        assertEquals(200, day)
        val store = mutableMapOf(
            "script:a" to stamps.toMutableList(),
            "script:old" to mutableListOf(now - 25L * 60 * 60 * 1000),
        )
        DikcizAgentCards.pruneStamps(store, now)
        // Recent stamps survive (card expiry cannot reset them: they
        // live outside cards); only >24h stamps age out.
        assertEquals(200, store["script:a"]?.size)
        assertFalse(store.containsKey("script:old"))
    }

    // --- Blocker 5: journal stripping ----------------------------------

    @Test
    fun journalStrippingIsRecursiveAndDropsCoordinates() {
        val payload = JSONObject()
            .put("packageName", "com.example")
            .put("latitude", 47.6)
            .put("longitude", -122.3)
            .put(
                "nested",
                JSONObject()
                    .put("title", "secret")
                    .put("Lat", 47.6)
                    .put("action_token", "tok")
                    .put(
                        "items",
                        JSONArray()
                            .put(JSONObject().put("body", "secret"))
                            .put(JSONObject().put("count", 2)),
                    ),
            )
            .put(
                "location",
                JSONObject().put("lat", 1.0).put("lng", 2.0),
            )
        val stripped = DikcizEventJournal.stripPayloadForJournal(payload)
        val text = stripped.toString()
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("47.6"))
        assertFalse(text.contains("tok"))
        assertEquals("com.example", stripped.getString("packageName"))
        assertEquals(
            2,
            stripped.getJSONObject("nested").getJSONArray("items")
                .getJSONObject(1).getInt("count"),
        )
    }

    @Test
    fun storedJournalRowsAreSanitizedOrDropped() {
        val row = JSONObject()
            .put("name", "locationChanged")
            .put(
                "payload",
                JSONObject().put("latitude", 47.6).put("provider", "gps"),
            )
            .toString()
        val sanitized = DikcizEventJournal.sanitizeSerialized(row)
        assertNotNull(sanitized)
        assertFalse(sanitized!!.contains("latitude"))
        assertTrue(sanitized.contains("gps"))
        assertNull(DikcizEventJournal.sanitizeSerialized("{not json"))
    }

    // --- Non-blocking cheap fixes ---------------------------------------

    @Test
    fun notificationAbsentRequiresNotificationsGrant() {
        val postcondition = JSONObject().put("kind", "notificationAbsent")
            .put("packageName", "com.example")
        val stateOnly = DikcizActor.script(
            "state", setOf("commandDataRead.state"),
        )
        assertNotNull(
            DikcizVerifiedAction.postconditionDenial(stateOnly, postcondition),
        )
        val notifications = DikcizActor.script(
            "notif", setOf("commandDataRead.notifications"),
        )
        assertNull(
            DikcizVerifiedAction.postconditionDenial(
                notifications, postcondition,
            ),
        )
    }

    @Test
    fun cardTextRejectsBidiControls() {
        for (bad in listOf("Ship\u202Etxt", "Ship\u2066x", "Ship\u200Fx")) {
            try {
                DikcizAgentCards.validatePost(
                    JSONObject().put("title", bad),
                )
                fail("expected bidi rejection")
            } catch (_: DikcizAutomationRequestException) {
                // expected
            }
        }
    }

    @Test
    fun dedupeBaitSwitchGuard() {
        val actions = JSONArray()
            .put(
                JSONObject().put("actionId", "yes").put("kind", "approve")
                    .put("label", "Yes"),
            )
            .put(
                JSONObject().put("actionId", "no").put("kind", "decline")
                    .put("label", "No"),
            )
        val existing = card("c1").put("actions", actions)
        assertNull(
            DikcizAgentCards.dedupeDenial(
                existing, "approval", "Ship?", "", actions,
            ),
        )
        assertNotNull(
            DikcizAgentCards.dedupeDenial(
                existing, "approval", "Ship it all?", "", actions,
            ),
        )
        assertNotNull(
            DikcizAgentCards.dedupeDenial(
                existing, "status", "Ship?", "", actions,
            ),
        )
        val swapped = JSONArray()
            .put(
                JSONObject().put("actionId", "yes").put("kind", "approve")
                    .put("label", "Yes")
                    .put("url", "https://example.com"),
            )
            .put(
                JSONObject().put("actionId", "no").put("kind", "decline")
                    .put("label", "No"),
            )
        assertNotNull(
            DikcizAgentCards.dedupeDenial(
                existing, "approval", "Ship?", "", swapped,
            ),
        )
    }

    @Test
    fun globalCapFairnessReservesOwnerCapacity() {
        val policy = DikcizAgentCards.Policy(
            quietHoursEnabled = false, maximumActiveCards = 20,
        )
        val mine = (1..10).map { card("m$it", actor = "script:a") }
        assertNotNull(
            DikcizAgentCards.activeCapDenial(
                false, "script:a", mine, policy, existing = false,
            ),
        )
        // Another actor may still post; dedupe updates take no slot.
        assertNull(
            DikcizAgentCards.activeCapDenial(
                false, "script:b", mine, policy, existing = false,
            ),
        )
        assertNull(
            DikcizAgentCards.activeCapDenial(
                false, "script:a", mine, policy, existing = true,
            ),
        )
        val nearFull = (1..15).map {
            card("c$it", actor = "script:${it % 3}")
        }
        assertNotNull(
            DikcizAgentCards.activeCapDenial(
                false, "script:new", nearFull, policy, existing = false,
            ),
        )
        assertNull(
            DikcizAgentCards.activeCapDenial(
                true, "ownerToken:x", nearFull, policy, existing = false,
            ),
        )
    }

    @Test
    fun nextTransitionCoversExpirySnoozeAndQuietBoundary() {
        val now = 5_000L
        val cards = listOf(
            card("a", expiresAt = 9_000L),
            card(
                "b", state = "snoozed",
                snoozeUntil = 7_000L, expiresAt = 20_000L,
            ),
            card("c", state = "acted", expiresAt = 6_000L),
        )
        assertEquals(
            7_000L,
            DikcizAgentCards.nextTransitionAt(cards, noQuiet, now),
        )
        val quiet = DikcizAgentCards.Policy(
            quietHoursEnabled = true,
            quietStartMinute = 23 * 60,
            quietEndMinute = 7 * 60,
        )
        val boundary = DikcizAgentCards.nextTransitionAt(
            emptyList(), quiet, now,
        )
        assertNotNull(boundary)
        assertTrue(boundary!! > now)
        assertNull(
            DikcizAgentCards.nextTransitionAt(emptyList(), noQuiet, now),
        )
    }
}
