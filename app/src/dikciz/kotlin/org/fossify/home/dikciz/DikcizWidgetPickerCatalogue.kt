package org.fossify.home.dikciz

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import kotlin.math.ceil
import org.fossify.home.R

/**
 * Pure widget asked-size estimator (PL-6.6): translates Android widget
 * metadata (`targetCellWidth`/`targetCellHeight` or `minWidth`/`minHeight`)
 * into a grid span clamped to [grid]. No Android types.
 */
internal object WidgetSpanEstimator {
    fun askedSpan(
        minWidthDp: Int,
        minHeightDp: Int,
        targetCellWidth: Int = 0,
        targetCellHeight: Int = 0,
        cellWidthDp: Float = DEFAULT_CELL_WIDTH_DP,
        cellHeightDp: Float = DEFAULT_CELL_HEIGHT_DP,
        grid: DikcizNativeGrid = DikcizNativeGrid.BUNDLED_DEFAULT,
    ): DikcizGridSpan {
        val safeCellW = cellWidthDp.takeIf { it.isFinite() && it > 0f } ?: DEFAULT_CELL_WIDTH_DP
        val safeCellH = cellHeightDp.takeIf { it.isFinite() && it > 0f } ?: DEFAULT_CELL_HEIGHT_DP
        // Android targetCellWidth assumes a 4-5 col desktop grid; scale to our grid's column lattice.
        val latticeCols = DikcizWidgetSpans.app(grid).columnSpan.coerceAtLeast(1)
        val cols = when {
            targetCellWidth > 0 -> (targetCellWidth * latticeCols).coerceIn(1, grid.columns)
            minWidthDp > 0 -> ceil(minWidthDp / safeCellW).toInt().coerceIn(1, grid.columns)
            else -> DikcizWidgetSpans.PROVIDER.columnSpan.coerceIn(1, grid.columns)
        }
        val rows = when {
            targetCellHeight > 0 -> targetCellHeight.coerceIn(1, grid.rows)
            minHeightDp > 0 -> ceil(minHeightDp / safeCellH).toInt().coerceIn(1, grid.rows)
            else -> DikcizWidgetSpans.PROVIDER.rowSpan.coerceIn(1, grid.rows)
        }
        return DikcizGridSpan(cols, rows)
    }

    fun sizeText(span: DikcizGridSpan): String = "${span.columnSpan} × ${span.rowSpan}"

    private const val DEFAULT_CELL_WIDTH_DP = 48f
    private const val DEFAULT_CELL_HEIGHT_DP = 88f
}

