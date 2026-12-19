"""Launcher structure management through the production command plane.

Covers pageManage, widgetManage, launcherCatalogue, themeApply,
providerCatalogue, configValidate, addWidget template instantiation,
appCatalogue paging/sort/window, the launcher.read/launcher.edit/
launcher.safeMode grant bundles, and honest unavailable device-access
reporting. Runs on the shared emulator in the build phase; every test
restores the configuration it started from where it mutates structure.
"""

from . import *
from .test_native_data import PROTOCOLS, native_call
from .test_remote_tokens import call as token_call
from .test_remote_tokens import catalogue as token_catalogue
from .test_remote_tokens import create as create_token
from .test_remote_tokens import token_owner  # noqa: F401  (fixture re-export)

DENIED = "remote_permission_denied"


def home_pages(connection):
    document = current_configuration(connection)
    return document["launcher"]["home"]["pages"]


def restore(connection, document):
    AUTOMATION.request(
        connection,
        AUTOMATION.TYPE_CONFIG_REPLACE,
        config=document,
    )


@pytest.mark.parametrize("protocol", PROTOCOLS)
def test_page_manage_lifecycle(websocket_control, protocol):
    original = current_configuration(websocket_control)
    try:
        created = native_call(
            protocol,
            "pageManage",
            {"action": "create", "title": "Managed"},
        )
        page_id = created["pageId"]
        assert created["title"] == "Managed"
        assert created["selected"] is True
        assert created["widgetCount"] == 0
        assert created["pageCount"] == len(home_pages(websocket_control))

        renamed = native_call(
            protocol,
            "pageManage",
            {"action": "rename", "pageId": page_id, "title": "Renamed"},
        )
        assert renamed["title"] == "Renamed"

        home = native_call(
            protocol,
            "pageManage",
            {"action": "setHome", "pageId": page_id},
        )
        assert home["home"] is True
        assert home["homePageId"] == page_id

        locked = native_call(
            protocol,
            "pageManage",
            {"action": "lock", "pageId": page_id, "locked": True},
        )
        assert locked["locked"] is True
        native_call(
            protocol,
            "pageManage",
            {"action": "rename", "pageId": page_id, "title": "Nope"},
            error="page_locked",
        )
        native_call(
            protocol,
            "pageManage",
            {"action": "delete", "pageId": page_id, "confirm": True},
            error="page_locked",
        )
        native_call(
            protocol,
            "pageManage",
            {"action": "lock", "pageId": page_id, "locked": False},
        )

        native_call(
            protocol,
            "pageManage",
            {"action": "delete", "pageId": page_id},
            error="confirmation_required",
        )
        deleted = native_call(
            protocol,
            "pageManage",
            {"action": "delete", "pageId": page_id, "confirm": True},
        )
        assert deleted["deletedPageId"] == page_id
        assert all(page["id"] != page_id for page in home_pages(websocket_control))
    finally:
        restore(websocket_control, original)


@pytest.mark.parametrize("protocol", PROTOCOLS)
def test_page_manage_move_and_validation(websocket_control, protocol):
    original = current_configuration(websocket_control)
    try:
        first = native_call(protocol, "pageManage", {"action": "create", "title": "One"})
        second = native_call(
            protocol,
            "pageManage",
            {"action": "create", "pageId": first["pageId"], "title": "Two"},
        )
        moved = native_call(
            protocol,
            "pageManage",
            {"action": "move", "pageId": second["pageId"], "direction": "left"},
        )
        assert moved["position"] == first["position"]
        for invalid in (
            {"action": "create", "confirm": True},
            {"action": "delete"},
            {"action": "rename", "pageId": first["pageId"]},
            {"action": "move", "pageId": first["pageId"], "direction": "sideways"},
            {"action": "lock", "pageId": first["pageId"]},
            {"action": "explode", "pageId": first["pageId"]},
        ):
            native_call(protocol, "pageManage", invalid, error="validation_failed")
        native_call(
            protocol,
            "pageManage",
            {"action": "rename", "pageId": "no-such-page", "title": "X"},
            error="page_not_found",
        )
    finally:
        restore(websocket_control, original)


