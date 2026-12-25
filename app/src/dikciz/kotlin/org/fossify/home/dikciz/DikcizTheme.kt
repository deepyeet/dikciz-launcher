package org.fossify.home.dikciz

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.AtomicFile
import java.io.File
import java.nio.charset.StandardCharsets
import org.json.JSONException
import org.json.JSONObject

internal data class DikcizTheme(
    val id: String,
    val title: String,
    val launcherBackground: DikcizLauncherBackground,
    val widgetStyle: DikcizStyle,
)

internal data class DikcizRejectedTheme(
    val fileName: String,
    val reason: String,
)

internal data class DikcizThemeCatalog(
    val themes: List<DikcizTheme>,
    val rejectedThemeCount: Int,
    val rejectedThemes: List<DikcizRejectedTheme> = emptyList(),
)

internal enum class DikcizThemeState {
    None,
    Clean,
    Missing,
    Modified,
}

internal class DikcizThemeStore(
    private val context: Context,
    private val themeDirectory: File,
) {
    fun loadDefaultBundledTheme(): DikcizTheme = loadBundledTheme(DEFAULT_BUNDLED_THEME_ID)

    fun loadBundledTheme(themeID: String): DikcizTheme {
        if (!THEME_ID_PATTERN.matches(themeID)) {
            throw HomeConfigException("bundled theme ID is invalid")
        }
        val assetName = "$themeID$THEME_FILE_SUFFIX"
        return readTheme(themeID, readBundledThemeContent(assetName))
    }

    fun loadCatalog(): DikcizThemeCatalog {
        ensureThemeDirectory()
        installBundledThemes()
        var rejectedThemeCount = 0
        val rejectedThemes = mutableListOf<DikcizRejectedTheme>()
        val themes = themeDirectory.listFiles().orEmpty()
            .asSequence()
            .filter { file -> file.isFile && file.extension.equals(THEME_FILE_EXTENSION, ignoreCase = true) }
            .filter { file -> THEME_ID_PATTERN.matches(file.nameWithoutExtension) }
            .sortedBy { file -> file.name.lowercase() }
            .mapNotNull { file ->
                try {
                    readTheme(file)
                } catch (exception: HomeConfigException) {
                    rejectedThemeCount += 1
                    rejectedThemes += DikcizRejectedTheme(
                        fileName = file.name,
                        reason = exception.message ?: "theme file could not be read",
                    )
                    null
                }
            }
            .toList()
        // P4-T5b: System and Material You are synthesized,
        // never files, and only ever opt-in from the picker.
        return DikcizThemeCatalog(
            dikcizThemeCatalogThemes(
                themes, dynamicThemesFor(context),
            ),
            rejectedThemeCount,
            rejectedThemes,
        )
    }

    private fun ensureThemeDirectory() {
        if (themeDirectory.exists() && !themeDirectory.isDirectory) {
            throw HomeConfigException("themes directory is unavailable")
        }
        if (!themeDirectory.exists() && !themeDirectory.mkdirs()) {
            throw HomeConfigException("themes directory could not be created")
        }
    }

    private fun installBundledThemes() {
        bundledThemeNames()
            .filter { name -> name.endsWith(THEME_FILE_SUFFIX) }
            .sorted()
            .forEach { name ->
                val target = File(themeDirectory, name)
                if (target.exists()) {
                    return@forEach
                }
                writeTheme(target, readBundledThemeContent(name))
            }
    }

    // detekt: boundary - any asset-listing failure converts to HomeConfigException
    @Suppress("TooGenericExceptionCaught")
    private fun bundledThemeNames(): List<String> {
        return try {
            context.assets.list(BUNDLED_THEME_DIRECTORY)
                ?.map { name -> name }
                ?: emptyList()
        } catch (exception: Exception) {
            throw HomeConfigException("bundled themes are unavailable", exception)
        }
    }

    // detekt: boundary - any bundled-theme read failure converts to HomeConfigException
    @Suppress("TooGenericExceptionCaught")
    private fun readBundledThemeContent(name: String): String {
        return try {
            context.assets.open("$BUNDLED_THEME_DIRECTORY/$name")
                .bufferedReader(StandardCharsets.UTF_8)
                .use { reader -> reader.readText() }
        } catch (exception: Exception) {
            throw HomeConfigException("bundled theme could not be read", exception)
        }
    }

    // detekt: boundary - any theme install failure converts to HomeConfigException after failWrite
    @Suppress("TooGenericExceptionCaught")
    private fun writeTheme(target: File, content: String) {
        val atomicFile = AtomicFile(target)
        val output = try {
            atomicFile.startWrite()
        } catch (exception: Exception) {
            throw HomeConfigException("theme could not be installed", exception)
        }
        try {
            output.write(content.toByteArray(StandardCharsets.UTF_8))
            atomicFile.finishWrite(output)
        } catch (exception: Exception) {
            atomicFile.failWrite(output)
            throw HomeConfigException("theme could not be installed", exception)
        }
    }

    // detekt: boundary - any theme file read failure converts to HomeConfigException (catalog counts it rejected)
    @Suppress("TooGenericExceptionCaught")
    private fun readTheme(file: File): DikcizTheme {
        if (file.length() > MAXIMUM_THEME_DOCUMENT_BYTES) {
            throw HomeConfigException("theme exceeds the size limit")
        }
        val content = try {
            file.readText(StandardCharsets.UTF_8)
        } catch (exception: Exception) {
            throw HomeConfigException("theme could not be read", exception)
        }
        return readTheme(file.nameWithoutExtension, content)
    }

    // detekt: boundary - untrusted theme JSON: any parser failure converts to HomeConfigException (catalog counts it rejected)
    @Suppress("TooGenericExceptionCaught")
    private fun readTheme(themeID: String, content: String): DikcizTheme {
        val document = try {
            JSONObject(content)
        } catch (exception: JSONException) {
            throw HomeConfigException("theme is not valid JSON", exception)
        } catch (exception: Exception) {
            throw HomeConfigException("theme could not be read", exception)
        }
        document.requireOnlyThemeKeys(THEME_KEYS)
        val version = document.requireThemeInteger(THEME_VERSION_KEY)
        if (version != CURRENT_THEME_VERSION) {
            throw HomeConfigException("theme has an unsupported version")
        }
        val title = document.requireThemeTitle(THEME_TITLE_KEY)
        return DikcizTheme(
            id = themeID,
            title = title,
            launcherBackground = DikcizLauncherBackgroundCodec.parseRequired(document, "theme.$themeID"),
            widgetStyle = DikcizStyleCodec.parseRequiredThemeWidgetStyle(document, "theme.$themeID"),
        )
    }

    private fun JSONObject.requireOnlyThemeKeys(allowedKeys: Set<String>) {
        val iterator = keys()
        while (iterator.hasNext()) {
            if (iterator.next() !in allowedKeys) {
                throw HomeConfigException("theme contains an unsupported field")
            }
        }
    }

    private fun JSONObject.requireThemeInteger(key: String): Int {
        if (!has(key) || isNull(key)) {
            throw HomeConfigException("theme version is required")
        }
        val value = get(key)
        if (value !is Number || value.toLong().toDouble() != value.toDouble()) {
            throw HomeConfigException("theme version must be an integer")
        }
        return value.toInt()
    }

    private fun JSONObject.requireThemeTitle(key: String): String {
        if (!has(key) || isNull(key)) {
            throw HomeConfigException("theme title is required")
        }
        val value = get(key)
        if (
            value !is String ||
            value.isBlank() ||
            value.length > MAXIMUM_THEME_TITLE_CHARACTERS ||
            value.contains(NUL_CHARACTER)
        ) {
            throw HomeConfigException("theme title is invalid")
        }
        return value.trim()
    }

    private companion object {
        const val BUNDLED_THEME_DIRECTORY = "themes"
        const val CURRENT_THEME_VERSION = 1
        const val DEFAULT_BUNDLED_THEME_ID = "dikciz-dark"
        const val MAXIMUM_THEME_DOCUMENT_BYTES = 65_536
        const val MAXIMUM_THEME_TITLE_CHARACTERS = 120
        const val NUL_CHARACTER = '\u0000'
        const val THEME_FILE_EXTENSION = "json"
        const val THEME_FILE_SUFFIX = ".$THEME_FILE_EXTENSION"
        const val THEME_TITLE_KEY = "title"
        const val THEME_VERSION_KEY = "version"
        val THEME_ID_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_.-]*$")
        val THEME_KEYS = setOf(
            THEME_VERSION_KEY,
            THEME_TITLE_KEY,
            DikcizLauncherBackgroundCodec.BACKGROUND_KEY,
            DikcizStyleCodec.THEME_WIDGET_STYLE_KEY,
        )
    }
}

