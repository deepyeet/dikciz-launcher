package org.fossify.home.dikciz

/**
 * P2.2 work-profile app identity (OD-M10 default YES).
 *
 * Personal-profile apps serialize as the bare `pkg/cls` component string
 * that existing configs, backups, frecency pins/demotions/hidden sets and
 * MCP commands already carry — byte-identical, zero migration. Only a
 * non-personal profile appends `#u<userSerialNumber>`.
 *
 * Pure Kotlin: no Android types, so every rule here is JVM-testable.
 * The Android side maps a real `UserHandle` serial to
 * [PERSONAL_USER_SERIAL] for the primary profile via [canonicalSerial]
 * before constructing a key, so the on-disk form never depends on what
 * serial Android assigned the owner profile.
 */
internal data class AppTargetKey(
    /** Flattened component, `pkg/cls` (class may be relative `.Main`). */
    val componentName: String,
    val packageName: String,
    val userSerialNumber: Long = PERSONAL_USER_SERIAL,
) {
    val isWorkProfile: Boolean
        get() = userSerialNumber != PERSONAL_USER_SERIAL

    /** Bare for personal, `pkg/cls#u<serial>` for any other profile. */
    fun serializedKey(): String =
        if (!isWorkProfile) componentName else "$componentName#u$userSerialNumber"

    /**
     * Hidden-set matching (E6 escalation default): hiding a bare package
     * hides it in every profile; hiding `pkg#u<serial>` hides only that
     * profile's copy. [hidden] entries may be bare packages, bare
     * components, or serialized keys.
     */
    fun isHiddenBy(hidden: Set<String>): Boolean =
        packageName in hidden ||
            componentName in hidden ||
            serializedKey() in hidden ||
            "$packageName#u$userSerialNumber" in hidden

    companion object {
        const val PERSONAL_USER_SERIAL: Long = 0L

        private val PACKAGE_PATTERN =
            Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*$")
        private val CLASS_PATTERN =
            Regex("^\\.?[A-Za-z][A-Za-z0-9_$]*(\\.[A-Za-z0-9_$]+)*$")

        /**
         * Map a real Android serial to the canonical stored serial:
         * the primary profile is always [PERSONAL_USER_SERIAL].
         */
        fun canonicalSerial(
            actualSerial: Long,
            personalActualSerial: Long,
        ): Long =
            if (actualSerial == personalActualSerial) {
                PERSONAL_USER_SERIAL
            } else {
                actualSerial
            }

        fun of(
            componentName: String,
            userSerialNumber: Long = PERSONAL_USER_SERIAL,
        ): AppTargetKey? {
            val parsed = parse(componentName) ?: return null
            if (userSerialNumber < PERSONAL_USER_SERIAL) return null
            return parsed.copy(userSerialNumber = userSerialNumber)
        }

        /**
         * Parse `pkg/cls` (personal) or `pkg/cls#u<serial>` (work).
         * Returns null for anything malformed — callers treat that as
         * "unknown target", never as a crash or a guessed package.
         */
        fun parse(raw: String): AppTargetKey? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_KEY_LENGTH) {
                return null
            }
            val hashIndex = trimmed.lastIndexOf("#u")
            val componentPart: String
            val serial: Long
            if (hashIndex >= 0) {
                val serialPart = trimmed.substring(hashIndex + 2)
                if (serialPart.isEmpty() ||
                    !serialPart.all { it.isDigit() }
                ) {
                    return null
                }
                serial = serialPart.toLongOrNull() ?: return null
                if (serial <= PERSONAL_USER_SERIAL) return null
                componentPart = trimmed.substring(0, hashIndex)
            } else {
                if ('#' in trimmed) return null
                componentPart = trimmed
                serial = PERSONAL_USER_SERIAL
            }
            val slash = componentPart.indexOf('/')
            if (slash <= 0 || slash != componentPart.lastIndexOf('/')) {
                return null
            }
            val packageName = componentPart.substring(0, slash)
            val className = componentPart.substring(slash + 1)
            if (!PACKAGE_PATTERN.matches(packageName) ||
                !CLASS_PATTERN.matches(className)
            ) {
                return null
            }
            return AppTargetKey(componentPart, packageName, serial)
        }

        private const val MAX_KEY_LENGTH = 512
    }
}
