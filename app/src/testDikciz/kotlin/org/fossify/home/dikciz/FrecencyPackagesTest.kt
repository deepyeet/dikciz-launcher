package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * C1: one list of Frecency's own package names, current and
 * future, recognised exactly in every place that decides "is
 * this Frecency itself?". Both installs coexist during the
 * trial week, so each name must work in each place, and a name
 * that merely starts the same way must work in none of them.
 */
class FrecencyPackagesTest {

    private val impostors = listOf(
        "eu.psyb0t.dikciz.launcher2",
        "eu.psyb0t.dikciz.launcher.debug2",
        "eu.psyb0t.dikciz.launcher.sharefiles",
        "io.github.deepyeet.frecency2",
        "io.github.deepyeet.frecency.debug2",
        "com.example.app",
        "",
    )

    @Test
    fun listHoldsCurrentAndFutureReleaseAndDebug() {
        assertEquals(
            listOf(
                "eu.psyb0t.dikciz.launcher",
                "eu.psyb0t.dikciz.launcher.debug",
                "io.github.deepyeet.frecency",
                "io.github.deepyeet.frecency.debug",
            ),
            FrecencyPackages.ALL,
        )
        for (name in FrecencyPackages.ALL) {
            assertTrue(name, FrecencyPackages.isOwn(name))
        }
        for (name in impostors) {
            assertFalse(name, FrecencyPackages.isOwn(name))
        }
        assertFalse(FrecencyPackages.isOwn(null))
    }

    @Test
    fun everyNameInEveryPlace() {
        for (name in FrecencyPackages.ALL) {
            assertTrue("OWN_PACKAGES $name", name in DikcizBridges.OWN_PACKAGES)
            assertTrue(
                "own authority $name",
                DikcizBridges.isOwnAuthority("$name.sharefiles"),
            )
            assertTrue(
                "REFUSED_PACKAGES $name",
                name in DikcizFindActRequest.REFUSED_PACKAGES,
            )
            assertTrue(
                "isDikcizPackage $name",
                dikcizIsOwnPackage(name, runningPackage = null),
            )
            assertTrue(
                "LAUNCHER_PACKAGES $name",
                name in DikcizDeviceInspection.LAUNCHER_PACKAGES,
            )
        }
        // The pre-existing refused packages stay refused.
        assertTrue(
            "com.android.permissioncontroller" in
                DikcizFindActRequest.REFUSED_PACKAGES,
        )
        assertEquals(
            FrecencyPackages.ALL_SET,
            DikcizDeviceInspection.LAUNCHER_PACKAGES,
        )
        assertEquals(FrecencyPackages.ALL, DikcizBridges.OWN_PACKAGES)
    }

    @Test
    fun impostorsInNoPlace() {
        for (name in impostors) {
            assertFalse("OWN_PACKAGES $name", name in DikcizBridges.OWN_PACKAGES)
            assertFalse(
                "REFUSED_PACKAGES $name",
                name in DikcizFindActRequest.REFUSED_PACKAGES,
            )
            assertFalse(
                "isDikcizPackage $name",
                dikcizIsOwnPackage(name, runningPackage = null),
            )
            assertFalse(
                "LAUNCHER_PACKAGES $name",
                name in DikcizDeviceInspection.LAUNCHER_PACKAGES,
            )
        }
        assertFalse(dikcizIsOwnPackage(null, runningPackage = null))
        // The running package is own even before it is listed.
        assertTrue(
            dikcizIsOwnPackage("com.example.running", "com.example.running"),
        )
    }

    @Test
    fun backupContentsDropsOwnAppsExactly() {
        val items = (FrecencyPackages.ALL + impostors.dropLast(1) +
            "org.example.kept").mapIndexed { index, name ->
            JSONObject().put("component", "$name/.Main$index")
        }
        val configuration = JSONObject().put(
            "items",
            org.json.JSONArray(items),
        )
        val apps = DikcizBackupContents.appsIn(configuration)
        for (name in FrecencyPackages.ALL) {
            assertFalse("appsIn $name", name in apps)
        }
        // Prefix impostors are other people's apps: kept.
        assertTrue("eu.psyb0t.dikciz.launcher2" in apps)
        assertTrue("io.github.deepyeet.frecency2" in apps)
        assertTrue("org.example.kept" in apps)
    }

    @Test
    fun runningPackageFailsWithoutContext() {
        try {
            FrecencyPackages.running(null)
            fail("running(null) must fail instead of guessing a name")
        // detekt: expected refusal when no context is available
        } catch (_: IllegalStateException) {
            // expected: no guessed source package
        }
    }

    /**
     * Source check: the bare package names may appear only in
     * FrecencyPackages.kt. Intent action and extra names that
     * begin with the current package and continue with an
     * uppercase suffix (".TERMUX_RESULT") are wire names, not
     * package identity, and keep their old prefix.
     */
    @Test
    fun barePackageNamesAppearOnlyInFrecencyPackages() {
        val root: File = listOf(
            File("src/dikciz/kotlin"),
            File("app/src/dikciz/kotlin"),
        ).firstOrNull { it.isDirectory }
            ?: throw AssertionError(
                "product Kotlin source root not found",
            )
        val bases = listOf(
            FrecencyPackages.CURRENT,
            FrecencyPackages.FUTURE,
        )
        val wireSuffix = Regex("""\.[A-Z][A-Z0-9_]*""")
        val offences = mutableListOf<String>()
        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name != "FrecencyPackages.kt" }
            .forEach { file ->
                val text = file.readText(Charsets.UTF_8)
                for (base in bases) {
                    var index = text.indexOf(base)
                    while (index >= 0) {
                        val rest = text.substring(index + base.length)
                        val suffix = rest.takeWhile { it != '"' }
                        if (!wireSuffix.matches(suffix)) {
                            offences += "${file.path}: bare $base"
                        }
                        index = text.indexOf(base, index + 1)
                    }
                }
            }
        assertTrue(
            "bare package names outside FrecencyPackages.kt:\n" +
                offences.joinToString("\n"),
            offences.isEmpty(),
        )
    }
}