/**
 * Catalog merge (N10): synthesized System/Material You
 * win over same-named user theme files
 * (`system.json`/`material-you.json`), which would
 * otherwise shadow them in first-match resolution and
 * duplicate in the picker.
 */
internal fun dikcizThemeCatalogThemes(
    fileThemes: List<DikcizTheme>,
    dynamicThemes: List<DikcizTheme>,
): List<DikcizTheme> {
    val dynamicIDs = dynamicThemes.map { it.id }.toSet()
    return fileThemes.filter { it.id !in dynamicIDs } +
        dynamicThemes
}

internal fun HomeConfiguration.applyTheme(theme: DikcizTheme): HomeConfiguration {
    return copy(
        selectedThemeID = theme.id,
        launcherBackground = null,
        styleDefaults = DikcizStyleDefaults(),
        pages = pages.map { page ->
            page.copy(
                widgets = page.widgets.map(HomeWidget::withoutStyleOverride),
            )
        },
    )
}

internal fun HomeConfiguration.themeState(catalog: DikcizThemeCatalog): DikcizThemeState {
    val themeID = selectedThemeID ?: return DikcizThemeState.None
    val theme = catalog.themes.firstOrNull { candidate -> candidate.id == themeID }
        ?: return DikcizThemeState.Missing
    if (launcherBackground != null || styleDefaults != DikcizStyleDefaults()) {
        return DikcizThemeState.Modified
    }
    val hasWidgetOverrides = pages.any { page ->
        page.widgets.any { widget -> widget.style != null }
    }
    return if (hasWidgetOverrides) DikcizThemeState.Modified else DikcizThemeState.Clean
}

