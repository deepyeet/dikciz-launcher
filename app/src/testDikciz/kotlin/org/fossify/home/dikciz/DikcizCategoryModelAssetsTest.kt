package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * CL-5: v1 and v2 asset codecs decode side by side;
 * malformed documents fail closed (parse throws, and
 * load() turns that into the abstaining EMPTY model).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DikcizCategoryModelAssetsTest {

    private fun domainsJson(): String =
        DikcizAppDomain.entries.joinToString(",", "[", "]") {
            "\"${it.persistedValue}\""
        }

    private fun popularV1(): String =
        """{"version":1,"domains":${domainsJson()},""" +
            """"apps":{"com.example.alpha":0,""" +
            """"com.example.alpine":0,"org.sample.beta":24}}"""

    private fun popularV2(): String {
        val byDomain = DikcizAppDomain.entries.indices.map { index ->
            when (index) {
                // com.example.alpha, then shared prefix
                // "com.example.alp" (15 = 'f') + "ine".
                0 -> "\"0com.example.alpha|fine\""
                24 -> "\"0org.sample.beta\""
                else -> "\"\""
            }
        }
        return """{"version":2,"domains":${domainsJson()},""" +
            """"byDomain":[${byDomain.joinToString(",")}]}"""
    }

    private fun model(version: Int, features: String): String {
        val bias = DikcizAppDomain.entries.joinToString(",", "[", "]") {
            "0"
        }
        val extra = if (version == 2) {
            ""","bucketTemperature":1.5,"minBucketProb":0.4,""" +
                """"subwordMorphemes":["expenses","wallet"]"""
        } else {
            ""
        }
        return """{"version":$version,"domains":${domainsJson()},""" +
            """"quantScale":256,"marginThreshold":2.0,"bias":$bias,""" +
            """"features":$features,"manifestRoles":{},""" +
            """"androidCategoryToDomain":{},"iconWeights":{},""" +
            """"iconTotalCap":0.12,"megaVendors":[]$extra}"""
    }

    @Test
    fun v1AndV2DecodeIdentically() {
        val v1 = DikcizCategoryModelAssets.parse(
            popularV1(),
            model(1, """{"pkg:alpha":[[0,256],[24,-128]]}"""),
        )
        val v2 = DikcizCategoryModelAssets.parse(
            popularV2(),
            model(2, """{"pkg:alpha":[0,256,24,-128]}"""),
        )
        assertEquals(v1.popular, v2.popular)
        assertEquals(3, v2.popular.size)
        val weights = v2.features.getValue("pkg:alpha")
        assertEquals(
            listOf(
                DikcizAppDomain.entries[0].ordinal,
                DikcizAppDomain.entries[24].ordinal,
            ),
            weights.domains.toList(),
        )
        assertEquals(listOf(1.0, -0.5), weights.weights.toList())
        assertNull(v1.bucketTemperature)
        assertEquals(1.5, v2.bucketTemperature!!, 0.0)
        assertEquals(0.4, v2.minBucketProb, 0.0)
        assertEquals(
            listOf("expenses", "wallet"), v2.subwordMorphemes,
        )
    }

    @Test
    fun malformedDocumentsFailClosed() {
        val goodModel = model(2, """{"pkg:alpha":[0,256]}""")
        val badPopular = listOf(
            popularV2().replace("\"version\":2", "\"version\":3"),
            // Shared prefix longer than the previous package.
            popularV2().replace("fine", "Zine"),
            // Duplicate package across domains.
            popularV2().replace("org.sample.beta", "com.example.alpha"),
            // Out-of-order front-coded entries.
            popularV2().replace(
                "0com.example.alpha|fine",
                "0com.example.alpine|0com.example.alpha",
            ),
        )
        for (document in badPopular) {
            assertThrows(Exception::class.java) {
                DikcizCategoryModelAssets.parse(document, goodModel)
            }
        }
        val badModels = listOf(
            model(2, """{"pkg:alpha":[0]}"""),
            model(2, """{"pkg:alpha":[99,256]}"""),
            model(2, """{"pkg:alpha":[0,256,0,128]}"""),
            model(2, """{"pkg:alpha":[0,256]}""")
                .replace("1.5", "-1.5"),
            model(2, """{"pkg:alpha":[0,256]}""")
                .replace("0.4", "1.4"),
        )
        for (document in badModels) {
            assertThrows(Exception::class.java) {
                DikcizCategoryModelAssets.parse(popularV2(), document)
            }
        }
    }
}
