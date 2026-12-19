"""Walk the user guide on the shared emulator and capture its screenshots.

Every image in `docs/user-guide.md` is produced here, by performing the step the
guide describes on a real device and photographing the result. A screenshot can
therefore never drift from the prose beside it: when a documented step stops
working, this walk fails instead of quietly shipping a stale picture.

Run it through `make dikciz-guide-capture`. The walk starts from the bundled
starter home rather than the UI test fixture, because the guide documents the
product a new owner actually sees.
"""

import json
import os
import shutil

from . import *


# The forward container mounts the workspace read-only, so the walk writes into
# the artifacts volume and `make dikciz-guide-capture` copies the result into
# docs/images/user-guide afterwards.
GUIDE_IMAGE_DIRECTORY = ARTIFACT_DIRECTORY / "user-guide"
GUIDE_CAPTURE_ENVIRONMENT_VARIABLE = "DIKCIZ_GUIDE_CAPTURE"
GUIDE_CAPTURE_ENABLED_VALUE = "true"
GUIDE_SETTLE_SECONDS = 1.5
WIDGET_SHEET_OPEN_ATTEMPTS = 3
GUIDE_DRAG_DURATION_MILLISECONDS = 1200
GUIDE_CLOCK_WIDGET_ID = "guide-clock"
GUIDE_CLOCK_TITLE = "Clock"
GUIDE_CLOCK_COMPONENT = "com.google.android.deskclock/com.android.deskclock.DeskClock"
SETTINGS_SCROLL_ATTEMPTS = 12
SETTINGS_SCROLL_EDGE_INSET_PIXELS = 40
SETTINGS_SCROLL_TRAVEL_PIXELS = 1100
SETTINGS_SCROLL_VIEW_CLASS = "android.widget.ScrollView"
SCREENSHOT_ARTIFACT_NAME = "screenshot.png"
DECK_MOVE_ACTION_SEMANTIC_ID = f"widget:{STARTER_HOME_WIDGET_ID}:move"
DECK_RESIZE_ACTION_SEMANTIC_ID = f"widget:{STARTER_HOME_WIDGET_ID}:resize"
NOTES_APP_TILE_WIDGET_ID = "android-settings"
TILE_MOVE_HANDLE_SEMANTIC_ID = f"widget:{NOTES_APP_TILE_WIDGET_ID}:move-handle"
TILE_MOVE_ACTION_SEMANTIC_ID = f"widget:{NOTES_APP_TILE_WIDGET_ID}:move"
TILE_RESIZE_ACTION_SEMANTIC_ID = f"widget:{NOTES_APP_TILE_WIDGET_ID}:resize"
STARTER_WORKBENCH_PAGE_ID = "activity"
DECK_EDIT_ACTION_SEMANTIC_ID = f"widget:{STARTER_HOME_WIDGET_ID}:edit"
DECK_APPEARANCE_ACTION_SEMANTIC_ID = f"widget:{STARTER_HOME_WIDGET_ID}:appearance"
WIDGET_PICKER_DIKCIZ_CATEGORY_LABEL = "Dikciz"
WIDGET_APPEARANCE_LABEL = "Appearance"
WIDGET_EDIT_LABEL = "Edit"
PAGE_RENAME_LABEL = "Rename this page"
PAGE_FULL_NOTICE = "Page is full. Resize, move, or remove a widget first."
PROVIDER_CATEGORY_DESCRIPTION = "Browse Clock widgets"
WIDGET_PICKER_APPS_CATEGORY_LABEL = "Apps"
SETTINGS_THEMES_SEMANTIC_ID = "settings:themes"
SETTINGS_GRID_COLUMNS_LABEL = "Columns"
SETTINGS_SAFE_MODE_LABEL = "Restart in safe mode"
WIDGET_DELETE_LABEL = "Delete"
RAIL_LONG_PRESS_INSET_PIXELS = 60
APP_DRAWER_SEARCH_TERM = "Settings"
GUIDE_COMMAND_DECK_EDITOR_HTML_SEMANTIC_ID = "widget:time-weather:editor:html"
GUIDE_COMMAND_DECK_EDITOR_SAVE_SEMANTIC_ID = "widget:time-weather:editor:save"
GUIDE_HTML_RESULT_TEXT = "Guide HTML change saved"
GUIDE_HTML_RESULT_SOURCE = f"<main><h1>{GUIDE_HTML_RESULT_TEXT}</h1></main>"
GUIDE_NOTIFICATION_EVENT_TAG = "dikciz-guide-event"
GUIDE_NOTIFICATION_EVENT_TEXT = "This notification updated the home digest."
GUIDE_NOTIFICATION_EVENT_TITLE = "Dikciz guide event"
GUIDE_PAGE_RENAME_PREFIX = "page:rename:"
GUIDE_PAGE_RENAME_SAVE_SUFFIX = ":save"
GUIDE_PAGE_RENAME_TITLE_SUFFIX = ":title"
GUIDE_WORKSPACE_PAGE_TITLE = "Guide workspace"
GUIDE_WORKSPACE_SEARCH_SCREENSHOT = "32-page-search-by-name.png"
GUIDE_HTML_SAVE_SCREENSHOT = "33-html-saved.png"
GUIDE_NOTIFICATION_DIGEST_SCREENSHOT = "37-notification-digest.png"