internal class DikcizWidgetPickerCatalogue(
    private val context: Context,
    private val appWidgetManager: AppWidgetManager,
    private val logger: DikcizLogger,
    private val loadLaunchableApps: () -> List<DikcizLaunchableApp>,
) {
    fun widgetPickerCategories(
        htmlPackages: List<DikcizHtmlWidgetPackage>,
        grid: DikcizNativeGrid = DikcizNativeGrid.BUNDLED_DEFAULT,
        cellWidthDp: Float = DEFAULT_CELL_WIDTH_DP,
        cellHeightDp: Float = DEFAULT_CELL_HEIGHT_DP,
    ): List<WidgetPickerCategory> {
        val nativeEntries = buildList<WidgetPickerEntry> {
            addAll(htmlPackages.map(::HtmlWidgetPickerEntry))
            add(
                NativeWidgetPickerEntry(
                    type = NativeWidgetType.Html,
                    label = context.getString(R.string.dikciz_html_widget_title),
                    description = context.getString(R.string.dikciz_html_widget_description),
                    askedSpan = DikcizWidgetSpans.HTML.boundedBy(grid),
                ),
            )
            add(
                NativeWidgetPickerEntry(
                    type = NativeWidgetType.Suggestions,
                    label = context.getString(R.string.dikciz_suggestions_title),
                    description = context.getString(R.string.dikciz_suggestions_widget_description),
                    askedSpan = DikcizWidgetSpans.SUGGESTIONS.boundedBy(grid),
                ),
            )
            // NS-2 (D2, slim grandfather): the Categories
            // widget is no longer offered in the picker —
            // categories live in the app drawer. Placed
            // widgets keep parsing, rendering, editing and
            // backing up exactly as before; restoring this
            // one entry is the whole revert if the owner
            // overrides D2.
        }
        val dikcizCategory = WidgetPickerCategory(
            automationID = PICKER_CATEGORY_DIKCIZ,
            label = context.getString(R.string.dikciz_widget_picker_frecency_section),
            icon = context.applicationInfo.loadIcon(context.packageManager),
            entries = nativeEntries,
        )
        val (personalApps, workApps) = pickerWidgetApplicationsByProfile(
            grid = grid,
            cellWidthDp = cellWidthDp,
            cellHeightDp = cellHeightDp,
        )
        // PL-6.6 ordering: Android widgets by app -> Work widgets (own section) -> Frecency widgets.
        return buildList {
            if (personalApps.isNotEmpty()) {
                add(
                    WidgetPickerCategory(
                        automationID = PICKER_CATEGORY_APPS,
                        label = context.getString(R.string.dikciz_widget_picker_apps_category),
                        icon = context.packageManager.defaultActivityIcon,
                        entries = emptyList(),
                        applications = personalApps,
                    ),
                )
            }
            if (workApps.isNotEmpty()) {
                add(
                    WidgetPickerCategory(
                        automationID = PICKER_CATEGORY_WORK,
                        label = context.getString(R.string.dikciz_widget_picker_work_section),
                        icon = context.packageManager.defaultActivityIcon,
                        entries = emptyList(),
                        applications = workApps,
                        isWorkSection = true,
                    ),
                )
            }
            add(dikcizCategory)
        }
    }

    fun appShortcutPickerCategories(): List<WidgetPickerCategory> {
        return loadLaunchableApps()
            .groupBy { application -> application.component.packageName }
            .mapNotNull(::appShortcutPickerCategory)
    }

    fun providerWidgetTitle(providerInfo: AppWidgetProviderInfo): String {
        return providerInfo.loadLabel(context.packageManager)?.toString().orEmpty()
            .ifBlank { providerInfo.provider.className }
    }

    fun providerWidgetDescription(providerInfo: AppWidgetProviderInfo): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val loaded = runCatching {
                providerInfo.loadDescription(context)?.toString()?.trim().orEmpty()
            }.getOrDefault("")
            if (loaded.isNotEmpty()) return loaded
        }
        return ""
    }

    fun providerWidgetAskedSpan(
        providerInfo: AppWidgetProviderInfo,
        grid: DikcizNativeGrid = DikcizNativeGrid.BUNDLED_DEFAULT,
        cellWidthDp: Float = DEFAULT_CELL_WIDTH_DP,
        cellHeightDp: Float = DEFAULT_CELL_HEIGHT_DP,
    ): DikcizGridSpan {
        val targetW = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            providerInfo.targetCellWidth
        } else {
            0
        }
        val targetH = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            providerInfo.targetCellHeight
        } else {
            0
        }
        return WidgetSpanEstimator.askedSpan(
            minWidthDp = providerInfo.minWidth,
            minHeightDp = providerInfo.minHeight,
            targetCellWidth = targetW,
            targetCellHeight = targetH,
            cellWidthDp = cellWidthDp,
            cellHeightDp = cellHeightDp,
            grid = grid,
        )
    }

    fun categoryMatchesQuery(
        category: WidgetPickerCategory,
        entry: WidgetPickerEntry,
        query: String,
    ): Boolean {
        if (query.isBlank()) {
            return true
        }
        return category.label.contains(query, ignoreCase = true) ||
            entry.label.contains(query, ignoreCase = true) ||
            entry.description.contains(query, ignoreCase = true)
    }

    fun applicationMatchesQuery(
        category: WidgetPickerCategory,
        application: WidgetPickerApplication,
        query: String,
    ): Boolean {
        if (query.isBlank()) {
            return true
        }
        return category.label.contains(query, ignoreCase = true) ||
            application.label.contains(query, ignoreCase = true) ||
            application.entries.any { entry ->
                entry.label.contains(query, ignoreCase = true) ||
                    entry.description.contains(query, ignoreCase = true)
            }
    }

    private fun pickerWidgetApplicationsByProfile(
        grid: DikcizNativeGrid,
        cellWidthDp: Float,
        cellHeightDp: Float,
    ): Pair<List<WidgetPickerApplication>, List<WidgetPickerApplication>> {
        val myHandle = Process.myUserHandle()
        val userManager = context.getSystemService(UserManager::class.java)
        val profiles: List<UserHandle> = runCatching {
            userManager?.userProfiles?.takeIf { it.isNotEmpty() }
        }.getOrNull() ?: listOf(myHandle)

        val personal = mutableListOf<WidgetPickerApplication>()
        val work = mutableListOf<WidgetPickerApplication>()

        for (profile in profiles) {
            val isWork = profile != myHandle
            val serial = if (isWork) {
                runCatching { userManager?.getSerialNumberForUser(profile) }.getOrNull()
                    ?: AppTargetKey.PERSONAL_USER_SERIAL
            } else {
                AppTargetKey.PERSONAL_USER_SERIAL
            }
            val rawProviders = runCatching {
                appWidgetManager.getInstalledProvidersForProfile(profile)
            }.getOrElse {
                if (!isWork) appWidgetManager.installedProviders else emptyList()
            }
            val providersByPackage = rawProviders
                .asSequence()
                .filter { providerInfo -> providerInfo.provider.packageName != context.packageName }
                .map { info ->
                    providerWidgetPickerEntry(
                        providerInfo = info,
                        grid = grid,
                        cellWidthDp = cellWidthDp,
                        cellHeightDp = cellHeightDp,
                        isWorkProfile = isWork,
                        userSerialNumber = serial,
                    )
                }
                .groupBy { entry -> entry.providerInfo.provider.packageName }
            val apps = providersByPackage.mapNotNull { (packageName, providers) ->
                pickerWidgetApplication(
                    packageName = packageName,
                    providers = providers,
                    isWorkProfile = isWork,
                    userSerialNumber = serial,
                    profile = profile,
                )
            }
            if (isWork) {
                work += apps
            } else {
                personal += apps
            }
        }
        val comparator = compareBy<WidgetPickerApplication, String>(String.CASE_INSENSITIVE_ORDER) {
            it.label
        }
        return personal.sortedWith(comparator) to work.sortedWith(comparator)
    }

    private fun pickerWidgetApplication(
        packageName: String,
        providers: List<ProviderWidgetPickerEntry>,
        isWorkProfile: Boolean,
        userSerialNumber: Long,
        profile: UserHandle,
    ): WidgetPickerApplication? {
        val applicationInfo = try {
            context.packageManager.getApplicationInfo(packageName, NO_PACKAGE_MANAGER_FLAGS)
        } catch (exception: PackageManager.NameNotFoundException) {
            logger.warn(
                EVENT_WIDGET_PICKER_CATEGORY_SKIPPED,
                mapOf(
                    FIELD_COMPONENT_PACKAGE to packageName,
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                ),
            )
            return null
        }
        val label = context.packageManager.getApplicationLabel(applicationInfo).toString().trim()
        if (label.isEmpty()) {
            logger.warn(
                EVENT_WIDGET_PICKER_CATEGORY_SKIPPED,
                mapOf(FIELD_COMPONENT_PACKAGE to packageName),
            )
            return null
        }
        val baseIcon = context.packageManager.getApplicationIcon(applicationInfo)
        val icon = if (isWorkProfile) {
            runCatching { context.packageManager.getUserBadgedIcon(baseIcon, profile) }
                .getOrDefault(baseIcon)
        } else {
            baseIcon
        }
        return WidgetPickerApplication(
            packageName = packageName,
            label = label,
            icon = icon,
            providers = providers.sortedWith(
                compareBy(String.CASE_INSENSITIVE_ORDER) { entry -> entry.label },
            ),
            isWorkProfile = isWorkProfile,
            userSerialNumber = userSerialNumber,
        )
    }

    private fun providerWidgetPickerEntry(
        providerInfo: AppWidgetProviderInfo,
        grid: DikcizNativeGrid,
        cellWidthDp: Float,
        cellHeightDp: Float,
        isWorkProfile: Boolean,
        userSerialNumber: Long,
    ): ProviderWidgetPickerEntry {
        return ProviderWidgetPickerEntry(
            providerInfo = providerInfo,
            label = providerWidgetTitle(providerInfo),
            preview = providerWidgetPreview(providerInfo),
            description = providerWidgetDescription(providerInfo),
            askedSpan = providerWidgetAskedSpan(providerInfo, grid, cellWidthDp, cellHeightDp),
            isWorkProfile = isWorkProfile,
            userSerialNumber = userSerialNumber,
            previewLayoutResId = providerWidgetPreviewLayout(providerInfo, isWorkProfile),
        )
    }

    /**
     * RemoteViews can only load a package for the current user, so a work widget keeps its
     * preview picture rather than risk the personal copy's resources.
     */
    private fun providerWidgetPreviewLayout(providerInfo: AppWidgetProviderInfo, isWorkProfile: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || isWorkProfile) return 0
        return providerInfo.previewLayout
    }

    private fun providerWidgetPreview(providerInfo: AppWidgetProviderInfo): Drawable? {
        return try {
            providerInfo.loadPreviewImage(context, context.resources.displayMetrics.densityDpi)
        } catch (exception: Resources.NotFoundException) {
            logger.warn(
                EVENT_WIDGET_PICKER_PREVIEW_UNAVAILABLE,
                mapOf(
                    FIELD_COMPONENT_PACKAGE to providerInfo.provider.packageName,
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                ),
            )
            null
        } catch (exception: SecurityException) {
            logger.warn(
                EVENT_WIDGET_PICKER_PREVIEW_UNAVAILABLE,
                mapOf(
                    FIELD_COMPONENT_PACKAGE to providerInfo.provider.packageName,
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                ),
            )
            null
        }
    }

    private fun appShortcutPickerCategory(
        packageEntry: Map.Entry<String, List<DikcizLaunchableApp>>,
    ): WidgetPickerCategory? {
        val packageName = packageEntry.key
        val applicationInfo = try {
            context.packageManager.getApplicationInfo(packageName, NO_PACKAGE_MANAGER_FLAGS)
        } catch (exception: PackageManager.NameNotFoundException) {
            logger.warn(
                EVENT_APP_SHORTCUT_CATEGORY_SKIPPED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            return null
        }
        return WidgetPickerCategory(
            automationID = packageName,
            label = context.packageManager.getApplicationLabel(applicationInfo).toString(),
            icon = context.packageManager.getApplicationIcon(applicationInfo),
            entries = packageEntry.value.map(::AppWidgetPickerEntry),
        )
    }

    private companion object {
        const val DEFAULT_CELL_WIDTH_DP = 48f
        const val DEFAULT_CELL_HEIGHT_DP = 88f
        const val EVENT_APP_SHORTCUT_CATEGORY_SKIPPED = "app_shortcut_category_skipped"
        const val EVENT_WIDGET_PICKER_CATEGORY_SKIPPED = "widget_picker_category_skipped"
        const val EVENT_WIDGET_PICKER_PREVIEW_UNAVAILABLE = "widget_picker_preview_unavailable"
        const val FIELD_COMPONENT_PACKAGE = "component_package"
        const val FIELD_ERROR_CLASS = "error_class"
        const val NO_PACKAGE_MANAGER_FLAGS = 0
        const val PICKER_CATEGORY_APPS = "apps"
        const val PICKER_CATEGORY_WORK = "work"
        const val PICKER_CATEGORY_DIKCIZ = "dikciz"
    }
}
