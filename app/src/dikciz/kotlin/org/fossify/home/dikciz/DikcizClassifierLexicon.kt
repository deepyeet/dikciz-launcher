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
    private val NON_SEGMENT = Regex("[^A-Za-z0-9]+")
    private val CAMEL_BOUNDARY = Regex("([a-z])([A-Z])")
    private val DIGIT_BOUNDARY =
        Regex("([0-9])([a-zA-Z])|([a-zA-Z])([0-9])")

    fun matchesEncryption(
        label: String,
        packageName: String,
    ): Boolean {
        val segments = mutableSetOf<String>()
        label.split(NON_SEGMENT).forEach { word ->
            segments += segmentsOfWord(word)
        }
        packageName.split('.').forEach { part ->
            segments += part.lowercase(Locale.ROOT)
            part.split(NON_SEGMENT).forEach { word ->
                segments += segmentsOfWord(word)
            }
        }
        segments += DikcizClassifierTokens.tokens(label)
        segments += DikcizClassifierTokens.packageTokens(packageName)
        return segments.any { segment ->
            segment in WHOLE_TOKENS ||
                PREFIXES.any { segment.startsWith(it) }
        }
    }

    /**
     * One glued word as the segments it can hide: the raw
     * word, its camel-case parts (EasyPGP,
     * BankAuthenticator), adjacent camel parts rejoined
     * (MyKeePass hides keepass across a boundary), and
     * digit-boundary parts (authenticator2). Mirrored for
     * package names in scripts/check-category-model.py.
     */
    private fun segmentsOfWord(word: String): Set<String> {
        if (word.isEmpty()) return emptySet()
        val parts = word.replace(CAMEL_BOUNDARY, "$1 $2")
            .split(" ").filter { it.isNotEmpty() }
        val segments = mutableSetOf(word.lowercase(Locale.ROOT))
        for (index in parts.indices) {
            var joined = ""
            for (next in index until parts.size) {
                joined += parts[next].lowercase(Locale.ROOT)
                // Longer than the longest whole token
                // (authenticator) a join can match nothing
                // its first part does not already match.
                if (joined.length > 13) break
                segments += joined
            }
        }
        segments += segments.flatMap { segment ->
            segment.replace(DIGIT_BOUNDARY, "$1$3 $2$4")
                .split(" ")
        }
        return segments.filter { it.isNotEmpty() }.toSet()
    }
}