# The walk rewrites tracked documentation images, so an ordinary suite run must
# not trigger it. Only `make dikciz-guide-capture` sets the variable.
pytestmark = pytest.mark.skipif(
    os.environ.get(GUIDE_CAPTURE_ENVIRONMENT_VARIABLE) != GUIDE_CAPTURE_ENABLED_VALUE,
    reason="user guide capture runs only through make dikciz-guide-capture",
)


def capture(name: str) -> None:
    """Photograph the current screen into the guide's image directory."""
    time.sleep(GUIDE_SETTLE_SECONDS)
    run_device_operation("screenshot")
    GUIDE_IMAGE_DIRECTORY.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(ARTIFACT_DIRECTORY / SCREENSHOT_ARTIFACT_NAME, GUIDE_IMAGE_DIRECTORY / name)


def reset_to_starter_home() -> None:
    with connected_websocket_control() as connection:
        AUTOMATION.require_configuration(AUTOMATION.request(connection, AUTOMATION.TYPE_RESET))
    restore_system_home()
    wait_for_physical_description_bounds(STARTER_HOME_WIDGET_TITLE)


@pytest.fixture(autouse=True)
def isolated_launcher_fixture() -> Generator[None, None, None]:
    """Replace the package fixture so the walk runs on the bundled starter home.

    The shared autouse fixture installs the UI test document. The guide has to
    show what the product ships with, so this override resets to the bundled
    home instead, and resets again afterwards to leave the device as it was.
    """
    reset_to_starter_home()
    try:
        yield
    finally:
        reset_to_starter_home()


def close_active_dialog(connection: socket.socket) -> None:
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=DIALOG_CLOSE_SEMANTIC_ID)


def open_launcher_controls() -> None:
    direct_tap(wait_for_physical_description_bounds(LAUNCHER_CONTROL_OPEN_DESCRIPTION))
    wait_for_physical_text_bounds(LAUNCHER_CONTROL_SHEET_TITLE)


def open_launcher_control_route(connection: socket.socket, semantic_id: str) -> None:
    open_launcher_controls()
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=semantic_id)


def open_page_search() -> None:
    direct_tap(wait_for_physical_description_bounds(PAGE_SEARCH_OPEN_DESCRIPTION))
    wait_for_physical_text_bounds(PAGE_SEARCH_SHEET_TITLE)


def go_to_page(connection: socket.socket, page_id: str) -> None:
    open_page_search()
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_TAP,
        semanticId=f"{PAGE_SEARCH_PAGE_SEMANTIC_PREFIX}{page_id}",
    )
    wait_for_selected_page(connection, page_id)


def open_widget_action_sheet() -> None:
    """Long press the bundled control deck and wait for its own action sheet.

    The wait is physical, because the sheet's semantic nodes outlive its
    dismissal and a snapshot wait would return on a sheet already gone.

    The deck is a WebView. A long press that lands while it is still reloading
    is swallowed by the document, so the press is retried a few times.
    """
    for attempt in range(WIDGET_SHEET_OPEN_ATTEMPTS):
        handle = physical_description_bounds(WIDGET_MOVE_HANDLE_DESCRIPTION.format(STARTER_HOME_WIDGET_TITLE))
        direct_long_press_at(*center(handle))
        try:
            wait_for_physical_text_bounds(WIDGET_MOVE_ACTION_LABEL)
            return
        except AssertionError:
            if attempt == WIDGET_SHEET_OPEN_ATTEMPTS - 1:
                raise
            time.sleep(GUIDE_SETTLE_SECONDS)


