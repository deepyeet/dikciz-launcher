package org.fossify.home.dikciz

import android.view.View
import android.widget.TextView
import org.fossify.home.R

/**
 * Top search bar (P4-T2, `chrome.topSearchBar`): a search
 * field above the pages, on for fresh installs and off
 * by default for existing homes. Tapping it opens the
 * app drawer search, the same surface swipe-up reaches;
 * it holds no query of its own.
 */
internal fun DikcizHomeActivity.bindTopSearchBar() {
    topSearchBarView = findViewById(R.id.dikciz_top_search_bar)
    topSearchBarView.setOnClickListener {
        openAppDrawer("topSearchBar")
    }
}

internal fun DikcizHomeActivity.refreshTopSearchBar(
    chrome: DikcizChromeConfiguration,
) {
    if (!::topSearchBarView.isInitialized) return
    val visible = chrome.topSearchBar && !isSafeMode
    topSearchBarView.visibility =
        if (visible) View.VISIBLE else View.GONE
    if (visible) {
        registerAutomationView(
            "launcher:top-search-bar", topSearchBarView,
        )
    }
}
