package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * D29-9 (4.7.2, V-22): complete 12-combination route table,
 * canonicalization to root=true before grant/policy evaluation,
 * and rejection of contradictions and unsupported backend fields.
 */
class ShellRouteTest {
    @Before
    fun setUp() {
        DikcizRuntimeState.safeMode = false
        val validation = DikcizPolicy.validateDocument(
            JSONObject()
                .put("version", 1)
                .put(
                    "rules",
                    JSONArray().put(
                        JSONObject()
                            .put("id", "deny-root-shell")
                            .put("effect", "deny")
                            .put("enabled", true)
                            .put(
                                "commands",
                                JSONArray().put(
                                    JSONObject()
                                        .put("type", "shell")
                                        .put("selectors", JSONObject().put("root", "true")),
                                ),
                            ),
                    ),
                ),
        )
        DikcizPolicy.installForTest(requireNotNull(validation.document))
    }

    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
    }

    private fun scoped(vararg permissions: String): DikcizActor = DikcizActor.token(
        DikcizRemoteAccess("scoped0000000001", "scoped", permissions.toSet()) { true },
    )

    private fun shellRequest(backend: String?, root: Boolean?): JSONObject =
        JSONObject().put("command", "id").apply {
            if (backend != null) put("backend", backend)
            if (root != null) put("root", root)
        }

    @Test
    fun allTwelveBackendAndRootCombinationsMatchTable472() {
        val expected: List<Triple<String?, Boolean?, DikcizShellRoute?>> = listOf(
            // backend absent
            Triple(null, null, DikcizShellRoute.App),
            Triple(null, true, DikcizShellRoute.Root),
            Triple(null, false, DikcizShellRoute.App),
            // backend=app
            Triple("app", null, DikcizShellRoute.App),
            Triple("app", true, null),
            Triple("app", false, DikcizShellRoute.App),
            // backend=root
            Triple("root", null, DikcizShellRoute.Root),
            Triple("root", true, DikcizShellRoute.Root),
            Triple("root", false, null),
            // backend=shizuku
            Triple("shizuku", null, DikcizShellRoute.Shizuku),
            Triple("shizuku", true, null),
            Triple("shizuku", false, DikcizShellRoute.Shizuku),
        )
        assertEquals(12, expected.size)
        for ((backend, root, route) in expected) {
            val request = shellRequest(backend, root)
            if (route != null) {
                assertEquals(
                    "backend=$backend root=$root",
                    route,
                    DikcizShellRoute.of("shell", request),
                )
            } else {
                try {
                    DikcizShellRoute.of("shell", request)
                    fail("expected contradiction refusal for backend=$backend root=$root")
                } catch (expectedError: DikcizAutomationRequestException) {
                    assertEquals(
                        DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                        expectedError.code,
                    )
                }
            }
        }
    }

    @Test
    fun invalidBackendNonBooleanRootAndBackendOnStreamsAreRefused() {
        for ((type, request) in listOf(
            "shell" to JSONObject().put("command", "id").put("backend", "su"),
            "shell" to JSONObject().put("command", "id").put("backend", ""),
            "shell" to JSONObject().put("command", "id").put("backend", 123),
            "shell" to JSONObject().put("command", "id").put("root", "true"),
            "shell" to JSONObject().put("command", "id").put("root", 1),
            "shellStream" to JSONObject().put("command", "id").put("backend", "root"),
            "shellSessionStart" to JSONObject().put("command", "id").put("backend", "app"),
        )) {
            try {
                DikcizShellRoute.of(type, request)
                fail("expected validation_failed for $type $request")
            } catch (expectedError: DikcizAutomationRequestException) {
                assertEquals(
                    DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                    expectedError.code,
                )
            }
        }
        assertEquals(
            DikcizShellRoute.App,
            DikcizShellRoute.of("shellStream", JSONObject().put("command", "id")),
        )
        assertEquals(
            DikcizShellRoute.Root,
            DikcizShellRoute.of(
                "shellSessionStart",
                JSONObject().put("command", "id").put("root", true),
            ),
        )
    }

    @Test
    fun canonicalizeRewritesRootRoutesBeforeGrantAndPolicyEvaluation() {
        val fromBackendOnly = DikcizShellRoute.canonicalize(
            "shell",
            JSONObject().put("command", "id").put("backend", "root"),
        )
        assertTrue(fromBackendOnly.getBoolean("root"))
        assertEquals("root", fromBackendOnly.getString("backend"))

        val fromRootOnly = DikcizShellRoute.canonicalize(
            "shell",
            JSONObject().put("command", "id").put("root", true),
        )
        assertTrue(fromRootOnly.getBoolean("root"))
        assertEquals("root", fromRootOnly.getString("backend"))

        val streamRoot = DikcizShellRoute.canonicalize(
            "shellStream",
            JSONObject().put("command", "id").put("root", true),
        )
        assertTrue(streamRoot.getBoolean("root"))
        assertFalse(streamRoot.has("backend"))
    }

    @Test
    fun backendRootWithRootAbsentIsRefusedWithoutRootAuthority() {
        // Token allowed app shell but denied root=true via policy (V-22: fails on base).
        val appOnlyActor = scoped("command.shell")
        DikcizActorPipeline.requireCommand(
            appOnlyActor,
            "shell",
            JSONObject().put("command", "id").put("backend", "app"),
            recordAudit = false,
        )
        try {
            DikcizActorPipeline.requireCommand(
                appOnlyActor,
                "shell",
                JSONObject().put("command", "id").put("root", true),
                recordAudit = false,
            )
            fail("expected policy_denied for root=true")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals(DikcizPolicy.ERROR_DENIED, failure.code)
        }
        try {
            DikcizActorPipeline.requireCommand(
                appOnlyActor,
                "shell",
                JSONObject().put("command", "id").put("backend", "root"),
                recordAudit = false,
            )
            fail("expected policy_denied for backend=root with root absent")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals(DikcizPolicy.ERROR_DENIED, failure.code)
        }
        // Token without any shell grant is also refused for backend=root with root absent.
        val noShellActor = scoped("device.read")
        try {
            DikcizActorPipeline.requireCommand(
                noShellActor,
                "shell",
                JSONObject().put("command", "id").put("backend", "root"),
                recordAudit = false,
            )
            fail("expected remote_permission_denied for token without shell grant")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals(DikcizRemotePolicy.ERROR_DENIED, failure.code)
        }
    }

    @Test
    fun contradictoryBackendAndRootRejectedInPipeline() {
        val actor = scoped("command.shell")
        for (request in listOf(
            shellRequest("app", true),
            shellRequest("root", false),
            shellRequest("shizuku", true),
        )) {
            try {
                DikcizActorPipeline.requireCommand(
                    actor,
                    "shell",
                    request,
                    recordAudit = false,
                )
                fail("expected validation_failed for contradictory $request")
            } catch (failure: DikcizAutomationRequestException) {
                assertEquals(
                    DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                    failure.code,
                )
            }
        }
    }
}