def start_widget_gesture(connection: socket.socket, semantic_id: str) -> None:
    """Start the named gesture from an already open widget action sheet.

    The sheet's own semantic nodes outlive its dismissal, so the wait is on the
    sheet leaving the screen rather than on its nodes leaving the snapshot.
    """
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=semantic_id)
    wait_for_physical_text_absent(WIDGET_MOVE_ACTION_LABEL)


def test_capture_user_guide_screenshots(websocket_control: socket.socket) -> None:
    capture_first_launch()
    capture_page_search(websocket_control)
    capture_second_page(websocket_control)
    capture_page_creation(websocket_control)
    capture_named_page_search(websocket_control)
    capture_launcher_controls(websocket_control)
    capture_app_drawer(websocket_control)
    capture_app_drawer_search(websocket_control)
    capture_app_actions(websocket_control)
    capture_app_group(websocket_control)
    capture_widget_actions_and_grid_guides(websocket_control)
    capture_widget_delete(websocket_control)
    capture_widget_editor(websocket_control)
    capture_widget_appearance(websocket_control)
    capture_html_edit_result(websocket_control)
    capture_page_menu(websocket_control)
    capture_page_rename(websocket_control)
    capture_widget_picker(websocket_control)
    capture_html_package_library(websocket_control)
    capture_provider_widgets(websocket_control)
    capture_page_full(websocket_control)
    capture_settings(websocket_control)
    capture_settings_screens(websocket_control)


def capture_first_launch() -> None:
    wait_for_physical_description_bounds(STARTER_HOME_WIDGET_TITLE)
    capture("01-first-launch.png")


def capture_page_search(connection: socket.socket) -> None:
    open_page_search()
    capture("02-page-search.png")
    close_active_dialog(connection)


def capture_second_page(connection: socket.socket) -> None:
    """Show the second bundled page with voice notes and device status."""
    go_to_page(connection, "tools")
    capture("03-insights-page.png")
    go_to_page(connection, STARTER_HOME_PAGE_ID)


def capture_launcher_controls(connection: socket.socket) -> None:
    open_launcher_controls()
    capture("06-launcher-controls.png")
    close_active_dialog(connection)


def capture_app_drawer(connection: socket.socket) -> None:
    open_launcher_control_route(connection, LAUNCHER_CONTROL_APP_DRAWER_SEMANTIC_ID)
    wait_for_snapshot_node(connection, APP_DRAWER_SEARCH_SEMANTIC_ID)
    capture("07-app-drawer.png")
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=APP_DRAWER_CLOSE_SEMANTIC_ID)
    wait_for_snapshot_node(connection, APP_DRAWER_SEARCH_SEMANTIC_ID, should_exist=False)


def capture_widget_actions_and_grid_guides(connection: socket.socket) -> None:
    """Use a separate demonstration page so move and resize guides stay visible."""
    open_widget_action_sheet()
    capture("11-widget-actions.png")
    reset_to_starter_home()

    open_notes_page_with_free_cells(connection)
    start_tile_gesture(connection, TILE_MOVE_ACTION_SEMANTIC_ID)
    capture("12-move-grid.png")
    reset_to_starter_home()

    open_notes_page_with_free_cells(connection)
    start_tile_gesture(connection, TILE_RESIZE_ACTION_SEMANTIC_ID)
    capture("13-resize-grid.png")
    reset_to_starter_home()


