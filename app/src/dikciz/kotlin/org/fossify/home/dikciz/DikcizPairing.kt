package org.fossify.home.dikciz

import android.content.Context
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * C2 typed-code pairing. The client makes its own token
 * secret and shows a short code; the owner types the code
 * into the phone and chooses what the client may do and for
 * how long. The code is a fingerprint of the secret, not the
 * secret, so anyone may read it: it grants nothing without
 * the 256-bit secret, and there is no unauthenticated
 * pairing endpoint. The first ordinary authenticated login
 * with that secret claims the grants the owner chose.
 *
 * Code shape (shared with scripts/frecency-control.py and
 * pinned by tests/fixtures/pairing-vectors.json): 20
 * Crockford base32 characters. The first 19 carry the first
 * 95 bits of SHA-256("frecency-pair-v1\n" + token); the last
 * is the first 5 bits of SHA-256 over those 19 characters,
 * so a mistyped code is caught at once about 31 times in 32.
 * Input ignores case, spaces and hyphens.
 */
internal object FrecencyPairCode {
    const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val BODY_CHARACTERS = 19
    const val CODE_CHARACTERS = 20
    private const val PREFIX = "frecency-pair-v1\n"
    private val TOKEN_PATTERN =
        Regex("dkt1\\.([a-f0-9]{16})\\.([A-Za-z0-9_-]{43})")

    /** The grouped display code for a client-made token. */
    fun codeForToken(token: String): String? {
        if (!TOKEN_PATTERN.matches(token)) return null
        val body = bodyForToken(token)
        return grouped(body + checkCharacter(body))
    }

    /** The 19-character fingerprint body for a token. */
    fun bodyForToken(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((PREFIX + token).toByteArray(StandardCharsets.UTF_8))
        return encodeBits(digest, BODY_CHARACTERS)
    }

    fun checkCharacter(body: String): Char {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(body.toByteArray(StandardCharsets.US_ASCII))
        return ALPHABET[(digest[0].toInt() shr 3) and 0x1F]
    }

    /**
     * Normalised code, or null when the shape is wrong.
     * A wrong check character is a separate answer so the
     * screen can say "Check the code" at once.
     */
    fun normalize(input: String): String? {
        val cleaned = input.uppercase().filter {
            it != '-' && !it.isWhitespace()
        }
        if (cleaned.length != CODE_CHARACTERS) return null
        if (cleaned.any { it !in ALPHABET }) return null
        return cleaned
    }

    fun hasValidCheck(normalized: String): Boolean =
        normalized.length == CODE_CHARACTERS &&
            normalized[BODY_CHARACTERS] ==
            checkCharacter(normalized.substring(0, BODY_CHARACTERS))

    /** Constant-time body comparison for the claim check. */
    fun bodiesMatch(expectedBodyHash: ByteArray, token: String): Boolean {
        val actual = MessageDigest.getInstance("SHA-256").digest(
            bodyForToken(token).toByteArray(StandardCharsets.US_ASCII),
        )
        return MessageDigest.isEqual(expectedBodyHash, actual)
    }

    fun bodyHash(body: String): ByteArray =
        MessageDigest.getInstance("SHA-256")
            .digest(body.toByteArray(StandardCharsets.US_ASCII))

    private fun grouped(code: String): String =
        code.chunked(4).joinToString("-")

