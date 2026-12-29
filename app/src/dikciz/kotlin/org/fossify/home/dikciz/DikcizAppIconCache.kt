package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.Window
import java.lang.ref.WeakReference
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import org.fossify.home.dikciz.ui.UiTheme
import org.json.JSONObject

/**
 * Everything besides the source drawable and the size that decides
 * an app icon's pixels. [key] changes whenever they would.
 */
internal data class IconAppearance(
    val shape: IconShape,
    val themedIcons: Boolean,
    val accentContainer: Int,
    val onAccentContainer: Int,
) {
    val key: String
        get() {
            val themeSuffix = if (themedIcons) {
                "|${accentContainer.toUInt().toString(16)}:" +
                    onAccentContainer.toUInt().toString(16)
            } else {
                ""
            }
            return "|${shape.persistedValue}|$themedIcons$themeSuffix"
        }

    fun render(drawable: Drawable, sizePixels: Int): Bitmap = AppIconRenderer.render(
        drawable, sizePixels, shape, themedIcons, accentContainer, onAccentContainer,
    )
}

/**
 * PL-3.1/3.2 bounded icon store for every surface.
 *
 * Exact size per request (no bucketing, never cropped
 * from a larger raster), shape/themed/palette aware,
 * identity is (target copy or shortcut/package, size,
 * shape, themed, themed palette colours).
 * Memory limit: one eighth of the app heap, at most
 * 24 MB. Loading and scaling never run on the main
 * thread: a miss returns a quiet placeholder in the
 * right shape at once and the real icon is drawn into
 * that same bitmap when it lands, so the surface that
 * already holds the drawable updates in place.
 * Because this store is in-memory only, freshness across
 * app updates relies on [evictPackage] from package
 * broadcasts and work-profile callbacks rather than
 * keying on package version.
 */
