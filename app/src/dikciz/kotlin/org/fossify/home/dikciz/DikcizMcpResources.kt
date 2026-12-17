package org.fossify.home.dikciz

import android.content.res.AssetManager
import java.io.IOException
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizMcpControlPlane.Companion.KEY_DESCRIPTION
import org.fossify.home.dikciz.DikcizMcpControlPlane.Companion.KEY_META
import org.fossify.home.dikciz.DikcizMcpControlPlane.Companion.KEY_MIME_TYPE
import org.fossify.home.dikciz.DikcizMcpControlPlane.Companion.KEY_NAME
import org.fossify.home.dikciz.DikcizMcpControlPlane.Companion.KEY_RESULT_TYPE
import org.fossify.home.dikciz.DikcizMcpControlPlane.Companion.KEY_TEXT
import org.fossify.home.dikciz.DikcizMcpControlPlane.Companion.KEY_TITLE
import org.fossify.home.dikciz.DikcizMcpControlPlane.Companion.RESULT_TYPE_COMPLETE

internal class DikcizMcpResources(
    private val assets: AssetManager,
    private val logger: DikcizLogger,
) {
    private val sections by lazy {
        DEFINITIONS.mapNotNull { (slug, title) ->
            val text = try {
                assets.open(ASSET_PREFIX + slug + MARKDOWN_EXTENSION)
                    .bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            } catch (exception: IOException) {
                logger.warn(EVENT_RESOURCE_UNAVAILABLE, mapOf("slug" to slug, "error_type" to exception.javaClass.simpleName))
                return@mapNotNull null
            }
            val bytes = text.toByteArray(StandardCharsets.UTF_8).size
            if (bytes !in 1..MAXIMUM_SECTION_BYTES) {
                logger.warn(EVENT_RESOURCE_UNAVAILABLE, mapOf("slug" to slug, "byte_count" to bytes))
                return@mapNotNull null
            }
            Section(slug, title, text, bytes)
        }
    }

    private val library by lazy {
        val documents = assets.open(DikcizSearch.CORPUS_ASSET).bufferedReader(StandardCharsets.UTF_8).use {
            JSONArray(it.readText())
        }
        (0 until documents.length()).map(documents::getJSONObject).associateBy { it.getString(KEY_URI) }
    }

    fun list(params: JSONObject): JSONObject {
        validateFields(params, setOf(KEY_CURSOR))
        val offset = if (params.has(KEY_CURSOR)) cursorOffset(params.opt(KEY_CURSOR)) else 0
        val page = sections.drop(offset).take(PAGE_SIZE)
        val result = complete().put(KEY_RESOURCES, JSONArray().apply {
            page.forEach { put(it.descriptor()) }
        })
        val next = offset + page.size
        if (next < sections.size) {
            result.put(KEY_NEXT_CURSOR, CURSOR_PREFIX + next)
        }
        return result
    }

    fun read(params: JSONObject): JSONObject {
        validateFields(params, setOf(KEY_URI))
        val uri = params.opt(KEY_URI)
        if (uri !is String || uri.isBlank() || uri.length > MAXIMUM_URI_CHARACTERS) {
            throw DikcizMcpResourceException(MESSAGE_INVALID_URI)
        }
        val section = sections.firstOrNull { it.uri == uri }
        val text = section?.text ?: run {
            if (DEFINITIONS.any { (slug, _) -> URI_PREFIX + slug == uri }) {
                throw DikcizMcpResourceException(MESSAGE_INVALID_ASSET, uri)
            }
            library[uri]?.getString(KEY_TEXT) ?: throw DikcizMcpResourceException(MESSAGE_NOT_FOUND, uri)
        }
        return complete().put(KEY_CONTENTS, JSONArray().put(JSONObject()
            .put(KEY_URI, uri)
            .put(KEY_MIME_TYPE, MIME_TYPE_MARKDOWN)
            .put(KEY_TEXT, text)))
    }

    fun templates(params: JSONObject): JSONObject {
        validateFields(params, emptySet())
        return complete().put(KEY_RESOURCE_TEMPLATES, JSONArray())
    }

    private fun cursorOffset(value: Any?): Int {
        if (value !is String || value.length > MAXIMUM_CURSOR_CHARACTERS || !value.startsWith(CURSOR_PREFIX)) {
            throw DikcizMcpResourceException(MESSAGE_INVALID_CURSOR)
        }
        val offset = value.removePrefix(CURSOR_PREFIX).toIntOrNull()
        if (offset == null || value != CURSOR_PREFIX + offset || offset !in 0..sections.size || offset % PAGE_SIZE != 0) {
            throw DikcizMcpResourceException(MESSAGE_INVALID_CURSOR)
        }
        return offset
    }

    private fun validateFields(params: JSONObject, allowed: Set<String>) {
        if (params.keys().asSequence().any { it != KEY_META && it !in allowed }) {
            throw DikcizMcpResourceException(MESSAGE_UNEXPECTED_FIELD)
        }
    }

    private fun complete() = JSONObject().put(KEY_RESULT_TYPE, RESULT_TYPE_COMPLETE)

    private data class Section(val slug: String, val title: String, val text: String, val bytes: Int) {
        val uri = URI_PREFIX + slug

        fun descriptor() = JSONObject()
            .put(KEY_URI, uri)
            .put(KEY_NAME, slug)
            .put(KEY_TITLE, title)
            .put(KEY_DESCRIPTION, title)
            .put(KEY_MIME_TYPE, MIME_TYPE_MARKDOWN)
            .put(KEY_SIZE, bytes)
    }

    companion object {
        const val METHOD_LIST = "resources/list"
        const val METHOD_READ = "resources/read"
        const val METHOD_TEMPLATES = "resources/templates/list"
        const val KEY_RESOURCES = "resources"
        const val KEY_URI = "uri"
        const val JSON_RPC_INVALID_PARAMS = -32602
        const val INSTRUCTIONS = "Read dikciz://docs/index for short task guides and recipes. Search tasks with dikciz_search_query, collection docs or tools. Read exact returned resource URIs or use dikciz_search_read for full sections. Search returns installed tool schemas. resources/list remains a browsable guide catalog."
        private const val URI_PREFIX = "dikciz://docs/"
        private const val ASSET_PREFIX = "mcp/"
        private const val MARKDOWN_EXTENSION = ".md"
        private const val MIME_TYPE_MARKDOWN = "text/markdown"
        private const val PAGE_SIZE = 8
        private const val MAXIMUM_SECTION_BYTES = 4096
        private const val MAXIMUM_URI_CHARACTERS = 256
        private const val MAXIMUM_CURSOR_CHARACTERS = 64
        private const val CURSOR_PREFIX = "docs1:"
        private const val MESSAGE_INVALID_CURSOR = "Invalid documentation cursor"
        private const val MESSAGE_INVALID_ASSET = "This packaged documentation section is unavailable"
        private const val EVENT_RESOURCE_UNAVAILABLE = "mcp_resource_asset_unavailable"
        private const val MESSAGE_INVALID_URI = "uri must be a non-empty string of at most 256 characters"
        private const val MESSAGE_NOT_FOUND = "Resource not found"
        private const val MESSAGE_UNEXPECTED_FIELD = "Resource parameters contain an unsupported field"
        private const val KEY_CURSOR = "cursor"
        private const val KEY_NEXT_CURSOR = "nextCursor"
        private const val KEY_CONTENTS = "contents"
        private const val KEY_RESOURCE_TEMPLATES = "resourceTemplates"
        private const val KEY_SIZE = "size"
        private val DEFINITIONS = listOf(
            "index" to "Start here",
            "guides/companion" to "Safety, journeys and devices",
            "guides/journeys" to "Safety and journeys",
            "guides/connections" to "Retained Bluetooth, USB and NFC",
            "guides/vision" to "Local images and documents",
            "guides/health" to "Health Connect records",
            "guides/wifi-networks" to "Wi-Fi approval and local hotspot",
            "guides/apk-sets" to "APK sets and cancellation",

            "guides/assistant-manager" to "Author and manage assistant instructions",
            "guides/assistant-library" to "Owner skills, agents and rules",
            "guides/android-sdk" to "Public Android SDK contracts and execution",
            "guides/sim" to "SIM subscriptions and own phone numbers",
            "guides/connect" to "Connect to the phone",
            "guides/discovery" to "Discover the running build",
            "guides/developer-manual" to "Complete language, command and token references",
            "guides/search" to "Offline documentation and collection search",
            "guides/permissions" to "Android permissions",
            "guides/access" to "Android access by feature",
            "guides/actions-state" to "Typed actions for state and events",
            "guides/actions-device" to "Typed device actions",
            "guides/actions-ui" to "Typed Accessibility actions",
            "guides/ui" to "Inspect and control UI",
            "guides/apps" to "Apps and running tasks",
            "guides/custom-apps" to "Editable apps with UI, backend and state",
            "guides/pages" to "Pages and layout",
            "guides/html" to "HTML widgets",
            "guides/javascript" to "Background JavaScript automation",
            "guides/lua" to "Lua automation",
            "guides/events" to "Custom events",
            "guides/event-replay" to "Replay automation events",
            "guides/agent-cards" to "Agent cards, verified actions, layout batches",
            "guides/backups" to "Encrypted backup and restore",
            "guides/visual-streams" to "Live images and speech",
            "guides/automation-debugger" to "Trace and simulate automations",
            "guides/operations" to "Activity, resources and recovery",
            "guides/video" to "Camera video recording",
            "guides/ussd" to "Native USSD requests",
            "guides/files" to "Files and APKs",
            "guides/shell" to "Shell and streaming",
            "guides/shell-sessions" to "Shell sessions for every binding",
            "guides/jobs" to "Durable command jobs",
            "guides/playbooks" to "Verified workflows and app state machines",
            "guides/lifecycle" to "Health, update check, NAS backup, sync and token lifecycle",
            "guides/usb" to "USB host access and transfers",
            "guides/location" to "Location, geocoding and GNSS",
            "guides/nfc" to "NFC tags and transactions",
            "guides/bluetooth" to "Bluetooth discovery and transactions",
            "guides/audio" to "Audio playback sessions",
            "guides/microphone-streams" to "Live microphone PCM",
            "guides/wifi" to "Wi-Fi scans and freshness",
            "guides/logging" to "Logs and diagnosis",
            "guides/security" to "Security boundaries",
            "guides/speech" to "Speech recognition",
            "guides/speech-models" to "Recognition languages and models",
            "guides/hardware-controls" to "Hardware controls and inventories",
            "guides/hardware" to "Sensors, camera, microphone and speech",
            "guides/native-data" to "Direct Android data and system APIs",
            "recipes/inspect-ui" to "Inspect and act",
            "recipes/launch-app" to "Open an app reliably",
            "recipes/html-item" to "Edit part of an HTML document",
            "recipes/travel-todo" to "Build a GPS todo app",
            "recipes/event-setup" to "Custom-event pipeline setup",
            "recipes/event-lua" to "Custom-event Lua source",
            "recipes/event-widget" to "Custom-event HTML source",
            "recipes/install-script" to "Install a Lua script",
            "recipes/install-widget" to "Install an HTML widget",
            "recipes/install-apk" to "Transfer and install an APK",
            "recipes/stream-logs" to "Stream logcat",
            "recipes/restart" to "Restart and reconnect",
            "recipes/listener" to "Change listener endpoints",
            "recipes/contact-sms" to "Look up a contact and send tracked SMS",
        )
    }
}

internal class DikcizMcpResourceException(message: String, val uri: String? = null) : Exception(message)
