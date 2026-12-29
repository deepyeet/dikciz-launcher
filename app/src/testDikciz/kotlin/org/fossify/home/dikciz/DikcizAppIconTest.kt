package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.Base64
import java.io.ByteArrayOutputStream
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Encoded icons for HTML widgets / MCP: sizes bucket so
 * surfaces share cache entries, pixels come from the native
 * renderer with the current appearance, and the cache keys
 * tell those appearances apart.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class DikcizAppIconTest {

    private val context = RuntimeEnvironment.getApplication()
    private val component = ComponentName("example.invented.icons", "example.invented.icons.Main")
    private val cache = DikcizAppIconCache.shared(context)
    private val startPalette = UiTheme.current

    @Before
    fun installApp() {
        val packages = Shadows.shadowOf(context.packageManager)
        packages.addOrUpdateActivity(
            ActivityInfo().apply {
                packageName = component.packageName
                name = component.className
                icon = ICON_RESOURCE
                exported = true
                applicationInfo = ApplicationInfo().apply { packageName = component.packageName }
            },
        )
        packages.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
        setIcon(adaptive(Color.BLUE))
        DikcizAppState.forgetAll()
        cache.applyAppearance(IconShape.System, false)
        DikcizAppIcon.evictAllMemory()
    }

    @After
    fun restore() {
        cache.applyAppearance(IconShape.System, false)
        DikcizAppIcon.evictAllMemory()
        DikcizAppState.forgetAll()
        install(startPalette)
    }

    private fun setIcon(icon: Drawable) {
        Shadows.shadowOf(context.packageManager)
            .addDrawableResolution(component.packageName, ICON_RESOURCE, icon)
    }

    private fun adaptive(background: Int): AdaptiveIconDrawable = AdaptiveIconDrawable(
        ColorDrawable(background),
        ColorDrawable(Color.TRANSPARENT),
        ColorDrawable(Color.WHITE),
    )

    private fun install(palette: UiPalette) {
        UiTheme.install(palette = palette, mode = null, reduceMotion = false, hapticsEnabled = true)
    }

    private fun read(): Bitmap {
        val encoded = DikcizAppIcon.read(
            context,
            JSONObject()
                .put(DikcizNativeCommands.KEY_COMPONENT, component.flattenToString())
                .put(DikcizNativeCommands.KEY_ICON_SIZE, SIZE),
        ).getString("pngBase64")
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    /** The same PNG round trip the encoded icon went through. */
    private fun roundTrip(bitmap: Bitmap): Bitmap {
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray()
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun pixels(bitmap: Bitmap): List<Int> = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }.toList()

    private fun assertMatchesRenderer(shape: IconShape, themed: Boolean) {
        val expected = AppIconRenderer.render(
            adaptive(Color.BLUE), SIZE, shape, themed,
            UiTheme.current.accentContainer, UiTheme.current.onAccentContainer,
        )
        assertEquals("$shape themed=$themed", pixels(roundTrip(expected)), pixels(read()))
    }

    @Test
    fun encodedSizesBucket() {
        assertEquals(64, DikcizAppIcon.bucketSize(48))
        assertEquals(64, DikcizAppIcon.bucketSize(64))
        assertEquals(96, DikcizAppIcon.bucketSize(88))
        assertEquals(96, DikcizAppIcon.bucketSize(96))
        assertEquals(128, DikcizAppIcon.bucketSize(97))
        assertEquals(128, DikcizAppIcon.bucketSize(128))
    }

    // PL-3.1: native icons render at the exact size,
    // no bucketing (see Pl3IconsTextTest).

    @Test
    fun shapeChangeChangesPixelsWithoutAnEviction() {
        cache.applyAppearance(IconShape.Circle, false)
        assertMatchesRenderer(IconShape.Circle, false)
        assertEquals(0, Color.alpha(read().getPixel(10, 10)))
        cache.applyAppearance(IconShape.Square, false)
        assertMatchesRenderer(IconShape.Square, false)
        assertEquals(Color.BLUE, read().getPixel(10, 10))
        // Back again: the circle entry is still its own.
        cache.applyAppearance(IconShape.Circle, false)
        assertMatchesRenderer(IconShape.Circle, false)
    }

    @Test
    fun themedIconsFollowTheThemeColours() {
        cache.applyAppearance(IconShape.Square, true)
        assertMatchesRenderer(IconShape.Square, true)
        val first = pixels(read())
        install(
            startPalette.copy(
                accentContainer = 0xFF204060.toInt(),
                onAccentContainer = 0xFFF0E0D0.toInt(),
            ),
        )
        assertMatchesRenderer(IconShape.Square, true)
        assertNotEquals(first, pixels(read()))
    }

    @Test
    fun appUpdateDrawsTheNewIcon() {
        cache.applyAppearance(IconShape.Square, false)
        assertEquals(Color.BLUE, read().getPixel(48, 48))
        setIcon(adaptive(Color.RED))
        // Same package version: still the cached pixels.
        assertEquals(Color.BLUE, read().getPixel(48, 48))
        Shadows.shadowOf(context.packageManager)
            .getInternalMutablePackageInfo(component.packageName)
            .lastUpdateTime += 1000
        assertEquals(Color.RED, read().getPixel(48, 48))
    }

    @Test
    fun pausedAppIsGreyAndResumesInColour() {
        cache.applyAppearance(IconShape.Square, false)
        assertEquals(Color.BLUE, read().getPixel(48, 48))
        setSuspended(true)
        val paused = read().getPixel(48, 48)
        assertEquals(Color.red(paused), Color.green(paused))
        assertEquals(Color.green(paused), Color.blue(paused))
        assertTrue(Color.alpha(paused) < 255)
        setSuspended(false)
        assertEquals(Color.BLUE, read().getPixel(48, 48))
        assertFalse(DikcizAppState.isPaused(context, component.packageName, 0L))
    }

    private fun setSuspended(suspended: Boolean) {
        Shadows.shadowOf(context.getSystemService(LauncherApps::class.java)).addApplicationInfo(
            Process.myUserHandle(),
            component.packageName,
            ApplicationInfo().apply {
                packageName = component.packageName
                flags = if (suspended) ApplicationInfo.FLAG_SUSPENDED else 0
            },
        )
        DikcizAppState.forget(component.packageName)
    }

    private companion object {
        const val ICON_RESOURCE = 0x7f080001
        const val SIZE = 96
    }
}
