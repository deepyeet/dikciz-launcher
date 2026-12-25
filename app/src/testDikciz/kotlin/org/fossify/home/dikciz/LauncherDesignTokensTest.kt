package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherDesignTokensTest {

    @Test
    fun standardSurfaceMetricsMatchSpec() {
        val home = LauncherDesignTokens.metrics(LauncherSurface.HomeTile)
        assertEquals(48, home.iconDp)
        assertEquals(12f, home.labelSp)
        assertEquals(1, home.labelLines)
        val dock = LauncherDesignTokens.metrics(LauncherSurface.FrequentDock)
        assertEquals(48, dock.iconDp)
        assertEquals(0f, dock.labelSp)
        assertEquals(10f, dock.metadataSp)
        val drawer = LauncherDesignTokens.metrics(LauncherSurface.DrawerList)
        assertEquals(44, drawer.iconDp)
        assertEquals(17f, drawer.labelSp)
        assertEquals(18, LauncherDesignTokens.metrics(
            LauncherSurface.GroupMini,
        ).iconDp)
        // Every surface meets the 48dp touch-target token.
        LauncherSurface.entries.forEach { surface ->
            assertTrue(
                LauncherDesignTokens.metrics(surface).minimumTouchDp >= 48,
            )
        }
    }

    @Test
    fun densityPresetsAreMonotonic() {
        LauncherSurface.entries.forEach { surface ->
            val compact = LauncherDesignTokens.metrics(
                surface, LauncherDensityPreset.Compact,
            )
            val standard = LauncherDesignTokens.metrics(surface)
            val comfortable = LauncherDesignTokens.metrics(
                surface, LauncherDensityPreset.Comfortable,
            )
            assertTrue(compact.iconDp <= standard.iconDp)
            assertTrue(standard.iconDp <= comfortable.iconDp)
            assertTrue(compact.labelSp <= standard.labelSp)
            assertTrue(standard.labelSp <= comfortable.labelSp)
        }
    }

    @Test
    fun dpToPxRoundsInsteadOfTruncating() {
        // 46dp at 2.625 density: truncation 120, round 121.
        assertEquals(121, LauncherDesignTokens.dpToPx(46, 2.625f))
        assertEquals(48, LauncherDesignTokens.dpToPx(48, 1f))
        assertEquals(0, LauncherDesignTokens.dpToPx(0, 3f))
        assertEquals(144, LauncherDesignTokens.dpToPx(48, 3f))
    }

    @Test
    fun labelReserveClampsFontScaleAtOnePointThree() {
        val at13 = LauncherDesignTokens.labelReservePx(12f, 2f, 1.3f)
        val at20 = LauncherDesignTokens.labelReservePx(12f, 2f, 2.0f)
        val at10 = LauncherDesignTokens.labelReservePx(12f, 2f, 1.0f)
        assertEquals(at13, at20)
        assertTrue(at13 > at10)
        assertEquals(0, LauncherDesignTokens.labelReservePx(0f, 2f, 1.3f))
    }

    @Test
    fun topAnchoredBaselineIgnoresActualLabelHeight() {
        // Cell 200px, icon 96, gap 8, standard label 32.
        val oneLine = LauncherDesignTokens.topAnchoredIconTopPx(
            200, 96, 8, 32, 32,
        )
        val noLabel = LauncherDesignTokens.topAnchoredIconTopPx(
            200, 96, 8, 32, 0,
        )
        val shortLabel = LauncherDesignTokens.topAnchoredIconTopPx(
            200, 96, 8, 32, 20,
        )
        assertEquals(oneLine, noLabel)
        assertEquals(oneLine, shortLabel)
        assertEquals(32, oneLine)
    }

    @Test
    fun topAnchoredBaselineYieldsToAvoidClipping() {
        // Two-line label (64) in a tight cell: icon moves up
        // so icon+gap+label fits exactly.
        val top = LauncherDesignTokens.topAnchoredIconTopPx(
            contentHeightPx = 180,
            iconPx = 96,
            gapPx = 8,
            standardLabelPx = 32,
            actualLabelPx = 64,
        )
        assertEquals(180 - 96 - 8 - 64, top)
        // Degenerate tiny cell never goes negative.
        assertEquals(
            0,
            LauncherDesignTokens.topAnchoredIconTopPx(50, 96, 8, 32, 32),
        )
    }

    @Test
    fun contrastRatioMatchesWcagReferenceValues() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        assertEquals(
            21.0,
            LauncherDesignTokens.contrastRatio(black, white),
            0.01,
        )
        assertEquals(
            1.0,
            LauncherDesignTokens.contrastRatio(white, white),
            0.001,
        )
        assertTrue(LauncherDesignTokens.meetsWcagAa(4.5, false))
        assertFalse(LauncherDesignTokens.meetsWcagAa(4.49, false))
        assertTrue(LauncherDesignTokens.meetsWcagAa(3.0, true))
        assertFalse(LauncherDesignTokens.meetsWcagAa(2.99, true))
    }

    @Test
    fun reducedMotionZeroesAnimationDuration() {
        assertEquals(0L, LauncherDesignTokens.animationDurationMs(200, 0f))
        assertEquals(200L, LauncherDesignTokens.animationDurationMs(200, 1f))
        assertEquals(100L, LauncherDesignTokens.animationDurationMs(200, 0.5f))
        // Non-finite scale falls back, never throws.
        assertEquals(
            200L,
            LauncherDesignTokens.animationDurationMs(200, Float.NaN),
        )
        assertEquals(
            200L,
            LauncherDesignTokens.animationDurationMs(
                200, Float.POSITIVE_INFINITY,
            ),
        )
    }

    @Test
    fun responsiveClampBoundsCellStride() {
        assertEquals(
            LauncherDesignTokens.WindowWidthClass.Compact,
            LauncherDesignTokens.windowWidthClass(412),
        )
        assertEquals(
            LauncherDesignTokens.WindowWidthClass.Medium,
            LauncherDesignTokens.windowWidthClass(700),
        )
        assertEquals(
            LauncherDesignTokens.WindowWidthClass.Expanded,
            LauncherDesignTokens.windowWidthClass(1280),
        )
        // Phone: natural stride below the cap.
        assertEquals(
            100,
            LauncherDesignTokens.clampedCellStridePx(824, 8, 12, 2f),
        )
        // Tablet width: stride clamps at 96dp.
        assertEquals(
            192,
            LauncherDesignTokens.clampedCellStridePx(2560, 8, 24, 2f),
        )
        assertEquals(0, LauncherDesignTokens.clampedCellStridePx(800, 0, 0, 2f))
        assertEquals(
            32,
            LauncherDesignTokens.iconDpForCellWidth(
                LauncherSurface.HomeTile, 32,
            ),
        )
        assertEquals(
            48,
            LauncherDesignTokens.iconDpForCellWidth(
                LauncherSurface.HomeTile, 96,
            ),
        )
    }

    @Test
    fun pageRailMarginIsInvariantAcrossPageCounts() {
        // A-25: reserve decision identical at 1 and N pages.
        DikcizPageIndicatorMode.entries.forEach { mode ->
            val one = LauncherDesignTokens.pageRailLayout(mode, 1)
            val many = LauncherDesignTokens.pageRailLayout(mode, 4)
            assertEquals(
                "mode $mode reserve must not depend on page count",
                one.reservesLayoutSpace,
                many.reservesLayoutSpace,
            )
        }
        assertTrue(
            LauncherDesignTokens.pageRailLayout(
                DikcizPageIndicatorMode.Auto, 1,
            ).reservesLayoutSpace,
        )
        assertFalse(
            LauncherDesignTokens.pageRailLayout(
                DikcizPageIndicatorMode.Auto, 1,
            ).indicatorVisible,
        )
        assertTrue(
            LauncherDesignTokens.pageRailLayout(
                DikcizPageIndicatorMode.Auto, 2,
            ).indicatorVisible,
        )
        assertFalse(
            LauncherDesignTokens.pageRailLayout(
                DikcizPageIndicatorMode.AutoHide, 4,
            ).reservesLayoutSpace,
        )
        assertFalse(
            LauncherDesignTokens.pageRailLayout(
                DikcizPageIndicatorMode.Hidden, 4,
            ).indicatorVisible,
        )
    }

    @Test
    fun accessibilityMatrixOnlyClaimsBuiltActions() {
        val dock = LauncherAccessibilityActions.customActionsFor(
            LauncherSurface.FrequentDock,
        )
        assertTrue(dock.first().availableNow)
        assertEquals(
            LauncherAccessibilityActions.APP_ACTIONS_LABEL,
            dock.first().label,
        )
        // Move/remove/pin land in P2.2/P2.3 and must not be
        // claimed as available now.
        LauncherSurface.entries.forEach { surface ->
            LauncherAccessibilityActions.customActionsFor(surface)
                .filter { it.id != LauncherAccessibilityActions.APP_ACTIONS_ID }
                .forEach { assertFalse(it.availableNow) }
        }
    }
}

