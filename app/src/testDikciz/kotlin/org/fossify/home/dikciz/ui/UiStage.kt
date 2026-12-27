package org.fossify.home.dikciz.ui

import android.content.ComponentName
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.FrameLayout
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * PL-0.1 picture stage: one deterministic place that builds a
 * surface at a fixed size, density and font scale, lets it lay
 * out and draw for real (Robolectric native graphics, API 35),
 * and captures it with Roborazzi into `src/testDikciz/goldens/`.
 *
 * Invariants: invented apps only (P-11); fixed clock/seed are
 * the caller's job via [UiStage.fixedNowMs]; animations are
 * driven by hand (paused looper, idle before capture).
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
abstract class UiStageTest {
    // Roborazzi captures a view hosted by an activity; a plain
    // activity is the stage, surfaces are built per host/view.
    private val activity: android.app.Activity by lazy {
        org.robolectric.Robolectric.buildActivity(
            android.app.Activity::class.java,
        ).create().get()
    }

    // A window that is really shown: only an attached view can
    // describe itself to accessibility.
    private val shownActivity: android.app.Activity by lazy {
        org.robolectric.Robolectric.buildActivity(
            android.app.Activity::class.java,
        ).setup().visible().get()
    }

    protected val context: Context
        get() = activity

    /** Lay [view] out at [widthDp] x [heightDp] and capture it as golden [name]. */
    protected fun capture(
        name: String,
        view: View,
        widthDp: Int = 412,
        heightDp: Int = 915,
        fontScale: Float = 1.0f,
    ) {
        applyFontScale(fontScale)
        val density = context.resources.displayMetrics.density
        val widthPx = (widthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        activity.setContentView(view)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, widthPx, heightPx)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        view.captureRoboImage(goldenFile(name))
    }

    /**
     * Put [view] into the stage window at the given size without
     * capturing it. A view that is not attached to a window cannot
     * describe itself to accessibility (the framework returns an
     * empty node), so the accessibility checks use this.
     */
    protected fun attach(view: View, widthDp: Int, heightDp: Int) {
        val density = context.resources.displayMetrics.density
        val widthPx = (widthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        shownActivity.setContentView(view)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, widthPx, heightPx)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    protected fun applyFontScale(fontScale: Float) {
        val resources = context.resources
        val configuration = resources.configuration
        if (configuration.fontScale != fontScale) {
            configuration.fontScale = fontScale
            @Suppress("DEPRECATION")
            resources.updateConfiguration(configuration, resources.displayMetrics)
        }
    }

    protected fun stage(background: Int): FrameLayout =
        FrameLayout(context).apply { setBackgroundColor(background) }

    companion object {
        /** Fixed instant for every scene that shows a time. */
        const val FIXED_NOW_MS: Long = 1_767_225_600_000L

        fun goldenFile(name: String): File {
            val dir = File("src/testDikciz/goldens")
            check(dir.isDirectory || dir.mkdirs()) { "goldens dir missing: ${dir.absolutePath}" }
            return File(dir, "$name.png")
        }
    }
}

/** Invented apps for pictures (P-11): no real package, label or icon. */
internal object UiFixtures {
    val labels: List<String> = listOf(
        "Aurora Notes", "Bistro Map", "Cobalt Mail", "Delta Photos",
        "Ember Music", "Fable Reader", "Glacier Files", "Harbor Bank",
        "Indigo Chat", "Juniper Health", "Kite Weather", "Lumen Camera",
        "Mosaic Draw", "Northwind Rail", "Opal Calendar", "Pinnacle Gym",
        "Quarry Docs", "Ripple Radio", "Summit Trail", "Tundra Shop",
        "Umbra Vault", "Velvet Video", "Willow Garden", "Xenon Timer",
    )

    fun app(index: Int, work: Boolean = false): DikcizLaunchableApp {
        val label = labels[index % labels.size]
        val pkg = "example.invented.app$index"
        return DikcizLaunchableApp(
            label = label,
            component = ComponentName(pkg, "$pkg.Main"),
            packageName = pkg,
            componentString = "$pkg/$pkg.Main",
            userSerialNumber = if (work) 10L else 0L,
        )
    }

    fun apps(count: Int): List<DikcizLaunchableApp> = (0 until count).map { app(it) }

    /** Deterministic invented icon: coloured rounded square + initial. */
    fun icon(index: Int): Drawable = InventedIconDrawable(index)

    private class InventedIconDrawable(private val index: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        override fun draw(canvas: Canvas) {
            val bounds = bounds
            paint.color = COLORS[index % COLORS.size]
            val radius = bounds.width() * 0.24f
            canvas.drawRoundRect(
                bounds.left.toFloat(), bounds.top.toFloat(),
                bounds.right.toFloat(), bounds.bottom.toFloat(),
                radius, radius, paint,
            )
            textPaint.textSize = bounds.height() * 0.46f
            val label = labels[index % labels.size]
            val y = bounds.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(label.substring(0, 1), bounds.centerX().toFloat(), y, textPaint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        companion object {
            private val COLORS = intArrayOf(
                0xFF5B8DEF.toInt(), 0xFFE07A5F.toInt(), 0xFF3D9970.toInt(),
                0xFF8E6CC8.toInt(), 0xFFD9A441.toInt(), 0xFF4FA3A5.toInt(),
                0xFFC85A7A.toInt(), 0xFF6C8E4F.toInt(),
            )
        }
    }
}

/** True when the picture run records goldens instead of verifying them. */
fun uiRecordMode(): Boolean =
    System.getProperty("roborazzi.test.record") == "true" ||
        System.getProperty("dikciz.ui.record") == "true"

/** Application context without an activity, for surface hosts that need one. */
fun uiApplication(): Context = RuntimeEnvironment.getApplication()