    private fun encodeBits(bytes: ByteArray, characters: Int): String {
        val out = StringBuilder(characters)
        var buffer = 0
        var bits = 0
        var index = 0
        while (out.length < characters) {
            buffer = (buffer shl 8) or (bytes[index].toInt() and 0xFF)
            index += 1
            bits += 8
            while (bits >= 5 && out.length < characters) {
                bits -= 5
                out.append(ALPHABET[(buffer shr bits) and 0x1F])
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        return out.toString()
    }
}

/**
 * What a paired client may do, chosen on the phone. These
 * are existing grant ids; full owner access is not offered,
 * and no choice includes shell, files, whole-configuration
 * replace/reset/undo, backups, token or policy management,
 * bridge run/send/open commands, control-plane
 * administration or the appearance theme file.
 */
internal const val PAIRING_DAY_MS = 24L * 60 * 60 * 1000

internal enum class DikcizPairingChoice(
    val grants: Set<String>,
    val defaultDurationMs: Long,
) {
    LOOK_ONLY(
        setOf(
            DikcizRemotePolicy.PERMISSION_LAUNCHER_READ_V6,
            DikcizRemotePolicy.PERMISSION_APPS_READ,
            DikcizRemotePolicy.PERMISSION_DEVICE_READ,
        ),
        30L * PAIRING_DAY_MS,
    ),
    ORGANISE_HOME(
        setOf(
            DikcizRemotePolicy.PERMISSION_LAUNCHER_EDIT_V7,
            DikcizRemotePolicy.PERMISSION_APPS_READ,
            // Explicit mode/drawer appearance grants: the
            // bundles no longer promise those scopes, so a
            // client that organises the home is granted them
            // by name.
            "command.appearanceGet.scope.mode",
            "command.appearanceSet.scope.mode",
            "command.appearanceGet.scope.drawer",
            "command.appearanceSet.scope.drawer",
        ),
        30L * PAIRING_DAY_MS,
    ),
    OPERATE_PHONE(
        setOf(
            DikcizRemotePolicy.PERMISSION_UI_READ,
            DikcizRemotePolicy.UI_CONTROL,
            DikcizRemotePolicy.PERMISSION_SCREEN_CAPTURE,
            DikcizRemotePolicy.PERMISSION_APPS_LAUNCH_V2,
            DikcizRemotePolicy.PERMISSION_NOTIFICATIONS_READ,
        ),
        PAIRING_DAY_MS,
    ),
    CUSTOM(emptySet(), PAIRING_DAY_MS),
    ;

    companion object {
        const val DAY_MS = PAIRING_DAY_MS

        /**
         * Registry families pairing must never hand out, in
         * any choice including Custom: backups, bridge
         * run/send/open commands (Termux, Tasker writes and
         * runs, share, intents, Muse open, role requests,
         * shortcut pinning, bridge administration), policy
         * management, privileged/shell commands, token
         * management and lifecycle, and data-surface
         * administration. Denial is by registry family and
         * semantic set, never by grant-id prefix: a prefix
         * list missed command.reset, command.undoApply,
         * command.termuxRun, the Tasker write/run commands,
         * command.tokenLifecycle, command.shareSend and
         * appearanceSet scope=themeFile.
         */
        val DENIED_FAMILIES = setOf(
            "backup",
            "bridgeRun",
            "dataSurface",
            "policy",
            "privilegedWrite",
            "tokens",
        )

        /**
         * Command types denied inside otherwise mixed
         * families: whole-configuration mutation (config
         * family; reads, diff, validate and undo preview
         * stay allowed) and control-plane administration
         * (settings, lifecycle, automation and keepalive
         * families; their reads stay allowed).
         */
        val DENIED_TYPES = setOf(
            "automationServiceSync",
            "configReplace",
            "configSeed",
            "controlKeepaliveSet",
            "controlPortsSet",
            "limitsSet",
            "listenerHeal",
            "reset",
            "tsnetSet",
            "undoApply",
        )

        /** File buckets denied inside the data families. */
        val DENIED_BUCKETS = setOf(
            "DATA_READ.files",
            "DATA_READ.filesIndex",
            "DATA_WRITE.files",
            "DATA_WRITE.filesIndex",
        )

        private fun deniedCell(cell: DikcizCommandCell): Boolean =
            cell.policyFamily in DENIED_FAMILIES ||
                cell.type in DENIED_TYPES ||
                cell.bucket in DENIED_BUCKETS ||
                cell.predicate["scope"] == "themeFile"

        /**
         * Grants pairing must never hand out. A command.*
         * grant is resolved through the capability
         * catalogue to its command type and selectors, then
         * every registry cell it covers is checked: the
         * grant is allowed only when it covers at least one
         * cell and no covered cell is denied. An
         * all-operations grant therefore fails when any
         * selector variant is denied (command.appearanceSet
         * covers scope=themeFile), while the scoped
         * command.appearanceSet.scope.mode stays allowed.
         * Unknown grants fail closed. Named bundles are
         * the curated choices and are allowed except full
         * owner and the files bundles; the ceiling above
         * governs the explicit command.* grants Custom can
         * pick one by one. Mode/drawer and themeFile
         * appearance are explicit-grant only, so no bundle
         * reaches them.
         */
        fun grantAllowed(grantId: String): Boolean {
            if (grantId == DikcizRemotePolicy.OWNER) return false
            if (grantId.startsWith("files.")) return false
            if (!grantId.startsWith("command.")) {
                return grantId in DikcizRemotePolicy.PERMISSION_IDS
            }
            val entry = DikcizRemoteCapabilities.entries
                .firstOrNull { it.id == grantId } ?: return false
            val covered = DikcizCommandRegistry.cells(entry.command)
                .filter { cell ->
                    cell.predicate.all { (field, value) ->
                        val selected = entry.selectors[field]
                        selected == null || selected == value
                    }
                }
            return covered.isNotEmpty() &&
                covered.none(::deniedCell)
        }

        fun grantsAllowed(grants: Set<String>): Boolean =
            grants.isNotEmpty() && grants.all(::grantAllowed)
    }
}

/** What the pairing screen should show right now. */
internal sealed interface DikcizPairingState {
    data object Idle : DikcizPairingState
    data class Waiting(
        val name: String,
        val claimExpiresAt: Long,
    ) : DikcizPairingState

    data class Connected(
        val name: String,
        val tokenId: String,
        val sourceAddress: String?,
        val connectedAt: Long,
    ) : DikcizPairingState {
        val idSuffix: String get() = tokenId.takeLast(4)
    }
}

/**
 * The pairing on/off switch (default on, owner can turn it
 * off). The value lives with the install state in private
 * preferences, never in configuration or a backup, so no
 * remote command or restore can turn pairing back on.
 * Unattached (pure JVM tests) means on, like Power mode;
 * the auth class takes an explicit seam for tests.
 */
internal object DikcizPairingSwitch {
    @Volatile
    private var application: Context? = null

    fun attach(context: Context) {
        application = context.applicationContext ?: context
    }

    fun isOn(context: Context): Boolean =
        DikcizInstallState.pairingOn(context)

    fun isOn(): Boolean = application?.let(::isOn) ?: true

    fun setOn(context: Context, on: Boolean): Boolean =
        DikcizInstallState.setPairingOn(context, on)
}