class HomeInteractionControllerTest {

    // P2.3-T1: thresholds are parameters. The hold value
    // stands in for the system long-press timeout the
    // caller reads from ViewConfiguration; 500 is
    // Android's default, not a launcher constant.
    private val tuning = GestureTuning(holdTimeoutMs = 500)

    private fun gesture(
        surface: InteractionSurface = InteractionSurface.HomeAppTile,
        holdMs: Long = 600,
        movementPx: Float = 0f,
        blocked: BlockedState? = null,
        gestureZone: Boolean = false,
    ) = HoldGesture(
        surface = surface,
        holdMs = holdMs,
        movementPx = movementPx,
        touchSlopPx = 24f,
        blocked = blocked,
        inDeclaredGestureZone = gestureZone,
    )

    private fun classify(gesture: HoldGesture) =
        HomeInteractionController.classify(gesture, tuning)

    @Test
    fun holdReleaseMatrix() {
        assertEquals(
            HoldOutcome.Tap,
            classify(gesture(holdMs = 100)),
        )
        // Exactly at the threshold is held, not a tap.
        assertEquals(
            HoldOutcome.AppPopup,
            classify(gesture(holdMs = 500)),
        )
        assertEquals(
            HoldOutcome.AppPopup,
            classify(gesture()),
        )
        assertEquals(
            HoldOutcome.DragPickup,
            classify(gesture(movementPx = 40f)),
        )
        assertEquals(
            HoldOutcome.ResizeFrame,
            classify(
                gesture(surface = InteractionSurface.ResizableWidget),
            ),
        )
        assertEquals(
            HoldOutcome.EmptySpaceMenu,
            classify(
                gesture(surface = InteractionSurface.EmptyHome),
            ),
        )
        assertEquals(
            HoldOutcome.Tap,
            classify(
                gesture(surface = InteractionSurface.PopupShortcut),
            ),
        )
    }

