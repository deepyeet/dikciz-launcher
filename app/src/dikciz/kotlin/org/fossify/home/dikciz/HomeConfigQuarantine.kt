package org.fossify.home.dikciz

import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/**
 * P1.5 config quarantine model (spec v2.1 Decision 1).
 *
 * Quarantined data has exactly one in-memory home per tier:
 * placed widgets in [HomePage.widgets] as [QuarantinedHomeWidget],
 * unplaced widgets in [HomePage.quarantinedUnplacedWidgets],
 * pages in [HomeConfiguration.quarantinedPages], namespaces in
 * [HomeConfiguration.quarantinedNamespaces]. The report is a pure
 * derived view so `copy()` can never desynchronise it. The clean
 * expanded document never contains any of these; on-disk manifests
 * re-emit their references at [originalManifestIndex] so the raw
 * files survive unrelated saves byte-identically.
 */
internal enum class ConfigParseMode { STRICT, QUARANTINE }

internal enum class NamespaceParent { LAUNCHER, HOME }

internal data class QuarantinedSelectionState(
    val originalSelectedPageId: String?,
    val fallbackSelectedPageId: String?,
    val selectionExplicitlyChanged: Boolean = false,
    val originalHomePageId: String?,
    val fallbackHomePageId: String?,
    val homeExplicitlyChanged: Boolean = false,
)

internal data class QuarantinedHomeWidget(
    override val id: String,
    // Empty sentinel; UI resolves R.string.frecency_quarantined_widget_title
    // at render, MCP maps empty to "Unavailable widget" (RNB3). Never the
    // raw title: it may name a hidden app (B1).
    override val title: String = "",
    override val enabled: Boolean = true,
    override val cell: DikcizGridRectangle,
    override val style: DikcizStyle? = null,
    override val locked: Boolean = false,
    val originalManifestIndex: Int,
    val widgetTypeHint: String?,
    val preservedProviderAppWidgetId: Int?,
    val rawRelativePath: String,
    val rawStateRelativeDir: String?,
    val rawContentSha256: String,
    val errorCode: String,
    val plainHeadline: String,
    val technicalDetail: String,
) : HomeWidget

internal data class QuarantinedUnplacedWidget(
    val id: String,
    val originalManifestIndex: Int,
    val isDuplicateTwin: Boolean = false,
    val widgetTypeHint: String?,
    val preservedProviderAppWidgetId: Int?,
    val rawRelativePath: String,
    val rawStateRelativeDir: String?,
    val rawContentSha256: String,
    val errorCode: String,
    val plainHeadline: String,
    val technicalDetail: String,
)

internal data class QuarantinedPage(
    val pageId: String,
    val originalManifestIndex: Int,
    val isDuplicateTwin: Boolean = false,
    val rawRelativeDir: String,
    val rawContentSha256: String,
    val errorCode: String,
    val plainHeadline: String,
    val technicalDetail: String,
)

internal data class QuarantinedNamespace(
    val parentScope: NamespaceParent,
    val key: String,
    val rawJsonText: String,
    val rawContentSha256: String,
    val fallbackValue: Any?,
    val errorCode: String,
    val plainHeadline: String,
    val technicalDetail: String,
)

/** One quarantined item, flattened for banner/MCP/diagnostics. */
internal data class QuarantineItem(
    val kind: String,
    val id: String,
    val pageId: String?,
    val rawRelativePath: String?,
    val rawContentSha256: String,
    val errorCode: String,
    val plainHeadline: String,
    val technicalDetail: String,
)

internal data class ConfigQuarantineReport(
    val items: List<QuarantineItem>,
) {
    val isEmpty: Boolean get() = items.isEmpty()
    val count: Int get() = items.size
}

