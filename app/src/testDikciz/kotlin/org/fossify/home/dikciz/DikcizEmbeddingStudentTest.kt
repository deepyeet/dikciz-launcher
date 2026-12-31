package org.fossify.home.dikciz

import java.io.File
import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Release B embedding student: parity with the
 * reference decoder on the shipped pack, the device
 * decision rule, malformed-pack rejection, and
 * fail-soft loading.
 */
class DikcizEmbeddingStudentTest {

    private fun assetBytes(): ByteArray = listOf(
        File("src/dikciz/assets/${DikcizEmbeddingStudentAssets.ASSET}"),
        File("app/src/dikciz/assets/${DikcizEmbeddingStudentAssets.ASSET}"),
    ).first { it.isFile }.readBytes()

    private fun fixture(): JSONObject {
        val name = "src/testDikcizDebug/resources/" +
            "category-embedding-parity-v1.json"
        return JSONObject(
            listOf(File(name), File("app/$name"))
                .first { it.isFile }.readText(),
        )
    }

    private val student by lazy {
        DikcizEmbeddingStudent.parse(assetBytes())
    }

    @Test
    fun parityWithReferenceDecoder() {
        val doc = fixture()
        assertEquals(
            student.tauFinance, doc.getDouble("tau_finance"), 0.0,
        )
        assertEquals(
            student.tauAbstain, doc.getDouble("tau_abstain"), 0.0,
        )
        val cases = doc.getJSONArray("cases")
        assertTrue(cases.length() >= 100)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val label = case.getString("label")
            val packageName = case.getString("package")
            val prediction = student.predict(label, packageName)
            if (case.isNull("membership")) {
                assertNull("$label/$packageName", prediction)
            } else {
                val expected = case.getJSONArray("membership")
                assertEquals(20, expected.length())
                for (bucket in 0 until 20) {
                    assertEquals(
                        "$label/$packageName bucket $bucket",
                        expected.getDouble(bucket),
                        prediction!!.membership[bucket],
                        1e-6,
                    )
                }
            }
            val decision = student.decide(label, packageName)
            val expectedDecision = if (case.isNull("decision")) {
                null
            } else {
                val bucket = case.getString("decision")
                DikcizEmbeddingStudent.ANCHORS[
                    DikcizEmbeddingStudent.BUCKETS.indexOf(bucket)
                ]
            }
            assertEquals(
                "$label/$packageName decision",
                expectedDecision,
                decision,
            )
        }
    }

    @Test
    fun turkishDefaultLocaleGivesSameResult() {
        val before = student.predict("Istanbul Bank", "com.example.bank")
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val after =
                student.predict("Istanbul Bank", "com.example.bank")
            for (bucket in 0 until 20) {
                assertEquals(
                    before!!.membership[bucket],
                    after!!.membership[bucket],
                    0.0,
                )
            }
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun emptyLabelUsesPackageOnly() {
        val prediction = student.predict("", "com.chase.sig.android")
        assertTrue(prediction != null)
    }

    @Test
    fun noKnownFeatureAbstains() {
        assertNull(student.predict("银行应用", "银行.应用"))
        assertNull(student.decide("银行应用", "银行.应用"))
        assertNull(student.predict("", ""))
    }

    @Test
    fun veryLongLabelIsCutAt256() {
        val long = "bank ".repeat(80)
        val cut = long.substring(0, 256)
        val a = student.predict(long, "com.example.x")
        val b = student.predict(cut, "com.example.x")
        for (bucket in 0 until 20) {
            assertEquals(
                a!!.membership[bucket], b!!.membership[bucket], 0.0,
            )
        }
    }

    @Test
    fun malformedPacksAreRejected() {
        val good = assetBytes()
        fun rejected(bytes: ByteArray, why: String) {
            try {
                DikcizEmbeddingStudent.parse(bytes)
                fail("accepted $why")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
        rejected(ByteArray(0), "empty")
        rejected(good.copyOf(good.size - 1), "truncated")
        rejected(good + byteArrayOf(0), "trailing byte")
        rejected(
            good.copyOf().also { it[0] = 'X'.code.toByte() },
            "bad magic",
        )
        rejected(
            good.copyOf().also {
                it[it.size - 10] =
                    (it[it.size - 10] + 1).toByte()
            },
            "corrupt body (CRC)",
        )
        rejected(
            good.copyOf().also { it[4] = 2 },
            "bad version",
        )
    }

    @Test
    fun financeRulesOfSection25() {
        fun membership(
            finance: Double,
            top: Int,
            topValue: Double,
        ): DoubleArray {
            val values = DoubleArray(20) { 0.001 }
            values[DikcizEmbeddingStudent.FINANCE] = finance
            values[top] = topValue
            return values
        }
        val fin = DikcizEmbeddingStudent.FINANCE
        // Above tauFinance: Finance, even when not top.
        assertEquals(
            DikcizAppDomain.Banking,
            student.decideFromMembership(
                membership(student.tauFinance + 0.0001, 15, 0.999),
            ),
        )
        // Exactly tauFinance is not Finance; top Finance
        // below it abstains, never the runner-up.
        assertNull(
            student.decideFromMembership(
                membership(student.tauFinance, fin, student.tauFinance),
            ),
        )
        // Top bucket at tauAbstain is covered (inclusive).
        assertEquals(
            DikcizEmbeddingStudent.ANCHORS[15],
            student.decideFromMembership(
                membership(0.0, 15, student.tauAbstain),
            ),
        )
        // Below tauAbstain abstains.
        assertNull(
            student.decideFromMembership(
                membership(0.0, 15, student.tauAbstain - 0.0001),
            ),
        )
    }

    @Test
    fun everyBaseBucketHasItsAnchor() {
        assertEquals(20, DikcizEmbeddingStudent.BUCKETS.size)
        assertEquals(20, DikcizEmbeddingStudent.ANCHORS.size)
        val expectedSections = listOf(
            "Productivity", "Communication",
            "Utilities & Control", "Reading & Learning",
            "Media", "Finance", "Food & Dining", "Games",
            "Health & Fitness", "Utilities & Control",
            "Media", "Reading & Learning",
            "Photos & Camera", "Productivity",
            "Security & Privacy", "Shopping", "Social",
            "Utilities & Control", "Travel & Transit",
            "Utilities & Control",
        )
        DikcizEmbeddingStudent.ANCHORS.forEachIndexed { i, anchor ->
            assertEquals(
                DikcizEmbeddingStudent.BUCKETS[i],
                expectedSections[i],
                DikcizTaxonomy.project(
                    anchor, DikcizTaxonomyAxis.Purpose,
                ),
            )
        }
    }

    @Test
    fun firstPassIncludesStudentAndReloadAgrees() {
        DikcizEmbeddingStudentAssets.resetForTest()
        val logs = mutableListOf<String>()
        val loaded = DikcizEmbeddingStudentAssets.load(
            log = { logs += it },
        ) { assetBytes() }
        assertTrue(loaded != null)
        assertTrue(logs.isEmpty())
        val again = DikcizEmbeddingStudentAssets.load { assetBytes() }
        assertTrue(loaded === again)
        val a = loaded!!.predict("Chase", "com.chase.sig.android")
        DikcizEmbeddingStudentAssets.resetForTest()
        val reloaded =
            DikcizEmbeddingStudentAssets.load { assetBytes() }!!
        val b = reloaded.predict("Chase", "com.chase.sig.android")
        for (bucket in 0 until 20) {
            assertEquals(
                a!!.membership[bucket], b!!.membership[bucket], 0.0,
            )
        }
        DikcizEmbeddingStudentAssets.resetForTest()
    }

    @Test
    fun damagedAssetAbstainsAndRetries() {
        DikcizEmbeddingStudentAssets.resetForTest()
        val logs = mutableListOf<String>()
        val failed = DikcizEmbeddingStudentAssets.load(
            log = { logs += it },
        ) { byteArrayOf(1, 2, 3) }
        assertNull(failed)
        assertEquals(1, logs.size)
        val recovered =
            DikcizEmbeddingStudentAssets.load { assetBytes() }
        assertTrue(recovered != null)
        DikcizEmbeddingStudentAssets.resetForTest()
    }

    @Test
    fun ngramFeaturesStayUnder2100ForLongestInput() {
        // 256-char label plus a long package name.
        val words = DikcizEmbeddingStudent.normWords(
            DikcizEmbeddingStudent.predictText(
                "abcdefgh ".repeat(40),
                "com.example." + "abcdefgh.".repeat(20) + "app",
            ),
        )
        val features = DikcizEmbeddingStudent.ngramFeatures(words)
        assertTrue(
            "features=${features.size}",
            features.size < 2100,
        )
    }

    @Test
    fun normEdgesMatchRecipe() {
        assertEquals(
            listOf("istanbul"),
            DikcizEmbeddingStudent.normWords("İstanbul"),
        )
        assertEquals(
            listOf("economie"),
            DikcizEmbeddingStudent.normWords("Économie+"),
        )
        assertEquals(
            listOf("bankas"),
            DikcizEmbeddingStudent.normWords("Bankası"),
        )
        assertEquals(
            listOf("my", "kee", "pass"),
            DikcizEmbeddingStudent.normWords("MyKeePass"),
        )
        assertEquals(
            listOf("2fa"),
            DikcizEmbeddingStudent.normWords("2fa"),
        )
        assertEquals(
            emptyList<String>(),
            DikcizEmbeddingStudent.normWords("银行应用 😀"),
        )
    }
}
