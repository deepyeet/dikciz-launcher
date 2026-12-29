package org.fossify.home.dikciz

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.os.Build
import android.os.Looper
import android.os.Process
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.io.File
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.widgets.ProviderPreviewFrame
import org.fossify.home.dikciz.widgets.WidgetPickerCallbacks
import org.fossify.home.dikciz.widgets.WidgetPickerView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.util.ReflectionHelpers

/** D30-2a: provider widget frame (I-2a.1..3), and the picker's `previewLayout` (I-2a.4). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ProviderWidgetRenderingTest {
    private lateinit var controller: ActivityController<DikcizHomeActivity>
    private lateinit var activity: DikcizHomeActivity
    private var nextWidgetId = 100

    @Before
    fun startHome() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizControlPlaneRuntime.forgetProcessForTest()
        controller = Robolectric.buildActivity(DikcizHomeActivity::class.java).create().visible()
        idle()
        activity = controller.get()
        activity.homeConfiguration = activity.homeConfigStore.loadFreshStarterConfiguration()
    }

    @After
    fun stopHome() {
        controller.pause().stop().destroy()
        idle()
        DikcizControlPlaneRuntime.forgetProcessForTest()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    private fun dp(value: Int) = activity.densityPixels(value)

    private fun bindProvider(): ProviderHomeWidget {
        val id = nextWidgetId++
        val info = providerInfo(activity, "Clock$id")
        Shadows.shadowOf(activity.appWidgetManager).addBoundWidget(id, info)
        return ProviderHomeWidget(
            id = "w$id",
            title = "Clock",
            provider = info.provider.flattenToString(),
            appWidgetID = id,
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 4, 2),
        )
    }

    private fun frameFor(widget: HomeWidget, widthDp: Int = 200, heightDp: Int = 100): FrameLayout {
        val frame = activity.createWidgetView(widget, isPageLocked = false)
        activity.providerWidgetHostView(frame)?.let(::giveFrameworkState)
        layout(frame, widthDp, heightDp)
        return frame
    }

    private fun layout(view: View, widthDp: Int, heightDp: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(dp(widthDp), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dp(heightDp), View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, dp(widthDp), dp(heightDp))
        idle()
    }

    private fun options(frame: View) = activity.appWidgetManager.getAppWidgetOptions(hostOf(frame).appWidgetId)

    private fun hostOf(frame: View): AppWidgetHostView = activity.providerWidgetHostView(frame)!!

    private fun contentOf(frame: View): ViewGroup = hostOf(frame).parent as ViewGroup

    private fun styleDefaults(style: DikcizStyle) {
        activity.homeConfiguration = activity.homeConfiguration!!.copy(
            styleDefaults = DikcizStyleDefaults(widget = style),
        )
    }

    private fun outlineRadius(view: View): Float {
        val outline = Outline()
        view.outlineProvider.getOutline(view, outline)
        return outline.radius
    }

    private fun render(frame: View): Bitmap {
        val bitmap = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        frame.background.setBounds(0, 0, frame.width, frame.height)
        frame.background.draw(Canvas(bitmap))
        return bitmap
    }

    // --- I-2a.1 ---

    @Test
    fun disabledProviderIsDimmedOnce() {
        val frame = frameFor(bindProvider().copy(enabled = false))
        assertEquals(0.55f, frame.alpha * hostOf(frame).alpha, 0.0001f)
        assertEquals(1f, hostOf(frame).alpha, 0f)
    }

    // --- I-2a.2 ---

    @Test
    fun unstyledProviderIsTransparentUnclippedAndInsetSixDp() {
        val frame = frameFor(bindProvider())
        assertNull(frame.background)
        assertFalse(frame.clipToOutline)
        val content = contentOf(frame)
        assertEquals(listOf(dp(6), dp(6), dp(6), dp(6)), padding(content))
        val host = hostOf(frame)
        assertEquals("the framework padding must not add to the inset", listOf(0, 0, 0, 0), padding(host))
        assertEquals(dp(200) - dp(12), host.width)
        assertEquals(dp(100) - dp(12), host.height)
        val margins = frame.layoutParams as ViewGroup.MarginLayoutParams
        assertEquals(0, margins.leftMargin + margins.topMargin + margins.rightMargin + margins.bottomMargin)
    }

    @Test
    fun providerChangeDoesNotBringTheFrameworkPaddingBack() {
        val info = providerInfo(activity, "Padded")
        val framework = AppWidgetHostView.getDefaultPaddingForWidget(activity, info.provider, null)
        assertTrue("the framework does pad this provider", framework.left > 0)
        val host = hostOf(frameFor(bindProvider()))
        // Robolectric swallows the framework's setAppWidget, so put on the padding it would.
        host.setPadding(framework.left, framework.top, framework.right, framework.bottom)
        host.setAppWidget(host.appWidgetId, host.appWidgetInfo)
        assertEquals(listOf(0, 0, 0, 0), padding(host))
    }

    @Test
    fun styledProviderDrawsExactlyWhatItsStyleAsksFor() {
        val style = DikcizStyle(
            background = DikcizBackgroundStyle(color = "#FF0000"),
            border = DikcizBorderStyle(color = "#00FF00", radiusDP = 20, widths = DikcizBoxEdges(all = 2)),
            margin = DikcizBoxEdges(all = 3),
            padding = DikcizBoxEdges(all = 10, left = 0),
        )
        val frame = frameFor(bindProvider().copy(style = style))
        val bitmap = render(frame)
        assertEquals(Color.RED, bitmap.getPixel(frame.width / 2, frame.height / 2))
        assertEquals(Color.GREEN, bitmap.getPixel(frame.width / 2, 1))
        assertEquals("outside the radius stays empty", 0, bitmap.getPixel(0, 0))
        val margins = frame.layoutParams as ViewGroup.MarginLayoutParams
        assertEquals(
            List(4) { dp(3) },
            listOf(margins.leftMargin, margins.topMargin, margins.rightMargin, margins.bottomMargin),
        )
        assertEquals(listOf(0, dp(10), dp(10), dp(10)), padding(contentOf(frame)))
        assertTrue(frame.clipToOutline)
        assertEquals(dp(20).toFloat(), outlineRadius(frame), 0f)
    }

    @Test
    fun aRadiusAloneClipsWithoutDrawingAndSpacingAloneDoesNeither() {
        val rounded = frameFor(bindProvider().copy(style = DikcizStyle(border = DikcizBorderStyle(radiusDP = 4))))
        assertNull(rounded.background)
        assertTrue(rounded.clipToOutline)
        assertEquals(dp(4).toFloat(), outlineRadius(rounded), 0f)

        val spaced = frameFor(bindProvider().copy(style = DikcizStyle(margin = DikcizBoxEdges(all = 5))))
        assertNull(spaced.background)
        assertFalse(spaced.clipToOutline)
        assertEquals(dp(5), (spaced.layoutParams as ViewGroup.MarginLayoutParams).topMargin)
        assertEquals(listOf(dp(6), dp(6), dp(6), dp(6)), padding(contentOf(spaced)))
    }

    @Test
    fun aOneEdgeBorderStrokesOnlyThatEdge() {
        val style = DikcizStyle(
            border = DikcizBorderStyle(color = "#00FF00", radiusDP = 0, widths = DikcizBoxEdges(bottom = 4)),
        )
        val frame = frameFor(bindProvider().copy(style = style))
        val bitmap = render(frame)
        assertEquals(Color.GREEN, bitmap.getPixel(frame.width / 2, frame.height - 2))
        assertEquals(0, bitmap.getPixel(frame.width / 2, 1))
        assertEquals(0, bitmap.getPixel(1, frame.height / 2))
        assertEquals(0, bitmap.getPixel(frame.width / 2, frame.height / 2))
    }

    @Test
    fun styleDefaultsWithoutABackgroundNeverFrameAProvider() {
        styleDefaults(
            DikcizStyle(
                border = DikcizBorderStyle(color = "#00FF00", radiusDP = 9),
                margin = DikcizBoxEdges(all = 7),
                padding = DikcizBoxEdges(all = 11),
                text = DikcizTextStyle(sizeSP = 18),
            ),
        )
        val frame = frameFor(bindProvider())
        assertNull(frame.background)
        assertFalse(frame.clipToOutline)
        assertEquals(0, (frame.layoutParams as ViewGroup.MarginLayoutParams).topMargin)
        assertEquals(listOf(dp(6), dp(6), dp(6), dp(6)), padding(contentOf(frame)))
    }

    @Test
    fun styleDefaultsWithAnExplicitBackgroundOrOpacityApply() {
        styleDefaults(
            DikcizStyle(
                background = DikcizBackgroundStyle(color = "#0000FF"),
                margin = DikcizBoxEdges(all = 7),
            ),
        )
        val colored = frameFor(bindProvider())
        assertEquals(Color.BLUE, render(colored).getPixel(colored.width / 2, colored.height / 2))
        assertEquals(dp(7), (colored.layoutParams as ViewGroup.MarginLayoutParams).topMargin)

        styleDefaults(DikcizStyle(background = DikcizBackgroundStyle(opacity = 0.5)))
        val faded = frameFor(bindProvider())
        val alpha = Color.alpha(render(faded).getPixel(faded.width / 2, faded.height / 2))
        assertTrue("half-transparent theme surface, alpha=$alpha", alpha in 100..140)
    }

    @Test
    fun htmlClipRadiusIsTheDrawnBorderRadius() {
        fun html(style: DikcizStyle?) = HtmlHomeWidget(
            id = "html",
            title = "Page",
            html = "",
            enabled = false,
            cell = DikcizGridRectangle(0, 0, 4, 2),
            style = style,
        )
        activity.homeConfiguration = activity.homeConfiguration!!.copy(styleDefaults = DikcizStyleDefaults())
        activity.activeTheme = null
        val plain = frameFor(html(null))
        assertTrue(plain.clipToOutline)
        assertEquals(dp(12).toFloat(), outlineRadius(plain), 0f)
        val styled = frameFor(html(DikcizStyle(border = DikcizBorderStyle(radiusDP = 30))))
        assertEquals(dp(30).toFloat(), outlineRadius(styled), 0f)
    }

    @Test
    fun theShippedStarterDefaultsLeaveAProviderTransparentAndInset() {
        val shipped = activity.homeConfigStore.loadFreshStarterConfiguration().styleDefaults.widget
        assertEquals(0.0, shipped.background?.opacity)
        val frame = ProviderWidgetFramePolicy.resolve(widgetStyle = null, defaultStyle = shipped)
        assertFalse(frame.drawsSurface)
        assertFalse(frame.clipsToRadius)
        assertEquals(DikcizStyle(padding = DikcizBoxEdges(left = 6, top = 6, right = 6, bottom = 6)), frame.style)
    }

    @Test
    fun theConnectCardKeepsTheCellAndOnlyAskedPadding() {
        val unconnected = bindProvider().copy(appWidgetID = 0)
        assertEquals(listOf(0, 0, 0, 0), padding(cardContainer(frameFor(unconnected))))
        val padded = unconnected.copy(style = DikcizStyle(padding = DikcizBoxEdges(top = 8)))
        assertEquals(listOf(0, dp(8), 0, 0), padding(cardContainer(frameFor(padded))))
    }

    private fun cardContainer(frame: FrameLayout): View =
        (0 until frame.childCount).map(frame::getChildAt).first { it is LinearLayout }

    // --- I-2a.3 ---

    @Test
    fun reportedSizeIsTheContentBoxWithTheInsetTakenOffOnce() {
        val frame = frameFor(bindProvider(), widthDp = 200, heightDp = 100)
        val options = options(frame)
        assertEquals(188, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))
        assertEquals(188, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH))
        assertEquals(88, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT))
        assertEquals(88, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
        @Suppress("DEPRECATION")
        val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
        assertEquals(listOf(SizeF(188f, 88f)), sizes)
    }

    @Test
    fun reportedSizeIsNeverNegative() {
        // Smaller than the two insets together: the host has no box, so nothing is reported.
        val collapsed = frameFor(bindProvider(), widthDp = 8, heightDp = 8)
        assertEquals(0, hostOf(collapsed).width)
        assertFalse(options(collapsed).containsKey(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))

        val sliver = frameFor(bindProvider(), widthDp = 14, heightDp = 14)
        val options = options(sliver)
        assertEquals(2, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))
        assertEquals(2, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT))
    }

    @Test
    fun resizingGivesTheHostTheCellLessInsetAndMargins() {
        val frame = frameFor(bindProvider().copy(style = DikcizStyle(margin = DikcizBoxEdges(all = 4))))
        activity.updateProviderWidgetHostHeight(frame, dp(300))
        assertEquals(dp(300) - dp(8) - dp(12), hostOf(frame).layoutParams.height)
        activity.updateProviderWidgetHostHeight(frame, dp(4))
        assertEquals(0, hostOf(frame).layoutParams.height)
    }

    // --- I-2a.4 ---

    private fun picker(
        previewLayoutResId: Int,
        preview: android.graphics.drawable.Drawable?,
        packageName: String = activity.packageName,
        onFailure: (String, String) -> Unit = { _, _ -> },
        onSelect: (WidgetPickerEntry) -> Unit = {},
    ): Pair<WidgetPickerView, () -> View> {
        val info = providerInfo(activity, "Preview", packageName)
        val entry = ProviderWidgetPickerEntry(
            providerInfo = info,
            label = "Player",
            preview = preview,
            askedSpan = DikcizGridSpan(8, 6),
            previewLayoutResId = previewLayoutResId,
        )
        var card: View? = null
        val view = WidgetPickerView(
            context = activity,
            categories = listOf(
                WidgetPickerCategory(
                    automationID = "apps",
                    label = "App widgets",
                    icon = UiFixtures.icon(0),
                    entries = emptyList(),
                    applications = listOf(
                        WidgetPickerApplication(
                            packageName = packageName,
                            label = "Player app",
                            icon = UiFixtures.icon(1),
                            providers = listOf(entry),
                        ),
                    ),
                ),
            ),
            grid = DikcizNativeGrid.BUNDLED_DEFAULT,
            isPageFull = false,
            callbacks = WidgetPickerCallbacks(
                onClose = {},
                onSelectEntry = onSelect,
                onBeginDragEntry = { _, _, _, _ -> false },
                onRegisterEntry = { picked, registered -> if (picked == entry) card = registered },
                onPreviewLayoutFailed = onFailure,
            ),
        )
        layout(view, 412, 800)
        return view to { card!! }
    }

    @Test
    fun pickerPrefersPreviewLayoutAndKeepsItInertBoundedAndScaled() {
        var selected = 0
        val (view, card) = picker(
            previewLayoutResId = android.R.layout.simple_list_item_1,
            preview = UiFixtures.icon(0),
            onSelect = { selected += 1 },
        )
        val frame = descendants(card()).filterIsInstance<ProviderPreviewFrame>().single()
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, frame.importantForAccessibility)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, frame.descendantFocusability)
        val inflated = frame.getChildAt(0)
        assertTrue(inflated is TextView)
        assertFalse(inflated.isClickable || inflated.isLongClickable || inflated.isFocusable)
        assertFalse(inflated.hasOnClickListeners())
        assertTrue("laid out no larger than the bound", inflated.width <= dp(384) && inflated.height <= dp(384 + 144))
        assertTrue("scaled into the preview box", inflated.width * inflated.scaleX <= frame.width + 1f)
        assertTrue(inflated.height * inflated.scaleY <= frame.height + 1f)
        assertTrue(frame.width <= dp(72) && frame.height <= dp(56))
        assertTrue(descendants(card()).none { it is ImageView })
        card().performClick()
        assertEquals(1, selected)

        // Searching re-renders the cards and reuses the one inflation.
        view.searchInput.setText("Player")
        idle()
        assertTrue(descendants(card()).any { it === frame })
    }

    @Test
    fun aPreviewLayoutWithAListIsShown() {
        // AdapterView throws from setOnClickListener, so stripping clicks must not call it.
        val failures = mutableListOf<String>()
        val (_, card) = picker(
            previewLayoutResId = android.R.layout.list_content,
            preview = UiFixtures.icon(0),
            onFailure = { _, errorClass -> failures += errorClass },
        )
        assertEquals(emptyList<String>(), failures)
        val frame = descendants(card()).filterIsInstance<ProviderPreviewFrame>().single()
        val list = descendants(frame).filterIsInstance<ListView>().single()
        assertFalse(list.isClickable || list.isFocusable)
    }

    @Test
    fun aBrokenPreviewLayoutFallsBackToThePictureThenTheIcon() {
        val failures = mutableListOf<String>()
        val picture = UiFixtures.icon(0)
        val (_, withPicture) = picker(
            previewLayoutResId = 0x7f7f7f7f,
            preview = picture,
            onFailure = { _, errorClass -> failures += errorClass },
        )
        assertTrue(descendants(withPicture()).filterIsInstance<ImageView>().single().drawable === picture)
        assertEquals(1, failures.size)

        val (_, withoutPicture) = picker(previewLayoutResId = 0x7f7f7f7f, preview = null)
        assertNotNull(descendants(withoutPicture()).filterIsInstance<ImageView>().single().drawable)

        val (_, missingPackage) = picker(
            previewLayoutResId = android.R.layout.simple_list_item_1,
            preview = picture,
            packageName = "example.invented.absent",
            onFailure = { _, errorClass -> failures += errorClass },
        )
        assertTrue(descendants(missingPackage()).filterIsInstance<ImageView>().single().drawable === picture)
        assertEquals(2, failures.size)
    }

    private fun padding(view: View) = listOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)

    private fun descendants(view: View): List<View> = listOf(view) +
        ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { descendants(group.getChildAt(it)) } }
            ?: emptyList())

    companion object {
        /**
         * Robolectric's AppWidgetHostView shadow keeps `setAppWidget` to itself. These two fields
         * are what the framework's size report reads, so set them as the real method would.
         */
        fun giveFrameworkState(host: AppWidgetHostView) {
            ReflectionHelpers.setField(AppWidgetHostView::class.java, host, "mAppWidgetId", host.appWidgetId)
            ReflectionHelpers.setField(AppWidgetHostView::class.java, host, "mInfo", host.appWidgetInfo)
        }

        /** A bindable provider of this package, so the framework applies its real default widget padding. */
        fun providerInfo(
            context: android.content.Context,
            name: String,
            packageName: String = context.packageName,
        ): AppWidgetProviderInfo {
            val info = AppWidgetProviderInfo()
            info.provider = ComponentName(packageName, "$packageName.$name")
            info.initialLayout = android.R.layout.simple_list_item_1
            info.minWidth = 100
            info.minHeight = 50
            val activityInfo = ActivityInfo().apply {
                applicationInfo = context.applicationInfo
                this.packageName = packageName
                this.name = "$packageName.$name"
            }
            AppWidgetProviderInfo::class.java.getDeclaredField("providerInfo")
                .apply { isAccessible = true }
                .set(info, activityInfo)
            return info
        }
    }
}