def ensure_guide_notes_page(connection: socket.socket) -> None:
    """Create a separate demonstration page for arranging native items."""
    document = current_configuration(connection)
    home = document["launcher"]["home"]
    if any(page["id"] == STARTER_NOTES_PAGE_ID for page in home["pages"]):
        return
    home["pages"].append({
        "id": STARTER_NOTES_PAGE_ID, "title": "Guide workspace",
        "position": {"column": max(page["position"]["column"] for page in home["pages"]) + 1, "row": 0},
        "widgets": [{
            "id": NOTES_APP_TILE_WIDGET_ID, "type": "app", "enabled": True,
            "title": STARTER_ANDROID_SETTINGS_TITLE,
            "component": "com.android.settings/com.android.settings.Settings",
            "displayStyle": "iconLabel",
            "cell": {"column": 0, "row": 0, "columnSpan": 1, "rowSpan": 1},
        }],
    })
    AUTOMATION.require_configuration(
        AUTOMATION.request(connection, AUTOMATION.TYPE_CONFIG_REPLACE, config=document),
    )


def open_notes_page_with_free_cells(connection: socket.socket) -> None:
    """Select the demonstration page with free cells for widget placement."""
    ensure_guide_notes_page(connection)
    document = json.loads(json.dumps(current_configuration(connection)))
    home = document["launcher"]["home"]
    for page in home["pages"]:
        if page["id"] != STARTER_NOTES_PAGE_ID:
            continue
    home["selectedPageId"] = STARTER_NOTES_PAGE_ID
    AUTOMATION.require_configuration(
        AUTOMATION.request(connection, AUTOMATION.TYPE_CONFIG_REPLACE, config=document),
    )
    wait_for_selected_page(connection, STARTER_NOTES_PAGE_ID)


def start_tile_gesture(connection: socket.socket, semantic_id: str) -> None:
    """Open the app tile's action sheet and start the named gesture from it."""
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_LONG_PRESS,
        semanticId=TILE_MOVE_HANDLE_SEMANTIC_ID,
    )
    wait_for_physical_text_bounds(WIDGET_MOVE_ACTION_LABEL)
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=semantic_id)
    wait_for_physical_text_absent(WIDGET_MOVE_ACTION_LABEL)


def capture_page_menu(connection: socket.socket) -> None:
    """Reach the page menu through launcher controls.

    The bundled home is covered by its control deck, so there is no blank page
    space to long press. The named route is the reliable way in.
    """
    open_launcher_control_route(connection, LAUNCHER_CONTROL_MANAGE_PAGE_SEMANTIC_ID)
    configuration = AUTOMATION.require_configuration(
        AUTOMATION.request(connection, AUTOMATION.TYPE_CONFIG_GET),
    )
    wait_for_physical_text_bounds(page_menu_title(configuration, selected_page(configuration)))
    capture("19-page-menu.png")
    close_active_dialog(connection)


def capture_widget_picker(connection: socket.socket) -> None:
    """The picker on a page that still has room."""
    open_notes_page_with_free_cells(connection)
    open_launcher_control_route(connection, LAUNCHER_CONTROL_ADD_TO_PAGE_SEMANTIC_ID)
    wait_for_physical_text_bounds(WIDGET_PICKER_DIKCIZ_CATEGORY_LABEL)
    capture("21-widget-picker.png")
    close_active_dialog(connection)
    reset_to_starter_home()


def capture_page_full(connection: socket.socket) -> None:
    """The refusal a full page gives instead of placing a widget somewhere wrong."""
    document = current_configuration(connection)
    home = document["launcher"]["home"]
    page = next(page for page in home["pages"] if page["id"] == home["selectedPageId"])
    widget = next(widget for widget in page["widgets"] if widget["type"] == "html")
    widget["cell"] = {"column": 0, "row": 0, "columnSpan": home["nativeGrid"]["columns"], "rowSpan": home["nativeGrid"]["rows"]}
    page["widgets"] = [widget]
    AUTOMATION.request(connection, "configReplace", config=document)
    open_launcher_control_route(connection, LAUNCHER_CONTROL_ADD_TO_PAGE_SEMANTIC_ID)
    wait_for_physical_text_bounds(PAGE_FULL_NOTICE)
    capture("24-page-full.png")
    close_active_dialog(connection)
    reset_to_starter_home()


def capture_settings(connection: socket.socket) -> None:
    open_launcher_control_route(connection, LAUNCHER_CONTROL_SETTINGS_SEMANTIC_ID)
    wait_for_physical_text_bounds(DIKCIZ_SETTINGS_TITLE)
    capture("27-settings.png")
    close_active_dialog(connection)


