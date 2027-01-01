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
 * replace, backups or token management.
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
         * Grants pairing must never hand out, in any choice
         * including Custom: full owner, shell, files,
         * whole-configuration replace/seed/reset, backups
         * and token management.
         */
        fun grantAllowed(grantId: String): Boolean {
            if (grantId == DikcizRemotePolicy.OWNER) return false
            if (grantId.startsWith("files.")) return false
            val command = grantId.removePrefix("command.")
            if (command == grantId) return true
            return !(
                command.startsWith("shell") ||
                    command.startsWith("file") ||
                    command.startsWith("backup") ||
                    command.startsWith("remoteTokens") ||
                    command.startsWith("configReplace") ||
                    command.startsWith("configSeed") ||
                    command.startsWith("configReset")
                )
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
