package org.fossify.home.dikciz

import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * P2.2 pure bridge rules for `window.frecency.openAppMenu`
 * (dual-registered as `window.dikciz.openAppMenu` in page-api.js,
 * the same frozen object). JVM-testable: no Android types.
 */
internal object HtmlWidgetAppMenuBridge {
    const val GESTURE_GATE_MS = 1000L

    data class CssRect(
        val left: Double,
        val top: Double,
        val right: Double,
        val bottom: Double,
    )

    data class Payload(
        val packageName: String,
        val componentName: String?,
        val userSerial: Long,
        val rect: CssRect,
    ) {
        fun targetKey(): AppTargetKey? {
            val component = componentName ?: return null
            return AppTargetKey.of(component, userSerial)
        }
    }

    fun parse(document: JSONObject?): Payload? {
        if (document == null) return null
        val packageName = document.optString("packageName")
            .takeIf { it.isNotBlank() } ?: return null
        val componentName = document.optString("componentName")
            .takeIf { it.isNotBlank() }
        if (componentName != null) {
            // Serial travels in userSerial only; a serialized
            // #u<serial> component would flip profiles (N8c).
            if (componentName.contains("#u")) return null
            val parsed = AppTargetKey.parse(componentName) ?: return null
            if (parsed.packageName != packageName) return null
        } else if (AppTargetKey.parse("$packageName/.Main") == null) {
            return null
        }
        val userSerial = when (val raw = document.opt("userSerial")) {
            null, JSONObject.NULL -> AppTargetKey.PERSONAL_USER_SERIAL
            is Number -> raw.toLong().takeIf {
                it >= AppTargetKey.PERSONAL_USER_SERIAL &&
                    raw.toDouble() == it.toDouble()
            } ?: return null
            else -> return null
        }
        val rectDocument = document.optJSONObject("rect") ?: return null
        fun number(key: String): Double? =
            (rectDocument.opt(key) as? Number)?.toDouble()
                ?.takeIf { it.isFinite() }
        val left = number("left") ?: return null
        val top = number("top") ?: return null
        val right = number("right") ?: return null
        val bottom = number("bottom") ?: return null
        if (right < left || bottom < top) return null
        return Payload(
            packageName, componentName, userSerial,
            CssRect(left, top, right, bottom),
        )
    }

    /** True only for a call within [GESTURE_GATE_MS] of a real touch. */
    fun gestureGateOpen(
        nowUptimeMs: Long,
        lastTouchUptimeMs: Long,
    ): Boolean =
        lastTouchUptimeMs > 0L &&
            nowUptimeMs - lastTouchUptimeMs in 0..GESTURE_GATE_MS

    /**
     * CSS rect to screen bounds via page scale + WebView screen
     * location, clamped strictly inside the WebView bounds so
     * hostile JS cannot spoof an off-screen anchor.
     */
    fun clampToWebView(
        rect: CssRect,
        scale: Float,
        webLeftPx: Int,
        webTopPx: Int,
        webWidthPx: Int,
        webHeightPx: Int,
    ): AppAnchorBounds {
        val safeScale = scale.takeIf { it.isFinite() && it > 0f } ?: 1f
        val webRight = webLeftPx + webWidthPx.coerceAtLeast(1)
        val webBottom = webTopPx + webHeightPx.coerceAtLeast(1)
        fun clampX(css: Double): Float =
            (webLeftPx + css * safeScale).toFloat()
                .coerceIn(webLeftPx.toFloat(), webRight.toFloat())
        fun clampY(css: Double): Float =
            (webTopPx + css * safeScale).toFloat()
                .coerceIn(webTopPx.toFloat(), webBottom.toFloat())
        var left = clampX(rect.left)
        var right = clampX(rect.right)
        var top = clampY(rect.top)
        var bottom = clampY(rect.bottom)
        if (right <= left) {
            right = (left + 1f).coerceAtMost(webRight.toFloat())
            left = (right - 1f).coerceAtLeast(webLeftPx.toFloat())
        }
        if (bottom <= top) {
            bottom = (top + 1f).coerceAtMost(webBottom.toFloat())
            top = (bottom - 1f).coerceAtLeast(webTopPx.toFloat())
        }
        return AppAnchorBounds(left, top, right, bottom)
    }

    /**
     * Catalogue validation: payload must name an installed app
     * (serialized key or package+serial) that is not hidden.
     */
    fun matchesCatalogue(
        payload: Payload,
        catalogueKeys: Set<String>,
        hidden: Set<String>,
    ): Boolean {
        val target = payload.targetKey()
        val known = if (target != null) {
            // Bare component only proves the personal copy; a
            // work serial must match its serialized key.
            target.serializedKey() in catalogueKeys ||
                (!target.isWorkProfile &&
                    target.componentName in catalogueKeys)
        } else {
            catalogueKeys.any { entry ->
                AppTargetKey.parse(entry)?.let { key ->
                    key.packageName == payload.packageName &&
                        key.userSerialNumber == payload.userSerial
                } == true
            }
        }
        if (!known) return false
        val probe = target ?: AppTargetKey.of(
            "${payload.packageName}/.Main", payload.userSerial,
        ) ?: return false
        return !probe.isHiddenBy(hidden)
    }
}

/**
 * P2.2-F3 (N5) gesture-sequence claim eliminating the HTML
 * app-menu vs native widget-edit long-press race. The JS
 * long-press fires at 350ms, native at ~400ms; bridge + UI-post
 * latency routinely exceeds the 50ms headroom, so the claim is
 * taken synchronously when the bridge message is handled,
 * before the popup work is posted: claim, native timer and
 * posted popup serialize on the UI queue, and the
 * supersede-dismiss path covers arrival after native fire.
 * Pure/atomics only: JVM-testable.
 */
internal class HtmlAppMenuGestureClaim {
    val activeTouchGestureSeq = AtomicLong(0L)
    val bridgeClaimedGestureSeq = AtomicLong(-1L)

    @Volatile
    var nativeLongPressGestureSeq: Long = -1L
        private set

    /** ACTION_DOWN: a new gesture supersedes any prior claim. */
    fun onTouchDown(): Long = activeTouchGestureSeq.incrementAndGet()

    fun activeGestureSeq(): Long = activeTouchGestureSeq.get()

    /**
     * On bridge-message handling, before the UI post: claim
     * the current gesture for a plausible openAppMenu call.
     */
    fun claimCurrentGesture(): Long {
        val gestureSeq = activeTouchGestureSeq.get()
        bridgeClaimedGestureSeq.set(gestureSeq)
        return gestureSeq
    }

    fun isClaimed(gestureSeq: Long): Boolean =
        bridgeClaimedGestureSeq.get() == gestureSeq

    /** Native long-press must not open widget-edit if claimed. */
    fun suppressNativeLongPress(gestureSeq: Long): Boolean =
        isClaimed(gestureSeq)

    fun recordNativeLongPress(gestureSeq: Long) {
        nativeLongPressGestureSeq = gestureSeq
    }

    fun nativeFiredFor(gestureSeq: Long): Boolean =
        nativeLongPressGestureSeq == gestureSeq

    /** Validation failed: release the claim, dismiss nothing. */
    fun clearClaimIf(gestureSeq: Long) {
        bridgeClaimedGestureSeq.compareAndSet(gestureSeq, -1L)
    }
}
