package org.fossify.home.dikciz

import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View

private const val DRAWER_SOURCE_TYPING = "hardware_keyboard"

/**
 * PL-4.6 / PL-10.6 hardware keys nothing on screen took: Escape
 * closes the active modal, Settings, resize frame, or app list;
 * typing on Home opens the app list with that text; and keys
 * still reach the list when its search field lost focus.
 */
internal fun DikcizHomeActivity.handleHardwareKey(event: KeyEvent): Boolean {
    if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
        return handleEscapeKey()
    }
    if (!appDrawerInitialized()) return false
    val typed = typedCharacter(event) ?: return false
    if (drawerHost.isOpen) {
        if (appDrawer.searchInput.isFocused) return false
        appDrawer.typeText(typed)
        return true
    }
    if (!homeAcceptsTyping()) return false
    openAppDrawer(DRAWER_SOURCE_TYPING, typed)
    DikcizOwnShortcuts.used(this, DikcizOwnShortcuts.SEARCH)
    return true
}

/** Explicit Escape handling across menus, sheets, dialogs, Settings, resize and app list. */
private fun DikcizHomeActivity.handleEscapeKey(): Boolean {
    if (overlayHostOrNull()?.hasModal == true) {
        return overlayHostOrNull()?.handleBack() == true
    }
    if (settingsHostHolder?.back() == true) {
        return true
    }
    dragState.activeWidgetResize?.let {
        finishWidgetResize(it)
        return true
    }
    if (appDrawerInitialized() && drawerHost.isOpen) {
        return appDrawer.handleEscape()
    }
    return false
}

/**
 * PL-10.6: holding Enter / D-pad center (or pressing Menu) on a
 * focused Home tile opens its hold menu without launching the app
 * on key release. Touch and TalkBack paths stay untouched.
 */
internal fun installTileMenuKeyListener(view: View, openMenu: () -> Unit) {
    var longPressOpened = false
    view.setOnKeyListener { _, keyCode, event ->
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (event.action == KeyEvent.ACTION_UP) openMenu()
            return@setOnKeyListener true
        }
        if (keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_DPAD_CENTER) {
            return@setOnKeyListener false
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.isLongPress || event.repeatCount == 1) {
                    if (!longPressOpened) {
                        longPressOpened = true
                        openMenu()
                    }
                    true
                } else {
                    if (event.repeatCount == 0) longPressOpened = false
                    false
                }
            }
            KeyEvent.ACTION_UP -> {
                if (longPressOpened) {
                    longPressOpened = false
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }
}

/** A visible character typed without a shortcut modifier. */
internal fun typedCharacter(event: KeyEvent): String? {
    if (!event.isPrintingKey || event.repeatCount > 0) return null
    if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return null
    val code = event.unicodeChar
    if (code == 0 || code and KeyCharacterMap.COMBINING_ACCENT != 0) return null
    return String(Character.toChars(code))
}

/** Nothing on top of Home is waiting for keys. */
private fun DikcizHomeActivity.homeAcceptsTyping(): Boolean =
    !isSafeMode &&
        activeDialog == null &&
        !isConfigurationErrorVisible &&
        settingsHostHolder?.isOpen != true &&
        overlayHostOrNull()?.hasModal != true
