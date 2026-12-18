package org.fossify.home.dikciz

/**
 * The one registry of fixed notification IDs. Android keys notifications by
 * (package, tag, id) and every Dikciz notification here uses a null tag, so
 * two foreground services sharing an ID silently replace each other's
 * ongoing notification (the control-plane keepalive shipped with the
 * microphone capture ID 7303). Every fixed ID is allocated here, services
 * reference the registry instead of literals, and a unit test pins the
 * values distinct. Dynamic notifications (script failures, posted
 * automation notifications, Wi-Fi reviews) hash into [dynamicId]'s reserved
 * range so they cannot land on a fixed ID either.
 */
internal object DikcizNotificationIds {
    const val AUTOMATION_SERVICE = 7302
    const val MICROPHONE_CAPTURE = 7303
    const val IMAGE_CAPTURE = 7306
    const val JOURNEY = 7310
    const val HEALTH_ACCESS = 7311
    const val CONNECTIONS = 7313
    const val SOS_WARNING = 7316
    const val CUSTOM_APP_SERVICE = 7330
    const val PACKAGE_UPDATE = 7402
    const val CONTROL_PLANE_KEEPALIVE = 7403
    const val KEEP_AWAKE = 7317
    const val POLICY_CONFIRMATION = 7318
    const val ASK_MUSE = 7319

    /** Permission-request notifications: base plus requirement ordinal. */
    const val PERMISSION_REQUEST_BASE = 7500
    const val PERMISSION_REQUEST_LIMIT = 7600

    private const val DYNAMIC_BASE = 200_000
    private const val DYNAMIC_SPAN = 100_000

    /** Every fixed ID, for the uniqueness test. */
    val FIXED: List<Int> = listOf(
        AUTOMATION_SERVICE,
        MICROPHONE_CAPTURE,
        IMAGE_CAPTURE,
        JOURNEY,
        HEALTH_ACCESS,
        CONNECTIONS,
        SOS_WARNING,
        CUSTOM_APP_SERVICE,
        PACKAGE_UPDATE,
        CONTROL_PLANE_KEEPALIVE,
        KEEP_AWAKE,
        POLICY_CONFIRMATION,
        ASK_MUSE,
    )

    /** Stable per-key ID inside the reserved dynamic range. */
    fun dynamicId(key: String): Int =
        DYNAMIC_BASE + (key.hashCode() and Int.MAX_VALUE) % DYNAMIC_SPAN
}
