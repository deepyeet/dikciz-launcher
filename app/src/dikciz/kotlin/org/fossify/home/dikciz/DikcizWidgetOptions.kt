package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * Unified widget size/options (0.75.0): one shape for every
 * widget type, patched through `widgetManage` and reported by
 * `widgetGet`/`homeGet`.
 *
 * `size` is the grid span (`columnSpan`/`rowSpan`, either may
 * be omitted to keep the current span); resizing validates
 * against the grid and collisions exactly like `widgetResize`.
 * `options` is the icon-grid density: `columns` (2..8, null =
 * auto), `iconSizeDp` (24..96, null = auto) and `showLabels`
 * (boolean, null = default true). HTML widgets store options
 * merged into `state.options` so the widget script reads them
 * as `selfWidget.state.options`; native icon-grid widgets
 * (suggestions, appGroup, categories) persist flat `columns`/`iconSizeDp`/
 * `showLabels` keys omitted at their defaults, so old
 * configurations load unchanged and default widgets stay
 * byte-compatible. App tiles take `iconSizeDp`/`showLabels`
 * only (one tile has no columns). Provider and
 * Provider widgets have no icon grid: an `options`
 * patch is rejected naming the type, and their reported
 * options carry `supported: false` with null fields.
 */
internal data class DikcizWidgetOptions(
    val columns: Int? = null,
    val iconSizeDp: Int? = null,
    val showLabels: Boolean? = null,
)

/** A partial options patch: absent fields keep their value. */
internal data class DikcizWidgetOptionsPatch(
    val hasColumns: Boolean = false,
    val columns: Int? = null,
    val hasIconSizeDp: Boolean = false,
    val iconSizeDp: Int? = null,
    val hasShowLabels: Boolean = false,
    val showLabels: Boolean? = null,
)

/** A partial size patch: absent spans keep their value. */
internal data class DikcizWidgetSizePatch(
    val columnSpan: Int? = null,
    val rowSpan: Int? = null,
)

internal object DikcizWidgetOptionsCodec {
    const val SIZE_KEY = "size"
    const val OPTIONS_KEY = "options"
    const val COLUMNS_KEY = "columns"
    const val ICON_SIZE_DP_KEY = "iconSizeDp"
    const val SHOW_LABELS_KEY = "showLabels"
    const val SUPPORTED_KEY = "supported"
    const val MINIMUM_COLUMNS = 2
    const val MAXIMUM_COLUMNS = 8
    const val MINIMUM_ICON_SIZE_DP = 24
    const val MAXIMUM_ICON_SIZE_DP = 96

    private val OPTION_KEYS = setOf(COLUMNS_KEY, ICON_SIZE_DP_KEY, SHOW_LABELS_KEY)
    private val SIZE_KEYS = setOf("columnSpan", "rowSpan")

    /** Parses `request.options`, or null when the field is absent. */
    fun parseOptionsPatch(
        request: JSONObject,
        context: String,
    ): DikcizWidgetOptionsPatch? {
        if (!request.has(OPTIONS_KEY)) return null
        val options = request.opt(OPTIONS_KEY)
        if (options !is JSONObject) {
            throw HomeConfigException("$context.$OPTIONS_KEY must be an object")
        }
        requireOnlyKeys(options, OPTION_KEYS, "$context.$OPTIONS_KEY")
        if (options.length() == 0) {
            throw HomeConfigException(
                "$context.$OPTIONS_KEY must set at least one of " +
                    "$COLUMNS_KEY, $ICON_SIZE_DP_KEY, $SHOW_LABELS_KEY",
            )
        }
        return DikcizWidgetOptionsPatch(
            hasColumns = options.has(COLUMNS_KEY),
            columns = parseNullableInt(
                options, COLUMNS_KEY, "$context.$OPTIONS_KEY",
                MINIMUM_COLUMNS, MAXIMUM_COLUMNS,
            ),
            hasIconSizeDp = options.has(ICON_SIZE_DP_KEY),
            iconSizeDp = parseNullableInt(
                options, ICON_SIZE_DP_KEY, "$context.$OPTIONS_KEY",
                MINIMUM_ICON_SIZE_DP, MAXIMUM_ICON_SIZE_DP,
            ),
            hasShowLabels = options.has(SHOW_LABELS_KEY),
            showLabels = parseNullableBoolean(
                options, SHOW_LABELS_KEY, "$context.$OPTIONS_KEY",
            ),
        )
    }

