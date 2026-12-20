"""HTML widget package replacement and recovery fixtures."""

HTML_WIDGET_LIBRARY_BACKUP_DIRECTORY = ".resilience-card.backup"
HTML_WIDGET_LIBRARY_APPENDED_ARTIFACT_NAME = "html-widget-appended.png"
# Bundled packages seeded by the current APK (0.104.0 retired
# most-used-apps/app-launcher/brightness; seeded copies on a device
# are grandfathered but a fresh library must not expect them).
HTML_WIDGET_LIBRARY_BUNDLED_PACKAGES = {
    "command-deck": "Clock and search",
    "frecency-apps": "Frequent apps",
    "home-dashboard": "Home dashboard",
    "lock-screen": "Lock screen",
    "quick-apps": "Find an app",
    "quick-note": "Quick note",
}
HTML_WIDGET_LIBRARY_DEVICE_DIRECTORY = "/sdcard/Dikciz/widget-library"
HTML_WIDGET_LIBRARY_FIRST_HTML = "<main>First package body</main>"
HTML_WIDGET_LIBRARY_FIRST_TITLE = "Resilience first"
HTML_WIDGET_LIBRARY_INVALID_DIRECTORY = "invalid-package"
HTML_WIDGET_LIBRARY_INVALID_MANIFEST_ARTIFACT_NAME = "invalid-widget-package.json"
HTML_WIDGET_LIBRARY_INVALID_MANIFEST_CONTENT = "{\"broken\":true}"
HTML_WIDGET_LIBRARY_PACKAGE_ID = "resilience-card"
HTML_WIDGET_LIBRARY_RECOVERED_HTML = "<main>Recovered staged body</main>"
HTML_WIDGET_LIBRARY_RECOVERED_HTML_ARTIFACT_NAME = "recovered-widget-package.html"
HTML_WIDGET_LIBRARY_STAGING_DIRECTORY = ".resilience-card.staging"
HTML_WIDGET_LIBRARY_UPDATED_HTML = "<main>Updated package body</main>"
HTML_WIDGET_LIBRARY_UPDATED_TITLE = "Resilience updated"
HTML_WIDGET_LIBRARY_WIDGET_MOVE_HANDLE_SEMANTIC_ID = "widget:welcome:move-handle"
HTML_WIDGET_LIBRARY_WIDGET_EDIT_SEMANTIC_ID = "widget:welcome:edit"
HTML_WIDGET_LIBRARY_EDITOR_HTML_SEMANTIC_ID = "widget:welcome:editor:html"
HTML_WIDGET_LIBRARY_EDITOR_PACKAGE_ID_SEMANTIC_ID = "widget:welcome:editor:package-id"
HTML_WIDGET_LIBRARY_EDITOR_SAVE_TO_LIBRARY_SEMANTIC_ID = "widget:welcome:editor:save-to-library"
HTML_WIDGET_LIBRARY_EDITOR_TITLE_SEMANTIC_ID = "widget:welcome:editor:title"
HTML_WIDGET_LIBRARY_PAGE_CANVAS_SEMANTIC_ID = "page:canvas"
HTML_WIDGET_LIBRARY_PAGE_MENU_WIDGETS_SEMANTIC_ID = "page:menu:home:widgets"
HTML_WIDGET_LIBRARY_PICKER_PREFIX = "picker:widget:home:html-package"
HTML_WIDGET_LIBRARY_PICKER_SEARCH_SEMANTIC_ID = "picker:widget:home:search"
HTML_WIDGET_LIBRARY_PICKER_SEARCH_TEXT = "Frecency"
HTML_WIDGET_LIBRARY_PACKAGE_MANIFEST_FILE_NAME = "widget.json"
HTML_WIDGET_LIBRARY_PACKAGE_SOURCE_FILE_NAME = "index.html"
HTML_WIDGET_LIBRARY_SCROLL_TO_TOP_DELTA = -10_000
