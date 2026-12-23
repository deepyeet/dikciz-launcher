package org.fossify.home.dikciz

import kotlin.math.ln
import kotlin.math.min
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SG0 (taskbar/Frequent amendment §11.1): the surface signal
 * accessor separates base frecency, follow lift, hour lift,
 * burst and demotion without changing any shipped score.
 *
 * Reconstruction note: the amendment's test 1 says charging
 * and Bluetooth are "read from the existing breakdown". The
 * breakdown carries neither lift and its score contains no
 * context term at all (context is a separate search input),
 * so the two existing scores are rebuilt separately here:
 * `breakdown.score` from the components plus the breakdown's
 * own recency/foreground/search/notification/boost/
 * adjustment fields, and the context multiplier from the
 * components' hour/follow lifts plus the charging/Bluetooth
 * lifts from [DikcizContextBoost.lifts].
 */
class DikcizSurfaceComponentsTest {
    private val day = DikcizFrecencyScoring.DAY_MILLISECONDS
    private val hour = 3_600_000L
    private val now = 400L * day + 12 * hour

    private fun hourOf(timestamp: Long): Int =
        ((timestamp / hour) % 24).toInt()

    private fun components(
        packages: Set<String>,
        anchor: String?,
        signals: Map<String, DikcizAppSignals> = emptyMap(),
        configuration: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
        events: List<DikcizLaunchEvent> = emptyList(),
        hourOfDay: Int = 12,
    ) = DikcizSurfaceSignalAccessor.surfaceComponents(
        packages, anchor, now, signals, configuration, events,
        hourOfDay, ::hourOf,
    )

    @Test
    fun rebuildingExistingScoresFromComponentsOnRandomLogs() {
        val packages = (0 until 6).map { "com.sg$it" }
        repeat(200) { seed ->
            val random = Random(91000 + seed)
            val signals = packages.associateWith { packageName ->
                DikcizAppSignals(
                    packageName = packageName,
                    launchesByDay = (0 until 21).associate {
                        (400L - it) to random.nextInt(0, 16)
                    },
                    foregroundMilliseconds =
                        random.nextLong(0, 600) * 60_000L,
                    lastUsedMilliseconds =
                        now - random.nextLong(0, 10 * day),
                    searchSelectionsByDay = (0 until 7).associate {
                        (400L - it) to random.nextInt(0, 5)
                    },
                    notificationsByDay = (0 until 7).associate {
                        (400L - it) to random.nextInt(0, 5)
                    },
                )
            }
            val configuration = DikcizFrecencyConfiguration(
                weights = DikcizFrecencyWeights(
                    frequency = random.nextDouble(0.0, 2.0),
                    recency = random.nextDouble(0.0, 2.0),
                    foreground = random.nextDouble(0.0, 2.0),
                    search = random.nextDouble(0.0, 2.0),
                    notification = random.nextDouble(0.0, 2.0),
                    burst = random.nextDouble(0.0, 2.0),
                ),
                halfLifeDays = random.nextDouble(3.0, 14.0),
                boosts = packages.associateWith {
                    random.nextDouble(0.5, 2.0)
                },
                demotions = packages.associateWith {
                    random.nextDouble(0.0, 1.0)
                },
            )
            val events = List(80) {
                DikcizLaunchEvent(
                    packageName = packages.random(random),
                    timestampMilliseconds = now -
                        random.nextLong(0, 14 * day) +
                        random.nextInt(0, 24) * hour,
                    source = DikcizLaunchSource.entries
                        .random(random),
                    previousPackage = if (random.nextBoolean()) {
                        packages.random(random)
                    } else {
                        null
                    },
                    charging = if (random.nextBoolean()) {
                        random.nextBoolean()
                    } else {
                        null
                    },
                    bluetoothBucket = if (random.nextBoolean()) {
                        "bt:car"
                    } else {
                        null
                    },
                )
            }
            val anchor = if (seed % 5 == 0) {
                null
            } else {
                packages.random(random)
            }
            val hourOfDay = random.nextInt(0, 24)
            val adjustment = DikcizSignalAdjustments.Adjustment(
                multiplier = random.nextDouble(0.5, 1.4),
            )
            val surface = components(
                packages.toSet(), anchor, signals, configuration,
                events, hourOfDay,
            )
            val context = DikcizSearchContext(
                hourOfDay = hourOfDay,
                charging = random.nextBoolean(),
                previousPackage = anchor,
                bluetoothBucket = "bt:car",
                useCharging = true,
                useBluetooth = true,
            )
            val lifts = DikcizContextBoost.lifts(
                packages, events, context, ::hourOf,
            )
            val multipliers = DikcizContextBoost.multipliers(
                packages, events, context, ::hourOf,
            )
            val weights = configuration.weights
            for (packageName in packages) {
                val component = surface.getValue(packageName)
                val breakdown = DikcizFrecencyScoring.breakdown(
                    packageName, packageName, "$packageName/.Main",
                    signals[packageName], configuration, now,
                    adjustment = adjustment,
                )
                // Balanced preset: breakdown burst cap is the
                // surface cap, so the burst term rebuilds too.
                assertEquals(
                    "seed=$seed pkg=$packageName burst",
                    breakdown.burstScore, component.burst, 0.0,
                )
                assertEquals(
                    "seed=$seed pkg=$packageName freq",
                    breakdown.freqScore,
                    ln(1.0 + component.baseFrecency), 0.0,
                )
                assertEquals(
                    "seed=$seed pkg=$packageName demotion",
                    breakdown.demotion, component.demotion, 0.0,
                )
                val rebuiltScore = (
                    weights.frequency *
                        ln(1.0 + component.baseFrecency) +
                        weights.recency * breakdown.recencyScore +
                        weights.foreground * breakdown.fgScore +
                        weights.search * breakdown.searchScore +
                        weights.notification *
                        breakdown.notificationScore +
                        weights.burst * component.burst
                    ) * breakdown.boost * component.demotion *
                    breakdown.adjustment
                assertEquals(
                    "seed=$seed pkg=$packageName score",
                    breakdown.score, rebuiltScore, 1e-9,
                )
                val lift = lifts.getValue(packageName)
                assertEquals(
                    "seed=$seed pkg=$packageName hour",
                    lift.hour, component.hourLift, 0.0,
                )
                assertEquals(
                    "seed=$seed pkg=$packageName follow",
                    lift.follow, component.followLift, 0.0,
                )
                val rebuiltMultiplier = min(
                    DikcizFrecencyMath.MAXIMUM_CONTEXT_MULTIPLIER,
                    1.0 + (component.hourLift + lift.charging +
                        lift.bluetooth + component.followLift),
                )
                assertEquals(
                    "seed=$seed pkg=$packageName multiplier",
                    multipliers.getValue(packageName),
                    rebuiltMultiplier, 0.0,
                )
                assertTrue(component.baseFrecency >= 0.0)
                assertTrue(component.followLift in 0.0..0.6)
                assertTrue(component.hourLift in 0.0..1.25)
                assertTrue(component.burst in 0.0..1.1)
            }
        }
    }

