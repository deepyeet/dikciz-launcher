package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import org.json.JSONObject

/**
 * Bounded raster cache for app icons. Before this, every catalogue load ran
 * `loadIcon` for every launcher activity and every tile render decoded its
 * icon again, so opening the drawer or returning home re-decoded the same
 * drawables. Icons are rasterized once per component and display size and
 * shared as bitmaps; package add/remove/replace evicts that package.
 *
 * A missing component is cached as a miss too, so an unavailable dock or
 * shortcut slot does not pay a PackageManager exception on every render.
 */
internal class DikcizAppIconCache(context: Context) {
    private val appContext = context.applicationContext

    private data class Entry(val bitmap: Bitmap?)

    private val cache = object : LruCache<String, Entry>(MAXIMUM_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Entry): Int =
            value.bitmap?.byteCount ?: MISS_ENTRY_BYTES
    }

    /** Icon for one activity component at exactly [sizePixels], or null. */
    fun icon(component: ComponentName, sizePixels: Int): Drawable? {
        val bitmap = bitmap(component.flattenToString(), sizePixels) {
            appContext.packageManager.getActivityIcon(component)
        } ?: return null
        return BitmapDrawable(appContext.resources, bitmap)
    }

    /** Application icon for a package, used when no activity is known. */
    fun packageIcon(packageName: String, sizePixels: Int): Drawable? {
        val bitmap = bitmap("package:$packageName", sizePixels) {
            appContext.packageManager.getApplicationIcon(packageName)
        } ?: return null
        return BitmapDrawable(appContext.resources, bitmap)
    }

    // Per-package eviction generations: a load that started before an
    // eviction must not store its stale icon (or stale miss) afterwards.
    private val evictionGenerations = mutableMapOf<String, Int>()
    private val generationLock = Any()

    fun evictPackage(packageName: String) {
        synchronized(generationLock) {
            evictionGenerations[packageName] =
                (evictionGenerations[packageName] ?: 0) + 1
        }
        val prefix = "$packageName/"
        val packageKey = "package:$packageName"
        cache.snapshot().keys
            .filter { key -> key.startsWith(prefix) || key == packageKey || key.startsWith("$packageKey@") }
            .forEach(cache::remove)
    }

    fun clear() {
        cache.evictAll()
    }

    /**
     * Cache accounting for diagnostics: counts and bytes only,
     * never package names. A cached miss counts as a hit (it
     * saved the PackageManager call it exists to save).
     */
    fun stats(): JSONObject = JSONObject()
        .put("hits", cache.hitCount())
        .put("misses", cache.missCount())
        .put("evictions", cache.evictionCount())
        .put("entries", cache.snapshot().size)
        .put("sizeBytes", cache.size())
        .put("maxSizeBytes", cache.maxSize())

    /**
     * Halves the cache under memory pressure. Bitmaps the visible
     * surface references stay alive through their drawables, so this
     * never blanks a rendered icon; it only costs a re-decode for
     * slots rendered later.
     */
    fun trimToHalf() {
        cache.trimToSize(MAXIMUM_CACHE_BYTES / 2)
    }

    // detekt: best-effort icon load - broken adaptive icon or dying PackageManager binder is a cached miss, not a launcher crash
    @Suppress("TooGenericExceptionCaught")
    private fun bitmap(key: String, requestedSizePixels: Int, load: () -> Drawable): Bitmap? {
        // Bound the raster: no caller needs an icon past this, and an
        // unbounded size is an OOM with a config value's help.
        // Bucket sizes so surfaces (preview 47px, tile
        // 125px, dock) share entries instead of decoding
        // one copy per exact size; ImageView scales down.
        val sizePixels = bucketSize(
            requestedSizePixels.coerceIn(1, MAXIMUM_ICON_PIXELS),
        )
        val sizedKey = "$key@$sizePixels"
        cache.get(sizedKey)?.let { return it.bitmap }
        val packageName = key.removePrefix("package:").substringBefore('/')
        val generation = synchronized(generationLock) {
            evictionGenerations[packageName] ?: 0
        }
        val bitmap = try {
            rasterizeDrawable(load(), sizePixels)
        } catch (ignored: PackageManager.NameNotFoundException) {
            null
        } catch (ignored: RuntimeException) {
            // A broken adaptive icon or a dying PackageManager binder
            // is a missing icon, not a launcher crash. Cached as a
            // miss below so the failure is not retried every render.
            null
        } catch (ignored: OutOfMemoryError) {
            null
        }
        synchronized(generationLock) {
            if ((evictionGenerations[packageName] ?: 0) == generation) {
                cache.put(sizedKey, Entry(bitmap))
            }
        }
        return bitmap
    }

    companion object {
        internal fun bucketSize(sizePixels: Int): Int = when {
            sizePixels <= 64 -> 64
            sizePixels <= 128 -> 128
            sizePixels <= 192 -> 192
            sizePixels <= 256 -> 256
            else -> 384
        }

        private const val MAXIMUM_CACHE_BYTES = 8 * 1024 * 1024
        private const val MISS_ENTRY_BYTES = 64
        private const val MAXIMUM_ICON_PIXELS = 512

        // Process-lifetime instance: activity recreation must not
        // re-decode every tile icon on the first frame. Only the
        // application context is retained, never an activity.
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
 * Rasterizes [drawable] into a square bitmap of [sizePixels]. Used for app
 * icons and for chrome glyphs, where an exact-size bitmap lets an
 * ImageButton with scaleType CENTER centre the glyph precisely instead of
 * the old compound-drawable-with-empty-text layout that sat left of centre.
 */
internal fun rasterizeDrawable(
    drawable: Drawable,
    sizePixels: Int,
    tintColor: Int? = null,
): Bitmap {
    val size = sizePixels.coerceIn(1, 1024)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val copy = drawable.constantState?.newDrawable()?.mutate() ?: drawable.mutate()
    if (tintColor != null) {
        copy.setTint(tintColor)
    }
    copy.setBounds(0, 0, size, size)
    copy.draw(Canvas(bitmap))
    return bitmap
}