def capture_automation_access(connection: socket.socket) -> None:
    open_launcher_control_route(connection, LAUNCHER_CONTROL_SETTINGS_SEMANTIC_ID)
    wait_for_physical_text_bounds(DIKCIZ_SETTINGS_TITLE)
    direct_tap(scroll_dialog_to_text(DIKCIZ_AUTOMATION_BUTTON_TEXT))
    wait_for_physical_text_bounds(DIKCIZ_AUTOMATION_TITLE_TEXT)
    capture("31-automation-access.png")
    close_active_dialog(connection)


def scroll_settings_along_left_edge(text: str) -> None:
    """Scroll the settings sheet until the named control is on screen.

    Two things make this sheet awkward. Its grid fields are text inputs, so a
    swipe down the middle lands on one and the input keeps the gesture. And its
    buttons render their label in capitals, so the match ignores case.
    """
    expected = text.casefold()
    for _ in range(SETTINGS_SCROLL_ATTEMPTS):
        if any(visible.casefold() == expected for visible in physical_visible_texts()):
            return
        sheet = physical_bounds_for(
            lambda node: node.get("class") == SETTINGS_SCROLL_VIEW_CLASS,
        )
        scroll_x = sheet["left"] + SETTINGS_SCROLL_EDGE_INSET_PIXELS
        scroll_y = center(sheet)[1]
        direct_swipe(
            (scroll_x, scroll_y + SETTINGS_SCROLL_TRAVEL_PIXELS // 2),
            (scroll_x, scroll_y - SETTINGS_SCROLL_TRAVEL_PIXELS // 2),
            DIALOG_SCROLL_DURATION_MILLISECONDS,
        )
    raise AssertionError(f"settings never scrolled to {text!r}")


def capture_app_drawer_search(connection: socket.socket) -> None:
    open_launcher_control_route(connection, LAUNCHER_CONTROL_APP_DRAWER_SEMANTIC_ID)
    wait_for_snapshot_node(connection, APP_DRAWER_SEARCH_SEMANTIC_ID)
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_SET_TEXT,
        semanticId=APP_DRAWER_SEARCH_SEMANTIC_ID,
        text=APP_DRAWER_SEARCH_TERM,
    )
    capture("08-app-drawer-search.png")
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=APP_DRAWER_CLOSE_SEMANTIC_ID)
    wait_for_snapshot_node(connection, APP_DRAWER_SEARCH_SEMANTIC_ID, should_exist=False)


def capture_app_actions(connection: socket.socket) -> None:
    """The per-app action sheet the drawer's overflow button opens."""
    open_launcher_control_route(connection, LAUNCHER_CONTROL_APP_DRAWER_SEMANTIC_ID)
    wait_for_snapshot_node(connection, APP_DRAWER_SEARCH_SEMANTIC_ID)
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_SET_TEXT,
        semanticId=APP_DRAWER_SEARCH_SEMANTIC_ID,
        text=APP_DRAWER_SEARCH_TERM,
    )
    direct_tap(wait_for_physical_description_bounds(APP_DRAWER_SETTINGS_ACTIONS_DESCRIPTION))
    wait_for_physical_text_bounds(APP_ACTION_FORCE_STOP_LABEL)
    capture("09-app-actions.png")
    # The drawer is a view inside the activity, so the Home intent a reset sends
    # does not close it. It has to be dismissed before the next scene starts.
    close_active_dialog(connection)
    wait_for_physical_text_absent(APP_ACTION_FORCE_STOP_LABEL)
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=APP_DRAWER_CLOSE_SEMANTIC_ID)
    wait_for_snapshot_node(connection, APP_DRAWER_SEARCH_SEMANTIC_ID, should_exist=False)
    reset_to_starter_home()


def capture_widget_editor(connection: socket.socket) -> None:
    """The HTML widget editor, where a widget's source and state are edited."""
    open_widget_action_sheet()
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=DECK_EDIT_ACTION_SEMANTIC_ID)
    wait_for_physical_text_absent(WIDGET_MOVE_ACTION_LABEL)
    capture("16-widget-editor.png")
    reset_to_starter_home()


def capture_widget_appearance(connection: socket.socket) -> None:
    open_widget_action_sheet()
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_TAP,
        semanticId=DECK_APPEARANCE_ACTION_SEMANTIC_ID,
    )
    wait_for_physical_description_bounds(APPEARANCE_EDITOR_DESCRIPTION)
    capture("17-appearance-editor.png")
    reset_to_starter_home()


