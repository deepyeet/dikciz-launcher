package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * CL-7: bit-exact Py<->Kt feature parity over the
 * committed 100+ case fixture (Latin, glued compounds,
 * CJK, Cyrillic, Arabic, Devanagari, Hangul), plus
 * mixed-script encryption-lexicon guards.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DikcizClassifierParityTest {

    @Test
    fun featureParityWithPythonTokenizer() {
        val fixture = listOf(
            File(
                "src/testDikcizDebug/resources/" +
                    "tokenizer-parity-v1.json",
            ),
            File(
                "app/src/testDikcizDebug/resources/" +
                    "tokenizer-parity-v1.json",
            ),
        ).first { it.isFile }
        val cases = JSONObject(fixture.readText())
            .getJSONArray("cases")
        assertTrue(cases.length() >= 100)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val signals = DikcizAppClassifierSignals(
                packageName = case.getString("packageName"),
                label = case.getString("name"),
                manifestFlags = DikcizManifestFlags(
                    permissionBits = setOf("CAMERA"),
                ),
                descriptionText = case.getString("description"),
                mainActivityClass =
                    if (case.isNull("mainActivityClass")) {
                        null
                    } else {
                        case.getString("mainActivityClass")
                    },
            )
            val expected = case.getJSONArray("features").let { array ->
                (0 until array.length())
                    .map { array.getString(it) }.toSet()
            }
            assertEquals(
                case.getString("packageName"),
                expected,
                DikcizClassifierTokens.features(signals),
            )
        }
    }

    @Test
    fun mixedScriptLexiconGuards() {
        // Encryption vocabulary still fires beside CJK text.
        assertTrue(
            DikcizClassifierLexicon.matchesEncryption(
                "暗号化 PGP", "com.example.pgp",
            ),
        )
        assertTrue(
            DikcizClassifierLexicon.matchesEncryption(
                "KeePass 銀行", "com.example.keepass",
            ),
        )
        // A bank name in another script is not encryption.
        assertFalse(
            DikcizClassifierLexicon.matchesEncryption(
                "银行 Банк", "cn.example.bank",
            ),
        )
        assertFalse(
            DikcizClassifierLexicon.matchesEncryption(
                "天気予報", "jp.example.tenki",
            ),
        )
    }
}
