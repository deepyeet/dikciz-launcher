package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.util.Base64
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Encoded app icons for HTML widgets / MCP.
 *
 * Speed history: originally every call re-ran a MATCH_ALL
 * launcher query and re-encoded a PNG. 0.77.0 added a
 * memory cache and package-scoped query, but a cold
 * process still paid loadIcon + rasterize + PNG encode
 * per tile, one bridge round trip per tile, and exact
 * sizes fragmented the cache (88/96/128px copies of the
 * same icon). Now:
 * - sizes bucket to 64/96/128 so surfaces share entries;
 * - encoded bytes persist in filesDir/icon-cache keyed
 *   by component + bucket + format + package
 *   lastUpdateTime, so a restart is a file read, and an
 *   app update naturally misses;
 * - `components` batches up to 32 icons into one bridge
 *   round trip;
 * - `format:"webp"` encodes far smaller than PNG for
 *   the Frequent widget (PNG remains the default);
 * - [preload] warms memory+disk off the main thread at
 *   catalogue prewarm.
 *
 * Pixels come from the native icon renderer with the
 * appearance [DikcizAppIconCache] holds (icon shape,
 * themed icons and their two colours), and a paused app
 * is greyed as it is natively. Both cache tiers key on
 * all of that plus the package lastUpdateTime.
 *
 * Personal-profile activities only: a work copy
 * (`component#u<serial>`) does not resolve here, so this
 * path never draws a work mark.
 */
internal object DikcizAppIcon {
    private val cache = object : LruCache<String, String>(MAXIMUM_CACHE_BYTES) {
        override fun sizeOf(key: String, value: String): Int = value.length
    }

    fun evictPackage(packageName: String) {
        val prefix = "$packageName/"
        cache.snapshot().keys
            .filter { key -> key.startsWith(prefix) }
            .forEach(cache::remove)
    }

    fun evictAllMemory() = cache.evictAll()

    /** Bucket requested pixels so surfaces share cache entries. */
    internal fun bucketSize(sizePixels: Int): Int = when {
        sizePixels <= 64 -> 64
        sizePixels <= 96 -> 96
        else -> 128
    }

    // detekt: best-effort batch probe - a per-icon runtime failure omits that icon; single-icon reads still propagate
    @Suppress("TooGenericExceptionCaught")
    fun read(context: Context, request: JSONObject): JSONObject {
        val size = bucketSize(
            request.optInt(
                DikcizNativeCommands.KEY_ICON_SIZE,
                DikcizNativeCommands.DEFAULT_ICON_SIZE,
            ).coerceIn(1, MAXIMUM_ICON_PIXELS),
        )
        val format = request.optString(KEY_FORMAT, FORMAT_PNG)
        val components = request.optJSONArray(KEY_COMPONENTS)
        if (components != null) {
            val icons = JSONObject()
            for (index in 0 until minOf(
                components.length(),
                MAXIMUM_BATCH,
            )) {
                val raw = components.optString(index)
                val component =
                    ComponentName.unflattenFromString(raw) ?: continue
                val encoded = try {
                    encodedIcon(context, component, size, format)
                } catch (ignored: RuntimeException) {
                    null
                }
                if (encoded != null) {
                    icons.put(
                        raw,
                        JSONObject()
                            .put("pngBase64", encoded)
                            .put("mimeType", mimeType(format)),
                    )
                }
            }
            return JSONObject()
                .put("icons", icons)
                .put("width", size)
                .put("height", size)
                .put("mimeType", mimeType(format))
        }
        val component = ComponentName.unflattenFromString(
            request.getString(DikcizNativeCommands.KEY_COMPONENT),
        ) ?: DikcizNativeCommands.invalid("Invalid app component")
        val encoded = encodedIcon(context, component, size, format)
            ?: DikcizNativeCommands.failure(
                DikcizNativeCommands.ERROR_NOT_FOUND,
                "Launchable app was not found",
            )
        return JSONObject()
            .put(
                DikcizNativeCommands.KEY_COMPONENT,
                component.flattenToString(),
            )
            .put("mimeType", mimeType(format))
            .put("width", size)
            .put("height", size)
            .put("pngBase64", encoded)
    }

    /**
     * Warm memory + disk caches for [components] at the
     * Frequent widget's size/format. Call off the main
     * thread; failures are per-icon and silent.
     */
    // detekt: best-effort preload - per-icon runtime failures are silent by design
    @Suppress("TooGenericExceptionCaught")
    fun preload(context: Context, components: List<ComponentName>) {
        for (component in components) {
            try {
                encodedIcon(context, component, 96, FORMAT_WEBP)
            } catch (ignored: RuntimeException) {
                // Preload is best-effort.
            }
        }
    }

