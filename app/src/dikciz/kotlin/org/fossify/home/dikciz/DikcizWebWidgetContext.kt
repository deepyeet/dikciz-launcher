package org.fossify.home.dikciz

import org.json.JSONObject

internal object DikcizWebWidgetContext {
    private const val SHARED_HOME = "/sdcard/${HomeConfigStore.CONFIGURATION_DIRECTORY_NAME}"

    /** Where widgets' storage paths point: the shared folder, or this install's private home. */
    @Volatile
    private var homeDirectory: String = SHARED_HOME

    fun attach(context: android.content.Context) {
        homeDirectory = if (DikcizInstallState.storagePlace(context) == DikcizStoragePlace.Private) {
            java.io.File(context.filesDir, DikcizInstallState.PRIVATE_HOME_DIRECTORY).path
        } else {
            SHARED_HOME
        }
    }

    fun selfWidget(
        configuration: HomeConfiguration,
        page: HomePage,
        widget: HtmlHomeWidget,
    ): JSONObject {
        // Isolation: a widget sees its own state/itemStates/storagePath;
        // every other widget is metadata only (id/title/cell/type), so
        // placed content cannot read another widget's persisted state.
        // Placed content never holds hidden authority: hidden
        // placed widgets redact title/memberCount here too.
        val hidden = configuration.frecency.hiddenPackages
        return widgetDocument(page, widget, hiddenPackages = hidden)
            .put(FIELD_PAGE, pageDocument(page, widget.id, hidden))
            .put(FIELD_PAGES, pageMap(configuration, widget.id, hidden))
    }

    /**
     * Page map for homeGet / widget context. [hiddenPackages] is
     * the set to redact for this caller (empty for hidden-authority
     * actors): placed hidden app/provider widgets lose their title
     * (custom titles included) and group memberCount counts only
     * visible members, so counts do not leak hidden membership.
     */
    fun pageMap(
        configuration: HomeConfiguration,
        selfWidgetId: String? = null,
        hiddenPackages: Set<String> = emptySet(),
    ): JSONObject {
        val pages = JSONObject()
        configuration.pages.forEach { page ->
            val document = pageDocument(page, selfWidgetId, hiddenPackages)
            pages.put(page.id, document)
            pages.put(pageAddress(page), JSONObject(document.toString()))
        }
        val homePage = configuration.pages.first { page -> page.id == configuration.homePageID }
        pages.put(
            HOME_PAGE_ALIAS,
            JSONObject(pageDocument(homePage, selfWidgetId, hiddenPackages).toString()),
        )
        return pages
    }

    /** Whether this placed widget names a hidden package. */
    fun widgetNamesHidden(widget: HomeWidget, hiddenPackages: Set<String>): Boolean =
        when (widget) {
            is AppHomeWidget ->
                dikcizPackageOfComponent(widget.component) in hiddenPackages
            is ProviderHomeWidget ->
                dikcizPackageOfComponent(widget.provider) in hiddenPackages
            else -> false
        }

    /**
     * Title a mutation result may echo for [widget]: null when the
     * widget names a hidden package and the caller lacks hidden
     * authority, matching widgetGet/homeGet redaction. A
     * widgetManage delete addressed only by widgetAddress must
     * not hand back the (possibly custom) title of a hidden
     * placed app/provider widget.
     */
    fun mutationTitleEcho(
        widget: HomeWidget,
        hiddenPackages: Set<String>,
        maySeeHidden: Boolean,
    ): String? =
        if (!maySeeHidden && widgetNamesHidden(widget, hiddenPackages)) {
            null
        } else {
            widget.title
        }

    /**
     * Provider component a providerManage result may echo: null
     * when the provider's package is hidden and the caller lacks
     * hidden authority. Reconfigure is addressed only by
     * widgetAddress, so echoing the component would name the
     * hidden package; add applies the same rule for uniformity.
     */
    fun providerComponentEcho(
        provider: String,
        hiddenPackages: Set<String>,
        maySeeHidden: Boolean,
    ): String? =
        if (!maySeeHidden &&
            dikcizPackageOfComponent(provider) in hiddenPackages
        ) {
            null
        } else {
            provider
        }

    /** Visible group members under a redaction set. */
    fun visibleGroupComponents(
        widget: AppGroupHomeWidget,
        hiddenPackages: Set<String>,
    ): List<String> = widget.components.filter { component ->
        dikcizPackageOfComponent(component) !in hiddenPackages
    }

