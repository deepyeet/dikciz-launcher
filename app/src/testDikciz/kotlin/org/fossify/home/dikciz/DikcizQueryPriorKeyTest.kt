package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Query key error split (E6 §12.3.13-14, review A-4/A-8
 * test 10): missing entry / damaged file / other phone
 * rotates; transient Keystore failure destroys nothing;
 * a failed re-mint still signals rotation next time;
 * delete removes file, tmp and alias; the wrapped file
 * never contains the raw key.
 */
class DikcizQueryPriorKeyTest {

    private class FakeBackend : QueryKeyWrapBackend {
        var aliasPresent = false
        var createCount = 0
        var unwrapFailure: Exception? = null
        var wrapFailure = false
        var deleteAliasResult = true
        private var wrapSeed = 0

        override fun wrap(raw: ByteArray): String {
            if (wrapFailure) throw IllegalStateException("wrap")
            if (!aliasPresent) {
                aliasPresent = true
                createCount += 1
            }
            wrapSeed += 1
            val masked = ByteArray(raw.size) { index ->
                (raw[index].toInt() xor (0x5A + wrapSeed)).toByte()
            }
            return "wrapped:" +
                Base64.getEncoder().encodeToString(masked)
        }

        override fun unwrap(text: String): ByteArray {
            unwrapFailure?.let { throw it }
            if (!aliasPresent) {
                throw MissingQueryKeyAliasException()
            }
            if (!text.startsWith("wrapped:")) {
                throw DamagedQueryKeyFileException("bad format")
            }
            val masked = try {
                Base64.getDecoder()
                    .decode(text.removePrefix("wrapped:"))
            // detekt: rethrown as damaged-file signal
            } catch (_: IllegalArgumentException) {
                throw DamagedQueryKeyFileException("bad base64")
            }
            // Seed is not recoverable from the fake format;
            // tests that need round-trip use the seed the
            // wrap used last. Production GCM carries the IV.
            return ByteArray(masked.size) { index ->
                (masked[index].toInt() xor (0x5A + wrapSeed))
                    .toByte()
            }
        }

        override fun deleteAlias(): Boolean {
            if (deleteAliasResult) aliasPresent = false
            return deleteAliasResult && !aliasPresent
        }
    }

    private fun keyIn(
        dir: File,
        backend: FakeBackend,
    ): Pair<DikcizQueryPriorKey, File> {
        val file = File(dir, "query-prior-key-v1.json")
        return DikcizQueryPriorKey(file, backend) to file
    }

    @Test
    fun freshMintSignalsRotationAndRoundTrips() {
        val dir = Files.createTempDirectory("agw-key").toFile()
        val backend = FakeBackend()
        val (key, file) = keyIn(dir, backend)
        val first = key.loadOrCreate()!!
        assertTrue(first.rotated)
        assertEquals(32, first.key.size)
        assertTrue(file.isFile)
        val second = key.loadOrCreate()!!
        assertFalse(second.rotated)
        assertArrayEquals(first.key, second.key)
        // Byte scan: no raw key, hex or base64 in file.
        val text = file.readText()
        assertFalse(
            text.contains(
                Base64.getEncoder().encodeToString(first.key),
            ),
        )
        assertFalse(
            text.lowercase().contains(
                first.key.joinToString("") { "%02x".format(it) },
            ),
        )
    }

    @Test
    fun missingAliasRotates() {
        val dir = Files.createTempDirectory("agw-key").toFile()
        val backend = FakeBackend()
        val (key, _) = keyIn(dir, backend)
        val first = key.loadOrCreate()!!
        backend.aliasPresent = false
        val rotated = key.loadOrCreate()!!
        assertTrue(rotated.rotated)
        assertFalse(first.key.contentEquals(rotated.key))
    }

    @Test
    fun damagedFileAndBadTagRotate() {
        for (failure in listOf<Exception>(
            DamagedQueryKeyFileException("bad"),
            BadQueryKeyCiphertextException(),
        )) {
            val dir = Files.createTempDirectory("agw-key").toFile()
            val backend = FakeBackend()
            val (key, _) = keyIn(dir, backend)
            key.loadOrCreate()
            backend.unwrapFailure = failure
            // Rotation mints under a working wrap; clear
            // the unwrap failure for the next load.
            val rotated = key.loadOrCreate()!!
            assertTrue(rotated.rotated)
            backend.unwrapFailure = null
            assertFalse(key.loadOrCreate()!!.rotated)
        }
        // Garbage on disk rotates too.
        val dir = Files.createTempDirectory("agw-key").toFile()
        val backend = FakeBackend()
        backend.aliasPresent = true
        val (key, file) = keyIn(dir, backend)
        file.writeText("not a wrapped key")
        assertTrue(key.loadOrCreate()!!.rotated)
    }

    @Test
    fun transientFailureKeepsKeyAndMemory() {
        val dir = Files.createTempDirectory("agw-key").toFile()
        val backend = FakeBackend()
        val (key, file) = keyIn(dir, backend)
        val first = key.loadOrCreate()!!
        val wrappedBefore = file.readText()
        backend.unwrapFailure =
            IllegalStateException("keystore busy")
        assertNull(key.loadOrCreate())
        assertEquals(wrappedBefore, file.readText())
        backend.unwrapFailure = null
        val again = key.loadOrCreate()!!
        assertFalse(again.rotated)
        assertArrayEquals(first.key, again.key)
    }

    @Test
    fun failedRemintStillSignalsRotationNextMint() {
        val dir = Files.createTempDirectory("agw-key").toFile()
        val backend = FakeBackend()
        val (key, file) = keyIn(dir, backend)
        key.loadOrCreate()
        backend.aliasPresent = false
        backend.wrapFailure = true
        assertNull(key.loadOrCreate())
        assertFalse(file.exists())
        backend.wrapFailure = false
        val minted = key.loadOrCreate()!!
        assertTrue(minted.rotated)
    }

    @Test
    fun deleteRemovesFileTmpAndAlias() {
        val dir = Files.createTempDirectory("agw-key").toFile()
        val backend = FakeBackend()
        val (key, file) = keyIn(dir, backend)
        key.loadOrCreate()
        File(dir, file.name + ".tmp").writeText("stale")
        assertTrue(key.delete())
        assertFalse(file.exists())
        assertFalse(File(dir, file.name + ".tmp").exists())
        assertFalse(backend.aliasPresent)
        // Alias deletion failure reports false.
        key.loadOrCreate()
        backend.deleteAliasResult = false
        assertFalse(key.delete())
    }
}
