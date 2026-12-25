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
    fun isHiddenBy(hidden: Set<String>): Boolean {
        // N8d: canonicalize leading-zero serials in entries
        // (pkg#u010 -> pkg#u10, pkg#u00 -> pkg#u0) before matching.
        // Bare pkg still hides all profiles; pkg#u<serial> hides
        // only that profile (pkg#u0 = personal only, never widened
        // to bare).
        val canonical = hidden.mapTo(mutableSetOf()) {
            canonicalizeHiddenEntry(it)
        }
        return packageName in canonical ||
            componentName in canonical ||
            serializedKey() in canonical ||
            "$packageName#u$userSerialNumber" in canonical ||
            "$componentName#u$userSerialNumber" in canonical
    }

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

        /**
         * N6 fail-closed variant: an unresolved/negative actual
         * serial for a non-personal handle is null, never aliased
         * to the personal serial.
         */
        fun canonicalSerialOrNull(
            actualSerial: Long?,
            personalActualSerial: Long?,
        ): Long? {
            if (actualSerial == null ||
                actualSerial < PERSONAL_USER_SERIAL
            ) {
                return null
            }
            return if (actualSerial == personalActualSerial) {
                PERSONAL_USER_SERIAL
            } else {
                actualSerial
            }
        }

        /**
         * N8d: canonicalize a hidden-set entry's serial suffix.
         * Bare entries and malformed suffixes pass through
         * unchanged (never crash, never widen scope).
         */
        fun canonicalizeHiddenEntry(raw: String): String {
            val hashIndex = raw.lastIndexOf("#u")
            if (hashIndex < 0) return raw
            val serialPart = raw.substring(hashIndex + 2)
            if (serialPart.isEmpty() ||
                !serialPart.all { it.isDigit() }
            ) {
                return raw
            }
            val serial = serialPart.toLongOrNull() ?: return raw
            return raw.substring(0, hashIndex) + "#u" + serial
        }

        fun of(
            componentName: String,
            userSerialNumber: Long = PERSONAL_USER_SERIAL,
        ): AppTargetKey? {
            // N8c: a serialized key passed here would silently
            // flip profiles; callers holding one must parse().
            require(!componentName.contains("#u")) {
                "Pass bare componentName to AppTargetKey.of(); " +
                    "use AppTargetKey.parse() for serialized keys"
            }
            require(userSerialNumber >= PERSONAL_USER_SERIAL) {
                "userSerialNumber must be >= 0"
            }
            val parsed = parse(componentName) ?: return null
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

/** Package part of a frecency entry in any stored form. */
internal fun frecencyEntryPackage(entry: String): String =
    entry.substringBefore('#').substringBefore('/')

/**
 * PL-2.6: does a stored frecency entry apply to this
 * copy? Old bare-package (and bare-component) entries
 * apply to both copies; a serialized `#u<serial>` entry
 * applies only to that copy.
 */
internal fun frecencyEntryMatches(
    entry: String,
    target: AppTargetKey,
): Boolean = target.isHiddenBy(setOf(entry))

/**
 * Key a new frecency entry is stored under (PL-2.6
 * review): each copy names itself. The personal copy is
 * `pkg#u0`, never the bare package — a bare package is
 * the old form that applies to both copies, so writing
 * it for a personal hide/pin/demote would also hit the
 * work copy. Old bare entries still apply to both.
 */
internal fun frecencyKeyFor(target: AppTargetKey): String =
    if (target.isWorkProfile) {
        target.serializedKey()
    } else {
        "${target.packageName}#u${AppTargetKey.PERSONAL_USER_SERIAL}"
    }

/**
 * Pin/tray entry matching: a serialized key names one
 * copy, a bare component is the personal copy (its
 * serialized form), and only an old bare package entry
 * applies to both copies.
 */
internal fun pinEntryMatches(
    entry: String,
    target: AppTargetKey,
): Boolean =
    entry == target.serializedKey() ||
        entry == target.packageName ||
        entry == frecencyKeyFor(target)

/**
 * Membership (category/folder) matching: the stored
 * serialized key names one copy; a bare component is
 * the personal copy only, never the work copy.
 */
internal fun membershipEntryMatches(
    entry: String,
    target: AppTargetKey,
): Boolean = entry == target.serializedKey()

/**
 * Remove [target] from stored [entries] without
 * un-applying the other copies: an old entry that also
 * named another copy is rewritten to that copy's own
 * key ([keyFor]), so nothing appears unasked.
 */
internal fun entriesAfterRemoving(
    entries: List<String>,
    target: AppTargetKey,
    others: List<AppTargetKey>,
    matches: (String, AppTargetKey) -> Boolean,
    keyFor: (AppTargetKey) -> String,
): List<String> = entries.flatMap { entry ->
    if (!matches(entry, target)) {
        listOf(entry)
    } else {
        others.filter { matches(entry, it) }.map(keyFor)
    }
}.distinct()