    private fun mimeType(format: String): String =
        if (format == FORMAT_WEBP) "image/webp" else "image/png"

    // detekt: best-effort disk cache - read failure regenerates, write failure keeps the in-memory icon
    @Suppress("TooGenericExceptionCaught")
    private fun encodedIcon(
        context: Context,
        component: ComponentName,
        size: Int,
        format: String,
    ): String? {
        val look = DikcizAppIconCache.shared(context).appearance()
        val paused = DikcizAppState.isPaused(
            context,
            component.packageName,
            AppTargetKey.PERSONAL_USER_SERIAL,
        )
        val updated = lastUpdateTime(context, component.packageName)
        val cacheKey =
            "${component.flattenToString()}@$size.$format${look.key}|$paused|$updated"
        cache.get(cacheKey)?.let { return it }
        val diskFile = updated?.let { diskFile(context, component, format, cacheKey) }
        if (diskFile != null && diskFile.isFile) {
            try {
                val encoded = Base64.encodeToString(
                    diskFile.readBytes(),
                    Base64.NO_WRAP,
                )
                cache.put(cacheKey, encoded)
                return encoded
            } catch (ignored: Exception) {
                diskFile.delete()
            }
        }
        // Package-scoped query: same MAIN/LAUNCHER gate as
        // before, deliberately not resolveActivity (that
        // adds CATEGORY_DEFAULT and misses launcher
        // activities without DEFAULT — the Lutron bug).
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(component.packageName)
        val resolved = context.packageManager
            .queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .firstOrNull { candidate ->
                val info = candidate.activityInfo
                info != null &&
                    info.packageName != context.packageName &&
                    info.packageName == component.packageName &&
                    info.name == component.className
            } ?: return null
        var bitmap = look.render(resolved.loadIcon(context.packageManager), size)
        if (paused) {
            bitmap = greyed(context, bitmap)
        }
        val bytes = try {
            ByteArrayOutputStream().use { output ->
                val compressFormat = when {
                    format != FORMAT_WEBP ->
                        Bitmap.CompressFormat.PNG
                    Build.VERSION.SDK_INT >= 30 ->
                        Bitmap.CompressFormat.WEBP_LOSSY
                    else -> @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                }
                if (!bitmap.compress(
                        compressFormat,
                        if (format == FORMAT_WEBP) 90 else 100,
                        output,
                    )
                ) {
                    return null
                }
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
        if (diskFile != null) {
            try {
                diskFile.parentFile?.mkdirs()
                val temporary = File(
                    diskFile.parentFile,
                    diskFile.name + ".tmp",
                )
                temporary.writeBytes(bytes)
                temporary.renameTo(diskFile)
                pruneDiskCache(context)
            } catch (ignored: Exception) {
                // Disk cache is best-effort.
            }
        }
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        cache.put(cacheKey, encoded)
        return encoded
    }

    private fun greyed(context: Context, source: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val icon = DikcizAppState.greyed(BitmapDrawable(context.resources, source))
        icon.setBounds(0, 0, source.width, source.height)
        icon.draw(Canvas(result))
        source.recycle()
        return result
    }

    // detekt: platform probe - package lookup failure disables the disk cache for this icon
    @Suppress("TooGenericExceptionCaught")
    private fun lastUpdateTime(context: Context, packageName: String): Long? = try {
        context.packageManager.getPackageInfo(packageName, 0).lastUpdateTime
    } catch (ignored: Exception) {
        null
    }

    private fun diskFile(
        context: Context,
        component: ComponentName,
        format: String,
        cacheKey: String,
    ): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(cacheKey.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        // Per-package directory so eviction/update cleanup
        // is one delete; package names are path-safe.
        return File(
            File(
                File(context.filesDir, "icon-cache"),
                component.packageName,
            ),
            "$digest.$format",
        )
    }

    /** Bound disk cache; oldest files go first. */
    private fun pruneDiskCache(context: Context) {
        val root = File(context.filesDir, "icon-cache")
        val files = root.listFiles()
            ?.flatMap { it.listFiles()?.toList().orEmpty() }
            .orEmpty()
        var total = files.sumOf { it.length() }
        if (total <= MAXIMUM_DISK_BYTES) return
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= MAXIMUM_DISK_BYTES) break
            total -= file.length()
            file.delete()
        }
    }

    const val KEY_COMPONENTS = "components"
    const val KEY_FORMAT = "format"
    const val FORMAT_PNG = "png"
    const val FORMAT_WEBP = "webp"
    private const val MAXIMUM_BATCH = 32
    private const val MAXIMUM_ICON_PIXELS = 256
    private const val MAXIMUM_CACHE_BYTES = 8 * 1024 * 1024
    private const val MAXIMUM_DISK_BYTES = 16L * 1024 * 1024
}