internal val DikcizThemeState.persistedValue: String
    get() = when (this) {
        DikcizThemeState.None -> "none"
        DikcizThemeState.Clean -> "clean"
        DikcizThemeState.Missing -> "missing"
        DikcizThemeState.Modified -> "modified"
    }

internal fun HomeConfiguration.themeWidgetCount(): Int {
    return pages.sumOf { page -> page.widgets.size }
}

private fun HomeWidget.withoutStyleOverride(): HomeWidget {
    return when (this) {
        is HtmlHomeWidget -> copy(style = null)
        is AppHomeWidget -> copy(style = null)
        is AppGroupHomeWidget -> copy(style = null)
        is ProviderHomeWidget -> copy(style = null)
        is SuggestionsHomeWidget -> copy(style = null)
        is CategoriesHomeWidget -> copy(style = null)
        is QuarantinedHomeWidget -> this
    }
}

/**
 * P4-T5b dynamic themes: System follows the device
 * light/dark setting; Material You (Android 12+, API 31)
 * derives from the system dynamic palette and falls back
 * to System before that, and whenever the derived colours
 * would fail the T5a contrast checker. Proposed colours:
 * the owner picks from screenshots later; every palette
 * here passes WCAG AA for text and the 10sp reason line
 * (4.5:1) and icons/borders (3:1), pinned by test.
 */
internal object DikcizDynamicThemes {
    const val SYSTEM_ID = "system"
    const val MATERIAL_YOU_ID = "material-you"

    data class Palette(
        val background: String,
        val surface: String,
        val border: String,
        val text: String,
    )

    val SYSTEM_DARK = Palette(
        "#101318", "#1C2532", "#6E8BAD", "#F5F7FA",
    )
    val SYSTEM_LIGHT = Palette(
        "#EEF1F6", "#FFFFFF", "#3D5A80", "#141A24",
    )

    fun systemPalette(night: Boolean): Palette =
        if (night) SYSTEM_DARK else SYSTEM_LIGHT

    fun theme(
        id: String,
        title: String,
        palette: Palette,
    ): DikcizTheme = DikcizTheme(
        id = id,
        title = title,
        launcherBackground = DikcizLauncherBackground(
            color = palette.background,
        ),
        widgetStyle = DikcizStyle(
            background = DikcizBackgroundStyle(
                color = palette.surface, opacity = 1.0,
            ),
            border = DikcizBorderStyle(
                color = palette.border,
                radiusDP = 16,
                widths = DikcizBoxEdges(all = 2),
            ),
            margin = DikcizBoxEdges(all = 4),
            padding = DikcizBoxEdges(all = 8),
            text = DikcizTextStyle(
                color = palette.text,
                font = DikcizFontSelection(
                    id = "inter",
                    source = DikcizFontSource.Bundled,
                ),
                sizeSP = 16,
            ),
        ),
    )

