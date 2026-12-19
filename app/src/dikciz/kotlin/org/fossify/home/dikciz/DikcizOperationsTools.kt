package org.fossify.home.dikciz

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.ExecutorService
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
    private val refresh: () -> Unit,
) {

    private fun command(type: String, arguments: JSONObject) = DikcizUiCommands.execute("operations:tools", type, arguments)
    private fun task(action: () -> JSONObject, done: (JSONObject) -> Unit) {
        worker.execute {
            try {
                val result = action()
                handler.post { if (!activity.isFinishing && !activity.isDestroyed) done(result) }
            } catch (exception: Exception) {
                android.util.Log.w("DikcizOperations", "Tools request failed: " + exception.javaClass.simpleName)
                handler.post { status.text = exception.message ?: "Request failed. Refresh to retry." }
            }
        }
    }

    fun renderHistory(result: JSONObject, older: () -> Unit, newer: () -> Unit) {
        status.text = "${result.getInt("total")} records. Seven days, up to ${result.getInt("maximumRecords")}."
        content.addView(label("Tap an event to see its handlers and commands. Event payloads have separate retention limits."))
        val rows = result.getJSONArray("items")
        if (rows.length() == 0) content.addView(label("No records match. Choose another filter or return to newer records."))
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            content.addView(button(row.getString("name") + "\n" + row.getString("kind") + " · " + row.getString("outcome") + "\n" +
                java.text.DateFormat.getDateTimeInstance().format(java.util.Date(row.getLong("startedAt"))), "operations:history:row:${row.getString("id")}") { detail(row) })
        }
        val navigation = LinearLayout(activity)
        navigation.addView(button("Newer", "operations:history:newer", newer).apply { isEnabled = result.getInt("offset") > 0 }, LinearLayout.LayoutParams(0, -2, 1f))
        navigation.addView(button("Older", "operations:history:older", older).apply { isEnabled = result.getBoolean("hasMore") }, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(navigation)
    }

    private fun detail(row: JSONObject, offset: Int = 0) {
        task({ command(DikcizAutomationDebugger.TYPE_HISTORY, JSONObject().put("traceId", row.getString("traceId")).put("limit", TRACE_PAGE_SIZE).put("offset", offset)) }) { trace ->
            var showing: AlertDialog? = null
            val items = trace.getJSONArray("items")
            fun describe(item: JSONObject): String = listOfNotNull(
                "${item.getString("kind")}: ${item.getString("name")}", item.getString("outcome"),
                if (item.isNull("trigger")) null else "Trigger: ${item.getString("trigger")}",
                if (item.isNull("code")) null else "Code: ${item.getString("code")}",
            ).joinToString("\n")
            val message = "Selected record\n" + describe(row) + "\n\nTrace ${row.getString("traceId")}\nRecords ${offset + 1} to ${offset + items.length()} of ${trace.getInt("total")}\n\n" +
                (0 until items.length()).reversed().joinToString("\n\n") { describe(items.getJSONObject(it)) }
            val navigation = LinearLayout(activity)
            navigation.addView(button("Newer", "operations:trace:newer") {
                showing?.dismiss(); detail(row, (offset - TRACE_PAGE_SIZE).coerceAtLeast(0))
            }.apply { isEnabled = offset > 0 }, LinearLayout.LayoutParams(0, -2, 1f))
            navigation.addView(button("Older", "operations:trace:older") {
                showing?.dismiss(); detail(row, offset + TRACE_PAGE_SIZE)
            }.apply { isEnabled = trace.getBoolean("hasMore") }, LinearLayout.LayoutParams(0, -2, 1f))
            val builder = DikcizDialogs.builder(activity).setTitle(row.getString("name")).setMessage(message)
                .setView(navigation).setNegativeButton("Close", null)
            if (row.getString("kind") == "event") {
                builder.setNeutralButton("Event payload") { _, _ ->
                    task({ command(DikcizAutomationDebugger.TYPE_EVENT, JSONObject().put("recordId", row.getString("id"))) }) {
                        DikcizDialogs.builder(activity).setTitle("Retained event").setMessage(it.toString(2)).setNegativeButton("Close", null).show().also(modal)
                    }
                }
                builder.setPositiveButton("Simulate") { _, _ -> chooseTarget(row.getString("id")) }
            }
            builder.show().also { showing = it; modal(it) }
        }
    }

    private fun chooseTarget(recordId: String) {
        task({
            val config = HomeConfigStore(activity).loadOrCreate()
            val targets = JSONArray(config.scripts.map { JSONObject().put("scriptId", it.id).put("title", it.title) })
            JSONObject().put("items", targets)
        }) { result ->
            val targets = result.getJSONArray("items")
            if (targets.length() == 0) { status.text = "No scripts to simulate."; return@task }
            DikcizDialogs.builder(activity).setTitle("Simulate current handler")
                .setItems((0 until targets.length()).map { targets.getJSONObject(it).getString("title") }.toTypedArray()) { _, selected ->
                    val target = targets.getJSONObject(selected)
                    val request = JSONObject().put("recordId", recordId)
                    listOf("scriptId").filter(target::has).forEach { request.put(it, target.getString(it)) }
                    task({ command(DikcizAutomationDebugger.TYPE_SIMULATE, request) }) {
                        DikcizDialogs.builder(activity).setTitle("Simulation only").setMessage(it.toString(2)).setNegativeButton("Close", null).show().also(modal)
                    }
                }.setNegativeButton("Cancel", null).show().also(modal)
        }
    }

    private companion object { const val TRACE_PAGE_SIZE = 50 }

    private fun label(text: String) = TextView(activity).apply {
        this.text = text; textSize = 14f; setTextColor(DikcizUiStyle.MUTED); setPadding(dp(12), dp(8), dp(12), dp(8))
    }
    private fun button(text: String, id: String, action: () -> Unit) = Button(activity).apply {
        this.text = android.text.SpannableString(text).apply {
            val end = text.indexOf('\n').takeIf { it >= 0 } ?: text.length
            setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (end < text.length) setSpan(android.text.style.ForegroundColorSpan(DikcizUiStyle.MUTED), end, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        contentDescription = text; isAllCaps = false; DikcizUiStyle.button(this)
        setOnClickListener { action() }; views[id] = this
    }
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
