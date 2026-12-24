package org.fossify.home.dikciz

// Settings screens moved from DikcizSettingsDialogs.kt (P3a-T2).
// Mechanical move: bodies verbatim, receiver is the Activity;
// no behavior change.

import android.app.AlertDialog
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.fossify.home.R
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_DRAWABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX

/** Archived apps + unused surfacing (Settings, 0.57.0). */
internal fun DikcizHomeActivity.showArchivedAppsDialog(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val configuration = homeConfiguration ?: return
    val archived = configuration.frecency.archived
    val launchable = launchableApps()
        .associateBy { it.component.packageName }
    val column = createPanelColumn().apply {
        if (archived.isEmpty()) {
            addView(
                createPanelSubtitle(
                    getString(R.string.dikciz_no_archived_apps),
                ),
            )
        }
        archived.forEachIndexed { index, entry ->
            val label = launchable[entry.packageName]?.label
                ?: entry.packageName
            addView(
                createPanelRouteButton(
                    label = getString(
                        R.string.dikciz_unarchive_named, label,
                    ),
                    iconResourceID = NO_DRAWABLE,
                    isDestructive = false,
                ) {
                    withSettingsBackPreserved {
                        val application =
                            launchable[entry.packageName]
                        if (application != null) {
                            setAppArchived(application, false)
                        } else {
                            updateConfiguration { current ->
                                current.copy(
                                    frecency =
                                        DikcizAppArchive
                                            .unarchive(
                                                current.frecency,
                                                entry.packageName,
                                            ),
                                )
                            }
                            configureLauncherControl()
                            refreshDock(userInitiated = true)
                                                }
                    }
                    showArchivedAppsDialog(
                        settingsBack = SettingsBack.Keep,
                    )
                }.also { button ->
                    registerAutomationView(
                        "settings:archivedApp:$index", button,
                    )
                },
                panelRouteLayoutParameters(),
            )
        }
        addView(
            createPanelSubtitle(
                getString(R.string.dikciz_unused_apps_hint),
            ),
        )
        val unusedView = createPanelSubtitle(
            getString(R.string.dikciz_why_loading),
        )
        addView(unusedView)
        val panelColumn = this
        dockExecutor.execute {
            val result = runCatching {
                JSONObject(
                    DikcizAppArchive.execute(
                        this@showArchivedAppsDialog,
                        JSONObject()
                            .put("action", "unused")
                            .put("limit", 20),
                        DikcizActor.ownerUi("archivedSettings"),
                    ).toString(),
                )
            }.getOrNull()
            mainHandler.post {
                if (isFinishing || isDestroyed) {
                    return@post
                }
                val items = result?.optJSONArray("items")
                unusedView.text = if (items == null ||
                    items.length() == 0
                ) {
                    getString(R.string.dikciz_no_unused_apps)
                } else {
                    getString(R.string.dikciz_unused_apps)
                }
                if (items != null) {
                    for (index in 0 until items.length()) {
                        val item = items.optJSONObject(index)
                            ?: continue
                        val packageName =
                            item.optString("packageName")
                        val label = item.optString(
                            "label", packageName,
                        )
                        val idleDays = if (
                            item.isNull("daysSinceUsed")
                        ) {
                            item.optLong("daysSinceInstalled")
                        } else {
                            item.optLong("daysSinceUsed")
                        }
                        val application =
                            launchable[packageName]
                                ?: continue
                        panelColumn.addView(
                            createPanelRouteButton(
                                label = getString(
                                    R.string
                                        .dikciz_unused_named,
                                    label, idleDays,
                                ),
                                iconResourceID = NO_DRAWABLE,
                                isDestructive = false,
                            ) {
                                setAppArchived(
                                    application, true,
                                )
                                showArchivedAppsDialog(
                                    settingsBack =
                                        SettingsBack.Keep,
                                )
                            },
                            panelRouteLayoutParameters(),
                        )
                    }
                }
            }
        }
    }
    val dialog = panelDialogBuilder()
        .setTitle(getString(R.string.dikciz_archived_apps))
        .setView(ScrollView(this).apply { addView(column) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showHiddenAppsDialog(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    val hidden = configuration.frecency.hidden
    val launchable = launchableApps().associateBy { it.component.packageName }
    val column = createPanelColumn().apply {
        if (hidden.isEmpty()) {
            addView(createPanelSubtitle(
                getString(R.string.dikciz_no_hidden_apps),
            ))
        }
        hidden.forEachIndexed { index, packageName ->
            val label = launchable[packageName]?.label ?: packageName
            addView(
                createPanelRouteButton(
                    label = getString(R.string.dikciz_unhide_named, label),
                    iconResourceID = NO_DRAWABLE,
                    isDestructive = false,
                ) {
                    val application = launchable[packageName]
                    withSettingsBackPreserved {
                    if (application != null) {
                        setAppHidden(application, false)
                    } else {
                        updateConfiguration { current ->
                            current.copy(
                                frecency = current.frecency.copy(
                                    hidden = current.frecency.hidden -
                                        packageName,
                                ),
                            )
                        }
                        configureLauncherControl()
                        refreshDock(userInitiated = true)
                    }
                    }
                    showHiddenAppsDialog(settingsBack = SettingsBack.Keep)
                }.also { button ->
                    // Index-based ID: the package name must not
                    // ride the semantic ID into a scoped snapshot.
                    registerAutomationView(
                        "$SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX$index", button,
                    )
                },
                panelRouteLayoutParameters(),
            )
        }
    }
    val dialog = panelDialogBuilder()
        .setTitle(getString(R.string.dikciz_hidden_apps))
        .setView(ScrollView(this).apply { addView(column) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) { publishAutomationUIRendered() }
}

internal fun DikcizHomeActivity.showDockModePicker(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    val effectiveMode =
        DikcizProfiles.effectiveChrome(configuration).dockMode
    val override =
        DikcizProfiles.activeDockModeOverride(configuration)
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
    }
    if (override != null) {
        form.addView(TextView(this).apply {
            text = getString(
                R.string.dikciz_settings_dock_mode_profile_override,
                override.title,
            )
            setPadding(
                NO_PADDING, standardPadding(),
                NO_PADDING, standardPadding(),
            )
        })
    }
    // Recents is the taskbar (SURF-T): stable recency slots,
    // two smart picks, a reason under each icon by default.
    // The reasons switch is in Settings > Dock
    // (dockShowReasons, SURF-CFG); other modes unchanged.
    form.addView(TextView(this).apply {
        text = getString(
            R.string.dikciz_dock_recents_taskbar_description,
        )
        setPadding(
            NO_PADDING, standardPadding(),
            NO_PADDING, standardPadding(),
        )
    })
    lateinit var dialog: AlertDialog
    DikcizDockMode.entries.forEach { mode ->
        form.addView(Button(this).apply {
            val label = getString(dockModeLabelResourceID(mode))
            text = if (mode == effectiveMode) {
                "$label ✓"
            } else {
                label
            }
            // TalkBack: the checkmark is visual only, so
            // announce the current selection explicitly.
            isSelected = mode == effectiveMode
            contentDescription = if (mode == effectiveMode) {
                getString(
                    R.string.dikciz_picker_option_selected,
                    label,
                )
            } else {
                label
            }
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isAllCaps = false
            setOnClickListener {
                val saved = withSettingsBackPreserved {
                    updateConfiguration { current ->
                        DikcizProfiles.withEffectiveDockMode(
                            current, mode,
                        )
                    }
                }
                if (!saved) {
                    Toast.makeText(
                        this@showDockModePicker,
                        R.string.dikciz_settings_dock_mode_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setOnClickListener
                }
                refreshDock(userInitiated = true)
                if (!popSettingsBack()) dialog.dismiss()
            }
            registerAutomationView(
                "dock-mode:${mode.persistedValue}", this,
            )
        })
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_settings_dock_mode_title)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        automationViews.keys.removeAll { key ->
            key.startsWith("dock-mode:")
        }
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.homeReturnModeLabel(
    mode: DikcizHomeReturnPageMode,
    configuration: HomeConfiguration,
): String = when (mode) {
    DikcizHomeReturnPageMode.OriginalPage ->
        getString(R.string.dikciz_home_return_original)
    DikcizHomeReturnPageMode.ChosenPage -> getString(
        R.string.dikciz_home_return_chosen,
        configuration.pages.firstOrNull { page ->
            page.id == configuration.homePageID
        }?.title ?: configuration.homePageID,
    )
}

/**
 * Home-return page picker: Original page (default, the
 * page the owner left) vs Chosen home page. Persists
 * through the existing chrome.rememberLastPage field —
 * the same field MCP chromeGet/chromeSet expose — so UI
 * and MCP can never disagree, and the default value is
 * omitted from JSON for downgrade safety.
 */
internal fun DikcizHomeActivity.showHomeReturnPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val configuration = homeConfiguration ?: return
    val currentMode = DikcizHomeReturnPageMode
        .fromRememberLastPage(
            configuration.chrome.rememberLastPage,
        )
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
    }
    form.addView(TextView(this).apply {
        text = getString(
            R.string.dikciz_settings_home_return_hint,
        )
        setPadding(
            NO_PADDING, standardPadding(),
            NO_PADDING, standardPadding(),
        )
    })
    lateinit var dialog: AlertDialog
    DikcizHomeReturnPageMode.entries.forEach { mode ->
        form.addView(Button(this).apply {
            val label = homeReturnModeLabel(mode, configuration)
            text = if (mode == currentMode) {
                "$label \u2713"
            } else {
                label
            }
            // TalkBack: the checkmark is visual only, so
            // announce the current selection explicitly.
            isSelected = mode == currentMode
            contentDescription = if (mode == currentMode) {
                getString(
                    R.string.dikciz_picker_option_selected,
                    label,
                )
            } else {
                label
            }
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isAllCaps = false
            setOnClickListener {
                val saved = withSettingsBackPreserved {
                    updateConfiguration { current ->
                        current.copy(
                            chrome = current.chrome.copy(
                                rememberLastPage =
                                    mode.rememberLastPage,
                            ),
                        )
                    }
                }
                if (!saved) {
                    Toast.makeText(
                        this@showHomeReturnPicker,
                        R.string
                            .dikciz_settings_home_return_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setOnClickListener
                }
                if (!popSettingsBack()) dialog.dismiss()
            }
            registerAutomationView(
                "home-return:" + when (mode) {
                    DikcizHomeReturnPageMode.OriginalPage ->
                        "original"
                    DikcizHomeReturnPageMode.ChosenPage ->
                        "chosen"
                },
                this,
            )
        })
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_settings_home_return_title)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        automationViews.keys.removeAll { key ->
            key.startsWith("home-return:")
        }
        publishAutomationUIRendered()
    }
}
