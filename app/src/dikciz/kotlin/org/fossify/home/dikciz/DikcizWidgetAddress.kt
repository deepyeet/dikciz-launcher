package org.fossify.home.dikciz

internal data class DikcizWidgetAddress(
    val horizontalPage: Int,
    val verticalPage: Int,
    val widgetID: String,
) {
    val persistedValue: String = "${horizontalPage}H${verticalPage}V-${widgetID}"

    companion object {
        fun parse(value: String): DikcizWidgetAddress? {
            val match = ADDRESS_PATTERN.matchEntire(value) ?: return null
            val horizontalPage = match.groupValues[1].toIntOrNull() ?: return null
            val verticalPage = match.groupValues[2].toIntOrNull() ?: return null
            if (horizontalPage <= 0 || verticalPage <= 0) {
                return null
            }
            return DikcizWidgetAddress(
                horizontalPage = horizontalPage,
                verticalPage = verticalPage,
                widgetID = match.groupValues[3],
            )
        }

        private val ADDRESS_PATTERN = Regex(
            "^([1-9][0-9]*)H([1-9][0-9]*)V-([A-Za-z][A-Za-z0-9_.-]*)$",
        )
    }
}

internal data class DikcizWidgetTarget(
    val pageID: String,
    val widgetID: String,
)

/**
 * The page half of a widget address, for example `1H2V`.
 *
 * HTML, WebSocket and MCP already name a page with this prefix, so a
 * native surface showing it prints the same text the owner types back.
 */
internal fun HomePage.pageAddress(): String {
    val horizontalPage = position.column + FIRST_PAGE_COORDINATE
    val verticalPage = position.row + FIRST_PAGE_COORDINATE
    return "${horizontalPage}H${verticalPage}V"
}

internal fun HomePage.widgetAddress(widget: HomeWidget): DikcizWidgetAddress {
    return DikcizWidgetAddress(
        horizontalPage = position.column + FIRST_PAGE_COORDINATE,
        verticalPage = position.row + FIRST_PAGE_COORDINATE,
        widgetID = widget.id,
    )
}

internal fun HomeConfiguration.widgetTarget(address: String): DikcizWidgetTarget? {
    val parsedAddress = DikcizWidgetAddress.parse(address) ?: return null
    val page = pages.firstOrNull { candidate ->
        candidate.position.column + FIRST_PAGE_COORDINATE == parsedAddress.horizontalPage &&
            candidate.position.row + FIRST_PAGE_COORDINATE == parsedAddress.verticalPage
    } ?: return null
    val widget = page.widgets.firstOrNull { candidate -> candidate.id == parsedAddress.widgetID } ?: return null
    return DikcizWidgetTarget(page.id, widget.id)
}


private const val FIRST_PAGE_COORDINATE = 1