    fun widgetDocument(
        page: HomePage,
        widget: HomeWidget,
        includeState: Boolean = true,
        hiddenPackages: Set<String> = emptySet(),
    ): JSONObject {
        if (widget is QuarantinedHomeWidget) {
            // P1.5 B10: redacted metadata only — no address, size,
            // options, raw path or technical detail rides homeGet /
            // widgetGet / snapshot for a quarantined widget.
            return JSONObject()
                .put(FIELD_ID, widget.id)
                .put(FIELD_TYPE, "quarantined")
                .put(FIELD_CELL, cellDocument(widget.cell))
                .put(FIELD_TITLE, "Unavailable widget")
                .put("headline", widget.plainHeadline)
        }
        val redactTitle = widgetNamesHidden(widget, hiddenPackages)
        return JSONObject()
            .put(FIELD_ADDRESS, page.widgetAddress(widget).persistedValue)
            .put(FIELD_ENABLED, widget.enabled)
            .put(FIELD_ID, widget.id)
            .put(FIELD_CELL, cellDocument(widget.cell))
            // Unified size/options (0.75.0): same shape for
            // every type in homeGet, widgetGet and patch
            // results; provider options are
            // null fields with supported=false.
            .put(
                DikcizWidgetOptionsCodec.SIZE_KEY,
                DikcizWidgetOptionsCodec.sizeDocument(widget),
            )
            .put(
                DikcizWidgetOptionsCodec.OPTIONS_KEY,
                DikcizWidgetOptionsCodec.optionsDocument(widget),
            )
            .put(FIELD_TITLE, if (redactTitle) JSONObject.NULL else widget.title)
            .put(FIELD_TYPE, widget.typeReferenceValue())
            .also { document ->
                when (widget) {
                    is HtmlHomeWidget -> if (includeState) {
                        document
                            .put(FIELD_STATE, JSONObject(widget.state.toString()))
                            .put(FIELD_ITEM_STATES, JSONObject(widget.itemStates.toString()))
                            .put(FIELD_STORAGE_PATH, "$homeDirectory/pages/${page.id}/widgets/${widget.id}")
                    } else {
                        document
                    }
                    is AppGroupHomeWidget -> document.put(
                        FIELD_MEMBER_COUNT,
                        visibleGroupComponents(widget, hiddenPackages).size,
                    )
                    is AppHomeWidget,
                    is ProviderHomeWidget,
                    is SuggestionsHomeWidget,
                    is CategoriesHomeWidget,
                    -> Unit
                    // Unreachable: quarantined returns above (B10).
                    is QuarantinedHomeWidget -> Unit
                }
            }
    }

    private fun pageDocument(
        page: HomePage,
        selfWidgetId: String? = null,
        hiddenPackages: Set<String> = emptySet(),
    ): JSONObject {
        val widgets = JSONObject()
        page.widgets.forEach { widget ->
            val document = widgetDocument(
                page, widget,
                includeState = selfWidgetId == null || widget.id == selfWidgetId,
                hiddenPackages = hiddenPackages,
            )
            widgets.put(widget.id, document)
            widgets.put(page.widgetAddress(widget).persistedValue, JSONObject(document.toString()))
        }
        return JSONObject()
            .put(FIELD_ADDRESS, pageAddress(page))
            .put(FIELD_ID, page.id)
            .put(FIELD_TITLE, page.title)
            .put(
                FIELD_POSITION,
                JSONObject()
                    .put(FIELD_HORIZONTAL, page.position.column + FIRST_PAGE_COORDINATE)
                    .put(FIELD_VERTICAL, page.position.row + FIRST_PAGE_COORDINATE),
            )
            .put(FIELD_WIDGETS, widgets)
    }

    private fun pageAddress(page: HomePage): String {
        return "${page.position.column + FIRST_PAGE_COORDINATE}H${page.position.row + FIRST_PAGE_COORDINATE}V"
    }

    /**
     * The widget's stable logical placement. Device pixels are render-time only and are
     * deliberately absent, so a widget author never persists a coordinate that rotation or
     * a different screen would invalidate.
     */
    private fun cellDocument(cell: DikcizGridRectangle): JSONObject {
        return JSONObject()
            .put(FIELD_COLUMN, cell.column)
            .put(FIELD_ROW, cell.row)
            .put(FIELD_COLUMN_SPAN, cell.columnSpan)
            .put(FIELD_ROW_SPAN, cell.rowSpan)
    }

    private const val FIELD_ADDRESS = "address"
    private const val FIELD_CELL = "cell"
    private const val FIELD_COLUMN = "column"
    private const val FIELD_COLUMN_SPAN = "columnSpan"
    private const val FIELD_ENABLED = "enabled"
    private const val FIELD_HORIZONTAL = "horizontal"
    private const val FIELD_ID = "id"
    private const val FIELD_PAGE = "page"
    private const val FIELD_PAGES = "pages"
    private const val FIELD_POSITION = "position"
    private const val FIELD_ROW = "row"
    private const val FIELD_ROW_SPAN = "rowSpan"
    private const val FIELD_STATE = "state"
    private const val FIELD_MEMBER_COUNT = "memberCount"
    private const val FIELD_ITEM_STATES = DikcizHtmlWidgetStateStore.ITEM_STATES_FIELD
    private const val FIELD_STORAGE_PATH = "storagePath"
    private const val FIELD_TITLE = "title"
    private const val FIELD_TYPE = "type"
    private const val FIELD_VERTICAL = "vertical"
    private const val FIELD_WIDGETS = "widgets"
    private const val FIRST_PAGE_COORDINATE = 1
    private const val HOME_PAGE_ALIAS = "home"
}