    /** Every rendered pair, for the T5a checker. */
    fun pairs(palette: Palette): List<ThemeColorPair> {
        fun pair(
            name: String,
            foreground: String,
            background: String,
            kind: ThemePairKind,
            sizeSp: Float = 16f,
        ) = ThemeColorPair(
            name = name,
            foregroundArgb =
                DikcizThemeContrast.parseHexColor(foreground),
            backgroundArgb =
                DikcizThemeContrast.parseHexColor(background),
            kind = kind,
            sizeSp = sizeSp,
        )
        return listOf(
            pair(
                "text-on-surface", palette.text,
                palette.surface, ThemePairKind.Text,
            ),
            pair(
                "text-on-background", palette.text,
                palette.background, ThemePairKind.Text,
            ),
            pair(
                "reason-on-surface", palette.text,
                palette.surface, ThemePairKind.ReasonLine,
                sizeSp = 10f,
            ),
            pair(
                "reason-on-background", palette.text,
                palette.background, ThemePairKind.ReasonLine,
                sizeSp = 10f,
            ),
            pair(
                "border-on-surface", palette.border,
                palette.surface, ThemePairKind.Icon,
            ),
            pair(
                "border-on-background", palette.border,
                palette.background, ThemePairKind.Icon,
            ),
        )
    }

    fun passesContrast(palette: Palette): Boolean =
        DikcizThemeContrast.checkTheme(
            "dynamic", pairs(palette),
        ).isEmpty()

    /**
     * Material You palette from resolved dynamic colours,
     * or the System palette when unavailable (pre-API 31
     * passes nulls) or when the result fails contrast.
     */
    fun materialYouPalette(
        night: Boolean,
        background: String?,
        surface: String?,
        border: String?,
        text: String?,
    ): Palette {
        if (background == null || surface == null ||
            border == null || text == null
        ) {
            return systemPalette(night)
        }
        val candidate = Palette(
            background, surface, border, text,
        )
        return if (passesContrast(candidate)) {
            candidate
        } else {
            systemPalette(night)
        }
    }
}

/**
 * Rendered text colours (SURF-P4 review B1): the colour a
 * surface actually draws, derived from the same theme
 * tokens the T5a checker proves. Pure, so the contrast
 * test pins rendered colour, not just palette tokens.
 *
 * The Frequent/grid widget and the top search bar sit on
 * the themed widget surface, so they draw the effective
 * style text colour. The taskbar sits on the wallpaper
 * (theme backgrounds never paint the home surface), so
 * its reason line keeps white-with-shadow there; only an
 * explicit launcher background colour — a known backdrop
 * — lets it adopt the theme text colour, and only while
 * that colour keeps WCAG AA against the backdrop.
 */
internal object DikcizRenderedText {
    const val WHITE_ARGB: Int = 0xFFFFFFFF.toInt()
    const val BLACK_ARGB: Int = 0xFF000000.toInt()
    private const val HINT_ALPHA = 0xB3
    private const val ALPHA_SHIFT = 24
    private const val RGB_MASK = 0x00FFFFFF

    /** Style text colour as ARGB, or [fallbackArgb]. */
    fun argb(color: String?, fallbackArgb: Int): Int =
        color?.let {
            runCatching {
                DikcizThemeContrast.parseHexColor(it)
            }.getOrNull()
        } ?: fallbackArgb

    /** Shadow that separates [textArgb] from its backdrop. */
    fun shadowArgb(textArgb: Int): Int =
        if (LauncherDesignTokens.contrastRatio(
                textArgb, BLACK_ARGB,
            ) >= LauncherDesignTokens.contrastRatio(
                textArgb, WHITE_ARGB,
            )
        ) {
            BLACK_ARGB
        } else {
            WHITE_ARGB
        }

    /** Hint colour: text softened over its own surface. */
    fun hintArgb(textArgb: Int, surfaceArgb: Int): Int =
        DikcizThemeContrast.compositeOver(
            (HINT_ALPHA shl ALPHA_SHIFT) or
                (textArgb and RGB_MASK),
            surfaceArgb,
        )

    /**
     * Taskbar reason colour. [explicitBackgroundColor] is
     * the launcher background colour only when it actually
     * paints (no wallpaper file); null means the backdrop
     * is the unknown wallpaper and white stands.
     */
    fun dockArgb(
        themeTextColor: String?,
        explicitBackgroundColor: String?,
    ): Int {
        val background = explicitBackgroundColor?.let {
            runCatching {
                DikcizThemeContrast.parseHexColor(it)
            }.getOrNull()
        } ?: return WHITE_ARGB
        val themeText = argb(themeTextColor, WHITE_ARGB)
        if (LauncherDesignTokens.contrastRatio(
                themeText, background,
            ) >= DikcizThemeContrast.NORMAL_TEXT_RATIO
        ) {
            return themeText
        }
        return if (LauncherDesignTokens.contrastRatio(
                BLACK_ARGB, background,
            ) >= LauncherDesignTokens.contrastRatio(
                WHITE_ARGB, background,
            )
        ) {
            BLACK_ARGB
        } else {
            WHITE_ARGB
        }
    }
}

