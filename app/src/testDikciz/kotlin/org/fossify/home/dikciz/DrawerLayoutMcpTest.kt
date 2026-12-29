package org.fossify.home.dikciz

import android.os.Handler
import android.os.Looper
import java.io.File
import java.time.Duration
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowEnvironment

/**
 * D29-12: the six drawer layout keys under
 * `appearanceGet`/`appearanceSet` `scope=drawer`, driven as a
 * remote caller through the real control plane (input
 * validation, actor pipeline, dispatcher, journal).
 */
@RunWith(RobolectricTestRunner::class)
class DrawerLayoutMcpTest {

    private val running = mutableListOf<ActivityController<DikcizHomeActivity>>()
    private lateinit var home: DikcizHomeActivity
    private lateinit var plane: DikcizAutomationControlPlane
    private val ownerToken = PASSWORD

    /** Every key with every value it accepts. */
    private val layout: Map<String, List<String>> = linkedMapOf(
        "browseMode" to DrawerBrowseMode.entries.map { it.persistedValue },
        "categoryPresentation" to DrawerCategoryPresentation.entries.map { it.persistedValue },
        "sectionCollapseMode" to DrawerSectionCollapseMode.entries.map { it.persistedValue },
        "withinCategorySort" to DrawerAppSortMode.entries.map { it.persistedValue },
        "categoryOrder" to DrawerCategoryOrderMode.entries.map { it.persistedValue },
        "gestureFilterMode" to DrawerGestureFilterMode.entries.map { it.persistedValue },
    )

    private val effectiveWhenUnset = mapOf(
        "browseMode" to "alphabetical",
        "categoryPresentation" to "sections",
        "sectionCollapseMode" to "remember",
        "withinCategorySort" to "alphabetical",
        "categoryOrder" to "custom",
        "gestureFilterMode" to "filter",
    )

    @Before
    fun setUp() {
        ShadowEnvironment.addExternalDir("shared")
        // The config store is process-scoped: each test needs its own, on this test's storage.
        DikcizControlPlaneRuntime.forgetProcessForTest()
        DikcizRuntimeState.safeMode = false
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizCommandJobs.resetForTest()
        org.robolectric.util.ReflectionHelpers.setField(DikcizUndo, "journal", null)
        val controller = Robolectric.buildActivity(DikcizHomeActivity::class.java).create().visible()
        running.add(controller)
        idle()
        home = controller.get()
        home.homeConfiguration = home.homeConfigStore.loadFreshStarterConfiguration()
        File(home.remoteAccessAuth.status().file).delete()
        home.remoteAccessAuth.setPasswordFromPhone(PASSWORD.toCharArray())
        seed()
        plane = DikcizAutomationControlPlane(
            Handler(Looper.getMainLooper()),
            object : DikcizAutomationTarget {
                override fun snapshot(): JSONObject = JSONObject()
                override fun hostContext() = home
                override fun requiresMainThread(command: DikcizAutomationCommand) = true
                override fun execute(command: DikcizAutomationCommand) =
                    home.executeAutomationCommand(command)
                override fun responseSent(commandType: String, result: JSONObject) = Unit
            },
            DikcizLogger("drawer-layout-mcp", File(home.filesDir, "test-logs")),
            home.remoteAccessAuth,
        )
    }

    @After
    fun tearDown() {
        DikcizLocalCommands.detach(ENDPOINT)
        DikcizCommandJobs.resetForTest()
        running.forEach { it.pause().stop().destroy() }
        running.clear()
        idle()
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        DikcizControlPlaneRuntime.forgetProcessForTest()
    }

