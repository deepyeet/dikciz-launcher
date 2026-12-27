package org.fossify.home.dikciz

import org.fossify.home.R
import kotlin.math.roundToInt
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Rect
import java.lang.ref.WeakReference
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiEdgeInsets
import java.util.concurrent.Executors
import org.json.JSONObject

internal class DikcizOperationsActivity : Activity() {
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var status: TextView
    private val views = linkedMapOf<String, View>()
    private var modal: AlertDialog? = null
    private var labelSequence = 0
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var resourcesTab = false
    private var mode = "activity"
    private var historyOffset = 0
    private var historyKind = "event"
    private lateinit var tools: DikcizOperationsTools
    private lateinit var sectionButton: Button
    private var failuresOnly = false
    private var filterMode = 0
    private lateinit var filterButton: Button
    private lateinit var activityTab: Button
    private lateinit var resourceTab: Button
    private lateinit var activityTabs: LinearLayout
    private var previousActivity = ""
    private var refreshing = false
    private var visible = false
    private val tick = object : Runnable {
        override fun run() {
            if (!visible) return
            refresh()
            handler.postDelayed(this, REFRESH_MILLISECONDS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = (savedInstanceState?.getString("mode") ?: intent.getStringExtra("section") ?: "activity")
            .takeIf { it in MODES } ?: "activity"
        historyOffset = savedInstanceState?.getInt("historyOffset") ?: 0
        historyKind = savedInstanceState?.getString("historyKind") ?: "event"
        resourcesTab = savedInstanceState?.getBoolean("resources") ?: false
        failuresOnly = savedInstanceState?.getBoolean("failures") ?: false
        filterMode = savedInstanceState?.getInt("filter") ?: 0
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = column().apply { setPadding(dp(20), dp(12), dp(20), 0); setBackgroundColor(UiTheme.current.surfaceRaised) }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(label(getString(R.string.dikciz_ops_title), UiTypeRole.Title, UiTheme.current.onSurface), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(button(getString(R.string.dikciz_dialog_close)) { finish() }.also { views["operations:close"] = it })
        root.addView(header)
        sectionButton = button(getString(R.string.dikciz_ops_choose_section)) {
            DikcizDialogs.builder(this).setTitle(R.string.dikciz_ops_title)
                .setItems(
                    arrayOf(
                        getString(R.string.dikciz_ops_debugger),
                        getString(R.string.dikciz_ops_command_activity),
                        getString(R.string.dikciz_ops_resources),
                    ),
                ) { _, selected ->
                    mode = listOf("history", "activity", "resources")[selected]
                    resourcesTab = mode == "resources"; historyOffset = 0; updateTabs(); refresh(true)
                }.setNegativeButton(R.string.dikciz_dialog_cancel, null).show().also(::showModal)
        }
        views["operations:section"] = sectionButton
        root.addView(sectionButton)
        val tabs = LinearLayout(this).apply { setPadding(0, dp(12), 0, dp(12)) }
        activityTab = button(getString(R.string.dikciz_ops_activity)) { mode = "activity"; resourcesTab = false; updateTabs(); refresh(true) }
        resourceTab = button(getString(R.string.dikciz_ops_resources)) { mode = "resources"; resourcesTab = true; updateTabs(); refresh(true) }
        tabs.addView(activityTab, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
        tabs.addView(resourceTab, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4) })
        views["operations:activity"] = activityTab
        views["operations:resources"] = resourceTab
        activityTabs = tabs
        tabs.visibility = if (mode in setOf("activity", "resources")) View.VISIBLE else View.GONE
        root.addView(tabs)
        filterButton = button(filterLabel()) {
            if (mode == "history") {
                DikcizDialogs.builder(this).setTitle(R.string.dikciz_ops_show_history)
                    .setItems(
                        intArrayOf(
                            R.string.dikciz_ops_all_records,
                            R.string.dikciz_ops_events,
                            R.string.dikciz_ops_apps,
                            R.string.dikciz_ops_commands,
                            R.string.dikciz_ops_returned_actions,
                        ).map(::getString).toTypedArray(),
                    ) { _, selected ->
                        historyKind = listOf("", "event", "app", "command", "action")[selected]
                        historyOffset = 0; updateTabs(); refresh(true)
                    }.setNegativeButton(R.string.dikciz_dialog_cancel, null).show().also(::showModal)
                return@button
            }
            DikcizDialogs.builder(this).setTitle(R.string.dikciz_ops_show_activity)
                .setSingleChoiceItems(FILTERS.map(::getString).toTypedArray(), filterMode) { dialog, selected ->
                    filterMode = selected
                    filterButton.text = filterLabel()
                    dialog.dismiss()
                    refresh(true)
                }.setNegativeButton(R.string.dikciz_dialog_cancel, null).show().also(::showModal)
        }
        views["operations:filter"] = filterButton
        root.addView(filterButton)
        updateTabs()
        status = label(getString(R.string.dikciz_ops_loading), UiTypeRole.Body, UiTheme.current.onSurfaceMuted)
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        root.addView(status)
        content = column()
        scroll = ScrollView(this).apply { isFillViewport = true; addView(content); contentDescription = getString(R.string.dikciz_ops_history_description) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        tools = DikcizOperationsTools(this, content, status, views, worker, handler, ::showModal)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.uiEdgeInsets()
            val bottom = maxOf(bars.bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
            view.setPadding(dp(20) + bars.left, dp(12) + bars.top, dp(20) + bars.right, bottom)
            insets
        }
    }

    override fun onResume() { super.onResume(); foreground = WeakReference(this); visible = true; handler.post(tick) }
    override fun onPause() { foreground = null; visible = false; handler.removeCallbacks(tick); super.onPause() }
    override fun onDestroy() { modal?.dismiss(); handler.removeCallbacksAndMessages(null); worker.shutdown(); super.onDestroy() }
    override fun onSaveInstanceState(out: Bundle) {
        out.putString("mode", mode); out.putInt("historyOffset", historyOffset); out.putString("historyKind", historyKind)
        out.putBoolean("resources", resourcesTab); out.putBoolean("failures", failuresOnly); out.putInt("filter", filterMode)
        super.onSaveInstanceState(out)
    }

    // detekt: UI boundary - any section load/render failure surfaces as status text with retry, never crashes the settings screen
    @Suppress("TooGenericExceptionCaught")
    private fun refresh(force: Boolean = false) {
        if (refreshing || isFinishing || isDestroyed || (!force && modal?.isShowing == true) || (!force && ::scroll.isInitialized && scroll.scrollY > 0)) return
        refreshing = true
        val showingMode = mode
        val showingResources = mode == "resources"
        val selectedFilter = filterMode
        worker.execute {
            try {
                val request = JSONObject()
                if (showingMode == "history") {
                    request.put("limit", HISTORY_PAGE_SIZE).put("offset", historyOffset)
                    if (historyKind.isNotBlank()) request.put("kind", historyKind)
                }
                if (showingMode == "activity") {
                    request.put("limit", PAGE_SIZE)
                    if (selectedFilter == 0) request.put("mutatingOnly", true)
                    if (selectedFilter == 2) request.put("outcome", "problem")
                    if (selectedFilter == 3) request.put("outcome", "running")
                }
                val result = DikcizUiCommands.execute("settings:operations",
                    when (showingMode) {
                        "history" -> DikcizAutomationDebugger.TYPE_HISTORY
                        "resources" -> DikcizOperations.TYPE_RESOURCES
                        else -> DikcizOperations.TYPE_READ
                    }, request,
                )
                handler.post {
                    refreshing = false
                    if (!visible || showingMode != mode || selectedFilter != filterMode) return@post
                    val fingerprint = result.toString() + (System.currentTimeMillis() / DateUtils.MINUTE_IN_MILLIS)
                    if (!showingResources && !force && fingerprint == previousActivity) return@post
                    previousActivity = fingerprint
                    val y = scroll.scrollY
                    views.keys.filter { it.startsWith("operations:row:") || it.startsWith("operations:label:") || it.startsWith("operations:history:") }.forEach(views::remove)
                    labelSequence = 0
                    content.removeAllViews()
                    when (showingMode) {
                        "history" -> tools.renderHistory(result,
                            { historyOffset += HISTORY_PAGE_SIZE; scroll.scrollTo(0, 0); refresh(true) },
                            { historyOffset = (historyOffset - HISTORY_PAGE_SIZE).coerceAtLeast(0); scroll.scrollTo(0, 0); refresh(true) })
                        "resources" -> renderResources(result)
                        else -> renderActivity(result)
                    }
                    scroll.post { scroll.scrollTo(0, y) }
                }
            } catch (exception: Exception) {
                android.util.Log.e("DikcizOperations", "Activity view refresh failed", exception)
                handler.post { refreshing = false; status.text = DikcizUserErrors.message(resources, exception, resources.getString(R.string.dikciz_load_section_failed)) }
            }
        }
    }

    // detekt: UI boundary - cancellation command failure surfaces as status text; operation state re-read on refresh
    @Suppress("TooGenericExceptionCaught")
    private fun renderActivity(result: JSONObject) {
        val rows = result.getJSONArray("items")
        status.text = getString(R.string.dikciz_ops_activity_status, result.getInt("total"))
        if (rows.length() == 0) {
            card(
                getString(R.string.dikciz_ops_nothing_title),
                getString(if (filterMode == 0) R.string.dikciz_ops_nothing_changes else R.string.dikciz_ops_nothing_filter),
            )
        }
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            val outcome = row.getString("outcome")
            val command = row.getString("command").replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").replaceFirstChar(Char::uppercase)
            val caller = row.optString("actorName").ifBlank { row.getString("actor") }
            val box = card(command, friendlyActor(caller) + " · " +
                DateUtils.getRelativeTimeSpanString(row.getLong("startedAt"), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
            box.addView(label(outcome.replaceFirstChar(Char::uppercase) + " · " + row.getLong("durationMilliseconds") + " ms",
                UiTypeRole.Body, if (outcome in setOf("failed", "rejected", "interrupted")) UiTheme.current.error else UiTheme.current.accent))
            if (!row.isNull("code")) box.addView(label(row.getString("code"), UiTypeRole.Label, UiTheme.current.onSurfaceMuted))
            if (outcome == "running") box.addView(button(getString(R.string.dikciz_ops_stop)) {
                DikcizDialogs.builder(this).setTitle(R.string.dikciz_ops_stop_title)
                    .setMessage(R.string.dikciz_ops_stop_message)
                    .setPositiveButton(R.string.dikciz_ops_stop_verb) { _, _ ->
                        worker.execute {
                            try {
                                val result = DikcizUiCommands.execute("settings:operations", DikcizOperations.TYPE_CANCEL, JSONObject().put("activityId", row.getString("id")))
                                handler.post { status.text = result.getString("message"); refresh() }
                            } catch (exception: Exception) {
                                android.util.Log.e("DikcizOperations", "Operation cancellation failed: " + exception.javaClass.simpleName)
                                handler.post { status.text = getString(R.string.dikciz_ops_cancel_failed) }
                            }
                        }
                    }.setNegativeButton(R.string.dikciz_ops_keep_running, null).show()
                        .also { showModal(it, DikcizButtonRole.Destructive) }
            }.also { views["operations:row:" + row.getString("id") + ":stop"] = it })
        }
        if (result.optBoolean("hasMore")) content.addView(label(getString(R.string.dikciz_ops_latest_only, PAGE_SIZE), UiTypeRole.Label, UiTheme.current.onSurfaceMuted))
    }

    // detekt: UI boundary - activation command failure surfaces as status text with refresh-and-retry
    @Suppress("TooGenericExceptionCaught")
    private fun renderResources(result: JSONObject) {
        status.text = getString(R.string.dikciz_ops_resources_status)
        val process = result.getJSONObject("process")
        val cpu = process.getJSONObject("cpu")
        card(
            getString(R.string.dikciz_ops_process_title),
            if (cpu.optBoolean("appSampleAvailable")) {
                getString(R.string.dikciz_ops_cpu, cpu.getDouble("appPercentOfCapacity"))
            } else {
                getString(R.string.dikciz_ops_cpu_measuring)
            },
        )
        val memory = process.getJSONObject("memory")
        card(
            getString(R.string.dikciz_ops_memory_title),
            getString(R.string.dikciz_ops_memory, memory.getLong("availableBytes") / MEBIBYTE, memory.getLong("totalBytes") / MEBIBYTE),
        )
        card(
            getString(R.string.dikciz_ops_network_title),
            getString(R.string.dikciz_ops_network, result.getLong("uidReceivedBytes") / KIBIBYTE, result.getLong("uidSentBytes") / KIBIBYTE),
        )
        // Explicit owner re-activation: units whose content no longer
        // matches their pin stay inactive until the owner activates
        // exactly the listed unit after seeing what changed.
        val inactive = result.optJSONArray("inactiveUnitDetails")
        if (inactive != null) {
            for (index in 0 until inactive.length()) {
                val unit = inactive.getJSONObject(index)
                val key = unit.getString("unit")
                val changed = unit.optJSONArray("changedComponents")
                val detail = buildString {
                    append(getString(if (unit.optString("change") == "new") R.string.dikciz_ops_inactive_never else R.string.dikciz_ops_inactive_changed))
                    if (changed != null && changed.length() > 0) {
                        append("\n")
                        append(getString(R.string.dikciz_ops_inactive_parts, (0 until changed.length()).joinToString(", ") { changed.optString(it) }))
                    }
                    append("\n")
                    append(getString(R.string.dikciz_ops_inactive_note))
                }
                val box = card(getString(R.string.dikciz_ops_inactive_title, key), detail)
                box.addView(button(getString(R.string.dikciz_activate_named, key)) {
                    DikcizDialogs.builder(this).setTitle(R.string.dikciz_ops_activate_unit_title)
                        .setMessage(getString(R.string.dikciz_ops_activate_unit_message, key, detail))
                        .setNegativeButton(R.string.dikciz_keep_inactive, null)
                        .setPositiveButton(R.string.dikciz_activate) { _, _ ->
                            worker.execute {
                                try {
                                    DikcizUiCommands.execute(
                                        "settings:resources",
                                        DikcizOperations.TYPE_CONTROL,
                                        JSONObject().put("target", "activation")
                                            .put("units", org.json.JSONArray(listOf(key)))
                                            // Reviewed-hash TOCTOU guard:
                                            // a unit changed since this
                                            // screen rendered is refused.
                                            .put(
                                                "expectedHashes",
                                                JSONObject().put(
                                                    key,
                                                    unit.optString("currentHash"),
                                                ),
                                            ),
                                    )
                                    handler.post { refresh(true) }
                                } catch (exception: Exception) {
                                    android.util.Log.e(
                                        "DikcizOperations",
                                        "Activation failed: " + exception.javaClass.simpleName,
                                    )
                                    handler.post { status.text = getString(R.string.dikciz_ops_activate_failed, key) }
                                }
                            }
                        }.show().also(::showModal)
                }.also { views["operations:row:activation:" + key] = it })
            }
        }
        val widgets = result.getJSONArray("widgets")
        for (index in 0 until widgets.length()) {
            val widget = widgets.getJSONObject(index)
            if (!widget.getBoolean("enabled")) continue
            val box = card(
                widget.getString("title"),
                getString(
                    R.string.dikciz_ops_widget_state,
                    getString(if (widget.getBoolean("enabled")) R.string.dikciz_ops_enabled else R.string.dikciz_ops_disabled),
                ),
            )
            if (widget.getBoolean("enabled")) resourceButton(box, getString(R.string.dikciz_ops_pause_widget), "widget", widget.getString("id"), widget.getString("pageId"))
        }
        card(getString(R.string.dikciz_ops_callers_title), getString(R.string.dikciz_ops_callers_detail))
        val actors = result.getJSONArray("actors")
        for (index in 0 until minOf(5, actors.length())) {
            val item = actors.getJSONObject(index)
            card(
                friendlyActor(item.getString("actor")),
                getString(R.string.dikciz_ops_actor_detail, item.getLong("commands"), item.getLong("running"), item.getLong("executorThreadCpuMilliseconds")),
            )
        }
        card(getString(R.string.dikciz_ops_measure_title), result.getString("limitations"))
    }

    // detekt: UI boundary - resource control failure surfaces as status text; state re-read on refresh
    @Suppress("TooGenericExceptionCaught")
    private fun resourceButton(box: LinearLayout, title: String, target: String, id: String, pageId: String? = null) {
        box.addView(button(title) {
            DikcizDialogs.builder(this).setTitle(title + "?")
                .setMessage(R.string.dikciz_ops_stop_resource_message)
                .setNegativeButton(R.string.dikciz_dialog_cancel, null)
                .setPositiveButton(title) { _, _ ->
                    worker.execute {
                        try {
                            val request = JSONObject().put("target", target).put("id", id)
                            if (pageId != null) request.put("pageId", pageId)
                            DikcizUiCommands.execute("settings:resources", DikcizOperations.TYPE_CONTROL, request)
                            handler.post { refresh(true) }
                        } catch (exception: Exception) {
                            android.util.Log.e("DikcizOperations", "Resource control failed: " + exception.javaClass.simpleName)
                            handler.post { status.text = getString(R.string.dikciz_ops_stop_resource_failed) }
                        }
                    }
                }.show()
                    .also { showModal(it, DikcizButtonRole.Destructive) }
        }.also { views["operations:row:" + target + ":" + id + ":pause"] = it })
    }

    private fun card(title: String, detail: CharSequence): LinearLayout {
        val box = column().apply {
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(UiTheme.current.surface) }
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        box.addView(label(title, UiTypeRole.Section, UiTheme.current.onSurface))
        box.addView(label(detail, UiTypeRole.Body, UiTheme.current.onSurfaceMuted))
        content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        return box
    }

    private fun label(value: CharSequence, role: UiTypeRole, color: Int) = TextView(this).apply {
        text = value; applyUiType(role, color = color); setPadding(0, dp(4), 0, dp(4))
        views[(if (::content.isInitialized) "operations:label:" else "operations:header:") + labelSequence++] = this
    }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun button(value: String, action: () -> Unit) = UiButton(this).apply {
        text = value; contentDescription = value; isAllCaps = false; minHeight = dp(48)
        DikcizUiStyle.button(this)
        setOnClickListener { action() }
    }
    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

    private fun updateTabs() {
        DikcizUiStyle.button(activityTab, !resourcesTab)
        DikcizUiStyle.button(resourceTab, resourcesTab)
        activityTabs.visibility = if (mode in setOf("activity", "resources")) View.VISIBLE else View.GONE
        sectionButton.text = getString(
            R.string.dikciz_ops_filter_button,
            getString(
                when (mode) {
                    "history" -> R.string.dikciz_ops_debugger
                    "resources" -> R.string.dikciz_ops_resources
                    else -> R.string.dikciz_ops_command_activity
                },
            ),
        )
        filterButton.text = filterLabel()
        filterButton.visibility = if (mode == "resources") View.GONE else View.VISIBLE
    }

    /** The filter button: what is listed now, with the list arrow. */
    private fun filterLabel(): String {
        val label = if (mode != "history") {
            getString(FILTERS[filterMode])
        } else {
            getString(
                when (historyKind) {
                    "" -> R.string.dikciz_ops_all_records
                    "app" -> R.string.dikciz_ops_apps
                    "command" -> R.string.dikciz_ops_commands
                    "action" -> R.string.dikciz_ops_returned_actions
                    else -> R.string.dikciz_ops_events
                },
            )
        }
        return getString(R.string.dikciz_ops_filter_button, label)
    }

    private fun friendlyActor(value: String): String = when {
        value in setOf("owner", "Owner", "local-owner") -> getString(R.string.dikciz_actor_you)
        value.startsWith("htmlWidget:") ->
            getString(R.string.dikciz_actor_widget, value.substringAfter('-').replace('-', ' '))
        value.startsWith("lua:") ->
            getString(R.string.dikciz_actor_script, value.substringAfter(':').replace('-', ' '))
        value == "chat" || value.startsWith("chat:") -> getString(R.string.dikciz_actor_assistant)
        value == "remote-owner" -> getString(R.string.dikciz_actor_remote_owner)
        value == "settings:rules" -> getString(R.string.dikciz_actor_rules)
        value == "settings:backups" -> getString(R.string.dikciz_actor_backups)
        value in setOf("settings:resources", "settings:operations") ->
            getString(R.string.dikciz_actor_resources)
        else -> value
    }

    private fun showModal(
        dialog: AlertDialog,
        positiveRole: DikcizButtonRole = DikcizButtonRole.Primary,
    ) {
        modal = dialog
        DikcizDialogs.style(dialog, positiveRole = positiveRole)
        dialog.setOnDismissListener { if (modal === dialog) modal = null }
    }

    fun semanticViews(): Map<String, View> {
        val dialog = modal?.takeIf { it.isShowing } ?: return views
        val result = linkedMapOf<String, View>()
        for ((name, buttonId) in mapOf("confirm" to AlertDialog.BUTTON_POSITIVE, "cancel" to AlertDialog.BUTTON_NEGATIVE)) {
            dialog.getButton(buttonId)?.takeIf { it.visibility == View.VISIBLE }?.let { result["operations:dialog:" + name] = it }
        }
        views.filterKeys { it.startsWith("operations:trace:") }.forEach { (key, view) -> if (view.isAttachedToWindow) result[key] = view }
        dialog.findViewById<TextView>(android.R.id.message)?.let { result["operations:dialog:message"] = it }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.takeIf { it.visibility == View.VISIBLE }?.let { result["operations:dialog:neutral"] = it }
        dialog.listView?.let { list ->
            for (index in 0 until list.childCount) {
                val position = list.firstVisiblePosition + index
                result["operations:filter:" + position] = list.getChildAt(index).apply {
                    setOnClickListener { list.performItemClick(this, position, list.adapter.getItemId(position)) }
                }
            }
        }
        return result
    }
    fun foregroundDialog(): AlertDialog? = modal?.takeIf { it.isShowing }
    private fun dialogScroll(view: View?): ScrollView? {
        if (view is ScrollView && view.isShown) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) dialogScroll(view.getChildAt(index))?.let { return it }
        return null
    }
    private fun activeScroll(): ScrollView = dialogScroll(foregroundDialog()?.window?.decorView) ?: scroll
    fun scrollState(): JSONObject {
        val target = activeScroll()
        return JSONObject().put("y", target.scrollY).put("range", target.getChildAt(0)?.height ?: 0).put("extent", target.height)
    }
    fun scrollBy(delta: Int) { activeScroll().scrollBy(0, delta) }
    fun scrollTo(view: View) { view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true) }

    companion object {
        private var foreground: WeakReference<DikcizOperationsActivity>? = null
        fun current(): DikcizOperationsActivity? = foreground?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
        private val FILTERS = listOf(
            R.string.dikciz_ops_filter_actions,
            R.string.dikciz_ops_filter_all,
            R.string.dikciz_ops_filter_problems,
            R.string.dikciz_ops_filter_running,
        )
        private val MODES = setOf("history", "activity", "resources")
        const val REFRESH_MILLISECONDS = 3000L
        const val PAGE_SIZE = 100
        private const val HISTORY_PAGE_SIZE = 30
        const val MEBIBYTE = 1048576L
        const val KIBIBYTE = 1024L
    }
}