def capture_html_edit_result(connection: socket.socket) -> None:
    """Save a visible HTML edit and photograph the rendered document."""
    open_widget_action_sheet()
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=DECK_EDIT_ACTION_SEMANTIC_ID)
    wait_for_snapshot_node(connection, GUIDE_COMMAND_DECK_EDITOR_HTML_SEMANTIC_ID)
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_SET_TEXT,
        semanticId=GUIDE_COMMAND_DECK_EDITOR_HTML_SEMANTIC_ID,
        text=GUIDE_HTML_RESULT_SOURCE,
    )
    html_snapshot = wait_for_snapshot_node(
        connection,
        GUIDE_COMMAND_DECK_EDITOR_HTML_SEMANTIC_ID,
    )
    html_input = AUTOMATION.require_node(
        html_snapshot,
        GUIDE_COMMAND_DECK_EDITOR_HTML_SEMANTIC_ID,
    )
    assert html_input[AUTOMATION.KEY_TEXT] == GUIDE_HTML_RESULT_SOURCE
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_TAP,
        semanticId=GUIDE_COMMAND_DECK_EDITOR_SAVE_SEMANTIC_ID,
    )
    wait_for_physical_text_bounds(GUIDE_HTML_RESULT_TEXT)
    capture(GUIDE_HTML_SAVE_SCREENSHOT)
    reset_to_starter_home()


def test_capture_html_edit_result_in_isolation(websocket_control: socket.socket) -> None:
    """Keep the saved-HTML evidence scene independently runnable on failure."""
    capture_html_edit_result(websocket_control)


def capture_page_rename(connection: socket.socket) -> None:
    open_launcher_control_route(connection, LAUNCHER_CONTROL_MANAGE_PAGE_SEMANTIC_ID)
    direct_tap(scroll_dialog_to_text(PAGE_RENAME_LABEL))
    capture("20-page-rename.png")
    reset_to_starter_home()


def capture_html_package_library(connection: socket.socket) -> None:
    """The bundled HTML packages the picker offers under its Dikciz category."""
    open_notes_page_with_free_cells(connection)
    open_launcher_control_route(connection, LAUNCHER_CONTROL_ADD_TO_PAGE_SEMANTIC_ID)
    direct_tap(scroll_dialog_to_text(WIDGET_PICKER_DIKCIZ_CATEGORY_LABEL))
    capture("22-html-package-library.png")
    close_active_dialog(connection)
    reset_to_starter_home()


def capture_page_creation(connection: socket.socket) -> None:
    """A rail-edge long press creates a saved page at that end."""
    original = current_configuration(connection)
    indicator = physical_page_indicator_bounds()
    direct_long_press_at(
        indicator["right"] - RAIL_LONG_PRESS_INSET_PIXELS,
        center(indicator)[1],
    )
    created = wait_for_page_count(connection, len(original["launcher"]["home"]["pages"]) + 1)
    page_id = selected_page(created)
    open_launcher_control_route(connection, LAUNCHER_CONTROL_MANAGE_PAGE_SEMANTIC_ID)
    wait_for_physical_text_bounds(page_menu_title(created, page_id))
    capture("05-create-page.png")
    close_active_dialog(connection)
    reset_to_starter_home()


