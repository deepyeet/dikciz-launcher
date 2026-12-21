package org.fossify.home.dikciz

import android.content.ContextWrapper
import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 0.106.0 regression: the frecency-apps script.js grew to
 * 80,469 bytes (keyboard-aware scorer port) past the widget
 * library's 65,536-byte source cap. Bundled refresh copied it
 * to the phone, then config load threw "script.js exceeds
 * the source size limit" and the launcher config was bricked.
 * No test asserted bundled sources fit the loader limits.
 * These tests pin every bundled package against every cap
 * the loader/config validation applies to it.
 */
class DikcizBundledSourceLimitsTest {

    private fun library(): File =
        File("src/dikciz/assets/widget-library")
            .takeIf { it.isDirectory }
            ?: File("app/src/dikciz/assets/widget-library")

    private fun packages(): List<File> =
        library().listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith("_") }
            .sortedBy { it.name }

    @Test
    fun everyBundledSourceFileFitsLoaderCap() {
        val cap = HtmlWidgetResourceLimits.MAXIMUM_SOURCE_BYTES
        assertTrue(packages().isNotEmpty())
        for (pkg in packages()) {
            for (name in listOf("index.html", "style.css", "script.js", "widget.json")) {
                val file = File(pkg, name)
                assertTrue("${pkg.name}/$name missing", file.isFile)
                assertTrue(
                    "${pkg.name}/$name is ${file.length()} bytes, cap $cap",
                    file.length() <= cap,
                )
            }
        }
    }

    @Test
    fun frecencyAppsScriptExceedsOldCapButFitsNewCap() {
        val script = File(library(), "frecency-apps/script.js")
        // The exact regression shape: over the old 65,536 cap
        // (and the default maxTextCharacters), under the new.
        assertTrue(script.length() > 65_536)
        assertTrue(
            script.length() <= HtmlWidgetResourceLimits.MAXIMUM_SOURCE_BYTES,
        )
    }

    @Test
    fun everyBundledPackageFitsDefaultDocumentLimit() {
        // Default maxHtmlWidgetDocumentBytes in the bundled
        // starter config; html+css+js must leave headroom for
        // the injected widget context.
        val starter = File("src/dikciz/assets/config.json")
            .takeIf { it.isFile }
            ?: File("app/src/dikciz/assets/config.json")
        val documentLimit = JSONObject(starter.readText())
            .getJSONObject("limits")
            .getInt("maxHtmlWidgetDocumentBytes")
        for (pkg in packages()) {
            val total = listOf("index.html", "style.css", "script.js")
                .sumOf { File(pkg, it).length() }
            assertTrue(
                "${pkg.name} source total $total, document limit $documentLimit",
                total < documentLimit,
            )
        }
    }

    @Test
    fun everyBundledManifestFitsLoaderFieldCaps() {
        for (pkg in packages()) {
            val manifest = JSONObject(File(pkg, "widget.json").readText())
            assertEquals(pkg.name, manifest.getString("id"))
            assertTrue(manifest.getString("title").length <= 120)
            assertTrue(manifest.getString("description").length <= 512)
            val version = manifest.getInt("version")
            assertTrue(version in 1..2)
        }
    }

    @Test
    fun loaderLoadsCurrentFrecencyAppsAndRejectsOversizedSource() {
        val root = Files.createTempDirectory("widget-library-limits").toFile()
        try {
            val target = File(root, "frecency-apps").apply { mkdirs() }
            for (name in listOf("index.html", "style.css", "script.js", "widget.json")) {
                File(library(), "frecency-apps/$name")
                    .copyTo(File(target, name))
            }
            val loaded = DikcizHtmlWidgetLibrary(stubContext(), root)
                .loadPackage("frecency-apps")
            assertEquals(
                File(library(), "frecency-apps/script.js").readText(),
                loaded.javascript,
            )
            // Over the cap still rejects, with the same message
            // shape the owner saw in 0.106.0.
            File(target, "script.js").writeText(
                "x".repeat(HtmlWidgetResourceLimits.MAXIMUM_SOURCE_BYTES + 1),
            )
            try {
                DikcizHtmlWidgetLibrary(stubContext(), root)
                    .loadPackage("frecency-apps")
                fail("oversized script.js must be rejected")
            // detekt: expected rejection asserted below, not swallowed
            } catch (expected: HomeConfigException) {
                assertTrue(
                    expected.message.orEmpty()
                        .contains("script.js exceeds the source size limit"),
                )
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private fun stubContext(): ContextWrapper {
        // loadPackage never touches the Context (only
        // installBundledPackages reads assets); allocate a
        // stub without running Android stub constructors.
        val unsafe = Class.forName("sun.misc.Unsafe")
            .getDeclaredField("theUnsafe")
            .apply { isAccessible = true }
            .get(null)
        return unsafe.javaClass
            .getMethod("allocateInstance", Class::class.java)
            .invoke(unsafe, ContextWrapper::class.java)
            as ContextWrapper
    }
}