    @Test
    fun existingScoresKeepGoldenValues() {
        // Hand-computed context case: com.a has 4 own events,
        // all in the 08:00 bucket, 2 of them after com.anchor;
        // 6 further transitions leave com.anchor, so follow =
        // 2/8 = 0.25 and hour = (5/10 - 1/6) * 1.5 = 0.5.
        val events = mutableListOf<DikcizLaunchEvent>()
        repeat(2) { index ->
            events += DikcizLaunchEvent(
                "com.a", now - index * day + 8 * hour - 12 * hour,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.anchor",
            )
            events += DikcizLaunchEvent(
                "com.a",
                now - index * day - day + 8 * hour - 12 * hour,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.other",
            )
        }
        repeat(6) { index ->
            events += DikcizLaunchEvent(
                "com.b", now - index * day,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.anchor",
            )
        }
        val multiplier = DikcizContextBoost.multiplier(
            "com.a", events,
            DikcizSearchContext(
                hourOfDay = 8, previousPackage = "com.anchor",
            ),
            ::hourOf,
        )
        assertEquals(1.75, multiplier, 1e-12)
        val surface = components(
            setOf("com.a", "com.anchor"), "com.anchor",
            events = events, hourOfDay = 8,
        )
        assertEquals(
            0.5, surface.getValue("com.a").hourLift, 1e-12,
        )
        assertEquals(
            0.25, surface.getValue("com.a").followLift, 0.0,
        )
        // Test 4: the anchor's own follow lift is 0.
        assertEquals(
            0.0, surface.getValue("com.anchor").followLift, 0.0,
        )
        // Golden breakdown: recency-only weights, used now.
        val breakdown = DikcizFrecencyScoring.breakdown(
            "A", "com.a", "com.a/.Main",
            DikcizAppSignals(
                "com.a", lastUsedMilliseconds = now,
            ),
            DikcizFrecencyConfiguration(
                weights = DikcizFrecencyWeights(
                    frequency = 0.0, recency = 2.0,
                    foreground = 0.0, search = 0.0,
                    notification = 0.0, burst = 0.0,
                ),
                boosts = mapOf("com.a" to 1.5),
                demotions = mapOf("com.a" to 0.5),
            ),
            now,
        )
        assertEquals(1.5, breakdown.score, 0.0)
    }