    /** Parses `request.size`, or null when the field is absent. */
    fun parseSizePatch(
        request: JSONObject,
        context: String,
    ): DikcizWidgetSizePatch? {
        if (!request.has(SIZE_KEY)) return null
        val size = request.opt(SIZE_KEY)
        if (size !is JSONObject) {
            throw HomeConfigException("$context.$SIZE_KEY must be an object")
        }
        requireOnlyKeys(size, SIZE_KEYS, "$context.$SIZE_KEY")
        if (size.length() == 0) {
            throw HomeConfigException(
                "$context.$SIZE_KEY must set columnSpan and/or rowSpan",
            )
        }
        return DikcizWidgetSizePatch(
            columnSpan = parseSpan(
                size, "columnSpan", "$context.$SIZE_KEY",
                DikcizNativeGrid.MAXIMUM_COLUMNS,
            ),
            rowSpan = parseSpan(
                size, "rowSpan", "$context.$SIZE_KEY",
                DikcizNativeGrid.MAXIMUM_ROWS,
            ),
        )
    }

    /** The cell a size patch asks for, anchored where the widget sits. */
    fun resizedCell(
        current: DikcizGridRectangle,
        patch: DikcizWidgetSizePatch,
    ): DikcizGridRectangle = current.copy(
        columnSpan = patch.columnSpan ?: current.columnSpan,
        rowSpan = patch.rowSpan ?: current.rowSpan,
    )

    /**
     * Applies an options patch to [widget]. Provider widgets
     * (and `columns` on a single app
     * tile) reject with a message naming the type.
     */
    fun applyOptions(
        widget: HomeWidget,
        patch: DikcizWidgetOptionsPatch,
    ): HomeWidget {
        return when (widget) {
            is HtmlHomeWidget -> widget.copy(
                state = mergedHtmlState(widget.state, patch),
            )
            is SuggestionsHomeWidget -> widget.copy(
                columns = if (patch.hasColumns) patch.columns else widget.columns,
                iconSizeDp = if (patch.hasIconSizeDp) {
                    patch.iconSizeDp
                } else {
                    widget.iconSizeDp
                },
                showLabels = if (patch.hasShowLabels) {
                    patch.showLabels ?: true
                } else {
                    widget.showLabels
                },
            )
            is CategoriesHomeWidget -> widget.copy(
                columns = if (patch.hasColumns) patch.columns else widget.columns,
                iconSizeDp = if (patch.hasIconSizeDp) {
                    patch.iconSizeDp
                } else {
                    widget.iconSizeDp
                },
                showLabels = if (patch.hasShowLabels) {
                    patch.showLabels ?: true
                } else {
                    widget.showLabels
                },
            )
            is AppGroupHomeWidget -> widget.copy(
                columns = if (patch.hasColumns) patch.columns else widget.columns,
                iconSizeDp = if (patch.hasIconSizeDp) {
                    patch.iconSizeDp
                } else {
                    widget.iconSizeDp
                },
                showLabels = if (patch.hasShowLabels) {
                    patch.showLabels ?: true
                } else {
                    widget.showLabels
                },
            )
            is AppHomeWidget -> {
                if (patch.hasColumns) {
                    throw HomeConfigException(
                        "options.columns is not valid for app widgets " +
                            "(a single tile has no columns)",
                    )
                }
                widget.copy(
                    iconSizeDp = if (patch.hasIconSizeDp) {
                        patch.iconSizeDp
                    } else {
                        widget.iconSizeDp
                    },
                    showLabels = if (patch.hasShowLabels) {
                        patch.showLabels ?: true
                    } else {
                        widget.showLabels
                    },
                )
            }
            is ProviderHomeWidget ->
                throw HomeConfigException(
                    "options is not valid for ${widget.typeReferenceValue()} " +
                        "widgets (no icon grid to size)",
                )
            is QuarantinedHomeWidget ->
                throw HomeConfigException(
                    "item_quarantined: options is not valid for quarantined widgets",
                )
        }
    }