@pytest.mark.parametrize("protocol", PROTOCOLS)
def test_widget_manage_patch_delete_and_library(websocket_control, protocol):
    original = current_configuration(websocket_control)
    try:
        page = native_call(protocol, "pageManage", {"action": "create", "title": "Widgets"})
        widget = native_call(
            protocol,
            "addWidget",
            {"widgetType": "html", "pageId": page["pageId"], "title": "Card"},
        )
        address = widget["address"]
        assert widget["pageId"] == page["pageId"]
        assert widget["locked"] is False
        assert widget["style"] is None

        patched = native_call(
            protocol,
            "widgetManage",
            {"action": "patch", "widgetAddress": address, "title": "Renamed card"},
        )
        assert patched["title"] == "Renamed card"
        native_call(
            protocol,
            "widgetManage",
            {
                "action": "patch",
                "widgetAddress": address,
                "component": "com.example/com.example.Main",
            },
            error="validation_failed",
        )
        native_call(
            protocol,
            "widgetManage",
            {"action": "patch", "widgetAddress": address},
            error="validation_failed",
        )

        saved = native_call(
            protocol,
            "widgetManage",
            {
                "action": "saveToLibrary",
                "widgetAddress": address,
                "packageId": "managed-card-fixture",
            },
        )
        assert saved["packageId"] == "managed-card-fixture"
        native_call(
            protocol,
            "widgetManage",
            {
                "action": "saveToLibrary",
                "widgetAddress": address,
                "packageId": "managed-card-fixture",
            },
            error="confirmation_required",
        )
        replaced = native_call(
            protocol,
            "widgetManage",
            {
                "action": "saveToLibrary",
                "widgetAddress": address,
                "packageId": "managed-card-fixture",
                "confirm": True,
            },
        )
        assert replaced["replaced"] is True

        native_call(
            protocol,
            "widgetManage",
            {"action": "patch", "widgetAddress": address, "locked": True},
        )
        native_call(
            protocol,
            "widgetManage",
            {"action": "patch", "widgetAddress": address, "title": "Nope"},
            error="widget_locked",
        )
        native_call(
            protocol,
            "widgetManage",
            {"action": "delete", "widgetAddress": address, "confirm": True},
            error="widget_locked",
        )
        native_call(
            protocol,
            "widgetManage",
            {"action": "patch", "widgetAddress": address, "locked": False},
        )
        native_call(
            protocol,
            "widgetManage",
            {"action": "delete", "widgetAddress": address},
            error="confirmation_required",
        )
        deleted = native_call(
            protocol,
            "widgetManage",
            {"action": "delete", "widgetAddress": address, "confirm": True},
        )
        assert deleted["deletedWidgetId"] == widget["id"]

        # Template instantiation from the saved package.
        templated = native_call(
            protocol,
            "addWidget",
            {
                "widgetType": "html",
                "pageId": page["pageId"],
                "packageId": "managed-card-fixture",
            },
        )
        assert templated["packageId"] == "managed-card-fixture"
        assert templated["title"] == "Renamed card"
        native_call(
            protocol,
            "addWidget",
            {
                "widgetType": "html",
                "pageId": page["pageId"],
                "packageId": "no-such-package",
            },
            error="widget_package_unavailable",
        )
    finally:
        restore(websocket_control, original)


@pytest.mark.parametrize("protocol", PROTOCOLS)
def test_launcher_and_provider_catalogues(websocket_control, protocol):
    catalogue = native_call(protocol, "launcherCatalogue")
    assert isinstance(catalogue["widgetPackages"], list)
    assert catalogue["widgetTypes"] == ["html", "appGroup", "suggestions", "categories"]
    assert isinstance(catalogue["themes"], list)
    assert catalogue["themeState"] in ("clean", "modified", "missing")
    assert isinstance(catalogue["fonts"]["bundled"], list)
    assert isinstance(catalogue["wallpapers"], list)
    assert catalogue["limits"]["maxPages"] > 0
    for package in catalogue["widgetPackages"]:
        assert "html" not in package
        assert package["packageId"]

    providers = native_call(protocol, "providerCatalogue", {"limit": 2})
    assert len(providers["providers"]) <= 2
    assert providers["entryCount"] >= len(providers["providers"])
    assert providers["hasMore"] == (providers["nextOffset"] is not None)
    if providers["hasMore"]:
        following = native_call(
            protocol,
            "providerCatalogue",
            {"limit": 2, "offset": providers["nextOffset"]},
        )
        assert following["offset"] == providers["nextOffset"]
    native_call(
        protocol,
        "providerManage",
        {"action": "add", "provider": "com.example/com.example.Missing"},
        error="provider_not_found",
    )


@pytest.mark.parametrize("protocol", PROTOCOLS)
def test_theme_apply_and_config_validate(websocket_control, protocol):
    original = current_configuration(websocket_control)
    try:
        catalogue = native_call(protocol, "launcherCatalogue")
        if catalogue["themes"]:
            theme = catalogue["themes"][0]
            applied = native_call(
                protocol, "themeApply", {"themeId": theme["themeId"]}
            )
            assert applied["selectedThemeId"] == theme["themeId"]
            assert applied["preservedStyleOverrides"] >= 0
        native_call(
            protocol,
            "themeApply",
            {"themeId": "no-such-theme"},
            error="theme_not_found",
        )

        valid = native_call(protocol, "configValidate", {"config": original})
        assert valid["valid"] is True
        assert valid["pageCount"] == len(original["launcher"]["home"]["pages"])
        broken = json.loads(json.dumps(original))
        broken["launcher"]["home"]["pages"] = []
        native_call(
            protocol,
            "configValidate",
            {"config": broken},
            error="configuration_invalid",
        )
        # Validation wrote nothing.
        assert current_configuration(websocket_control)["launcher"]["home"][
            "selectedPageId"
        ]
    finally:
        restore(websocket_control, original)