    @Test
    fun blockedStatesAreExplicitNeverSilent() {
        assertEquals(
            HoldOutcome.BlockedPageLocked,
            classify(gesture(blocked = BlockedState.PageLocked)),
        )
        assertEquals(
            HoldOutcome.BlockedSafeMode,
            classify(gesture(blocked = BlockedState.SafeMode)),
        )
        assertEquals(
            HoldOutcome.BlockedLastGoodCopy,
            classify(gesture(blocked = BlockedState.LastGoodCopy)),
        )
        assertEquals(
            HoldOutcome.BlockedWidgetLocked,
            classify(gesture(blocked = BlockedState.WidgetLocked)),
        )
        assertEquals(
            HoldOutcome.BlockedDropSaving,
            classify(gesture(blocked = BlockedState.DropSaving)),
        )
        assertEquals(
            HoldOutcome.DeferredToGestureZone,
            classify(gesture(gestureZone = true)),
        )
        // A tap still launches while blocked; only the
        // hold is refused.
        assertEquals(
            HoldOutcome.Tap,
            classify(
                gesture(
                    holdMs = 100,
                    blocked = BlockedState.PageLocked,
                ),
            ),
        )
    }

    @Test
    fun blockedPriorityOrder() {
        val all = BlockedFlags(
            lastGoodCopy = true,
            safeMode = true,
            pageLocked = true,
            widgetLocked = true,
            dropSaving = true,
        )
        assertEquals(
            BlockedState.LastGoodCopy,
            HomeInteractionController.blockedState(all),
        )
        assertEquals(
            BlockedState.SafeMode,
            HomeInteractionController.blockedState(
                all.copy(lastGoodCopy = false),
            ),
        )
        assertEquals(
            BlockedState.PageLocked,
            HomeInteractionController.blockedState(
                all.copy(lastGoodCopy = false, safeMode = false),
            ),
        )
        assertEquals(
            BlockedState.WidgetLocked,
            HomeInteractionController.blockedState(
                all.copy(
                    lastGoodCopy = false,
                    safeMode = false,
                    pageLocked = false,
                ),
            ),
        )
        assertEquals(
            BlockedState.DropSaving,
            HomeInteractionController.blockedState(
                BlockedFlags(dropSaving = true),
            ),
        )
        assertEquals(
            null,
            HomeInteractionController.blockedState(BlockedFlags()),
        )
    }

