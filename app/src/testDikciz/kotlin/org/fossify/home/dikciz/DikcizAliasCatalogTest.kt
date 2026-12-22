package org.fossify.home.dikciz

import java.io.File
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P5b-A6.1: catalog schema, loader fail-safes, pruning. */
class DikcizAliasCatalogTest {

    private val directExecutor = Executor { it.run() }

    private fun catalogFile(): File = listOf(
        "src/dikciz/assets/search/app-aliases.json",
        "app/src/dikciz/assets/search/app-aliases.json",
    ).map { File(it) }.first { it.isFile }

    @Test
    fun productionCatalogParsesWithinBudget() {
        val file = catalogFile()
        assertTrue(
            "catalog ${file.length()} B over 150 KB target",
            file.length() <= 150 * 1024,
        )
        val result = DikcizAliasCatalog.parse(file.readText())
        assertNull(result.rejection)
        assertEquals("1.0.0", result.catalogVersion)
        assertTrue(
            "entries ${result.byPackage.size} outside 500..900",
            result.byPackage.size in 500..900,
        )
        // Core targets the corpus depends on.
        val gemini = result.byPackage
            .getValue("com.google.android.apps.bard")
        assertTrue(gemini.any { it.term == "ai" })
        assertTrue(
            gemini.any { it.term == "bard" && it.kind == "rebrand" },
        )
        assertTrue(
            result.byPackage.getValue("com.wireguard.android")
                .any { it.term == "vpn" },
        )
        assertTrue(
            result.byPackage.getValue("net.thunderbird.android")
                .any { it.term == "mail" },
        )
        // Short aliases only from the binding allowlist.
        val short = result.byPackage.values.flatten()
            .map { it.term }
            .filter { it.length == 2 }
            .toSet()
        assertTrue(short.all { it in setOf("ai", "pw", "tv", "qr") })
    }

    @Test
    fun rebrandTermsAreFormerNamesOnly() {
        // AN-F1 N2: kind=rebrand holds true former names
        // only; current brand names are redundant exact-label
        // matches and must not bypass controlled vocabulary.
        val result = DikcizAliasCatalog.parse(
            catalogFile().readText(),
        )
        assertNull(result.rejection)
        val rebrands = result.byPackage.values.flatten()
            .filter { it.kind == "rebrand" }
            .map { it.term }
            .toSet()
        assertEquals(
            setOf("bard", "google mail", "hbo max", "twitter"),
            rebrands,
        )
    }

    @Test
    fun corruptAndFutureSchemaDisableCleanly() {
        assertTrue(
            DikcizAliasCatalog.parse("{not json").rejection != null,
        )
        val future = DikcizAliasCatalog.parse(
            """{"schemaVersion":99,"entries":[]}""",
        )
        assertTrue(future.rejection != null)
        assertTrue(future.byPackage.isEmpty())
        val missing = DikcizAliasCatalog.parse(
            """{"schemaVersion":1}""",
        )
        assertTrue(missing.rejection != null)
    }

    @Test
    fun malformedRowsSkipValidSiblingsLoad() {
        val result = DikcizAliasCatalog.parse(
            """
            {"schemaVersion":1,
             "shortAliasAllowlist":["ai","pw","tv","qr"],
             "entries":[
              {"packageName":"com.example.good","aliases":[
                {"term":"chat"},{"term":"zz"},
                {"term":"chat"},{"term":"vpn","weight":2.0},
                {"term":"mail","weight":0.5}]},
              {"packageName":"not a package","aliases":[
                {"term":"chat"}]},
              {"packageName":"com.example.good","aliases":[
                {"term":"vpn"}]},
              {"packageName":"com.example.empty","aliases":[]}
             ]}
            """.trimIndent(),
        )
        assertNull(result.rejection)
        val good = result.byPackage.getValue("com.example.good")
        assertEquals(listOf("chat", "mail"), good.map { it.term })
        assertEquals(0.5, good[1].weight, 0.0)
        assertFalse("com.example.empty" in result.byPackage)
    }

    @Test
    fun loaderPrunesToInstalledAndSwapsOnPackageEvents() {
        val warnings = mutableListOf<String>()
        val loader = DikcizAssetAliasCatalogLoader(
            readAsset = { catalogFile().readText() },
            executor = directExecutor,
            logWarning = { warnings += it },
        )
        // Non-blocking empty before load.
        assertTrue(loader.aliasesFor("com.openai.chatgpt").isEmpty())
        assertFalse(loader.isLoaded())
        loader.loadAsync(
            setOf("com.openai.chatgpt", "com.wireguard.android"),
        )
        assertTrue(loader.isLoaded())
        assertEquals(2, loader.installedSnapshot().size)
        assertTrue(
            loader.aliasesFor("com.openai.chatgpt")
                .any { it.term == "ai" },
        )
        // Work-profile key resolves through base package.
        assertTrue(
            loader.aliasesFor("com.openai.chatgpt#u10")
                .any { it.term == "ai" },
        )
        // Package added: single-package lookup + atomic swap.
        loader.onPackageAdded("net.thunderbird.android")
        assertTrue(
            loader.aliasesFor("net.thunderbird.android")
                .any { it.term == "mail" },
        )
        // Package removed: in-RAM drop, zero IO.
        loader.onPackageRemoved("net.thunderbird.android")
        assertTrue(
            loader.aliasesFor("net.thunderbird.android").isEmpty(),
        )
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun loaderFailureLogsOnceAndStaysEmpty() {
        val warnings = mutableListOf<String>()
        val loader = DikcizAssetAliasCatalogLoader(
            readAsset = { throw IllegalStateException("no asset") },
            executor = directExecutor,
            logWarning = { warnings += it },
        )
        loader.loadAsync(setOf("com.openai.chatgpt"))
        assertEquals(1, warnings.size)
        assertTrue(loader.aliasesFor("com.openai.chatgpt").isEmpty())
        assertFalse(loader.isLoaded())
    }

    @Test
    fun basePackageStripsWorkProfileSuffix() {
        assertEquals(
            "com.openai.chatgpt",
            DikcizAliasCatalog.basePackageName(
                "com.openai.chatgpt#u10",
            ),
        )
        assertEquals(
            "com.openai.chatgpt",
            DikcizAliasCatalog.basePackageName("com.openai.chatgpt"),
        )
    }
}
