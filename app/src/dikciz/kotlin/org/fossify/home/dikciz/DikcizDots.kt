package org.fossify.home.dikciz

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import java.util.Collections
import java.util.WeakHashMap
import org.fossify.home.R

/**
 * PL-9.1: keeps [DikcizDotStore] current while dots are on, and draws and speaks them.
 *
 * Main thread only. A dot is for the owner's eyes and ears: automation's snapshot and screenshot are told nothing
 * about it (P-12), because the Android access behind it was given for dots and not for automation.
 */
internal object DikcizDots {
    private const val REFRESH_DELAY_MILLISECONDS = 100L
    private const val FOLDER_DOT_INSET = 0.08f

    private val handler = Handler(Looper.getMainLooper())
    private val hosts: MutableSet<View> = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private var source: (() -> Set<DikcizDotApp>)? = null
    private var pending = false
    private var withheld = false
    private val refreshTask = Runnable { refresh() }

    var enabled = false
        private set

    /** The words a view has said, once one has: they are taken out of what automation reads. */
    @Volatile
    private var spokenSuffix: String? = null

    /** Off forgets every dot and stops reading notifications for dots. */
    fun setEnabled(on: Boolean) {
        if (on == enabled) return
        enabled = on
        if (on) {
            refresh()
        } else {
            handler.removeCallbacks(refreshTask)
            pending = false
            publish(emptySet())
        }
    }

    /** The connected notification listener. [read] is only called while dots are on. */
    fun connect(read: () -> Set<DikcizDotApp>) {
        source = read
        refresh()
    }

    fun disconnect() {
        source = null
        publish(emptySet())
    }

    /** Something was posted, removed or re-ranked. Bursts collapse into one read. */
    fun changed() {
        if (!enabled || pending) return
        pending = true
        handler.postDelayed(refreshTask, REFRESH_DELAY_MILLISECONDS)
    }

    private fun refresh() {
        pending = false
        if (!enabled) return
        val read = source ?: return
        publish(runCatching(read).getOrDefault(emptySet()))
    }

    private fun publish(next: Set<DikcizDotApp>) {
        if (DikcizDotStore.replace(next)) hosts.toList().forEach(::show)
    }

    /** [icon] with a dot at its top-right whenever any of [apps] has one. */
    fun mark(icon: Drawable, apps: List<DikcizDotApp>, inset: Float = 0f): Drawable =
        MarkedIconDrawable(
            base = icon,
            dot = { !withheld && apps.any(DikcizDotStore::has) },
            dotInset = inset,
        )

    /** [host] says, and [icon] shows, that one of [apps] has notifications. Safe to call again on a reused view. */
    fun bind(host: View, apps: List<DikcizDotApp>, icon: ImageView? = null) {
        icon?.drawable?.let { icon.setImageDrawable(mark(it, apps)) }
        host.setTag(R.id.dikciz_dot_apps, apps)
        hosts.add(host)
        show(host)
    }

    /**
     * [stop] says the dot for [inner], which TalkBack no longer stops on: [inner] keeps
     * its drawing and "paused" but drops the dot's words, so they are said once.
     */
    fun speakFor(stop: View, inner: View) {
        val apps = (inner.getTag(R.id.dikciz_dot_apps) as? List<*>)?.filterIsInstance<DikcizDotApp>() ?: return
        inner.setTag(R.id.dikciz_dot_silent, true)
        describe(inner)
        bind(stop, apps)
    }

    /** A Home app tile in any of its display styles. A tile without an icon gets no dot. */
    fun bindAppTile(view: View, component: String) {
        val apps = listOfNotNull(AppTargetKey.parse(component)?.dotApp)
        if (view is Button) {
            val icons = view.compoundDrawablesRelative
            val start = icons[0] ?: return
            val marked = mark(start, apps)
            marked.bounds = start.bounds
            view.setCompoundDrawablesRelative(marked, icons[1], icons[2], icons[3])
            bind(view, apps)
            return
        }
        val icon = (view as? ViewGroup)?.getChildAt(0) as? ImageView ?: return
        bind(view, apps, icon)
    }

    /** A folder shows one dot, on its circle, when any member has one. */
    fun bindFolder(host: View, circle: View, apps: List<DikcizDotApp>) {
        circle.foreground = mark(ColorDrawable(Color.TRANSPARENT), apps, FOLDER_DOT_INSET)
        bind(host, apps)
    }

    private fun show(host: View) {
        describe(host)
        invalidateTree(host)
    }

    /**
     * The words are rebuilt from the plain name every time, so that the dot's words are always last: they are cut
     * off the end of what automation reads, and an app can be paused or resumed under a view that already has them.
     */
    private fun describe(host: View) {
        val apps = host.getTag(R.id.dikciz_dot_apps) as? List<*> ?: return
        val current = host.contentDescription?.toString() ?: return
        // Anything other than what was left here last time is a fresh name, as a reused view gets.
        val name = (host.getTag(R.id.dikciz_dot_name) as? String)
            ?.takeIf { current == host.getTag(R.id.dikciz_dot_spoken) }
            ?: current
        val base = name + pausedSuffix(host, apps.singleOrNull() as? DikcizDotApp)
        val dotted = host.getTag(R.id.dikciz_dot_silent) != true &&
            apps.any { it is DikcizDotApp && DikcizDotStore.has(it) }
        val next = if (dotted) {
            val suffix = ", " + host.context.getString(R.string.dikciz_has_notifications)
            spokenSuffix = suffix
            base + suffix
        } else {
            base
        }
        host.setTag(R.id.dikciz_dot_name, name)
        host.setTag(R.id.dikciz_dot_base, base)
        host.setTag(R.id.dikciz_dot_spoken, next)
        if (next != current) host.contentDescription = next
    }

    /** PL-9.5: a grey icon says nothing to TalkBack, so the view holding it does. */
    private fun pausedSuffix(host: View, app: DikcizDotApp?): String {
        app ?: return ""
        if (!DikcizAppState.isPaused(host.context, app.packageName, app.userSerialNumber)) return ""
        return ", " + host.context.getString(R.string.dikciz_app_state_paused)
    }

    private fun invalidateTree(view: View) {
        view.invalidate()
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) invalidateTree(view.getChildAt(index))
        }
    }

    /** [view]'s description as automation is told it: never whether the app has a notification. */
    fun automationDescription(view: View): String? {
        val current = view.contentDescription?.toString()
        return if (current != null && current == view.getTag(R.id.dikciz_dot_spoken)) {
            view.getTag(R.id.dikciz_dot_base) as? String
        } else {
            current
        }
    }

    /** The same for text read back through the accessibility tree, which carries what TalkBack hears. */
    fun withoutSpokenDot(description: CharSequence?): String? {
        val text = description?.toString() ?: return null
        return spokenSuffix?.let(text::removeSuffix) ?: text
    }

    /** Draws without dots: for pictures that leave the phone through automation. */
    fun <T> withheld(draw: () -> T): T {
        withheld = true
        return try {
            draw()
        } finally {
            withheld = false
        }
    }

    internal fun resetForTest() {
        handler.removeCallbacks(refreshTask)
        source = null
        pending = false
        withheld = false
        enabled = false
        spokenSuffix = null
        hosts.clear()
        DikcizDotStore.replace(emptySet())
    }
}