internal class DikcizAppIconCache(
    context: Context,
    private val iconSource: IconSource = AppItselfIconSource,
    private val executor: Executor = defaultExecutor(),
    private val mainPoster: (Runnable) -> Unit =
        Handler(Looper.getMainLooper())::post,
    maxCacheBytes: Int = defaultMaxBytes(),
    private val isPaused: (Context, String, Long) -> Boolean = DikcizAppState::isPaused,
) {
    private val appContext = context.applicationContext

    @Volatile
    var shape: IconShape = IconShape.System

    @Volatile
    var themedIcons: Boolean = false

    /** Told on the main thread each time a loaded icon fills its placeholder. */
    var onIconLanded: (() -> Unit)? = null

    /** A filled placeholder shows only with a new frame. Weak: this cache outlives [window]. */
    fun redrawOnLoad(window: Window) {
        val target = WeakReference(window)
        onIconLanded = { target.get()?.peekDecorView()?.invalidate() }
    }

    private var themedAccentContainer: Int? = null
    private var themedOnAccentContainer: Int? = null

    private class Entry(
        val packageName: String,
        val bitmap: Bitmap,
        @Volatile var loaded: Boolean = false,
    )

    private class InFlightLoad(
        val entry: Entry,
        val packageGeneration: Int,
        val globalGeneration: Int,
    )

    private val maxBytes: Int = maxCacheBytes.coerceAtLeast(1)

    private val cache = object : LruCache<String, Entry>(maxBytes) {
        override fun sizeOf(key: String, value: Entry): Int =
            value.bitmap.byteCount
    }

    private val inFlight = mutableMapOf<String, InFlightLoad>()
    private val evictionGenerations = mutableMapOf<String, Int>()
    private var globalGeneration: Int = 0
    private val lock = Any()

    /**
     * Icon for one copy at exactly [sizePixels], with
     * the work mark bottom-right on work copies
     * (PL-3.2: Home/taskbar/Frequent included).
     */
    fun icon(target: AppTargetKey, sizePixels: Int): Drawable {
        val base = greyWhenPaused(
            target,
            drawableFor(
                key = "${target.serializedKey()}@$sizePixels",
                packageName = target.packageName,
                sizePixels = sizePixels,
            ) {
                iconSource.load(appContext, target)
            },
        )
        // Drawn mark, not the system badged copy: the
        // placeholder bitmap fills in place when the
        // real icon lands, a copied badge would freeze
        // the placeholder.
        return if (target.isWorkProfile) {
            MarkedIconDrawable(base = base, workMark = true)
        } else {
            base
        }
    }

    /**
     * D29-11: icons already loaded for [targets], at whatever
     * size the cache holds (largest wins), drawn over the
     * cached bitmap: no load, no copy. A missing target is
     * simply absent. Keyed by serialized target key.
     */
    fun peek(targets: Collection<AppTargetKey>): Map<String, Drawable> {
        val wanted = targets.associateBy { it.serializedKey() }
        val style = appearance().key
        val best = HashMap<String, Bitmap>()
        synchronized(lock) {
            cache.snapshot().forEach { (key, entry) ->
                if (!entry.loaded || !key.endsWith(style)) return@forEach
                val target = key.removeSuffix(style).substringBeforeLast('@')
                if (target in wanted && entry.bitmap.width > (best[target]?.width ?: 0)) {
                    best[target] = entry.bitmap
                }
            }
        }
        return best.mapValues { (key, bitmap) ->
            val target = wanted.getValue(key)
            val base = greyWhenPaused(target, BitmapDrawable(appContext.resources, bitmap))
            if (target.isWorkProfile) MarkedIconDrawable(base = base, workMark = true) else base
        }
    }

    /** The appearance icons are drawn with now. */
    fun appearance(): IconAppearance {
        val palette = UiTheme.current
        return IconAppearance(shape, themedIcons, palette.accentContainer, palette.onAccentContainer)
    }

    /** Personal-copy icon for one activity component. */
    fun icon(component: ComponentName, sizePixels: Int): Drawable =
        icon(
            AppTargetKey(
                component.flattenToString(),
                component.packageName,
            ),
            sizePixels,
        )

    /**
     * PL-3.6 pinned shortcut: its own icon and name,
     * with the owning app's small icon bottom-right.
     * Falls back to the app icon when the shortcut has
     * none or is gone.
     */
    fun shortcutIcon(
        target: AppTargetKey,
        shortcutId: String,
        sizePixels: Int,
    ): Drawable {
        val base = drawableFor(
            key = "shortcut:${target.serializedKey()}:$shortcutId@$sizePixels",
            packageName = target.packageName,
            sizePixels = sizePixels,
        ) {
            loadShortcutDrawable(target, shortcutId)
                ?: iconSource.load(appContext, target)
        }
        val markSize = (sizePixels * 0.42f).toInt()
            .coerceAtLeast(1)
        val appMark = drawableFor(
            key = "mark:${target.serializedKey()}@$markSize",
            packageName = target.packageName,
            sizePixels = markSize,
        ) {
            iconSource.load(appContext, target)
        }
        return MarkedIconDrawable(
            base = greyWhenPaused(target, base),
            cornerIcon = greyWhenPaused(target, appMark),
            cornerAtStart = target.isWorkProfile,
        )
    }

    private fun greyWhenPaused(target: AppTargetKey, icon: Drawable): Drawable =
        if (isPaused(appContext, target.packageName, target.userSerialNumber)) DikcizAppState.greyed(icon) else icon

    private fun loadShortcutDrawable(
        target: AppTargetKey,
        shortcutId: String,
    ): Drawable? {
        val launcherApps = appContext.getSystemService(
            android.content.pm.LauncherApps::class.java,
        ) ?: return null
        if (!launcherApps.hasShortcutHostPermission()) return null
        val handle = AppShortcutFetcher.userHandleFor(
            appContext, target,
        ) ?: return null
        val query = android.content.pm.LauncherApps.ShortcutQuery()
            .setPackage(target.packageName)
            .setShortcutIds(listOf(shortcutId))
            .setQueryFlags(
                android.content.pm.LauncherApps.ShortcutQuery
                    .FLAG_MATCH_PINNED or
                    android.content.pm.LauncherApps.ShortcutQuery
                        .FLAG_MATCH_DYNAMIC or
                    android.content.pm.LauncherApps.ShortcutQuery
                        .FLAG_MATCH_MANIFEST,
            )
        val info = runCatching {
            launcherApps.getShortcuts(query, handle)?.firstOrNull()
        }.getOrNull() ?: return null
        return runCatching {
            launcherApps.getShortcutIconDrawable(
                info,
                appContext.resources.displayMetrics.densityDpi,
            )
        }.getOrNull()
    }

    /** Application icon for a package. */
    fun packageIcon(packageName: String, sizePixels: Int): Drawable {
        val base = drawableFor(
            key = "package:$packageName@$sizePixels",
            packageName = packageName,
            sizePixels = sizePixels,
        ) {
            iconSource.loadPackage(appContext, packageName)
        }
        return if (isPaused(appContext, packageName, AppTargetKey.PERSONAL_USER_SERIAL)) {
            DikcizAppState.greyed(base)
        } else {
            base
        }
    }

    private fun drawableFor(
        key: String,
        packageName: String,
        sizePixels: Int,
        load: () -> Drawable?,
    ): Drawable {
        val size = sizePixels.coerceIn(1, MAXIMUM_ICON_PIXELS)
        val look = appearance()
        val fullKey = key + look.key
        synchronized(lock) {
            cache.get(fullKey)?.let {
                return BitmapDrawable(appContext.resources, it.bitmap)
            }
            inFlight[fullKey]?.takeIf(::isLoadStillValid)?.let { pending ->
                cache.put(fullKey, pending.entry)
                return BitmapDrawable(
                    appContext.resources, pending.entry.bitmap,
                )
            }
        }
        val placeholder = AppIconRenderer.placeholder(
            size, look.shape, UiTheme.current.surfaceStrong,
        )
        val entry = Entry(packageName = packageName, bitmap = placeholder)
        val loadToken = synchronized(lock) {
            cache.get(fullKey)?.let {
                placeholder.recycle()
                return BitmapDrawable(appContext.resources, it.bitmap)
            }
            inFlight[fullKey]?.takeIf(::isLoadStillValid)?.let { pending ->
                placeholder.recycle()
                cache.put(fullKey, pending.entry)
                return BitmapDrawable(
                    appContext.resources, pending.entry.bitmap,
                )
            }
            cache.put(fullKey, entry)
            InFlightLoad(
                entry = entry,
                packageGeneration = evictionGenerations[packageName] ?: 0,
                globalGeneration = globalGeneration,
            ).also { inFlight[fullKey] = it }
        }
        executor.execute {
            val rendered = runCatching {
                load()?.let { drawable -> look.render(drawable, size) }
            }.getOrNull()
            if (rendered == null) {
                synchronized(lock) {
                    if (inFlight[fullKey] === loadToken) {
                        inFlight.remove(fullKey)
                    }
                    if (cache.get(fullKey) === entry) {
                        cache.remove(fullKey)
                    }
                }
                return@execute
            }
            val stillValid = synchronized(lock) {
                if (inFlight[fullKey] === loadToken) {
                    inFlight.remove(fullKey)
                }
                isLoadStillValid(loadToken)
            }
            if (!stillValid) return@execute
            mainPoster(
                Runnable {
                    val stillValidOnMain = synchronized(lock) {
                        isLoadStillValid(loadToken)
                    }
                    if (!stillValidOnMain) return@Runnable
                    AppIconRenderer.blitInto(entry.bitmap, rendered)
                    entry.loaded = true
                    onIconLanded?.invoke()
                },
            )
        }
        return BitmapDrawable(appContext.resources, placeholder)
    }

    private fun isLoadStillValid(load: InFlightLoad): Boolean =
        load.globalGeneration == globalGeneration &&
            (evictionGenerations[load.entry.packageName] ?: 0) ==
            load.packageGeneration

    fun evictPackage(packageName: String) {
        DikcizAppState.forget(packageName)
        synchronized(lock) {
            evictionGenerations[packageName] =
                (evictionGenerations[packageName] ?: 0) + 1
            cache.snapshot().entries
                .filter { (_, entry) -> entry.packageName == packageName }
                .forEach { (key, _) -> cache.remove(key) }
            inFlight.entries.removeAll { (_, pending) ->
                pending.entry.packageName == packageName
            }
        }
    }

    /** Shape, themed toggle, or themed palette changed: entries are stale. True when they did. */
    fun applyAppearance(shape: IconShape, themedIcons: Boolean): Boolean {
        val palette = UiTheme.current
        synchronized(lock) {
            val paletteChangedWhileThemed = themedIcons && (
                themedAccentContainer != palette.accentContainer ||
                    themedOnAccentContainer != palette.onAccentContainer
                )
            if (this.shape == shape &&
                this.themedIcons == themedIcons &&
                !paletteChangedWhileThemed
            ) {
                return false
            }
            this.shape = shape
            this.themedIcons = themedIcons
            if (themedIcons) {
                themedAccentContainer = palette.accentContainer
                themedOnAccentContainer = palette.onAccentContainer
            } else {
                themedAccentContainer = null
                themedOnAccentContainer = null
            }
            globalGeneration++
            cache.evictAll()
            inFlight.clear()
        }
        return true
    }

    fun clear() {
        DikcizAppState.forgetAll()
        synchronized(lock) {
            globalGeneration++
            cache.evictAll()
            inFlight.clear()
        }
    }

    fun stats(): JSONObject = synchronized(lock) {
        JSONObject()
            .put("hits", cache.hitCount())
            .put("misses", cache.missCount())
            .put("evictions", cache.evictionCount())
            .put("entries", cache.snapshot().size)
            .put("sizeBytes", cache.size())
            .put("maxSizeBytes", cache.maxSize())
    }

    fun trimToHalf() {
        synchronized(lock) {
            cache.trimToSize(maxBytes / 2)
        }
    }

    companion object {
        private const val MAXIMUM_CACHE_BYTES = 24 * 1024 * 1024
        private const val MINIMUM_CACHE_BYTES = 2 * 1024 * 1024
        private const val MAXIMUM_ICON_PIXELS = 512

        private fun defaultMaxBytes(): Int = minOf(
            MAXIMUM_CACHE_BYTES,
            (Runtime.getRuntime().maxMemory() / 8L)
                .coerceAtLeast(MINIMUM_CACHE_BYTES.toLong())
                .toInt(),
        )

        private fun defaultExecutor(): Executor =
            Executors.newFixedThreadPool(2) { runnable ->
                Thread(runnable, "dikciz-icons").apply { isDaemon = true }
            }

        @Volatile
        private var sharedInstance: DikcizAppIconCache? = null

        fun shared(context: Context): DikcizAppIconCache =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: DikcizAppIconCache(context).also {
                    sharedInstance = it
                }
            }
    }
}

/**
 * Rasterizes [drawable] into a square bitmap of
 * [sizePixels] (chrome glyphs and other exact-size
 * non-app icons).
 */
internal fun rasterizeDrawable(
    drawable: Drawable,
    sizePixels: Int,
    tintColor: Int? = null,
): Bitmap {
    val size = sizePixels.coerceIn(1, 1024)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val copy = drawable.constantState?.newDrawable()?.mutate()
        ?: drawable.mutate()
    if (tintColor != null) {
        copy.setTint(tintColor)
    }
    copy.setBounds(0, 0, size, size)
    copy.draw(Canvas(bitmap))
    return bitmap
}