    /** Current options for reporting; null fields mean auto/default. */
    fun optionsOf(widget: HomeWidget): DikcizWidgetOptions {
        return when (widget) {
            is HtmlHomeWidget -> htmlStateOptions(widget.state)
            is SuggestionsHomeWidget -> DikcizWidgetOptions(
                columns = widget.columns,
                iconSizeDp = widget.iconSizeDp,
                showLabels = widget.showLabels,
            )
            is CategoriesHomeWidget -> DikcizWidgetOptions(
                columns = widget.columns,
                iconSizeDp = widget.iconSizeDp,
                showLabels = widget.showLabels,
            )
            is AppGroupHomeWidget -> DikcizWidgetOptions(
                columns = widget.columns,
                iconSizeDp = widget.iconSizeDp,
                showLabels = widget.showLabels,
            )
            is AppHomeWidget -> DikcizWidgetOptions(
                iconSizeDp = widget.iconSizeDp,
                showLabels = widget.showLabels,
            )
            is ProviderHomeWidget ->
                DikcizWidgetOptions()
            is QuarantinedHomeWidget ->
                DikcizWidgetOptions()
        }
    }

    fun optionsSupported(widget: HomeWidget): Boolean =
        widget !is ProviderHomeWidget && widget !is QuarantinedHomeWidget

    /** The unified `size` document: the widget's grid span. */
    fun sizeDocument(widget: HomeWidget): JSONObject = JSONObject()
        .put("columnSpan", widget.cell.columnSpan)
        .put("rowSpan", widget.cell.rowSpan)

    /** The unified `options` document, same shape for every type. */
    fun optionsDocument(widget: HomeWidget): JSONObject {
        val options = optionsOf(widget)
        return JSONObject()
            .put(COLUMNS_KEY, options.columns ?: JSONObject.NULL)
            .put(ICON_SIZE_DP_KEY, options.iconSizeDp ?: JSONObject.NULL)
            .put(SHOW_LABELS_KEY, options.showLabels ?: JSONObject.NULL)
            .put(SUPPORTED_KEY, optionsSupported(widget))
    }

    /**
     * Sanitized options from an HTML widget's `state.options`.
     * State is owner/widget JSON, so out-of-range or mistyped
     * values report as auto instead of failing the read; the
     * widget script applies the same sanitizing.
     */
    fun htmlStateOptions(state: JSONObject): DikcizWidgetOptions {
        val options = state.opt(OPTIONS_KEY) as? JSONObject
            ?: return DikcizWidgetOptions()
        return DikcizWidgetOptions(
            columns = sanitizedInt(
                options.opt(COLUMNS_KEY), MINIMUM_COLUMNS, MAXIMUM_COLUMNS,
            ),
            iconSizeDp = sanitizedInt(
                options.opt(ICON_SIZE_DP_KEY),
                MINIMUM_ICON_SIZE_DP, MAXIMUM_ICON_SIZE_DP,
            ),
            showLabels = options.opt(SHOW_LABELS_KEY) as? Boolean,
        )
    }

    /**
     * Merges a patch into `state.options`, preserving every
     * other state key (and unknown option keys the widget
     * itself may keep there). Null clears a field back to
     * auto; an emptied options object is removed.
     */
    fun mergedHtmlState(
        state: JSONObject,
        patch: DikcizWidgetOptionsPatch,
    ): JSONObject {
        val merged = JSONObject(state.toString())
        val options = merged.opt(OPTIONS_KEY) as? JSONObject ?: JSONObject()
        if (patch.hasColumns) {
            if (patch.columns == null) {
                options.remove(COLUMNS_KEY)
            } else {
                options.put(COLUMNS_KEY, patch.columns)
            }
        }
        if (patch.hasIconSizeDp) {
            if (patch.iconSizeDp == null) {
                options.remove(ICON_SIZE_DP_KEY)
            } else {
                options.put(ICON_SIZE_DP_KEY, patch.iconSizeDp)
            }
        }
        if (patch.hasShowLabels) {
            if (patch.showLabels == null) {
                options.remove(SHOW_LABELS_KEY)
            } else {
                options.put(SHOW_LABELS_KEY, patch.showLabels)
            }
        }
        if (options.length() == 0) {
            merged.remove(OPTIONS_KEY)
        } else {
            merged.put(OPTIONS_KEY, options)
        }
        return merged
    }

