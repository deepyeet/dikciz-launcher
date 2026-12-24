package org.fossify.home.dikciz

import android.content.ComponentName
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AN-W1a wiring mechanics: serial catalog loads/changes,
 * generation landing, the `catalogAliasesEnabled` gate
 * from config to drawer result, and new-install inputs.
 * No alias-recall assertion: AN-PR1b's sealed held-out
 * failed 2/10 and claim wording is E6's.
 */
class DikcizAnW1aWiringTest {

    /** Executor that only runs when drained, in order. */
    private class QueueExecutor : Executor {
        private val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            queue.addLast(command)
        }

        fun drain() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    private fun app(
        label: String,
        pkg: String,
        serial: Long = AppTargetKey.PERSONAL_USER_SERIAL,
    ) = DikcizLaunchableApp(
        label = label,
        component = ComponentName(pkg, "$pkg.Main"),
        packageName = pkg,
        componentString = "$pkg/$pkg.Main",
        userSerialNumber = serial,
        targetComponentString = "$pkg/$pkg.Main",
    )

    private val catalogJson = """
        {"schemaVersion":1,"catalogVersion":"test",
         "shortAliasAllowlist":["ai","zz","pw"],
         "entries":[
          {"packageName":"com.example.zebra","aliases":[
            {"term":"ai"},{"term":"zz"},{"term":"chat"}]},
          {"packageName":"com.example.zebra","aliases":[
            {"term":"vpn"}]},
          {"packageName":"com.example.fresh","aliases":[
            {"term":"chat"}]}
         ]}
    """.trimIndent()

    private fun wiring(
        executor: QueueExecutor,
        generation: () -> Int,
        installTimes: Map<String, Long> = emptyMap(),
        launcherFirstRunMs: Long = 1_000L,
        events: List<DikcizLaunchEvent> = emptyList(),
        nowMs: Long = 1_000L + 30 * 60_000L,
        onFirstInstall: (String) -> Unit = {},
    ): DikcizCatalogSearchWiring {
        val loader = DikcizAssetAliasCatalogLoader(
            readAsset = { catalogJson },
            executor = executor,
            logWarning = {},
        )
        return DikcizCatalogSearchWiring(
            executor = executor,
            loader = loader,
            firstInstallMs = { pkg ->
                onFirstInstall(pkg)
                installTimes[pkg] ?: 0L
            },
            launcherFirstRunMs = { launcherFirstRunMs },
            launchEvents = { events },
            currentGeneration = generation,
            nowMs = { nowMs },
        )
    }

    @Test
    fun untrustedShortAllowlistCannotWidenHardSet() {
        val result = DikcizAliasCatalog.parse(catalogJson)
        val terms = result.byPackage
            .getValue("com.example.zebra").map { it.term }
        // "zz" is in the asset allowlist but not the hard
        // {ai, pw, tv, qr} set: dropped. Duplicate package
        // row is first-wins deterministic: no "vpn".
        assertEquals(listOf("ai", "chat"), terms)
    }

    @Test
    fun loadStartedBeforeUninstallDoesNotBringAppBack() {
        val executor = QueueExecutor()
        var generation = 1
        val wiring = wiring(executor, { generation })
        val catalogue = listOf(app("Zebra", "com.example.zebra"))
        // Load starts at generation 1...
        wiring.refresh(1, catalogue)
        // ...uninstall lands before the serial queue drains:
        // generation moves and displayed inputs prune now.
        generation = 2
        wiring.prunePackage("com.example.zebra")
        executor.drain()
        assertTrue(
            wiring.snapshot.catalogAliasesByPackage.isEmpty(),
        )
        assertTrue(
            wiring.inputs(true, true, 2_000L).first.isEmpty(),
        )
    }

    @Test
    fun addThenRemoveOnSerialExecutorStaysRemoved() {
        val executor = QueueExecutor()
        val loader = DikcizAssetAliasCatalogLoader(
            readAsset = { catalogJson },
            executor = executor,
            logWarning = {},
        )
        loader.loadAsync(setOf("com.example.zebra"))
        loader.onPackageRemoved("com.example.zebra")
        executor.drain()
        assertTrue(loader.aliasesFor("com.example.zebra").isEmpty())
        // And a later add still works (re-reads the asset).
        loader.onPackageAdded("com.example.zebra")
        executor.drain()
        assertTrue(
            loader.aliasesFor("com.example.zebra")
                .any { it.term == "ai" },
        )
    }

    @Test
    fun catalogGateFromConfigToDrawerResult() {
        val executor = QueueExecutor()
        val wiring = wiring(executor, { 1 })
        val apps = listOf(
            app("Zebra", "com.example.zebra"),
            app("Aardvark", "com.example.aardvark"),
        )
        wiring.refresh(1, apps)
        executor.drain()

        fun drawerResult(enabled: Boolean): List<String> {
            val config = DikcizFrecencyConfiguration(
                catalogAliasesEnabled = enabled,
            )
            val (catalog, newInstall) = wiring.inputs(
                config.catalogAliasesEnabled,
                config.newInstallBoostEnabled, 2_000L,
            )
            // The drawer's rank call shape, over string
            // rows: the ranker hashes items, and
            // ComponentName is unmocked on the JVM.
            data class Row(
                val label: String,
                val packageName: String,
                val componentString: String,
            )
            val rows = apps.map {
                Row(it.label, it.packageName, it.componentString)
            }
            return DikcizFrecencyScoring.rankSearchMatchingBy(
                rows, "ai",
                label = { it.label },
                packageName = { it.packageName },
                component = { it.componentString },
                score = { 0.0 },
                catalogAliases = {
                    catalog[
                        DikcizAliasCatalog.basePackageName(
                            it.packageName,
                        )
                    ].orEmpty()
                },
                newInstallDecay = {
                    newInstall[it.packageName] ?: 0.0
                },
            ).map { it.packageName }
        }

        // Enabled: catalog-only Zebra is admitted for "ai".
        assertTrue(
            "com.example.zebra" in drawerResult(enabled = true),
        )
        // Disabled: catalogAliasesEnabled alone decides;
        // the catalog match disappears entirely.
        assertFalse(
            "com.example.zebra" in drawerResult(enabled = false),
        )
    }

