package org.fossify.home.dikciz.ui

import android.content.Context
import android.content.res.ColorStateList
import android.widget.ImageView
import org.fossify.home.R

/**
 * PL-1.4 line icons: 60 Material Symbols Rounded
 * (Apache 2.0, licence in assets/licenses), 24dp, tinted by
 * role at use. One family everywhere; surfaces never draw
 * their own glyphs.
 */
internal enum class UiIcon(val drawableRes: Int) {
    Accessibility(R.drawable.ui_accessibility),
    Add(R.drawable.ui_add),
    Apps(R.drawable.ui_apps),
    Archive(R.drawable.ui_archive),
    ArrowBack(R.drawable.ui_arrow_back),
    ArrowForward(R.drawable.ui_arrow_forward),
    Block(R.drawable.ui_block),
    Category(R.drawable.ui_category),
    Check(R.drawable.ui_check),
    ChevronLeft(R.drawable.ui_chevron_left),
    ChevronRight(R.drawable.ui_chevron_right),
    Close(R.drawable.ui_close),
    ContentCopy(R.drawable.ui_content_copy),
    DarkMode(R.drawable.ui_dark_mode),
    Delete(R.drawable.ui_delete),
    Download(R.drawable.ui_download),
    DragHandle(R.drawable.ui_drag_handle),
    Edit(R.drawable.ui_edit),
    Error(R.drawable.ui_error),
    ExpandLess(R.drawable.ui_expand_less),
    ExpandMore(R.drawable.ui_expand_more),
    Favorite(R.drawable.ui_favorite),
    Folder(R.drawable.ui_folder),
    FolderOpen(R.drawable.ui_folder_open),
    GridView(R.drawable.ui_grid_view),
    Help(R.drawable.ui_help),
    History(R.drawable.ui_history),
    Home(R.drawable.ui_home),
    Info(R.drawable.ui_info),
    Keyboard(R.drawable.ui_keyboard),
    Label(R.drawable.ui_label),
    LightMode(R.drawable.ui_light_mode),
    Lock(R.drawable.ui_lock),
    LockOpen(R.drawable.ui_lock_open),
    MoreHoriz(R.drawable.ui_more_horiz),
    MoreVert(R.drawable.ui_more_vert),
    Notifications(R.drawable.ui_notifications),
    NotificationsOff(R.drawable.ui_notifications_off),
    OpenInNew(R.drawable.ui_open_in_new),
    Palette(R.drawable.ui_palette),
    PushPin(R.drawable.ui_push_pin),
    Refresh(R.drawable.ui_refresh),
    Remove(R.drawable.ui_remove),
    Schedule(R.drawable.ui_schedule),
    Search(R.drawable.ui_search),
    Settings(R.drawable.ui_settings),
    SettingsBackupRestore(R.drawable.ui_settings_backup_restore),
    Share(R.drawable.ui_share),
    Sort(R.drawable.ui_sort),
    Star(R.drawable.ui_star),
    Tune(R.drawable.ui_tune),
    Undo(R.drawable.ui_undo),
    Upload(R.drawable.ui_upload),
    ViewList(R.drawable.ui_view_list),
    Visibility(R.drawable.ui_visibility),
    VisibilityOff(R.drawable.ui_visibility_off),
    Wallpaper(R.drawable.ui_wallpaper),
    Warning(R.drawable.ui_warning),
    Widgets(R.drawable.ui_widgets),
    Work(R.drawable.ui_work),
    ;

    fun imageView(
        context: Context,
        tint: Int = UiTheme.current.onSurface,
        sizeDp: Int = UiSize.LINE_ICON_DP,
        description: CharSequence? = null,
    ): ImageView = ImageView(context).apply {
        setImageResource(drawableRes)
        imageTintList = ColorStateList.valueOf(tint)
        contentDescription = description
        importantForAccessibility = if (description == null) {
            android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        } else {
            android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val size = uiDp(sizeDp)
        layoutParams = android.view.ViewGroup.LayoutParams(size, size)
    }
}
