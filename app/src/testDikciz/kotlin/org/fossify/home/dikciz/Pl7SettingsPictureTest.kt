package org.fossify.home.dikciz

import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PL-7 Commit A pictures: every settings group in light & dark
 * (complementing 33-37 dark in UiScenesTest), plus root and a
 * dense group (Gestures and dock) at 1.3x and 2.0x font scales.
 * Invented apps only (P-11); zero UiAudit findings permitted.
 */
@RunWith(RobolectricTestRunner::class)
class Pl7SettingsPictureTest : UiStageTest() {

    @After
    fun restoreGlobals() {
        UiHomeScenes.reset()
        applyFontScale(1.0f)
    }

    @Test
    fun settingsRootLightWithHomeAppCard() = settingsPicture(
        name = "81-settings-root-light",
        screen = SettingsScreenId.ROOT,
        mode = UiMode.Light,
        isDefaultHome = false,
    )

    @Test
    fun settingsHomeGridLight() = settingsPicture(
        name = "82-settings-home-grid-light",
        screen = SettingsScreenId.HOME_GRID,
        mode = UiMode.Light,
    )

    @Test
    fun settingsSearchPredictionsDark() = settingsPicture(
        name = "83-settings-search-predictions-dark",
        screen = SettingsScreenId.SEARCH_PREDICTIONS,
        mode = UiMode.Dark,
    )

    @Test
    fun settingsSearchPredictionsLight() = settingsPicture(
        name = "84-settings-search-predictions-light",
        screen = SettingsScreenId.SEARCH_PREDICTIONS,
        mode = UiMode.Light,
    )

    @Test
    fun settingsAppearanceLight() = settingsPicture(
        name = "85-settings-appearance-light",
        screen = SettingsScreenId.APPEARANCE,
        mode = UiMode.Light,
    )

    @Test
    fun settingsGesturesDockDark() = settingsPicture(
        name = "86-settings-gestures-dock-dark",
        screen = SettingsScreenId.GESTURES_DOCK,
        mode = UiMode.Dark,
    )

    @Test
    fun settingsGesturesDockLight() = settingsPicture(
        name = "87-settings-gestures-dock-light",
        screen = SettingsScreenId.GESTURES_DOCK,
        mode = UiMode.Light,
    )

    @Test
    fun settingsAppsDark() = settingsPicture(
        name = "88-settings-apps-dark",
        screen = SettingsScreenId.APPS,
        mode = UiMode.Dark,
    )

    @Test
    fun settingsAppsLight() = settingsPicture(
        name = "89-settings-apps-light",
        screen = SettingsScreenId.APPS,
        mode = UiMode.Light,
    )

    @Test
    fun settingsBackupDark() = settingsPicture(
        name = "90-settings-backup-dark",
        screen = SettingsScreenId.BACKUP,
        mode = UiMode.Dark,
    )

    @Test
    fun settingsBackupLight() = settingsPicture(
        name = "91-settings-backup-light",
        screen = SettingsScreenId.BACKUP,
        mode = UiMode.Light,
    )

    @Test
    fun settingsPowerLight() = settingsPicture(
        name = "92-settings-power-light",
        screen = SettingsScreenId.POWER_AUTOMATION,
        mode = UiMode.Light,
    )

    @Test
    fun settingsAboutDark() = settingsPicture(
        name = "93-settings-about-dark",
        screen = SettingsScreenId.ABOUT,
        mode = UiMode.Dark,
    )

    @Test
    fun settingsAboutLight() = settingsPicture(
        name = "94-settings-about-light",
        screen = SettingsScreenId.ABOUT,
        mode = UiMode.Light,
    )

    @Test
    fun settingsLearnedDark() = settingsPicture(
        name = "95-settings-learned-dark",
        screen = SettingsScreenId.LEARNED,
        mode = UiMode.Dark,
        learnedApps = true,
    )

    @Test
    fun settingsLearnedLight() = settingsPicture(
        name = "96-settings-learned-light",
        screen = SettingsScreenId.LEARNED,
        mode = UiMode.Light,
        learnedApps = true,
    )

    @Test
    fun settingsRootFont13() = settingsPicture(
        name = "97-settings-root-font-1-3",
        screen = SettingsScreenId.ROOT,
        mode = UiMode.Dark,
        fontScale = 1.3f,
    )

    @Test
    fun settingsRootFont20() = settingsPicture(
        name = "98-settings-root-font-2-0",
        screen = SettingsScreenId.ROOT,
        mode = UiMode.Light,
        fontScale = 2.0f,
    )

    @Test
    fun settingsGesturesDockFont13() = settingsPicture(
        name = "99-settings-gestures-dock-font-1-3",
        screen = SettingsScreenId.GESTURES_DOCK,
        mode = UiMode.Dark,
        fontScale = 1.3f,
    )

    @Test
    fun settingsGesturesDockFont20() = settingsPicture(
        name = "100-settings-gestures-dock-font-2-0",
        screen = SettingsScreenId.GESTURES_DOCK,
        mode = UiMode.Light,
        fontScale = 2.0f,
    )

    @Test
    fun settingsRankingDark() = settingsPicture(
        name = "264-settings-ranking-dark",
        screen = SettingsScreenId.RANKING,
        mode = UiMode.Dark,
    )

    @Test
    fun settingsRankingLight() = settingsPicture(
        name = "265-settings-ranking-light",
        screen = SettingsScreenId.RANKING,
        mode = UiMode.Light,
    )

    @Test
    fun settingsRankingFont13() = settingsPicture(
        name = "266-settings-ranking-font-1-3",
        screen = SettingsScreenId.RANKING,
        mode = UiMode.Dark,
        fontScale = 1.3f,
    )

    @Test
    fun settingsAppRulesDark() = settingsPicture(
        name = "267-settings-app-rules-dark",
        screen = SettingsScreenId.APP_RULES,
        mode = UiMode.Dark,
        appRulesSample = true,
    )

    @Test
    fun settingsAppRulesLight() = settingsPicture(
        name = "268-settings-app-rules-light",
        screen = SettingsScreenId.APP_RULES,
        mode = UiMode.Light,
        appRulesSample = true,
    )

    @Test
    fun settingsAppRulesFont13() = settingsPicture(
        name = "269-settings-app-rules-font-1-3",
        screen = SettingsScreenId.APP_RULES,
        mode = UiMode.Dark,
        fontScale = 1.3f,
        appRulesSample = true,
    )

    private fun settingsPicture(
        name: String,
        screen: SettingsScreenId,
        mode: UiMode,
        fontScale: Float = 1.0f,
        isDefaultHome: Boolean = true,
        learnedApps: Boolean = false,
        appRulesSample: Boolean = false,
    ) {
        applyFontScale(fontScale)
        val view = UiScenes.settings(
            context = context,
            screen = screen,
            mode = mode,
            isDefaultHome = isDefaultHome,
            learnedApps = learnedApps,
            appRulesSample = appRulesSample,
        )
        capture(name, view, fontScale = fontScale)
        assertEquals(
            "",
            UiAudit.audit(view)
                .map { it.key() }
                // Scrolling settings content extends past viewport bottom.
                .filterNot { it.startsWith("r7|") && "ScrollView" in it }
                .joinToString("\n"),
        )
    }
}