    @Test
    fun emptyHomeHoldMoveIsNotDragPickup() {
        // Nothing to pick up on empty space; the move is a
        // page swipe/scroll, not a drag (review 2026-12-22).
        assertEquals(
            HoldOutcome.Cancelled,
            classify(
                gesture(
                    surface = InteractionSurface.EmptyHome,
                    movementPx = 40f,
                ),
            ),
        )
        // NaN movement/slop counts as still, never drag.
        assertEquals(
            HoldOutcome.AppPopup,
            classify(
                gesture(movementPx = Float.NaN),
            ),
        )
    }

    @Test
    fun liftScaleRespectsReducedMotion() {
        // PL-6.2: 1.06x pickup lift in 100ms, via tuning.
        assertEquals(
            1.06f,
            HomeInteractionController.liftScale(false, tuning),
        )
        assertEquals(
            1.0f,
            HomeInteractionController.liftScale(true, tuning),
        )
    }

    @Test
    fun tuningDefaultsAreTheAdjudicatedValues() {
        assertEquals(32f, tuning.edgeZoneDp)
        assertEquals(450L, tuning.edgeFirstTurnMs)
        assertEquals(900L, tuning.edgeRepeatTurnMs)
        assertEquals(350L, tuning.combineHoverMs)
        assertEquals(48f, tuning.handleTargetDp)
    }
}

/**
 * Independent-review regressions (2026-12-22) for the
 * Android-view guards that pure JVM tests cannot reach
 * (no Robolectric in this suite; source pins follow the
 * DikcizCategoriesWidgetLayoutTest precedent).
 */
class P21AccessibilityReviewTest {

    private fun source(name: String): String {
        val candidates = listOf(
            File("app/src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
            File("src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
            File("../app/src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("source not found: $name")
        return file.readText()
    }

    @Test
    fun categoriesAppActionsRespectEditingEnabled() {
        // P2.2: touch release-still opens the unified popup
        // editing-disabled when locked/safe (A-14); TalkBack
        // App actions routes to the same popup, anchored.
        val view = source("DikcizCategoriesWidgetView.kt")
        assertTrue(view.contains("onTileMenu(entry, tile)"))
        assertFalse(view.contains("onTileMenu(entry)"))
    }

    @Test
    fun groupMemberAppActionsRequireDrag() {
        // P2.2 + PL-6.1: folderWindow is null when locked/safe-mode, and touch
        // then opens the popup editing-disabled (A-14), so
        // TalkBack App actions is always installed and opens
        // the same anchored popup; the move chip/Edit stay
        // disabled inside it via isWidgetLocked = folderWindow == null
        // (DR-1: Remove answers to the target page alone).
        // Extracted to DikcizSettingsDialogs in PL-6.1.
        val dialogs = source("DikcizSettingsDialogs.kt")
        assertTrue(dialogs.contains("isWidgetLocked = folderWindow == null"))
        assertTrue(dialogs.contains("openMemberMenu()"))
    }

    @Test
    fun appActionsDelegateChainsExistingDelegate() {
        // ViewCompat state descriptions (API < 30) live in a
        // delegate this install must not overwrite.
        val actions = source("DikcizAccessibilityActions.kt")
        assertTrue(actions.contains("view.accessibilityDelegate"))
        assertTrue(actions.contains("chained.onInitializeAccessibilityNodeInfo"))
        assertTrue(actions.contains("chained?.performAccessibilityAction"))
    }

    @Test
    fun labelOnlyTileKeepsCentredLabel() {
        // Top-anchor is for icons; no-icon tiles centre.
        val tile = source("DikcizAppShortcutTileView.kt")
        assertTrue(
            tile.contains(
                "standardLabelHeightPixels > NO_SIZE && icon != null",
            ),
        )
    }
}
