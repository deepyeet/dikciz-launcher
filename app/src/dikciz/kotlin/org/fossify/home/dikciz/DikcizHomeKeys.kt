package org.fossify.home.dikciz

import android.view.KeyCharacterMap
import android.view.KeyEvent

private const val DRAWER_SOURCE_TYPING = "hardware_keyboard"

/**
 * PL-4.6 hardware keys nothing on screen took: typing on Home
 * opens the app list with that text, and keys still reach the
 * list when its search field lost focus.
 */
internal fun DikcizHomeActivity.handleHardwareKey(event: KeyEvent): Boolean {
    if (!appDrawerInitialized()) return false
    if (drawerHost.isOpen && event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
        return appDrawer.handleEscape()
    }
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
