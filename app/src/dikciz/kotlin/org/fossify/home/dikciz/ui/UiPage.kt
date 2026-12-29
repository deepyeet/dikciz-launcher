package org.fossify.home.dikciz.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * PL-7.5: a settings page. Full screen with the settings frame
 * of 7.1 (back arrow, Title role, 640dp column, footer for the
 * page's verbs), in its own window so the accessibility service
 * keeps publishing and gating the page's bounds exactly as it
 * did for the alert dialogs these pages replaced.
 *
 * Back cancels (one page up); Close dismisses (leaves the page
 * stack). Text is supplied by the caller from resources.
 *
 * The introduction uses the same frame with [headerCenter] (its
 * step dots) in place of the drawn title, a text button in place
 * of the X ([closeText]) and its own [onBack].
 */
internal class UiPage(
    context: Context,
    title: CharSequence,
    content: View,
    backLabel: CharSequence,
    closeLabel: CharSequence,
    headerCenter: View? = null,
    closeText: Boolean = false,
) : Dialog(
    context,
    if (UiTheme.current.dark) {
        android.R.style.Theme_Material_NoActionBar
    } else {
        android.R.style.Theme_Material_Light_NoActionBar
    },
) {
    /** One page up, like the system Back. */
    val backButton: View
    /** Leaves the settings page stack. */
    val closeButton: View
    val titleView: TextView
    val scrollView: ScrollView
    private val column: LinearLayout
    private val footer: LinearLayout

    /** When set, Back (arrow and system) calls this and the page stays until the caller replaces it. */
    var onBack: (() -> Unit)? = null

    private var backCallback: OnBackInvokedCallback? = null

    internal fun setBackProgress(progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        if (!UiMotion.reducedMotion(context)) {
            val scale = 1f - BACK_SHRINK * clamped
            column.scaleX = scale
            column.scaleY = scale
        }
        column.alpha = 1f - BACK_FADE * clamped
    }

    internal fun cancelBackProgress() {
        val reduced = UiMotion.reducedMotion(context)
        column.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(UiMotion.durationMs(UiMotion.QUICK_MS, reduced))
            .setInterpolator(UiMotion.inInterpolator)
            .start()
    }

    private fun invokeBack() {
        column.animate().cancel()
        column.scaleX = 1f
        column.scaleY = 1f
        column.alpha = 1f
        val handler = onBack
        if (handler != null) {
            handler()
        } else {
            cancel()
        }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback: OnBackInvokedCallback =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    object : OnBackAnimationCallback {
                        override fun onBackStarted(event: BackEvent) = Unit
                        override fun onBackProgressed(event: BackEvent) = setBackProgress(event.progress)
                        override fun onBackCancelled() = cancelBackProgress()
                        override fun onBackInvoked() = invokeBack()
                    }
                } else {
                    OnBackInvokedCallback { invokeBack() }
                }
            backCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback,
            )
        }
    }

    override fun onStop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
            backCallback = null
        }
        super.onStop()
    }

    // API 33+ Back arrives via the OnBackInvokedCallback
    // registered in onStart(); this override is only the
    // pre-33 dispatch path.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Android calls this for system Back on every version")
    override fun onBackPressed() {
        invokeBack()
    }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        // Not drawn; TalkBack announces it when the page opens.
        setTitle(title)
        val palette = UiTheme.current
        val root = FrameLayout(context).apply {
            setBackgroundColor(palette.background)
        }
        val maxColumn = context.uiDp(UiSize.SETTINGS_COLUMN_MAX_WIDTH_DP)
        column = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val available = MeasureSpec.getSize(widthMeasureSpec)
                val constrained =
                    if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED &&
                        available > maxColumn
                    ) {
                        MeasureSpec.makeMeasureSpec(maxColumn, MeasureSpec.EXACTLY)
                    } else {
                        widthMeasureSpec
                    }
                super.onMeasure(constrained, heightMeasureSpec)
            }
        }.apply { orientation = LinearLayout.VERTICAL }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val side = uiDp(UiSize.spacingDp[0])
            setPadding(side, uiDp(UiSize.spacingDp[1]), side, uiDp(UiSize.spacingDp[1]))
            minimumHeight = uiDp(UiSize.ICON_LARGE_DP)
        }
        fun iconButton(icon: UiIcon, label: CharSequence): ImageView =
            icon.imageView(context, tint = palette.onSurface).apply {
                contentDescription = label
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                isClickable = true
                isFocusable = true
                background = uiIconButtonDrawable()
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    context.uiDp(UiSize.TOUCH_TARGET_DP),
                    context.uiDp(UiSize.TOUCH_TARGET_DP),
                )
            }
        val back = iconButton(UiIcon.ArrowBack, backLabel)
        back.setOnClickListener { onBack?.invoke() ?: cancel() }
        backButton = back
        header.addView(back)
        titleView = TextView(context).apply {
            id = android.R.id.title
            text = title
            applyUiType(UiTypeRole.Title, color = palette.onSurface)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply { marginStart = context.uiDp(UiSize.spacingDp[0]) }
        }
        ViewCompat.setAccessibilityHeading(titleView, true)
        header.addView(
            if (headerCenter == null) {
                titleView
            } else {
                // A fixed height: a bare view asked to wrap its content takes the whole screen.
                headerCenter.apply {
                    layoutParams = LinearLayout.LayoutParams(0, context.uiDp(UiSize.TOUCH_TARGET_DP), 1f)
                }
            },
        )
        val close: View = if (closeText) {
            UiButton.create(context, closeLabel, UiButtonKind.Text)
        } else {
            iconButton(UiIcon.Close, closeLabel)
        }
        close.setOnClickListener { dismiss() }
        closeButton = close
        header.addView(close)
        column.addView(header)

        scrollView = ScrollView(context).apply {
            (content.parent as? ViewGroup)?.removeView(content)
            addView(content)
        }
        column.addView(
            scrollView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            val side = uiDp(UiSize.spacingDp[2])
            setPadding(side, uiDp(UiSize.spacingDp[1]), side, uiDp(UiSize.spacingDp[1]))
            visibility = View.GONE
        }
        column.addView(footer)
        root.addView(
            column,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL,
            ),
        )
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.uiEdgeInsets()
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            column.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        setContentView(
            root,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        window?.apply {
            setBackgroundDrawable(ColorDrawable(palette.background))
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
            )
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED,
            )
            WindowCompat.setDecorFitsSystemWindows(this, false)
            WindowCompat.getInsetsController(this, decorView).apply {
                isAppearanceLightStatusBars = !palette.dark
                isAppearanceLightNavigationBars = !palette.dark
            }
        }
        ownerActivityOf(context)?.let(::setOwnerActivity)
    }

    /** A verb pinned under the page (Save, Cancel, Reset). */
    fun addFooterAction(button: View) {
        footer.visibility = View.VISIBLE
        footer.addView(
            button,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = context.uiDp(UiSize.spacingDp[1]) },
        )
    }

    /** A full-width block under the scrolling page: it stays above the keyboard however far the page is scrolled. */
    fun pinBelowScroll(block: View) {
        column.addView(
            block,
            column.indexOfChild(footer),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
    }

    private fun ownerActivityOf(context: Context): android.app.Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is android.app.Activity) return current
            current = current.baseContext
        }
        return null
    }

    private companion object {
        const val BACK_SHRINK = 0.06f
        const val BACK_FADE = 0.2f
    }
}

/** Centered settings column capped at §1.4 640dp on wide screens (used by XML activities). */
class UiSettingsColumnLayout @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null,
) : LinearLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxColumn = context.uiDp(UiSize.SETTINGS_COLUMN_MAX_WIDTH_DP)
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val constrained =
            if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED &&
                available > maxColumn
            ) {
                MeasureSpec.makeMeasureSpec(maxColumn, MeasureSpec.EXACTLY)
            } else {
                widthMeasureSpec
            }
        super.onMeasure(constrained, heightMeasureSpec)
    }
}