/** Pure derived view; zero duplicate storage (B1). */
internal val HomeConfiguration.quarantineReport: ConfigQuarantineReport
    get() {
        val items = mutableListOf<QuarantineItem>()
        pages.forEach { page ->
            page.widgets.filterIsInstance<QuarantinedHomeWidget>().forEach { widget ->
                items += QuarantineItem(
                    kind = "widget",
                    id = widget.id,
                    pageId = page.id,
                    rawRelativePath = widget.rawRelativePath,
                    rawContentSha256 = widget.rawContentSha256,
                    errorCode = widget.errorCode,
                    plainHeadline = widget.plainHeadline,
                    technicalDetail = widget.technicalDetail,
                )
            }
            page.quarantinedUnplacedWidgets.forEach { widget ->
                items += QuarantineItem(
                    kind = "unplacedWidget",
                    id = widget.id,
                    pageId = page.id,
                    rawRelativePath = widget.rawRelativePath,
                    rawContentSha256 = widget.rawContentSha256,
                    errorCode = widget.errorCode,
                    plainHeadline = widget.plainHeadline,
                    technicalDetail = widget.technicalDetail,
                )
            }
        }
        quarantinedPages.forEach { page ->
            items += QuarantineItem(
                kind = "page",
                id = page.pageId,
                pageId = null,
                rawRelativePath = page.rawRelativeDir,
                rawContentSha256 = page.rawContentSha256,
                errorCode = page.errorCode,
                plainHeadline = page.plainHeadline,
                technicalDetail = page.technicalDetail,
            )
        }
        quarantinedNamespaces.forEach { namespace ->
            items += QuarantineItem(
                kind = "namespace",
                id = namespace.key,
                pageId = null,
                rawRelativePath = null,
                rawContentSha256 = namespace.rawContentSha256,
                errorCode = namespace.errorCode,
                plainHeadline = namespace.plainHeadline,
                technicalDetail = namespace.technicalDetail,
            )
        }
        return ConfigQuarantineReport(items)
    }

/**
 * Sibling of the clean structuralRevision (B7): "" when clean, else
 * SHA-256 over sorted (kind, id, rawRelativePath, rawContentSha256,
 * errorCode). Relative paths only; a state-only external heal flips
 * it because rawContentSha256 covers the state dir (RNB2).
 */
internal fun HomeConfiguration.quarantineDigest(): String {
    val report = quarantineReport
    if (report.isEmpty) return ""
    val canonical = report.items
        .sortedWith(compareBy({ it.kind }, { it.id }, { it.rawRelativePath.orEmpty() }))
        .joinToString("\n") { item ->
            listOf(
                item.kind,
                item.id,
                item.rawRelativePath.orEmpty(),
                item.rawContentSha256,
                item.errorCode,
            ).joinToString("\u0000")
        }
    return DikcizCanonicalJson.sha256Hex(
        canonical.toByteArray(StandardCharsets.UTF_8),
    )
}

/** Every quarantined page/widget id, canonicalised for collision checks (RB5). */
internal fun HomeConfiguration.quarantinedIds(): Set<String> {
    val ids = mutableSetOf<String>()
    quarantinedPages.forEach { ids += it.pageId.lowercase() }
    pages.forEach { page ->
        page.widgets.filterIsInstance<QuarantinedHomeWidget>()
            .forEach { ids += it.id.lowercase() }
        page.quarantinedUnplacedWidgets.forEach { ids += it.id.lowercase() }
    }
    return ids
}

/** Banner shows while quarantined and not dismissed for this digest. */
internal fun quarantineBannerVisible(
    digest: String,
    dismissedDigest: String?,
): Boolean = digest.isNotEmpty() && digest != dismissedDigest

/** Semantic IDs for quarantine UI (spec T4), pure for tests. */
internal object QuarantineSemanticIds {
    const val BANNER = "quarantine:banner"
    const val BANNER_DETAILS = "quarantine:banner:details"
    const val BANNER_DISMISS = "quarantine:banner:dismiss"
    fun widgetDetails(id: String) = "quarantine:widget:$id:details"
    fun widgetRemove(id: String) = "quarantine:widget:$id:remove"
    fun pageRemove(id: String) = "quarantine:page:$id:remove"
    fun unplacedRemove(id: String) = "quarantine:unplaced:$id:remove"
    fun namespaceReset(key: String) = "quarantine:namespace:$key:reset"
}

