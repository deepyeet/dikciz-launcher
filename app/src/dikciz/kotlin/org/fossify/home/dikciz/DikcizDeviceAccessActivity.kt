package org.fossify.home.dikciz

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.lang.ref.WeakReference
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiPurposeCard
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.json.JSONObject

internal class DikcizDeviceAccessActivity : Activity() {
    private val views = linkedMapOf<String, View>()
    private lateinit var scroll: ScrollView
    private lateinit var entries: LinearLayout
    private lateinit var progress: TextView
    private lateinit var logger: DikcizLogger
    private val deferred = linkedSetOf<String>()
    private val settingsOnly = linkedSetOf<String>()
    private var runtimeRequest: String? = null
    private var externalRequest: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dikciz_device_access)
        setTaskDescription(ActivityManager.TaskDescription(getString(R.string.dikciz_device_access_title)))
        logger = DikcizLogger(LOG_COMPONENT, HomeConfigStore(this).logDirectory)
        DikcizAutomationEventBus.lastAcceptedConfiguration(this)?.logging?.let(logger::configure)
        scroll = findViewById(R.id.dikciz_device_access_scroll)
        entries = findViewById(R.id.dikciz_device_access_entries)
        progress = findViewById(R.id.dikciz_device_access_progress)
        deferred.addAll(savedInstanceState?.getStringArrayList(STATE_DEFERRED).orEmpty())
        settingsOnly.addAll(savedInstanceState?.getStringArrayList(STATE_SETTINGS_ONLY).orEmpty())
        runtimeRequest = savedInstanceState?.getString(STATE_RUNTIME_REQUEST)
        externalRequest = savedInstanceState?.getString(STATE_EXTERNAL_REQUEST)
        paintFrame()
        findViewById<Button>(R.id.dikciz_device_access_close).apply {
            DikcizUiStyle.button(this, DikcizButtonRole.Neutral, alignStart = false)
            setOnClickListener { finishAndRemoveTask() }
        }
        renderAccess()
        if (!DikcizLocalCommands.isAvailable()) {
            logger.info(EVENT_HOST_RESTORE)
            startActivity(Intent(this, DikcizHomeActivity::class.java)
                .putExtra(EXTRA_OPEN_SETUP, true)
                .putExtra(
                    DikcizInternalHandoff.EXTRA_TOKEN,
                    DikcizInternalHandoff.mint(this, "deviceAccess"),
                )
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun onResume() {
        super.onResume()
        foreground = WeakReference(this)
        externalRequest?.let { key ->
            val entry = DikcizDeviceAccess.entries(this).firstOrNull { it.requirement.persistedValue == key }
            if (entry?.state == DikcizDeviceAccessState.NeedsSetup) deferred.add(key)
        }
        externalRequest = null
        renderAccess()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putStringArrayList(STATE_DEFERRED, ArrayList(deferred))
        state.putStringArrayList(STATE_SETTINGS_ONLY, ArrayList(settingsOnly))
        state.putString(STATE_RUNTIME_REQUEST, runtimeRequest)
        state.putString(STATE_EXTERNAL_REQUEST, externalRequest)
        super.onSaveInstanceState(state)
    }

    override fun onPause() {
        if (foreground?.get() === this) {
            foreground = null
            screenListener?.invoke()
        }
        super.onPause()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != ACCESS_REQUEST_CODE) return
        val key = runtimeRequest ?: return
        runtimeRequest = null
        val denied = permissions.filterIndexed { index, _ ->
            grantResults.getOrNull(index) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (denied.isNotEmpty() || grantResults.isEmpty()) deferred.add(key)
        if (denied.any { !shouldShowRequestPermissionRationale(it) }) settingsOnly.add(key)
        renderAccess()
    }

    fun semanticViews(): Map<String, View> = views

    fun scrollState(): JSONObject = JSONObject()
        .put(KEY_Y, scroll.scrollY)
        .put(KEY_RANGE, scroll.getChildAt(0).height + scroll.paddingTop + scroll.paddingBottom)
        .put(KEY_EXTENT, scroll.height)

    fun scrollBy(deltaY: Int) {
        scroll.scrollBy(0, deltaY)
    }

    fun scrollTo(view: View) {
        view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
    }

    /** The XML frame follows the launcher's palette and kit type roles, not Android's night setting. */
    private fun paintFrame() {
        val palette = UiTheme.current
        findViewById<View>(R.id.dikciz_device_access_root).setBackgroundColor(palette.background)
        findViewById<TextView>(R.id.dikciz_device_access_heading).applyUiType(
            UiTypeRole.Title,
            color = palette.onSurface,
        )
        findViewById<TextView>(R.id.dikciz_device_access_intro).applyUiType(
            UiTypeRole.Body,
            color = palette.onSurfaceMuted,
        )
        progress.applyUiType(UiTypeRole.Row, color = palette.onSurface)
    }

    /** One card per purpose. Nothing is asked for in a row: each button asks for its own right only. */
    private fun renderAccess() {
        val previousScroll = scroll.scrollY
        // A right this Android or this build does not have is not shown.
        val access = DikcizDeviceAccess.entries(this).filter { it.state != DikcizDeviceAccessState.Unavailable }
        val counted = access.filter { it.state != DikcizDeviceAccessState.OnDemand && !isOptional(it) }
        val granted = counted.count { it.state == DikcizDeviceAccessState.Granted }
        access.filter { it.state == DikcizDeviceAccessState.Granted }.forEach {
            deferred.remove(it.requirement.persistedValue)
            settingsOnly.remove(it.requirement.persistedValue)
        }
        progress.text = getString(R.string.dikciz_device_access_progress, granted, counted.size)
        entries.removeAllViews()
        views.clear()
        views[SEMANTIC_PROGRESS] = progress
        views[SEMANTIC_SCROLL] = scroll
        views[SEMANTIC_SETTINGS_DEVICE_ACCESS_CLOSE] = findViewById(R.id.dikciz_device_access_close)
        val buttons = linkedMapOf<DikcizDeviceAccessEntry, View>()
        DikcizAccessPurposes.ordered(access).forEach { entry ->
            val key = entry.requirement.persistedValue
            val purpose = DikcizAccessPurposes.of(this, entry.requirement)
            val button = if (entry.state == DikcizDeviceAccessState.NeedsSetup) actionButton(entry, purpose) else null
            val card = UiPurposeCard(this).configure(purpose.title, purpose.why, stateText(entry), button)
            entries.addView(
                card,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = uiDp(UiSize.spacingDp[2]) },
            )
            views[SEMANTIC_ENTRY_PREFIX + key] = card.stateView
            if (button != null) {
                views[SEMANTIC_SETUP_PREFIX + key] = button
                buttons[entry] = button
            }
        }
        // For automation: "next" names the first right still to set up, and "skip" puts that one off
        // so that "next" names the one after it. Nothing on screen walks through them.
        buttons.entries
            .firstOrNull { !isOptional(it.key) && it.key.requirement.persistedValue !in deferred }
            ?.let { (entry, button) ->
                views[SEMANTIC_SETTINGS_DEVICE_ACCESS_NEXT] = button
                views[SEMANTIC_SETTINGS_DEVICE_ACCESS_SKIP] = skipControl(entry.requirement.persistedValue)
            }
        scroll.post {
            scroll.scrollTo(0, previousScroll)
            if (foreground?.get() === this) screenListener?.invoke()
        }
        logger.info(EVENT_REFRESHED, mapOf(FIELD_GRANTED to granted, FIELD_REQUIREMENTS to counted.size))
    }

    /** The target of the "skip" ID. It is never put on screen and grants nothing. */
    private fun skipControl(key: String): View = View(this).apply {
        setOnClickListener {
            deferred.add(key)
            renderAccess()
        }
    }

    /** A private install keeps its home inside the app: file access is for automation only. */
    private fun isOptional(entry: DikcizDeviceAccessEntry): Boolean =
        entry.requirement == DikcizDeviceAccessRequirement.SharedStorage &&
            DikcizInstallState.storagePlace(this) == DikcizStoragePlace.Private

    private fun actionButton(entry: DikcizDeviceAccessEntry, purpose: DikcizAccessPurpose): UiButton {
        val requirement = entry.requirement
        val key = requirement.persistedValue
        val verb = getString(
            when {
                key in settingsOnly -> R.string.dikciz_access_open_settings
                key in deferred -> R.string.dikciz_access_try_again
                requirement.kind == DikcizDeviceAccessKind.RuntimePermission -> R.string.dikciz_access_allow
                else -> R.string.dikciz_access_open_settings
            },
        )
        val button = UiButton.create(this, verb, UiButtonKind.Quiet) {
            if (key in settingsOnly) openApplicationSettings(requirement) else requestAccess(requirement)
        }
        // Heard on its own, a button says what it is for.
        button.contentDescription = getString(R.string.dikciz_access_button_spoken, verb, purpose.title)
        return button
    }

    private fun stateText(entry: DikcizDeviceAccessEntry): String = getString(
        when {
            entry.state == DikcizDeviceAccessState.Granted -> R.string.dikciz_device_access_state_granted
            entry.state == DikcizDeviceAccessState.OnDemand -> R.string.dikciz_device_access_state_on_demand
            entry.requirement.persistedValue in deferred -> R.string.dikciz_device_access_state_deferred
            isOptional(entry) -> R.string.dikciz_access_state_not_needed
            else -> R.string.dikciz_device_access_state_needs_setup
        },
    )

    private fun requestAccess(requirement: DikcizDeviceAccessRequirement) {
        if (DikcizDeviceAccess.state(this, requirement) != DikcizDeviceAccessState.NeedsSetup) {
            renderAccess()
            return
        }
        logger.info(EVENT_REQUESTED, mapOf(FIELD_REQUIREMENT to requirement.persistedValue))
        try {
            if (requirement == DikcizDeviceAccessRequirement.SharedStorage && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                requestRuntimeAccess(requirement, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE))
                return
            }
            when (requirement.kind) {
                DikcizDeviceAccessKind.RuntimePermission -> requestRuntimeAccess(
                    requirement,
                    DikcizDeviceAccess.runtimePermissions(requirement),
                )
                DikcizDeviceAccessKind.SystemSettings -> {
                    val settings = DikcizDeviceAccess.settingsIntent(this, requirement)
                    if (settings == null) {
                        unavailable(requirement)
                        return
                    }
                    externalRequest = requirement.persistedValue
                    startActivity(settings)
                }
                DikcizDeviceAccessKind.OnDemand -> unavailable(requirement)
            }
        } catch (exception: ActivityNotFoundException) {
            unavailable(requirement, exception)
        } catch (exception: SecurityException) {
            unavailable(requirement, exception)
        }
    }

    private fun requestRuntimeAccess(requirement: DikcizDeviceAccessRequirement, permissions: Array<String>) {
        if (runtimeRequest != null) return
        runtimeRequest = requirement.persistedValue
        requestPermissions(permissions, ACCESS_REQUEST_CODE)
    }

    private fun openApplicationSettings(requirement: DikcizDeviceAccessRequirement) {
        externalRequest = requirement.persistedValue
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (exception: ActivityNotFoundException) {
            unavailable(requirement, exception)
        } catch (exception: SecurityException) {
            unavailable(requirement, exception)
        }
    }

    private fun unavailable(requirement: DikcizDeviceAccessRequirement, exception: Exception? = null) {
        runtimeRequest = null
        externalRequest = null
        deferred.add(requirement.persistedValue)
        logger.warn(EVENT_UNAVAILABLE, buildMap {
            put(FIELD_REQUIREMENT, requirement.persistedValue)
            exception?.let { put(FIELD_ERROR_CLASS, it.javaClass.simpleName) }
        })
        DikcizMessages.show(this, R.string.dikciz_device_access_request_unavailable, long = true)
        renderAccess()
    }

    companion object {
        const val SCREEN = "deviceAccess"
        const val EXTRA_OPEN_SETUP = "org.fossify.home.dikciz.OPEN_DEVICE_ACCESS_SETUP"
        private const val SEMANTIC_SETTINGS_DEVICE_ACCESS_PREFIX = "settings:device-access:"
        private const val SEMANTIC_SETTINGS_DEVICE_ACCESS_CLOSE =
            "${SEMANTIC_SETTINGS_DEVICE_ACCESS_PREFIX}close"
        private const val SEMANTIC_SETTINGS_DEVICE_ACCESS_NEXT =
            "${SEMANTIC_SETTINGS_DEVICE_ACCESS_PREFIX}next"
        private const val SEMANTIC_SETTINGS_DEVICE_ACCESS_SKIP =
            "${SEMANTIC_SETTINGS_DEVICE_ACCESS_PREFIX}skip"
        private const val SEMANTIC_PROGRESS = SEMANTIC_SETTINGS_DEVICE_ACCESS_PREFIX + "progress"
        private const val SEMANTIC_SCROLL = SEMANTIC_SETTINGS_DEVICE_ACCESS_PREFIX + "scroll"
        private const val SEMANTIC_ENTRY_PREFIX = SEMANTIC_SETTINGS_DEVICE_ACCESS_PREFIX + "entry:"
        private const val SEMANTIC_SETUP_PREFIX = SEMANTIC_SETTINGS_DEVICE_ACCESS_PREFIX + "setup:"
        private const val ACCESS_REQUEST_CODE = 1
        private const val STATE_DEFERRED = "deferred"
        private const val STATE_SETTINGS_ONLY = "settingsOnly"
        private const val STATE_RUNTIME_REQUEST = "runtimeRequest"
        private const val STATE_EXTERNAL_REQUEST = "externalRequest"
        private const val LOG_COMPONENT = "DikcizDeviceAccess"
        private const val EVENT_HOST_RESTORE = "device_access_host_restore_requested"
        private const val EVENT_REFRESHED = "device_access_screen_refreshed"
        private const val EVENT_REQUESTED = "device_access_request_started"
        private const val EVENT_UNAVAILABLE = "device_access_request_unavailable"
        private const val FIELD_REQUIREMENT = "requirement"
        private const val FIELD_GRANTED = "granted_count"
        private const val FIELD_REQUIREMENTS = "requirement_count"
        private const val FIELD_ERROR_CLASS = "error_class"
        private const val KEY_Y = "y"
        private const val KEY_RANGE = "range"
        private const val KEY_EXTENT = "extent"
        private var foreground: WeakReference<DikcizDeviceAccessActivity>? = null
        private var screenListener: (() -> Unit)? = null
        private var listenerOwner: String? = null

        fun current(): DikcizDeviceAccessActivity? = foreground?.get()?.takeUnless { it.isFinishing || it.isDestroyed }

        fun intent(context: Context): Intent = Intent(context, DikcizDeviceAccessActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )

        fun attachHost(owner: String, listener: () -> Unit) {
            listenerOwner = owner
            screenListener = listener
        }

        fun detachHost(owner: String) {
            if (listenerOwner == owner) {
                listenerOwner = null
                screenListener = null
            }
        }
    }
}