    private fun idle(milliseconds: Long = 300) =
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(milliseconds))

    /** Hidden apps, pins, a custom category and owner-only organisation fields; no layout chosen. */
    private fun seed() {
        val current = home.homeConfigStore.loadOrCreate()
        val seeded = current.copy(
            frecency = current.frecency.copy(hidden = listOf(HIDDEN_PACKAGE)),
            categories = DikcizCategoriesConfiguration(
                categories = listOf(
                    DikcizAppCategory(CATEGORY_ID, CATEGORY_TITLE, listOf(COMPONENT, HIDDEN_COMPONENT)),
                ),
                materialized = true,
            ),
            categoryOrganization = DikcizCategoryOrganization(
                pinnedMemberships = listOf(DikcizCategoryMembership(CATEGORY_ID, COMPONENT)),
                dismissedSuggestions = listOf(DikcizCategoryMembership(CATEGORY_ID, DISMISSED_COMPONENT)),
            ),
            drawerOrganization = DikcizDrawerOrganization(
                taxonomyAxis = DikcizTaxonomyAxis.Purpose,
                autoCategorizeNewApps = true,
                excludedMemberships = listOf(DikcizCategoryMembership(CATEGORY_ID, EXCLUDED_COMPONENT)),
            ),
        )
        home.homeConfigStore.save(
            seeded, DikcizUndoContext.fromActor(DikcizActor.ownerUi("test"), "test"),
        )
        home.homeConfiguration = home.homeConfigStore.loadOrCreate()
        home.renderConfiguration()
        idle()
    }

    private fun document(): JSONObject =
        home.homeConfigStore.configurationDocument(home.homeConfigStore.loadOrCreate())

    private fun revision(): String = DikcizCanonicalJson.structuralRevision(document())

    /** Everything under the two namespaces and the category list that is not one of the six. */
    private fun membership(): String {
        val launcher = document().getJSONObject("launcher")
        val organization = JSONObject(launcher.getJSONObject("categoryOrganization").toString())
        organization.remove("drawerBrowseMode")
        val drawer = JSONObject(launcher.getJSONObject("drawerOrganization").toString())
        layout.keys.forEach { drawer.remove(it) }
        return listOf(
            launcher.getJSONObject("categories").toString(),
            organization.toString(),
            drawer.toString(),
        ).joinToString("\n")
    }

    private fun send(token: String, request: JSONObject): JSONObject {
        val wire = JSONObject(request.toString()).put("requestId", UUID.randomUUID().toString())
        val response = JSONObject(
            plane.executeLocalCommand(
                wire, authorization = "Bearer $token", remote = true, transport = "remote",
            ),
        )
        idle()
        return response
    }

    private fun result(response: JSONObject): JSONObject {
        assertEquals(response.toString(), "result", response.getString("type"))
        return response.getJSONObject("result")
    }

    private fun refusal(response: JSONObject): String {
        assertEquals(response.toString(), "error", response.getString("type"))
        return response.getString("message")
    }

    private fun getRequest() = JSONObject().put("type", "appearanceGet").put("scope", "drawer")

    private fun setRequest(document: JSONObject) =
        JSONObject().put("type", "appearanceSet").put("scope", "drawer").put("document", document)

    private fun organization(vararg entries: Pair<String, Any?>): JSONObject =
        JSONObject().apply { entries.forEach { put(it.first, it.second ?: JSONObject.NULL) } }

    private fun layoutSet(vararg entries: Pair<String, Any?>) =
        setRequest(JSONObject().put("organization", organization(*entries)))

    private fun stored(token: String = ownerToken): JSONObject =
        result(send(token, getRequest())).getJSONObject("document").getJSONObject("organization")

    private fun effective(token: String = ownerToken): JSONObject =
        result(send(token, getRequest())).getJSONObject("effective").getJSONObject("organization")

    private fun JSONObject.keySet(): Set<String> = keys().asSequence().toSet()

    private fun value(json: JSONObject, key: String): String? =
        if (json.isNull(key)) null else json.getString(key)

    private fun limited(token: String, vararg grants: String): String {
        val request = JSONObject().put("action", "create").put("name", "limited-${grants.size}")
            .put("permissions", JSONArray(grants.toList()))
        return if (token == ownerToken) {
            home.remoteAccessAuth.tokenCommandFromPhone(request).getString("token")
        } else {
            result(send(token, request.put("type", "remoteTokens"))).getString("token")
        }
    }

    @Test
    fun `get lists exactly the six keys and null when never chosen`() {
        val stored = stored()
        val effective = effective()
        assertEquals(layout.keys, stored.keySet())
        assertEquals(layout.keys, effective.keySet())
        for (key in layout.keys) {
            assertTrue("$key must be null when never chosen", stored.isNull(key))
            assertEquals(effectiveWhenUnset.getValue(key), effective.getString(key))
        }
    }

    @Test
    fun `every value of every key round trips and leaves the other keys alone`() {
        for ((key, values) in layout) {
            for (chosen in values) {
                val before = stored()
                result(send(ownerToken, layoutSet(key to chosen)))
                val after = stored()
                assertEquals(chosen, after.getString(key))
                assertEquals(chosen, effective().getString(key))
                for (other in layout.keys - key) {
                    assertEquals("$other changed by $key", value(before, other), value(after, other))
                }
            }
        }
    }

    @Test
    fun `null returns a key to never chosen`() {
        result(send(ownerToken, layoutSet(*layout.map { it.key to it.value.first() }.toTypedArray())))
        for (key in layout.keys) {
            result(send(ownerToken, layoutSet(key to null)))
            assertTrue("$key is not never chosen", stored().isNull(key))
        }
        val launcher = document().getJSONObject("launcher")
        assertFalse(launcher.getJSONObject("categoryOrganization").has("drawerBrowseMode"))
        for (key in layout.keys) {
            assertFalse(launcher.getJSONObject("drawerOrganization").has(key))
        }
    }

    @Test
    fun `no organization write touches memberships pins exclusions or the category list`() {
        val before = membership()
        for ((key, values) in layout) {
            for (chosen in values + null) {
                result(send(ownerToken, layoutSet(key to chosen)))
                assertEquals("$key=$chosen", before, membership())
            }
        }
    }

    @Test
    fun `a bad organization refuses the whole request and applies nothing`() {
        result(send(ownerToken, layoutSet("categoryOrder" to "count")))
        val before = revision()
        val good = arrayOf<Pair<String, Any?>>("browseMode" to "grouped", "categoryOrder" to "alphabetical")
        val bad = listOf<Pair<String, Any?>>(
            "taxonomyAxis" to "life_context",
            "autoCategorizeNewApps" to false,
            "excludedMemberships" to JSONArray(),
            "drawerBrowseMode" to "grouped",
            "sideways" to "yes",
            "gestureFilterMode" to "teleport",
            "gestureFilterMode" to "",
            "gestureFilterMode" to "Jump",
            "sectionCollapseMode" to 3,
            "sectionCollapseMode" to true,
        )
        for (entry in bad) {
            val mixed = JSONObject()
                .put("layout", "list")
                .put("openKeyboard", false)
                .put("organization", organization(*good, entry))
            refusal(send(ownerToken, setRequest(mixed)))
            assertEquals("$entry applied something", before, revision())
        }
        for (notAnObject in listOf<Any>(JSONObject.NULL, "grouped", JSONArray())) {
            val mixed = JSONObject().put("layout", "list").put("organization", notAnObject)
            refusal(send(ownerToken, setRequest(mixed)))
            assertEquals(before, revision())
        }
        // A bad drawer key beside a good organization applies nothing either.
        val badDrawer = JSONObject().put("layout", "spiral").put("organization", organization(*good))
        refusal(send(ownerToken, setRequest(badDrawer)))
        assertEquals(before, revision())
    }

    @Test
    fun `refusals for the two left out keys name the Settings page`() {
        for (entry in listOf("taxonomyAxis" to "none", "autoCategorizeNewApps" to true)) {
            val message = refusal(send(ownerToken, layoutSet(entry)))
            assertTrue(message, message.contains("Frecency Settings, Apps"))
        }
    }

    @Test
    fun `clear keeps organization values and is refused together with organization`() {
        result(
            send(
                ownerToken,
                setRequest(
                    JSONObject().put("layout", "list").put(
                        "organization", organization("browseMode" to "grouped", "categoryOrder" to "smart"),
                    ),
                ),
            ),
        )
        val before = revision()
        for (inner in listOf<Any>(organization("categoryOrder" to "count"), organization(), JSONObject.NULL)) {
            val request = setRequest(JSONObject().put("organization", inner)).put("clear", true)
            val message = refusal(send(ownerToken, request))
            assertTrue(message, message.contains("document"))
            assertEquals(before, revision())
        }
        result(send(ownerToken, JSONObject().put("type", "appearanceSet").put("scope", "drawer").put("clear", true)))
        assertNotEquals(before, revision())
        assertEquals("grouped", stored().getString("browseMode"))
        assertEquals("smart", stored().getString("categoryOrder"))
        assertFalse(result(send(ownerToken, getRequest())).getJSONObject("document").has("layout"))
    }

    @Test
    fun `backBehavior absent preserves null clears explicit writes`() {
        fun documentOf() = result(send(ownerToken, getRequest()))
            .getJSONObject("document")
        fun effectiveOf() = result(send(ownerToken, getRequest()))
            .getJSONObject("effective")
        // Unset: omitted from document, one_press effective.
        assertFalse(documentOf().has("backBehavior"))
        assertEquals("one_press", effectiveOf().getString("backBehavior"))
        assertFalse(
            document().getJSONObject("launcher")
                .has("drawerNavigation"),
        )
        // Explicit layered writes the sibling namespace.
        result(
            send(
                ownerToken,
                setRequest(JSONObject().put("backBehavior", "layered")),
            ),
        )
        assertEquals("layered", documentOf().getString("backBehavior"))
        assertEquals("layered", effectiveOf().getString("backBehavior"))
        val nav = document().getJSONObject("launcher")
            .getJSONObject("drawerNavigation")
        assertEquals(1, nav.getInt("version"))
        assertEquals("layered", nav.getString("backBehavior"))
        // Absent preserves it across another drawer write.
        result(
            send(
                ownerToken,
                setRequest(JSONObject().put("layout", "list")),
            ),
        )
        assertEquals("layered", documentOf().getString("backBehavior"))
        // Explicit one_press is written, not omitted.
        result(
            send(
                ownerToken,
                setRequest(JSONObject().put("backBehavior", "one_press")),
            ),
        )
        assertEquals("one_press", documentOf().getString("backBehavior"))
        assertTrue(
            document().getJSONObject("launcher")
                .has("drawerNavigation"),
        )
        // Invalid values refuse whole request, nothing applied.
        val before = revision()
        for (bad in listOf<Any>("sideways", "", 3, true, JSONArray())) {
            refusal(
                send(
                    ownerToken,
                    setRequest(
                        JSONObject().put("layout", "grid")
                            .put("backBehavior", bad),
                    ),
                ),
            )
            assertEquals(before, revision())
        }
        // Null clears to unset default; namespace omitted again.
        result(
            send(
                ownerToken,
                setRequest(
                    JSONObject().put("backBehavior", JSONObject.NULL),
                ),
            ),
        )
        assertFalse(documentOf().has("backBehavior"))
        assertEquals("one_press", effectiveOf().getString("backBehavior"))
        assertFalse(
            document().getJSONObject("launcher")
                .has("drawerNavigation"),
        )
        // clear resets drawer + navigation, keeps organization,
        // and clear+document is refused.
        result(
            send(
                ownerToken,
                setRequest(
                    JSONObject().put("backBehavior", "layered").put(
                        "organization",
                        organization("categoryOrder" to "smart"),
                    ),
                ),
            ),
        )
        refusal(
            send(
                ownerToken,
                setRequest(JSONObject().put("backBehavior", "one_press"))
                    .put("clear", true),
            ),
        )
        assertEquals("layered", documentOf().getString("backBehavior"))
        result(
            send(
                ownerToken,
                JSONObject().put("type", "appearanceSet")
                    .put("scope", "drawer").put("clear", true),
            ),
        )
        assertFalse(documentOf().has("backBehavior"))
        assertEquals("one_press", effectiveOf().getString("backBehavior"))
        assertEquals("smart", stored().getString("categoryOrder"))
    }

    @Test
    fun `get reveals no app category or count`() {
        result(send(ownerToken, layoutSet(*layout.map { it.key to it.value.first() }.toTypedArray())))
        val answer = result(send(ownerToken, getRequest()))
        assertEquals(setOf("scope", "document", "effective", "configRevision"), answer.keySet())
        val allowed = layout.values.flatten().toSet()
        for (part in listOf("document", "effective")) {
            val inner = answer.getJSONObject(part).getJSONObject("organization")
            assertEquals(layout.keys, inner.keySet())
            for (key in layout.keys) {
                assertTrue(inner.isNull(key) || inner.getString(key) in allowed)
            }
        }
        val text = answer.toString()
        for (secret in listOf(
            "com.secret", CATEGORY_ID, CATEGORY_TITLE, "pinned", "excluded", "taxonomy", "autoCategorize",
            "count\":",
        )) {
            assertFalse("$secret leaked: $text", text.contains(secret))
        }
    }

    @Test
    fun `both objects are one journal entry and one undo`() {
        val before = revision()
        val entries = result(send(ownerToken, JSONObject().put("type", "undoList"))).getInt("total")
        result(send(ownerToken, layoutSet("browseMode" to "grouped", "categoryOrder" to "count")))
        val after = revision()
        val listed = result(send(ownerToken, JSONObject().put("type", "undoList"))).getJSONArray("items")
        assertEquals(
            entries + 1,
            result(send(ownerToken, JSONObject().put("type", "undoList"))).getInt("total"),
        )
        val undo = (0 until listed.length()).map { listed.getJSONObject(it) }
            .single { it.optString("afterRevision") == after }
        result(
            send(
                ownerToken,
                JSONObject().put("type", "undoApply").put("undoId", undo.getString("undoId"))
                    .put("expectedCurrentRevision", after).put("confirm", true),
            ),
        )
        assertEquals(before, revision())
        val launcher = document().getJSONObject("launcher")
        assertFalse(launcher.getJSONObject("categoryOrganization").has("drawerBrowseMode"))
        assertFalse(launcher.getJSONObject("drawerOrganization").has("categoryOrder"))
    }

    @Test
    fun `a child token behaves like its parent and needs the drawer grant`() {
        val parent = limited(
            ownerToken,
            "command.remoteTokens", "command.appearanceGet.scope.drawer", "command.appearanceSet.scope.drawer",
        )
        val child = limited(parent, "command.appearanceGet.scope.drawer", "command.appearanceSet.scope.drawer")
        result(send(child, layoutSet("gestureFilterMode" to "jump")))
        assertEquals("jump", stored(child).getString("gestureFilterMode"))
        val before = revision()
        refusal(send(child, layoutSet("gestureFilterMode" to "filter", "taxonomyAxis" to "none")))
        assertEquals(before, revision())
        val reader = limited(ownerToken, "command.appearanceGet.scope.drawer")
        refusal(send(reader, layoutSet("gestureFilterMode" to "filter")))
        val stranger = limited(ownerToken, "command.appearanceSet.scope.mode")
        refusal(send(stranger, layoutSet("gestureFilterMode" to "filter")))
        assertEquals(before, revision())
    }

    @Test
    fun `a job applies and refuses exactly like a direct call`() {
        DikcizLocalCommands.attach(
            ENDPOINT,
            execute = { request, actor, access, readOnly, executionId ->
                plane.executeLocalCommand(
                    request, readOnly = readOnly, verifiedAccess = access, actor = actor,
                    executionId = executionId,
                )
            },
            delivered = { _, _ -> },
        )
        fun job(key: String, inner: JSONObject): JSONObject {
            val started = result(
                send(
                    ownerToken,
                    JSONObject().put("type", "jobStart").put("idempotencyKey", key).put("command", inner),
                ),
            )
            val deadline = System.currentTimeMillis() + JOB_TIMEOUT_MILLISECONDS
            var status: JSONObject
            do {
                idle(20)
                Thread.sleep(10)
                status = result(
                    send(ownerToken, JSONObject().put("type", "jobStatus").put("jobId", started.getString("jobId"))),
                )
            } while (status.getString("state") in setOf("queued", "running") &&
                System.currentTimeMillis() < deadline
            )
            return status
        }
        val before = revision()
        val refused = job("bad", layoutSet("browseMode" to "grouped", "taxonomyAxis" to "none"))
        assertEquals(refused.toString(), "failed", refused.getString("state"))
        assertEquals(before, revision())
        val done = job("good", layoutSet("browseMode" to "grouped", "withinCategorySort" to "recent"))
        assertEquals(done.toString(), "completed", done.getString("state"))
        assertEquals("grouped", stored().getString("browseMode"))
        assertEquals("recent", stored().getString("withinCategorySort"))
    }

    @Test
    fun `a sequence cannot carry appearance writes`() {
        val before = revision()
        val step = JSONObject().put("type", "appearanceSet").put(
            "request",
            JSONObject().put("scope", "drawer")
                .put("document", JSONObject().put("organization", organization("browseMode" to "grouped"))),
        )
        val message = refusal(
            send(ownerToken, JSONObject().put("type", "sequence").put("steps", JSONArray().put(step))),
        )
        assertTrue(message, message.contains("not allowlisted"))
        assertEquals(before, revision())
    }

    @Test
    fun `HTML widgets and gestures are denied both ways`() {
        val before = revision()
        for (actor in listOf(
            DikcizActor.htmlWidget("page1:widget1"),
            DikcizActor(DikcizActorKind.Gesture, "swipe-up"),
        )) {
            for (request in listOf(getRequest(), layoutSet("browseMode" to "grouped"))) {
                val response = JSONObject(
                    plane.executeLocalCommand(
                        request.put("requestId", UUID.randomUUID().toString()), actor = actor,
                    ),
                )
                assertEquals(response.toString(), "error", response.getString("type"))
                assertEquals(DikcizActorPipeline.ERROR_DENIED, response.getString("code"))
            }
        }
        assertEquals(before, revision())
    }

    private companion object {
        const val PASSWORD = "drawer-layout-owner-password-1234"
        const val ENDPOINT = "drawer-layout-mcp-test"
        const val JOB_TIMEOUT_MILLISECONDS = 10_000L
        const val CATEGORY_ID = "zebra"
        const val CATEGORY_TITLE = "Zebra Private Category"
        const val HIDDEN_PACKAGE = "com.secret.hidden"
        const val COMPONENT = "com.secret.alpha/com.secret.alpha.Main"
        const val HIDDEN_COMPONENT = "com.secret.hidden/com.secret.hidden.Main"
        const val DISMISSED_COMPONENT = "com.secret.beta/com.secret.beta.Main"
        const val EXCLUDED_COMPONENT = "com.secret.gamma/com.secret.gamma.Main"
    }
}