    @Test
    fun newInstallFactsGuardAndLaunchCount() {
        val executor = QueueExecutor()
        val now = 1_000L + 30 * 60_000L
        val freshInstall = now - 10 * 60_000L
        val wiring = wiring(
            executor, { 1 },
            installTimes = mapOf(
                // Fresh personal install, 1 owner launch.
                "com.example.fresh" to freshInstall,
                // Installed before the launcher: never boosts.
                "com.example.zebra" to 500L,
                // Work-only fresh install: personal only.
                "com.example.work" to freshInstall,
            ),
            events = listOf(
                DikcizLaunchEvent(
                    "com.example.fresh", freshInstall + 1,
                    DikcizLaunchSource.Drawer,
                ),
                // Before install: does not count.
                DikcizLaunchEvent(
                    "com.example.fresh", freshInstall - 1,
                    DikcizLaunchSource.Drawer,
                ),
            ),
            nowMs = now,
        )
        wiring.refresh(
            1,
            listOf(
                app("Fresh", "com.example.fresh"),
                app("Zebra", "com.example.zebra"),
                app("Work", "com.example.work", serial = 10L),
            ),
        )
        executor.drain()
        val facts = wiring.snapshot.newInstallFacts
        assertEquals(
            listOf("com.example.fresh"),
            facts.map { it.packageName },
        )
        assertEquals(1, facts.single().launchesSinceInstall)
        val decay = wiring.inputs(true, true, now).second
        assertTrue(decay.getValue("com.example.fresh") > 0.0)
        // Decay ages at read time and expires by window.
        assertTrue(
            wiring.inputs(true, true, now + 200 * 60_000L)
                .second.isEmpty(),
        )
        // Each switch gates only its own half
        // (SURF-CFG): catalog off keeps new-install,
        // new-install off keeps the catalog.
        assertTrue(
            wiring.inputs(false, true, now).second.isNotEmpty(),
        )
        assertTrue(wiring.inputs(false, true, now).first.isEmpty())
        assertTrue(
            wiring.inputs(true, false, now).second.isEmpty(),
        )
        assertTrue(
            wiring.inputs(true, false, now).first.isNotEmpty(),
        )
    }

    @Test
    fun uninstallDuringFactComputationDropsPublish() {
        val executor = QueueExecutor()
        var generation = 1
        var armed = false
        lateinit var subject: DikcizCatalogSearchWiring
        val now = 1_000L + 30 * 60_000L
        subject = wiring(
            executor, { generation },
            installTimes = mapOf(
                "com.example.zebra" to now - 10 * 60_000L,
            ),
            onFirstInstall = {
                if (armed) {
                    armed = false
                    // Uninstall lands while the running
                    // publish computes facts: generation
                    // moves and displayed inputs prune now.
                    generation = 2
                    subject.prunePackage("com.example.zebra")
                }
            },
        )
        val catalogue = listOf(app("Zebra", "com.example.zebra"))
        subject.refresh(1, catalogue)
        executor.drain()
        assertTrue(
            subject.snapshot.catalogAliasesByPackage
                .isNotEmpty(),
        )
        // Second publish starts at generation 1; the
        // uninstall lands mid-computation. The pre-publish
        // recheck must drop it instead of overwriting the
        // pruned snapshot with the removed package.
        armed = true
        subject.refresh(1, catalogue)
        executor.drain()
        assertTrue(
            subject.snapshot.catalogAliasesByPackage.isEmpty(),
        )
        assertTrue(subject.snapshot.newInstallFacts.isEmpty())
        assertTrue(
            subject.inputs(true, true, now).first.isEmpty(),
        )
    }

    @Test
    fun toggleFlipReGatesSameSnapshotForDrawerPush() {
        // The payload pushDrawerSearchInputs sends on
        // drawer open and on config apply (render) is
        // inputs() against the live snapshot: flipping
        // catalogAliasesEnabled re-gates it with no reload,
        // so a toggle-off cannot leave a stale catalog map
        // in an open or reopened drawer.
        val executor = QueueExecutor()
        val wiring = wiring(executor, { 1 })
        wiring.refresh(
            1, listOf(app("Zebra", "com.example.zebra")),
        )
        executor.drain()
        assertTrue(
            wiring.inputs(true, true, 2_000L).first.isNotEmpty(),
        )
        assertTrue(wiring.inputs(false, true, 2_000L).first.isEmpty())
        assertTrue(
            wiring.inputs(true, true, 2_000L).first.isNotEmpty(),
        )
    }
}
