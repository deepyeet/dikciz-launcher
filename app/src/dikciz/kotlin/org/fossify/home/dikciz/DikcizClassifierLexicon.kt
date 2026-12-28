package org.fossify.home.dikciz

import java.util.Locale

/**
 * Encryption vocabulary for the category classifier
 * (D29-2). An app whose name says encryption is never
 * suggested for Finance by the keyword model, a soft
 * manifest capability or similarity to existing
 * categories; only the audited popular-app table may
 * still say Finance for such a package, and an explicit
 * manifest role or Android category still beats this
 * rule (no role or category maps to Finance, which the
 * guard test pins).
 *
 * Matching is whole-token or prefix over the label and
 * the package name, on raw lower-cased segments as well
 * as classifier tokens, because tokenisation splits
 * `2fa` into `2` and `fa`. Ambiguous words are excluded
 * on purpose: `crypto`, `wallet`, `key`, `token`,
 * `coin`, `vault` and `otp` (OTP Bank is a bank) say
 * nothing sure.
 *
 * Package-name spoofing is accepted and documented: the
 * popular table is keyed by package name with no
 * certificate check, so a spoofed package could inherit
 * a Finance suggestion. The harm is a wrong folder; a
 * category is never a trust signal.
 */
internal object DikcizClassifierLexicon {

    private val PREFIXES = listOf(
        "pgp", "gpg", "openpgp", "gnupg", "encrypt", "decrypt",
    )
    private val WHOLE_TOKENS = setOf(
        "keyring", "openkeychain", "keychain", "kleopatra",
        "keepass", "yubikey", "authenticator", "totp", "2fa",
        "veracrypt", "cryptomator",
    )
    private val NON_SEGMENT = Regex("[^a-z0-9]+")
    private val CAMEL_BOUNDARY = Regex("([a-z])([A-Z])")

    fun matchesEncryption(
        label: String,
        packageName: String,
    ): Boolean {
        val segments = mutableSetOf<String>()
        segments += segmentsOf(label)
        packageName.split('.').forEach { part ->
            segments += segmentsOf(
                part.replace(CAMEL_BOUNDARY, "$1 $2"),
            )
            segments += part.lowercase(Locale.ROOT)
        }
        segments += DikcizClassifierTokens.tokens(label)
        segments += DikcizClassifierTokens.packageTokens(packageName)
        return segments.any { segment ->
            segment in WHOLE_TOKENS ||
                PREFIXES.any { segment.startsWith(it) }
        }
    }

    private fun segmentsOf(text: String): List<String> =
        text.lowercase(Locale.ROOT).split(NON_SEGMENT)
            .filter { it.isNotEmpty() }
}
