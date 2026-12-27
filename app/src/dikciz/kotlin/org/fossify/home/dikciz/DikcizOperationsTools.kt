package org.fossify.home.dikciz

import org.fossify.home.R
import kotlin.math.roundToInt
import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.ExecutorService
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.json.JSONArray
import org.json.JSONObject

/** The automation trace screens use the same command boundary as remote clients. */
internal class DikcizOperationsTools(
    private val activity: Activity,
    private val content: LinearLayout,
    private val status: TextView,
    private val views: MutableMap<String, View>,
    private val worker: ExecutorService,
    private val handler: Handler,
    private val modal: (AlertDialog) -> Unit,
) {

    private fun command(type: String, arguments: JSONObject) = DikcizUiCommands.execute("operations:tools", type, arguments)
    // detekt: UI boundary - any tools command failure surfaces as status text, never crashes the settings screen
    @Suppress("TooGenericExceptionCaught")
    private fun task(action: () -> JSONObject, done: (JSONObject) -> Unit) {
        worker.execute {
            try {
                val result = action()
                handler.post { if (!activity.isFinishing && !activity.isDestroyed) done(result) }
            } catch (exception: Exception) {
                android.util.Log.w("DikcizOperations", "Tools request failed: " + exception.javaClass.simpleName)
                handler.post { status.text = DikcizUserErrors.message(activity.resources, exception, activity.getString(R.string.dikciz_request_failed)) }
            }
        }
    }

    fun renderHistory(result: JSONObject, older: () -> Unit, newer: () -> Unit) {
        status.text = activity.getString(R.string.dikciz_ops_history_count, result.getInt("total"), result.getInt("maximumRecords"))
        content.addView(label(activity.getString(R.string.dikciz_ops_history_hint)))
        val rows = result.getJSONArray("items")
        if (rows.length() == 0) content.addView(label(activity.getString(R.string.dikciz_ops_no_records)))
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            content.addView(button(row.getString("name") + "\n" + row.getString("kind") + " · " + row.getString("outcome") + "\n" +
                java.text.DateFormat.getDateTimeInstance().format(java.util.Date(row.getLong("startedAt"))), "operations:history:row:${row.getString("id")}") { detail(row) })
        }
        val navigation = LinearLayout(activity)
        navigation.addView(button(activity.getString(R.string.dikciz_ops_newer), "operations:history:newer", newer).apply { isEnabled = result.getInt("offset") > 0 }, LinearLayout.LayoutParams(0, -2, 1f))
        navigation.addView(button(activity.getString(R.string.dikciz_ops_older), "operations:history:older", older).apply { isEnabled = result.getBoolean("hasMore") }, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(navigation)
    }

    private fun detail(row: JSONObject, offset: Int = 0) {
        task({ command(DikcizAutomationDebugger.TYPE_HISTORY, JSONObject().put("traceId", row.getString("traceId")).put("limit", TRACE_PAGE_SIZE).put("offset", offset)) }) { trace ->
            var showing: AlertDialog? = null
            val items = trace.getJSONArray("items")
            fun describe(item: JSONObject): String = listOfNotNull(
                "${item.getString("kind")}: ${item.getString("name")}", item.getString("outcome"),
                if (item.isNull("trigger")) null else activity.getString(R.string.dikciz_ops_trigger, item.getString("trigger")),
                if (item.isNull("code")) null else activity.getString(R.string.dikciz_ops_code, item.getString("code")),
            ).joinToString("\n")
            val message = activity.getString(
                R.string.dikciz_ops_trace,
                describe(row), row.getString("traceId"), offset + 1, offset + items.length(), trace.getInt("total"),
            ) + "\n\n" +
                (0 until items.length()).reversed().joinToString("\n\n") { describe(items.getJSONObject(it)) }
            val navigation = LinearLayout(activity)
            navigation.addView(button(activity.getString(R.string.dikciz_ops_newer), "operations:trace:newer") {
                showing?.dismiss(); detail(row, (offset - TRACE_PAGE_SIZE).coerceAtLeast(0))
            }.apply { isEnabled = offset > 0 }, LinearLayout.LayoutParams(0, -2, 1f))
            navigation.addView(button(activity.getString(R.string.dikciz_ops_older), "operations:trace:older") {
                showing?.dismiss(); detail(row, offset + TRACE_PAGE_SIZE)
            }.apply { isEnabled = trace.getBoolean("hasMore") }, LinearLayout.LayoutParams(0, -2, 1f))
            val builder = DikcizDialogs.builder(activity).setTitle(row.getString("name")).setMessage(message)
                .setView(navigation).setNegativeButton(R.string.dikciz_dialog_close, null)
            if (row.getString("kind") == "event") {
                builder.setNeutralButton(R.string.dikciz_ops_payload) { _, _ ->
                    task({ command(DikcizAutomationDebugger.TYPE_EVENT, JSONObject().put("recordId", row.getString("id"))) }) {
                        DikcizDialogs.builder(activity).setTitle(R.string.dikciz_ops_retained_event).setMessage(it.toString(2)).setNegativeButton(R.string.dikciz_dialog_close, null).show().also(modal)
                    }
                }
            }
            builder.show().also { showing = it; modal(it) }
        }
    }


    private companion object { const val TRACE_PAGE_SIZE = 50 }

    private fun label(text: String) = TextView(activity).apply {
        this.text = text; applyUiType(UiTypeRole.Body, color = DikcizUiStyle.MUTED); setPadding(dp(12), dp(8), dp(12), dp(8))
    }
    private fun button(text: String, id: String, action: () -> Unit) = UiButton(activity).apply {
        this.text = android.text.SpannableString(text).apply {
            val end = text.indexOf('\n').takeIf { it >= 0 } ?: text.length
            setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (end < text.length) setSpan(android.text.style.ForegroundColorSpan(DikcizUiStyle.MUTED), end, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        contentDescription = text; isAllCaps = false; DikcizUiStyle.button(this)
        setOnClickListener { action() }; views[id] = this
    }
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()
}