    @Test
    fun belowEvidenceGateBothLiftsAreZero() {
        val events = List(3) { index ->
            DikcizLaunchEvent(
                "com.sparse", now - index * day,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.anchor",
                charging = true, bluetoothBucket = "bt:car",
            )
        } + List(6) { index ->
            DikcizLaunchEvent(
                "com.b", now - index * day,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.anchor",
            )
        }
        val surface = components(
            setOf("com.sparse"), "com.anchor", events = events,
            hourOfDay = 12,
        )
        assertEquals(
            0.0, surface.getValue("com.sparse").hourLift, 0.0,
        )
        assertEquals(
            0.0, surface.getValue("com.sparse").followLift, 0.0,
        )
    }

    @Test
    fun chargingAndBluetoothAloneLeaveHourLiftAtZero() {
        // 12 own events, all at 20:00 while charging on the
        // car Bluetooth bucket; evaluated at 08:00 the hour
        // share is below uniform, so hour lift is 0 while the
        // charging/Bluetooth lifts are positive — the split
        // keeps them out of the surface hour signal.
        val events = List(12) { index ->
            DikcizLaunchEvent(
                "com.night", now - index * day + 8 * hour,
                DikcizLaunchSource.Drawer,
                charging = true, bluetoothBucket = "bt:car",
            )
        }
        val lifts = DikcizContextBoost.lifts(
            listOf("com.night"), events,
            DikcizSearchContext(
                hourOfDay = 8, charging = true,
                bluetoothBucket = "bt:car",
                useCharging = true, useBluetooth = true,
            ),
            ::hourOf,
        ).getValue("com.night")
        assertEquals(0.0, lifts.hour, 0.0)
        assertTrue(lifts.charging > 0.0)
        assertTrue(lifts.bluetooth > 0.0)
        val surface = components(
            setOf("com.night"), null, events = events,
            hourOfDay = 8,
        )
        assertEquals(
            0.0, surface.getValue("com.night").hourLift, 0.0,
        )
        assertEquals(
            0.0, surface.getValue("com.night").followLift, 0.0,
        )
    }

    @Test
    fun capsDontLearnHiddenAnchorAndPresetBurst() {
        val caps = DikcizSurfaceSignalAccessor.surfaceComponentCaps
        assertEquals(0.6, caps.followLift, 0.0)
        assertEquals(1.25, caps.hourLift, 0.0)
        assertEquals(1.1, caps.burst, 0.0)

        val huge = DikcizAppSignals(
            "com.huge",
            launchesByDay = (390L..400L).associateWith { 500 },
            lastUsedMilliseconds = now,
        )
        val project = DikcizFrecencyConfiguration(
            preset = DikcizFrecencyPreset.Project,
            dontLearn = listOf("com.quiet"),
            hidden = listOf("com.hidden"),
            demotions = mapOf("com.huge" to 0.3),
        )
        val events = List(6) { index ->
            DikcizLaunchEvent(
                "com.huge", now - index * hour,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.hidden",
            )
        } + List(6) { index ->
            DikcizLaunchEvent(
                "com.quiet", now - index * hour,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.hidden",
            )
        }
        val surface = components(
            setOf("com.huge", "com.quiet", "com.unknown"),
            "com.hidden",
            signals = mapOf(
                "com.huge" to huge,
                "com.quiet" to huge.copy(packageName = "com.quiet"),
            ),
            configuration = project,
            events = events,
        )
        // Surface burst stays at the fixed 1.1 cap even though
        // the Project preset caps the breakdown burst at 1.6.
        assertEquals(1.1, surface.getValue("com.huge").burst, 0.0)
        assertEquals(
            1.6,
            DikcizFrecencyScoring.breakdown(
                "Huge", "com.huge", "com.huge/.Main", huge,
                project, now,
            ).burstScore,
            0.0,
        )
        assertEquals(0.3, surface.getValue("com.huge").demotion, 0.0)
        // Hidden anchor: follow is 0 for everyone.
        assertEquals(
            0.0, surface.getValue("com.huge").followLift, 0.0,
        )
        // Dont-learn: every training signal is 0.
        val quiet = surface.getValue("com.quiet")
        assertEquals(0.0, quiet.baseFrecency, 0.0)
        assertEquals(0.0, quiet.burst, 0.0)
        assertEquals(0.0, quiet.hourLift, 0.0)
        assertEquals(0.0, quiet.followLift, 0.0)
        // Unknown package: zeros, demotion 1.
        val unknown = surface.getValue("com.unknown")
        assertEquals(0.0, unknown.baseFrecency, 0.0)
        assertEquals(1.0, unknown.demotion, 0.0)
    }
}