    // Persisted native fields: flat keys on the widget object,
    // omitted at defaults (columns/iconSizeDp null, labels on).

    fun parsePersistedColumns(json: JSONObject, context: String): Int? =
        parseNullableInt(json, COLUMNS_KEY, context, MINIMUM_COLUMNS, MAXIMUM_COLUMNS)

    fun parsePersistedIconSizeDp(json: JSONObject, context: String): Int? =
        parseNullableInt(
            json, ICON_SIZE_DP_KEY, context,
            MINIMUM_ICON_SIZE_DP, MAXIMUM_ICON_SIZE_DP,
        )

    fun parsePersistedShowLabels(json: JSONObject, context: String): Boolean {
        if (!json.has(SHOW_LABELS_KEY)) return true
        val value = json.opt(SHOW_LABELS_KEY)
        if (value !is Boolean) {
            throw HomeConfigException("$context.$SHOW_LABELS_KEY must be a boolean")
        }
        return value
    }

    fun writePersisted(
        json: JSONObject,
        columns: Int?,
        iconSizeDp: Int?,
        showLabels: Boolean,
    ) {
        columns?.let { json.put(COLUMNS_KEY, it) }
        iconSizeDp?.let { json.put(ICON_SIZE_DP_KEY, it) }
        if (!showLabels) json.put(SHOW_LABELS_KEY, false)
    }

    fun validatePersisted(
        columns: Int?,
        iconSizeDp: Int?,
        context: String,
    ) {
        if (columns != null && columns !in MINIMUM_COLUMNS..MAXIMUM_COLUMNS) {
            throw HomeConfigException(
                "$context.$COLUMNS_KEY must be $MINIMUM_COLUMNS through $MAXIMUM_COLUMNS",
            )
        }
        if (iconSizeDp != null &&
            iconSizeDp !in MINIMUM_ICON_SIZE_DP..MAXIMUM_ICON_SIZE_DP
        ) {
            throw HomeConfigException(
                "$context.$ICON_SIZE_DP_KEY must be " +
                    "$MINIMUM_ICON_SIZE_DP through $MAXIMUM_ICON_SIZE_DP",
            )
        }
    }

    private fun requireOnlyKeys(
        json: JSONObject,
        allowed: Set<String>,
        context: String,
    ) {
        val iterator = json.keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (key !in allowed) {
                throw HomeConfigException("$context has an unknown key: $key")
            }
        }
    }

    private fun parseNullableInt(
        json: JSONObject,
        key: String,
        context: String,
        minimum: Int,
        maximum: Int,
    ): Int? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.opt(key)
        if (value !is Number || value.toLong().toDouble() != value.toDouble()) {
            throw HomeConfigException(
                "$context.$key must be an integer $minimum through $maximum, or null",
            )
        }
        val parsed = value.toLong()
        if (parsed !in minimum.toLong()..maximum.toLong()) {
            throw HomeConfigException(
                "$context.$key must be $minimum through $maximum, or null",
            )
        }
        return parsed.toInt()
    }

    private fun parseNullableBoolean(
        json: JSONObject,
        key: String,
        context: String,
    ): Boolean? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.opt(key)
        if (value !is Boolean) {
            throw HomeConfigException("$context.$key must be a boolean or null")
        }
        return value
    }

    private fun parseSpan(
        json: JSONObject,
        key: String,
        context: String,
        maximum: Int,
    ): Int? {
        if (!json.has(key)) return null
        val value = json.opt(key)
        if (value !is Number || value.toLong().toDouble() != value.toDouble() ||
            value.toLong() !in DikcizGridRectangle.MINIMUM_SPAN.toLong()..maximum.toLong()
        ) {
            throw HomeConfigException(
                "$context.$key must be an integer " +
                    "${DikcizGridRectangle.MINIMUM_SPAN} through $maximum",
            )
        }
        return value.toInt()
    }

    private fun sanitizedInt(value: Any?, minimum: Int, maximum: Int): Int? {
        if (value !is Number || value.toLong().toDouble() != value.toDouble()) {
            return null
        }
        return value.toInt().takeIf { it in minimum..maximum }
    }
}