internal fun dynamicThemesFor(
    context: Context,
): List<DikcizTheme> {
    val night = context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    val system = DikcizDynamicThemes.theme(
        DikcizDynamicThemes.SYSTEM_ID,
        context.getString(
            org.fossify.home.R.string.dikciz_p4_theme_system,
        ),
        DikcizDynamicThemes.systemPalette(night),
    )
    val materialYou = DikcizDynamicThemes.theme(
        DikcizDynamicThemes.MATERIAL_YOU_ID,
        context.getString(
            org.fossify.home.R.string
                .dikciz_p4_theme_material_you,
        ),
        // Pre-API-31 devices fall back to the System
        // palette (NEXT-QUEUE-V3 section 9.5).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            materialYouPaletteApi31(context, night)
        } else {
            DikcizDynamicThemes.systemPalette(night)
        },
    )
    return listOf(system, materialYou)
}

/**
 * Material You palette from the platform dynamic colours
 * (API 31+). The `android.R.color.system_*` constants only
 * exist from API 31, so they stay behind RequiresApi;
 * a palette that fails the contrast checker falls back to
 * the System palette inside `materialYouPalette`.
 */
@androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
private fun materialYouPaletteApi31(
    context: Context,
    night: Boolean,
): DikcizDynamicThemes.Palette {
    fun dynamicColor(resource: Int): String =
        "#%06X".format(context.getColor(resource) and 0xFFFFFF)
    return DikcizDynamicThemes.materialYouPalette(
        night = night,
        background = dynamicColor(
            if (night) {
                android.R.color.system_neutral1_900
            } else {
                android.R.color.system_neutral1_50
            },
        ),
        surface = dynamicColor(
            if (night) {
                android.R.color.system_neutral2_800
            } else {
                android.R.color.system_neutral2_50
            },
        ),
        border = dynamicColor(
            if (night) {
                android.R.color.system_accent1_200
            } else {
                android.R.color.system_accent1_700
            },
        ),
        text = dynamicColor(
            if (night) {
                android.R.color.system_neutral1_50
            } else {
                android.R.color.system_neutral1_900
            },
        ),
    )
}

/**
 * PL-1.1 theme mapping: a theme supplies a neutral and an
 * accent seed, not single colours. Bundled themes map to
 * their named palettes; a theme file with its own colours
 * keeps them for the Home background and widget style, and
 * the other roles come from its background (neutral seed)
 * and border (accent seed) at the fixed role tones, so a
 * failing pair moves in lightness until it passes. The
 * file is not rewritten.
 */
internal fun DikcizTheme.backgroundArgb(): Int? =
    launcherBackground.color.let { color ->
        runCatching {
            DikcizThemeContrast.parseHexColor(color)
        }.getOrNull()
    }

internal fun DikcizTheme.uiPalette(dark: Boolean): org.fossify.home.dikciz.ui.UiPalette =
    when (id) {
        "warm-paper" -> org.fossify.home.dikciz.ui.UiPalette.warmPaper(dark)
        "slate" -> org.fossify.home.dikciz.ui.UiPalette.slate(dark)
        "oled-black" -> org.fossify.home.dikciz.ui.UiPalette.oled()
        "high-contrast" ->
            org.fossify.home.dikciz.ui.UiPalette.highContrast(dark)
        DikcizDynamicThemes.MATERIAL_YOU_ID,
        DikcizDynamicThemes.SYSTEM_ID,
        "dikciz-dark", "light" ->
            org.fossify.home.dikciz.ui.UiPalette.default(dark)
        else -> org.fossify.home.dikciz.ui.UiPalette.fromSeeds(
            neutralSeed = backgroundArgb() ?: 0xFF6B6B73.toInt(),
            accentSeed = widgetStyle.border?.color?.let { color ->
                runCatching {
                    DikcizThemeContrast.parseHexColor(color)
                }.getOrNull()
            } ?: 0xFFF8BD3C.toInt(),
            dark = dark,
        )
    }
