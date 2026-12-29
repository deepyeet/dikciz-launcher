package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CL-0: three-segment hosting/ccTLD developer prefixes
 * and the expanded mega-vendor mega list, pinned by the
 * shared Python/Kotlin parity vectors. On the base
 * commit org.fossify and io.github cases fail: Fossify
 * siblings linked across domains and every io.github
 * user collapsed into one developer.
 */
class DikcizDeveloperPrefixTest {

    private fun fixture(): JSONObject {
        val name = "src/testDikcizDebug/resources/" +
            "developer-prefix-vectors-v1.json"
        val file = listOf(File(name), File("app/"))
            .first { it.isFile }
        return JSONObject(file.readText())
    }

    @Test
    fun parityVectorsMatchPython() {
        val root = fixture()
        val mega = root.getJSONArray("megaVendors")
        val expectedMega = (0 until mega.length())
            .map { mega.getString(it) }.toSet()
        assertEquals(
            expectedMega,
            DikcizClassificationContext.BUILTIN_MEGA_VENDORS,
        )
        val vectors = root.getJSONArray("vectors")
        assertTrue(vectors.length() >= 60)
        for (index in 0 until vectors.length()) {
            val row = vectors.getJSONObject(index)
            val actual =
                DikcizClassificationContext.developerPrefix(
                    row.getString("packageName"),
                    emptySet(),
                )
            if (row.isNull("developerPrefix")) {
                assertNull(row.getString("packageName"), actual)
            } else {
                assertEquals(
                    row.getString("packageName"),
                    row.getString("developerPrefix"),
                    actual,
                )
            }
        }
    }

    @Test
    fun megaAndHostingPrefixesDoNotFalseLink() {
        assertNull(
            DikcizClassificationContext.developerPrefix(
                "org.fossify.gallery",
                emptySet(),
            ),
        )
        assertEquals(
            "io.github.alice",
            DikcizClassificationContext.developerPrefix(
                "io.github.alice.notes",
                emptySet(),
            ),
        )
        assertEquals(
            "io.github.bob",
            DikcizClassificationContext.developerPrefix(
                "io.github.bob.notes",
                emptySet(),
            ),
        )
    }
}
