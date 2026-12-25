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
import java.util.concurrent.Executors
import org.fossify.home.dikciz.ui.UiTheme
import org.json.JSONObject

/**
 * PL-3.1/3.2 bounded icon store for every surface.
 *
 * Exact size per request (no bucketing, never cropped
 * from a larger raster), shape/themed aware, identity is
 * (target copy, size, shape, themed, package version).
 * Memory limit: one eighth of the app heap, at most
 * 24 MB. Loading and scaling never run on the main
 * thread: a miss returns a quiet placeholder in the
 * right shape at once and the real icon is drawn into
 * that same bitmap when it lands, so the surface that
 * already holds the drawable updates in place.
 * Package add/remove/replace evicts that package.
 */
internal class DikcizAppIconCache(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "dikciz-icons").apply { isDaemon = true }
    }

    @Volatile
    var shape: IconShape = IconShape.System

    @Volatile
    var themedIcons: Boolean = false

    private class Entry(
        val bitmap: Bitmap,
        @Volatile var loaded: Boolean = false,
    )

    private val maxBytes: Int = minOf(
        MAXIMUM_CACHE_BYTES,
        (Runtime.getRuntime().maxMemory() / 8L)
            .coerceAtLeast(MINIMUM_CACHE_BYTES.toLong())
            .toInt(),
    )

    private val cache = object : LruCache<String, Entry>(maxBytes) {
        override fun sizeOf(key: String, value: Entry): Int =
            value.bitmap.byteCount
    }

    private val inFlight = mutableSetOf<String>()
    private val evictionGenerations = mutableMapOf<String, Int>()
    private val lock = Any()

    /**
     * Icon for one copy at exactly [sizePixels], with
     * the work mark bottom-right on work copies
     * (PL-3.2: Home/taskbar/Frequent included).
     */
    fun icon(target: AppTargetKey, sizePixels: Int): Drawable {
        val base = drawableFor(
            key = "${target.serializedKey()}@$sizePixels" +
                "|${shape.persistedValue}|$themedIcons",
            packageName = target.packageName,
            sizePixels = sizePixels,
) {
            AppItselfIconSource.load(appContext, target)
        }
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
            key = "shortcut:${target.serializedKey()}" +
                ":$shortcutId@$sizePixels" +
                "|${shape.persistedValue}|$themedIcons",
            packageName = target.packageName,
            sizePixels = sizePixels,
        ) {
            loadShortcutDrawable(target, shortcutId)
                ?: AppItselfIconSource.load(appContext, target)
        }
        val markSize = (sizePixels * 0.42f).toInt()
            .coerceAtLeast(1)
        val appMark = drawableFor(
            key = "mark:${target.serializedKey()}@$markSize" +
                "|${shape.persistedValue}|$themedIcons",
            packageName = target.packageName,
            sizePixels = markSize,
        ) {
            AppItselfIconSource.load(appContext, target)
        }
        return MarkedIconDrawable(
            base = base,
            cornerIcon = appMark,
            cornerAtStart = target.isWorkProfile,
        )
    }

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
    fun packageIcon(packageName: String, sizePixels: Int): Drawable =
        drawableFor(
            key = "package:$packageName@$sizePixels" +
                "|${shape.persistedValue}|$themedIcons",
            packageName = packageName,
            sizePixels = sizePixels,
        ) {
            AppItselfIconSource.loadPackage(appContext, packageName)
        }

    private fun drawableFor(
        key: String,
        packageName: String,
        sizePixels: Int,
        load: () -> Drawable?,
    ): Drawable {
        val size = sizePixels.coerceIn(1, MAXIMUM_ICON_PIXELS)
        val version = packageVersion(packageName)
        val fullKey = "$key|v$version"
        cache.get(fullKey)?.let {
            return BitmapDrawable(appContext.resources, it.bitmap)
        }
        val palette = UiTheme.current
        val placeholder = AppIconRenderer.placeholder(
            size, shape, palette.surfaceStrong,
        )
        val entry = Entry(placeholder)
        synchronized(lock) {
            cache.get(fullKey)?.let {
                return BitmapDrawable(appContext.resources, it.bitmap)
            }
            cache.put(fullKey, entry)
            if (!inFlight.add(fullKey)) {
                return BitmapDrawable(appContext.resources, placeholder)
            }
        }
        val generation = synchronized(lock) {
            evictionGenerations[packageName] ?: 0
        }
        val shapeAtLoad = shape
        val themedAtLoad = themedIcons
        executor.execute {
            val rendered = runCatching {
                load()?.let { drawable ->
                    AppIconRenderer.render(
                        drawable, size, shapeAtLoad, themedAtLoad,
                        palette.accentContainer,
                        palette.onAccentContainer,
                    )
                }
            }.getOrNull()
            synchronized(lock) { inFlight.remove(fullKey) }
            if (rendered == null) return@execute
            val stillCurrent = synchronized(lock) {
                (evictionGenerations[packageName] ?: 0) == generation &&
                    cache.get(fullKey) === entry
            }
            if (!stillCurrent) return@execute
            mainHandler.post {
                AppIconRenderer.blitInto(entry.bitmap, rendered)
                entry.loaded = true
            }
        }
        return BitmapDrawable(appContext.resources, placeholder)
    }

    // Package version is a binder call; cache it per
    // package and drop it on eviction.
    private val versions = mutableMapOf<String, Long>()

    private fun packageVersion(packageName: String): Long {
        synchronized(lock) { versions[packageName]?.let { return it } }
        // Never a binder call on the calling (main)
        // thread: fill the version cache off-main; the
        // first entry keys on 0 and package-event
        // eviction covers updates meanwhile.
        executor.execute {
            val version = runCatching {
                appContext.packageManager
                    .getPackageInfo(packageName, 0)
                    .lastUpdateTime
            }.getOrDefault(0L)
            synchronized(lock) { versions[packageName] = version }
        }
        return 0L
    }

    fun evictPackage(packageName: String) {
        synchronized(lock) {
            evictionGenerations[packageName] =
                (evictionGenerations[packageName] ?: 0) + 1
            versions.remove(packageName)
        }
        val prefix = "$packageName/"
        val packageKey = "package:$packageName@"
        cache.snapshot().keys
            .filter { key ->
                key.startsWith(prefix) ||
                    key.startsWith(packageKey) ||
                    key.contains("/$packageName") ||
                    frecencyEntryPackage(
                        key.substringBefore('@'),
                    ) == packageName
            }
            .forEach(cache::remove)
    }

    /** Shape/themed changed: every entry is stale. */
    fun applyAppearance(shape: IconShape, themedIcons: Boolean) {
        if (this.shape == shape &&
            this.themedIcons == themedIcons
        ) {
            return
        }
        this.shape = shape
        this.themedIcons = themedIcons
        cache.evictAll()
        synchronized(lock) { inFlight.clear() }
    }

    fun clear() {
        cache.evictAll()
    }

    fun stats(): JSONObject = JSONObject()
        .put("hits", cache.hitCount())
        .put("misses", cache.missCount())
        .put("evictions", cache.evictionCount())
        .put("entries", cache.snapshot().size)
        .put("sizeBytes", cache.size())
        .put("maxSizeBytes", cache.maxSize())

    fun trimToHalf() {
        cache.trimToSize(maxBytes / 2)
    }

    companion object {
        private const val MAXIMUM_CACHE_BYTES = 24 * 1024 * 1024
        private const val MINIMUM_CACHE_BYTES = 2 * 1024 * 1024
        private const val MAXIMUM_ICON_PIXELS = 512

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