def capture_named_page_search(connection: socket.socket) -> None:
    """Create and name a page, then find it by that exact saved name."""
    initial = current_configuration(connection)
    indicator = physical_page_indicator_bounds()
    direct_long_press_at(
        indicator["right"] - RAIL_LONG_PRESS_INSET_PIXELS,
        center(indicator)[1],
    )
    created = wait_for_page_count(connection, len(initial["launcher"]["home"]["pages"]) + 1)
    page_id = selected_page(created)

    open_launcher_control_route(connection, LAUNCHER_CONTROL_MANAGE_PAGE_SEMANTIC_ID)
    rename_action = f"{PAGE_MENU_ACTION_PREFIX}{page_id}:rename"
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=rename_action)
    title_input = f"{GUIDE_PAGE_RENAME_PREFIX}{page_id}{GUIDE_PAGE_RENAME_TITLE_SUFFIX}"
    save_action = f"{GUIDE_PAGE_RENAME_PREFIX}{page_id}{GUIDE_PAGE_RENAME_SAVE_SUFFIX}"
    wait_for_snapshot_node(connection, title_input)
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_SET_TEXT,
        semanticId=title_input,
        text=GUIDE_WORKSPACE_PAGE_TITLE,
    )
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=save_action)

    deadline = time.monotonic() + CONFIGURATION_SAVE_TIMEOUT_SECONDS
    while time.monotonic() < deadline:
        saved = current_configuration(connection)
        if page_title(saved, page_id) == GUIDE_WORKSPACE_PAGE_TITLE:
            break
        time.sleep(CONTROL_PLANE_RETRY_INTERVAL_SECONDS)
    else:
        raise AssertionError("the named guide page was not saved")

    open_page_search()
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_SET_TEXT,
        semanticId=PAGE_SEARCH_QUERY_SEMANTIC_ID,
        text=GUIDE_WORKSPACE_PAGE_TITLE,
    )
    page_entry = f"{PAGE_SEARCH_PAGE_SEMANTIC_PREFIX}{page_id}"
    wait_for_snapshot_node(connection, page_entry)
    capture(GUIDE_WORKSPACE_SEARCH_SCREENSHOT)
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=page_entry)
    wait_for_selected_page(connection, page_id)
    reset_to_starter_home()


def capture_app_group(connection: socket.socket) -> None:
    """Build a group the way an owner does, by dropping one app tile on another."""
    ensure_guide_notes_page(connection)
    document = json.loads(json.dumps(current_configuration(connection)))
    home = document["launcher"]["home"]
    for page in home["pages"]:
        if page["id"] != STARTER_NOTES_PAGE_ID:
            continue
        page["widgets"] = [
            widget
            for widget in page["widgets"]
            if widget["id"] == NOTES_APP_TILE_WIDGET_ID
        ]
        page["widgets"].append(
            {
                "id": GUIDE_CLOCK_WIDGET_ID,
                "title": GUIDE_CLOCK_TITLE,
                "enabled": True,
                "locked": False,
                "cell": {"column": 1, "row": 0, "columnSpan": 1, "rowSpan": 1},
                "type": "app",
                "component": GUIDE_CLOCK_COMPONENT,
                "displayStyle": "iconLabel",
            },
        )
    home["selectedPageId"] = STARTER_NOTES_PAGE_ID
    AUTOMATION.require_configuration(
        AUTOMATION.request(connection, AUTOMATION.TYPE_CONFIG_REPLACE, config=document),
    )
    wait_for_selected_page(connection, STARTER_NOTES_PAGE_ID)

    source = physical_description_bounds(
        WIDGET_MOVE_HANDLE_DESCRIPTION.format(GUIDE_CLOCK_TITLE),
    )
    target = physical_description_bounds(
        WIDGET_MOVE_HANDLE_DESCRIPTION.format(STARTER_ANDROID_SETTINGS_TITLE),
    )
    direct_hold_then_drag(center(source), (center(target)[0], center(source)[1]), hover_seconds=0.5)
    saved = current_configuration(connection)
    group_page = next(page for page in saved["launcher"]["home"]["pages"] if page["id"] == STARTER_NOTES_PAGE_ID)
    assert len(group_page["widgets"]) == 1 and group_page["widgets"][0]["type"] == "appGroup"
    time.sleep(GUIDE_SETTLE_SECONDS)
    direct_tap_at(*center(target))
    capture("10-app-group.png")
    reset_to_starter_home()


def capture_widget_delete(connection: socket.socket) -> None:
    """Delete the clock widget and capture the remaining Home widgets."""
    open_widget_action_sheet()
    direct_tap(scroll_dialog_to_text(WIDGET_DELETE_LABEL))
    capture("15-widget-delete.png")
    reset_to_starter_home()


def capture_provider_widgets(connection: socket.socket) -> None:
    """Third-party AppWidget providers keep their own host view."""
    open_notes_page_with_free_cells(connection)
    open_launcher_control_route(connection, LAUNCHER_CONTROL_ADD_TO_PAGE_SEMANTIC_ID)
    # Installed apps that publish widgets sit under their own collapsed category.
    direct_tap(scroll_dialog_to_text(WIDGET_PICKER_APPS_CATEGORY_LABEL))
    direct_tap(wait_for_physical_description_bounds(PROVIDER_CATEGORY_DESCRIPTION))
    capture("23-provider-widgets.png")
    reset_to_starter_home()


