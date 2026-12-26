package org.fossify.home.dikciz

import java.text.Normalizer
import java.util.Locale

/** A new widget ID from its title, free across healthy and quarantined pages and widgets (P1.5 RB5). */
internal fun dikcizNewWidgetID(title: String, configuration: HomeConfiguration): String? {
    val usedIDs = configuration.pages
        .flatMap(HomePage::widgets)
        .mapTo(mutableSetOf(), HomeWidget::id)
    usedIDs += configuration.pages.map { it.id.lowercase() }
    usedIDs += configuration.quarantinedIds()
    val usedLowercase = usedIDs.mapTo(mutableSetOf()) { it.lowercase() }
    val slug = slugifyWidgetTitle(title)
    for (suffix in FIRST_WIDGET_ID_SUFFIX..MAXIMUM_WIDGET_ID_SUFFIX) {
        val candidate = suffixedWidgetID(slug, suffix, configuration.limits.maxIdentifierCharacters)
            ?: return null
        if (candidate.lowercase() !in usedLowercase) return candidate
    }
    return null
}

private fun slugifyWidgetTitle(title: String): String =
    Normalizer.normalize(title, Normalizer.Form.NFKD)
        .replace(COMBINING_MARKS_PATTERN, "")
        .lowercase(Locale.ROOT)
        .replace(NON_WIDGET_ID_CHARACTER_PATTERN, WIDGET_ID_SEPARATOR)
        .trim(WIDGET_ID_SEPARATOR_CHARACTER)
        .ifEmpty { WIDGET_ID_FALLBACK_SLUG }

private fun suffixedWidgetID(slug: String, suffix: Int, maximumLength: Int): String? {
    val suffixText = "$WIDGET_ID_SEPARATOR$suffix"
    val maximumSlugLength = maximumLength - suffixText.length
    if (maximumSlugLength < MINIMUM_WIDGET_ID_SLUG_LENGTH) return null
    val prefix = slug.take(maximumSlugLength)
        .trimEnd(WIDGET_ID_SEPARATOR_CHARACTER)
        .ifEmpty { WIDGET_ID_FALLBACK_SLUG.take(maximumSlugLength) }
    return "$prefix$suffixText"
}

private val COMBINING_MARKS_PATTERN = Regex("\\p{M}+")
private val NON_WIDGET_ID_CHARACTER_PATTERN = Regex("[^a-z0-9]+")
private const val WIDGET_ID_SEPARATOR = "-"
private const val WIDGET_ID_SEPARATOR_CHARACTER = '-'
private const val WIDGET_ID_FALLBACK_SLUG = "widget"
private const val MINIMUM_WIDGET_ID_SLUG_LENGTH = 1
private const val FIRST_WIDGET_ID_SUFFIX = 1
private const val MAXIMUM_WIDGET_ID_SUFFIX = 1_000_000