@pytest.mark.parametrize("protocol", PROTOCOLS)
def test_app_catalogue_paging_sort_window(protocol):
    first = native_call(protocol, "appCatalogue", {"limit": 2})
    assert len(first["apps"]) <= 2
    assert first["offset"] == 0
    assert first["limit"] == 2
    assert first["sort"] == "label"
    assert first["windowDays"] == 7
    assert first["usageWindowDays"] == 7
    assert first["truncated"] == first["hasMore"]
    if first["hasMore"]:
        second = native_call(
            protocol,
            "appCatalogue",
            {"limit": 2, "offset": first["nextOffset"]},
        )
        assert second["entryCount"] == first["entryCount"]
        first_components = {app["component"] for app in first["apps"]}
        assert first_components.isdisjoint(
            app["component"] for app in second["apps"]
        )
    foreground = native_call(
        protocol,
        "appCatalogue",
        {"sort": "foreground", "windowDays": 30, "limit": 5},
    )
    assert foreground["sort"] == "foreground"
    assert foreground["windowDays"] == 30
    if foreground["usageAvailable"]:
        values = [app["foregroundMilliseconds"] for app in foreground["apps"]]
        assert values == sorted(values, reverse=True)
    else:
        assert all(
            app["foregroundMilliseconds"] is None for app in foreground["apps"]
        )
    for invalid in (
        {"offset": -1},
        {"limit": 0},
        {"limit": 513},
        {"sort": "size"},
        {"windowDays": 0},
        {"windowDays": 91},
    ):
        native_call(protocol, "appCatalogue", invalid, error="validation_failed")


def test_launcher_grant_bundles(token_owner):
    read_token, _ = create_token(token_owner, ["launcher.read"])
    edit_token, _ = create_token(token_owner, ["launcher.edit"])
    safe_token, _ = create_token(token_owner, ["launcher.safeMode"])

    # launcher.read: discovery yes, structure edits and config no.
    assert token_call(read_token, "launcherCatalogue")
    assert token_call(read_token, "providerCatalogue", {"limit": 1})
    token_call(
        read_token,
        "pageManage",
        {"action": "create", "title": "Nope"},
        error=DENIED,
    )
    token_call(read_token, "configGet", error=DENIED)

    # launcher.edit: management yes; config replace, tap, shell,
    # uninstall and restart (plain or safe-mode) stay excluded.
    catalogue = token_catalogue(edit_token)
    for tool in (
        "dikciz_page_manage",
        "dikciz_widget_manage",
        "dikciz_theme_apply",
        "dikciz_provider_manage",
        "dikciz_launcher_catalogue",
        "dikciz_config_validate",
    ):
        assert tool in catalogue
    for tool in ("dikciz_config_replace", "dikciz_tap", "dikciz_shell", "dikciz_restart"):
        assert tool not in catalogue
    token_call(edit_token, "restart", {}, error=DENIED)
    token_call(edit_token, "restart", {"safeMode": True}, error=DENIED)
    token_call(edit_token, "configReplace", {"config": {}}, error=DENIED)

    # launcher.safeMode: restart tool visible for safe-mode entry only;
    # a plain restart is denied. Entering safe mode itself is exercised
    # by the recovery flow, not here, to keep the shared device usable.
    assert "dikciz_restart" in token_catalogue(safe_token)
    token_call(safe_token, "restart", {}, error=DENIED)
    token_call(safe_token, "restart", {"safeMode": False}, error=DENIED)
    token_call(
        safe_token,
        "pageManage",
        {"action": "create", "title": "Nope"},
        error=DENIED,
    )


def test_device_access_undeclared_is_unavailable(websocket_control):
    status = AUTOMATION.request(websocket_control, AUTOMATION.TYPE_AUTOMATION_STATUS)
    access = status["deviceAccess"]
    requirements = access["requirements"]
    for entry in requirements:
        if entry.get("reason") == "not_declared_in_build":
            assert entry["state"] == "unavailable", entry
        if entry["state"] == "unavailable":
            assert entry.get("reason") in (
                "not_declared_in_build",
                "unsupported_android_version",
            ), entry
    actionable = [
        entry
        for entry in requirements
        if entry["state"] not in ("unavailable", "onDemand")
    ]
    assert access["requirementCount"] == len(actionable)
    assert access["grantedCount"] == sum(
        1 for entry in actionable if entry["state"] == "granted"
    )