def capture_grid_settings(connection: socket.socket) -> None:
    open_launcher_control_route(connection, LAUNCHER_CONTROL_SETTINGS_SEMANTIC_ID)
    wait_for_physical_text_bounds(DIKCIZ_SETTINGS_TITLE)
    scroll_settings_along_left_edge(SETTINGS_GRID_COLUMNS_LABEL)
    capture("28-grid-settings.png")
    close_active_dialog(connection)


def capture_themes(connection: socket.socket) -> None:
    open_launcher_control_route(connection, LAUNCHER_CONTROL_SETTINGS_SEMANTIC_ID)
    wait_for_physical_text_bounds(DIKCIZ_SETTINGS_TITLE)
    AUTOMATION.request(connection, AUTOMATION.TYPE_TAP, semanticId=SETTINGS_THEMES_SEMANTIC_ID)
    capture("29-themes.png")
    # A reset re-renders the page behind an open sheet without dismissing it,
    # and the next scene needs the page canvas back to scroll against.
    close_active_dialog(connection)
    wait_for_physical_description_bounds(STARTER_HOME_WIDGET_TITLE)
    reset_to_starter_home()


def capture_safe_mode(connection: socket.socket) -> None:
    """Safe mode is the recovery route when a configuration stops the home."""
    open_launcher_control_route(connection, LAUNCHER_CONTROL_SETTINGS_SEMANTIC_ID)
    wait_for_physical_text_bounds(DIKCIZ_SETTINGS_TITLE)
    scroll_settings_along_left_edge(SETTINGS_SAFE_MODE_LABEL)
    capture("30-safe-mode.png")
    close_active_dialog(connection)


def capture_settings_screens(websocket_control):
    from . import test_device_access_screen as access
    from . import test_logging_settings as logging_ui
    from . import test_control_ports as ports
    capture_grid_settings(websocket_control)
    capture_themes(websocket_control)
    capture_safe_mode(websocket_control)
    capture_automation_access(websocket_control)
    access.open_setup(websocket_control)
    capture("38-device-access-screen.png")
    access.close_setup()
    logging_ui.open_logging(websocket_control, from_home=True)
    capture("39-logging-settings.png")
    close_active_dialog(websocket_control)
    capture_connection(websocket_control)


def capture_connection(websocket_control):
    from . import test_control_ports as ports
    open_launcher_control_route(websocket_control, LAUNCHER_CONTROL_SETTINGS_SEMANTIC_ID)
    AUTOMATION.request(websocket_control, "tap", semanticId=ports.SEMANTIC_SETTINGS_AUTOMATION)
    AUTOMATION.request(websocket_control, "tap", semanticId=ports.SEMANTIC_SETTINGS_CONTROL_PORTS)
    wait_for_snapshot_node(websocket_control, ports.SEMANTIC_CONTROL_PORTS_SAVE)
    AUTOMATION.request(websocket_control, "setText", semanticId=ports.SEMANTIC_CONTROL_LISTEN_ADDRESS, text="0.0.0.0")
    capture("40-control-ports.png")
    close_active_dialog(websocket_control)
    reset_to_starter_home()


def test_capture_user_guide_connection_and_javascript(websocket_control):
    capture_connection(websocket_control)


def test_capture_user_guide_settings_screens(websocket_control):
    capture_settings_screens(websocket_control)


def test_capture_user_guide_context_menu_refresh(websocket_control):
    """Exercise the compact action menus and bounded source editor."""
    capture_widget_actions_and_grid_guides(websocket_control)
    capture_widget_editor(websocket_control)
    capture_html_edit_result(websocket_control)
    capture_page_menu(websocket_control)
    capture_widget_picker(websocket_control)
    capture_html_package_library(websocket_control)
    capture_provider_widgets(websocket_control)
    capture_settings_screens(websocket_control)


def test_capture_user_guide_page_creation_refresh(websocket_control):
    capture_page_creation(websocket_control)


def test_capture_user_guide_grid_guides(websocket_control):
    capture_widget_actions_and_grid_guides(websocket_control)
