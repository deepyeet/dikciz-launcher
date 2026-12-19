package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import android.util.LruCache
import java.io.ByteArrayOutputStream
import org.json.JSONObject

internal object DikcizAppIcon {
    // Encoded-icon cache keyed "component@size". Before 0.77.0
    // every appIcon call re-ran a MATCH_ALL launcher query over
    // every package, reloaded the drawable and re-encoded the
    // PNG — the Frequent widget alone queued the whole pool
    // through that path, so icons trickled in. The widget now
    // also renders far fewer tiles, but repeat renders (page
    // returns, refreshes) should be cache hits, not re-encodes.
    // Bounded by encoded bytes; evicted per package on package
    // change via [evictPackage].
    private val cache = object : LruCache<String, String>(MAXIMUM_CACHE_BYTES) {
        override fun sizeOf(key: String, value: String): Int = value.length
    }

    fun evictPackage(packageName: String) {
        val prefix = "$packageName/"
        cache.snapshot().keys
            .filter { key -> key.startsWith(prefix) }
            .forEach(cache::remove)
    }

    fun read(context: Context, request: JSONObject): JSONObject {
        val component = ComponentName.unflattenFromString(request.getString(DikcizNativeCommands.KEY_COMPONENT))
            ?: DikcizNativeCommands.invalid("Invalid app component")
        val size = request.optInt(DikcizNativeCommands.KEY_ICON_SIZE, DikcizNativeCommands.DEFAULT_ICON_SIZE)
            .coerceIn(1, MAXIMUM_ICON_PIXELS)
        val cacheKey = "${component.flattenToString()}@$size"
        cache.get(cacheKey)?.let { pngBase64 ->
            return result(component, size, pngBase64)
        }
        // Package-scoped query instead of scanning every
        // launcher activity on the device: same gate as
        // before (MAIN/LAUNCHER match, not our own package),
        // but PackageManager only walks this one package.
        // Deliberately not resolveActivity on the component:
        // that adds CATEGORY_DEFAULT semantics and misses
        // launcher activities without DEFAULT (the Lutron
        // tile bug), while the query matches them.
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(component.packageName)
        val resolved = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .firstOrNull { candidate ->
                val info = candidate.activityInfo
                info != null && info.packageName != context.packageName &&
                    info.packageName == component.packageName && info.name == component.className
            } ?: DikcizNativeCommands.failure(DikcizNativeCommands.ERROR_NOT_FOUND, "Launchable app was not found")
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val bytes = try {
            val icon = resolved.loadIcon(context.packageManager).mutate()
            icon.setBounds(0, 0, size, size)
            icon.draw(Canvas(bitmap))
            ByteArrayOutputStream().use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, output)) {
                    DikcizNativeCommands.failure(DikcizNativeCommands.ERROR_FAILED, "Could not encode app icon")
                }
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
        val pngBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        cache.put(cacheKey, pngBase64)
        return result(component, size, pngBase64)
    }

    private fun result(component: ComponentName, size: Int, pngBase64: String): JSONObject =
        JSONObject()
            .put(DikcizNativeCommands.KEY_COMPONENT, component.flattenToString())
            .put("mimeType", PNG_MIME_TYPE)
            .put("width", size)
            .put("height", size)
            .put("pngBase64", pngBase64)

    private const val PNG_QUALITY = 100
    private const val PNG_MIME_TYPE = "image/png"
    private const val MAXIMUM_ICON_PIXELS = 256
    private const val MAXIMUM_CACHE_BYTES = 8 * 1024 * 1024
}