/** Empty-sentinel title resolves from strings at render (RNB3). */
internal fun quarantinedWidgetDisplayTitle(
    widget: QuarantinedHomeWidget,
    resolvedTitle: String,
): String = widget.title.ifEmpty { resolvedTitle }

internal fun HomeConfiguration.preservedProviderAppWidgetIds(): Set<Int> {
    val ids = mutableSetOf<Int>()
    pages.forEach { page ->
        page.widgets.filterIsInstance<QuarantinedHomeWidget>()
            .mapNotNull { it.preservedProviderAppWidgetId }
            .forEach(ids::add)
        page.quarantinedUnplacedWidgets
            .mapNotNull { it.preservedProviderAppWidgetId }
            .forEach(ids::add)
    }
    return ids
}

internal object HomeConfigQuarantine {
    const val MAXIMUM_TECHNICAL_DETAIL_CHARACTERS = 512

    /**
     * Bounded, redacted technical detail (NB4): relative paths only,
     * no raw JSON, at most 512 characters. Absolute paths are
     * stripped to their last two segments defensively.
     */
    fun technicalDetail(raw: String?): String {
        val text = raw.orEmpty()
            .replace(Regex("(?:^|(?<=\\s))/(?:[^/\\s]+/)+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return text.take(MAXIMUM_TECHNICAL_DETAIL_CHARACTERS)
    }

    /**
     * Deterministic originalManifestIndex merge (RB6): start from
     * the current healthy ids in order, sort quarantined entries
     * stably by (originalManifestIndex ASC, id ASC), insert each at
     * its index clamped to the result size. A duplicate id is
     * inserted only for a duplicate twin (the healthy twin's entry
     * is already present and both manifest entries must survive).
     */
    fun mergeManifestIds(
        healthyIds: List<String>,
        quarantined: List<Triple<String, Int, Boolean>>,
    ): List<String> {
        val result = healthyIds.toMutableList()
        val sorted = quarantined.sortedWith(
            compareBy({ it.second }, { it.first }),
        )
        sorted.forEach { (id, index, isDuplicateTwin) ->
            if (!isDuplicateTwin &&
                result.any { it.equals(id, ignoreCase = true) }
            ) {
                return@forEach
            }
            result.add(index.coerceIn(0, result.size), id)
        }
        return result
    }

    /**
     * configGet payload (T3 pure helper): clean expanded document
     * plus sibling quarantineDigest and quarantined[] with relative
     * paths. Never rawJsonText/technicalDetail. The clean document
     * round-trips through configReplace unchanged.
     */
    fun buildConfigGetPayload(
        configuration: HomeConfiguration,
        cleanDocument: JSONObject,
    ): JSONObject {
        val quarantined = JSONArray()
        configuration.quarantineReport.items.forEach { item ->
            quarantined.put(
                JSONObject()
                    .put("kind", item.kind)
                    .put("id", item.id)
                    .apply {
                        item.pageId?.let { put("pageId", it) }
                        item.rawRelativePath?.let { put("path", it) }
                    }
                    .put("errorCode", item.errorCode)
                    .put("headline", item.plainHeadline),
            )
        }
        return JSONObject()
            .put("configuration", JSONObject(cleanDocument.toString()))
            .put("quarantineDigest", configuration.quarantineDigest())
            .put("quarantined", quarantined)
    }

    /**
     * Snapshot-grant summary (homeGet/widgetGet/UI): no filesystem
     * path, no technical detail, redacted title.
     */
    fun toMcpSummary(configuration: HomeConfiguration): JSONArray {
        val summary = JSONArray()
        configuration.quarantineReport.items.forEach { item ->
            summary.put(
                JSONObject()
                    .put("kind", item.kind)
                    .put("id", item.id)
                    .put("type", "quarantined")
                    .put("title", "Unavailable widget")
                    .apply { item.pageId?.let { put("pageId", it) } }
                    .put("errorCode", item.errorCode)
                    .put("headline", item.plainHeadline),
            )
        }
        return summary
    }
}
