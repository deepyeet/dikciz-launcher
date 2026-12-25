package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * On-widget activation card: message wording, change summary,
 * the owner-UI activation request shape, dismissal identity,
 * and bundled-source drift grandfathering hashes. The native
 * card/dialog and real-touch arming need a device; the pin
 * write itself reuses the resourceControl activation handler
 * covered by the operations tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DikcizActivationPromptTest {

    private val resources
        get() = RuntimeEnvironment.getApplication().resources

    private fun request(
        change: String = "new",
        changed: List<String> = emptyList(),
        hash: String = "abc123",
    ) = DikcizActivationPrompt.Request(
        widgetId = "agenda-1",
        widgetTitle = "Agenda",
        change = change,
        changedComponents = changed,
        currentHash = hash,
    )

    @Test
    fun cardAndDialogNameTheUnitAndChange() {
        assertTrue(
            DikcizActivationPrompt.cardMessage(resources, request())
                .contains("\"Agenda\" is inactive"),
        )
        val newMessage = DikcizActivationPrompt.dialogMessage(resources, request())
        assertTrue(newMessage.contains("widget:agenda-1"))
        assertTrue(newMessage.contains("never been activated"))
        assertTrue(newMessage.contains("does not grant access to your data"))

        val changedMessage = DikcizActivationPrompt.dialogMessage(
            resources,
            request(
                change = "changed",
                changed = listOf("javascript", "subscriptions"),
            ),
        )
        assertTrue(changedMessage.contains("changed since it was last activated"))
        assertTrue(changedMessage.contains("javascript, subscriptions"))
    }

    @Test
    fun activationRequestPinsExactlyOneUnit() {
        val json = DikcizActivationPrompt.activationRequest(request())
        assertEquals("activation", json.getString("target"))
        val units = json.getJSONArray("units")
        assertEquals(1, units.length())
        assertEquals("widget:agenda-1", units.getString(0))
        // The reviewed hash rides along as the TOCTOU guard.
        assertEquals(
            "abc123",
            json.getJSONObject("expectedHashes")
                .getString("widget:agenda-1"),
        )
    }

    @Test
    fun changedSinceReviewRefusesSwappedContent() {
        val unit = DikcizActivationPins.Unit(
            key = "widget:agenda-1",
            hash = "newhash",
            components = emptyMap(),
        )
        val other = DikcizActivationPins.Unit(
            key = "script:demo",
            hash = "samehash",
            components = emptyMap(),
        )
        assertEquals(
            listOf("widget:agenda-1"),
            DikcizActivationPins.changedSinceReview(
                listOf(unit, other),
                mapOf(
                    "widget:agenda-1" to "reviewedhash",
                    "script:demo" to "samehash",
                ),
            ),
        )
        assertEquals(
            emptyList<String>(),
            DikcizActivationPins.changedSinceReview(
                listOf(unit),
                mapOf("widget:agenda-1" to "newhash"),
            ),
        )
        // A missing reviewed hash counts as changed, never as
        // a match.
        assertEquals(
            listOf("widget:agenda-1"),
            DikcizActivationPins.changedSinceReview(
                listOf(unit), emptyMap(),
            ),
        )
    }

    @Test
    fun dismissalKeyChangesWithTheUnitHash() {
        assertEquals(
            "widget:agenda-1@abc123",
            request().dismissalKey,
        )
        assertTrue(
            request(hash = "def456").dismissalKey !=
                request().dismissalKey,
        )
    }

    @Test
    fun currentBundledAssetsAreGrandfatheredByHash() {
        // Drift guard: changing a bundled package source without
        // adding its new hash to BUNDLED_SOURCE_HASHES fails here,
        // and already-placed copies of older versions stay
        // grandfathered through their retained hashes.
        val library = File(
            "src/dikciz/assets/widget-library",
        ).takeIf { it.isDirectory }
            ?: File("app/src/dikciz/assets/widget-library")
        val packages = library.listFiles()
            .orEmpty()
            .filter { it.isDirectory }
            .map { it.name }
            .filter { !it.startsWith("_") }
            .sorted()
        assertTrue(packages.isNotEmpty())
        for (packageId in packages) {
            val dir = File(library, packageId)
            val hash = DikcizActivationPins.bundledSourceHash(
                File(dir, "index.html").readText(),
                File(dir, "style.css").readText(),
                File(dir, "script.js").readText(),
            )
            assertTrue(
                "$packageId current source hash must be listed",
                hash in DikcizActivationPins.BUNDLED_SOURCE_HASHES,
            )
            // Per-package identity: the refresh only overwrites a
            // placed copy when its hash is listed under the same
            // package it claims to be.
            assertTrue(
                "$packageId hash must be listed under its own id",
                DikcizActivationPins.isBundledSourceHash(packageId, hash),
            )
            assertEquals(
                packageId,
                DikcizActivationPins.bundledPackageIdForHash(hash),
            )
        }
    }
}