/** D30-2a: which providers offer `previewLayout` to the picker. */
@RunWith(RobolectricTestRunner::class)
class ProviderWidgetPickerCatalogueTest {
    @Test
    @Config(sdk = [35])
    fun previewLayoutIsOfferedOnAndroidTwelve() {
        assertEquals(android.R.layout.simple_list_item_1, cataloguedPreviewLayout())
    }

    @Test
    @Config(sdk = [30])
    fun previewLayoutIsNotReadBeforeAndroidTwelve() {
        assertEquals(0, cataloguedPreviewLayout())
    }

    private fun cataloguedPreviewLayout(): Int {
        val context = RuntimeEnvironment.getApplication()
        val packageName = "example.invented.player"
        Shadows.shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                this.packageName = packageName
                applicationInfo = ApplicationInfo().apply { this.packageName = packageName }
            },
        )
        val info = ProviderWidgetRenderingTest.providerInfo(context, "Catalogued", packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            info.previewLayout = android.R.layout.simple_list_item_1
        }
        val appWidgetManager = AppWidgetManager.getInstance(context)
        Shadows.shadowOf(appWidgetManager).addInstalledProvidersForProfile(Process.myUserHandle(), info)
        val catalogue = DikcizWidgetPickerCatalogue(
            context = context,
            appWidgetManager = appWidgetManager,
            logger = DikcizLogger("provider-preview", File(context.filesDir, "test-logs")),
            loadLaunchableApps = { emptyList() },
        )
        return catalogue.widgetPickerCategories(htmlPackages = emptyList())
            .flatMap { category -> category.applications }
            .flatMap { application -> application.providers }
            .single { entry -> entry.providerInfo.provider == info.provider }
            .previewLayoutResId
    }
}
