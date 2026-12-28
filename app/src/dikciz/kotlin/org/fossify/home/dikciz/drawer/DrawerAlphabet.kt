package org.fossify.home.dikciz.drawer

import java.text.CollationKey
import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import org.fossify.home.dikciz.DikcizLaunchableApp

/**
 * PL-4.2 locale-aware browse ordering and letter sectioning.
 *
 * - Sorts apps in locale collation order (primary strength, then full label,
 *   then profile serial, then component string for deterministic tie-breaking).
 * - Digits, symbols, punctuation and blank labels group under `#`.
 * - Diacritics fold into their base letter when the locale's primary
 *   collator treats them as equal (e.g. É -> E in English/French), while
 *   letters that collate separately at primary strength keep their own
 *   section (e.g. Å/Ä/Ö in Swedish, Ñ in Spanish).
 */
internal data class DrawerSection(
    val letter: String,
    val apps: List<DikcizLaunchableApp>,
)

internal object DrawerAlphabet {
    const val SYMBOLS_SECTION = "#"

    /**
     * DW-12 proof seam: how many times letter sections
     * (and their Collators) were built. A warm repeat
     * opening must not move this counter.
     */
    @Volatile
    internal var sectionsBuildCount: Int = 0
        private set
    private val COMBINING_MARKS = Regex("\\p{M}+")

    fun sectionLetter(
        label: String,
        locale: Locale = Locale.getDefault(),
        primaryCollator: Collator = primaryCollator(locale),
    ): String {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return SYMBOLS_SECTION
        val firstCodePoint = trimmed.codePointAt(0)
        if (!Character.isLetter(firstCodePoint)) {
            return SYMBOLS_SECTION
        }
        val raw = String(Character.toChars(firstCodePoint))
        val rawUpper = raw.uppercase(locale)
        val decomposed = Normalizer.normalize(rawUpper, Normalizer.Form.NFD)
        val stripped = COMBINING_MARKS.replace(decomposed, "")
        val base = stripped.ifEmpty { rawUpper }
        return if (primaryCollator.compare(base, rawUpper) == 0) {
            base
        } else {
            rawUpper
        }
    }

    fun buildSections(
        applications: List<DikcizLaunchableApp>,
        locale: Locale = Locale.getDefault(),
    ): List<DrawerSection> {
        if (applications.isEmpty()) return emptyList()
        sectionsBuildCount += 1
        val primary = primaryCollator(locale)
        val full = Collator.getInstance(locale).apply {
            strength = Collator.TERTIARY
        }
        data class KeyedApp(
            val app: DikcizLaunchableApp,
            val section: String,
            val isSymbol: Boolean,
            val primaryKey: CollationKey,
            val fullKey: CollationKey,
        )
        val keyed = applications.map { app ->
            val trimmed = app.label.trim()
            val section = sectionLetter(trimmed, locale, primary)
            KeyedApp(
                app = app,
                section = section,
                isSymbol = section == SYMBOLS_SECTION,
                primaryKey = primary.getCollationKey(trimmed),
                fullKey = full.getCollationKey(trimmed),
            )
        }
        val sorted = keyed.sortedWith(
            compareBy<KeyedApp> { !it.isSymbol }
                .thenBy { it.primaryKey }
                .thenBy { it.fullKey }
                .thenBy { it.app.userSerialNumber }
                .thenBy { it.app.componentString },
        )
        val sections = mutableListOf<DrawerSection>()
        var currentLetter: String? = null
        var currentList = mutableListOf<DikcizLaunchableApp>()
        for (entry in sorted) {
            if (entry.section != currentLetter) {
                if (currentLetter != null) {
                    sections += DrawerSection(currentLetter, currentList)
                }
                currentLetter = entry.section
                currentList = mutableListOf(entry.app)
            } else {
                currentList += entry.app
            }
        }
        if (currentLetter != null) {
            sections += DrawerSection(currentLetter, currentList)
        }
        return sections
    }

    private fun primaryCollator(locale: Locale): Collator =
        Collator.getInstance(locale).apply {
            strength = Collator.PRIMARY
            decomposition = Collator.CANONICAL_DECOMPOSITION
        }
}
