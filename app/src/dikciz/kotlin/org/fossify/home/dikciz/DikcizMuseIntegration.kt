package org.fossify.home.dikciz

import java.net.URLEncoder

/**
 * Muse deep links / dictation / status shapes (0.57.0 tranche C).
 *
 * No Muse API or deep-link scheme is assumed or invented. A
 * chat deep link exists only where the installed Muse app's
 * intent surface allows one, which Frecency cannot enumerate
 * from PackageManager (intent-filter data schemes are not
 * readable). So the owner configures a deep-link template once
 * (bridgesUpdate muse{deepLinkTemplate}, owner-only private
 * state), e.g. `https://…/chat/{chatId}` or a custom scheme the
 * Muse app actually handles. Every open is then resolved
 * against the Muse package only: if no exported handler in
 * that package resolves the expanded URI, Frecency falls back
 * to a plain Muse launch and reports the fallback. A template
 * that resolves elsewhere can never leak the chat id to
 * another app, because the intent is package-pinned.
 */
internal object DikcizMuseIntegration {
    const val CHAT_ID_PLACEHOLDER = "{chatId}"
    const val TEXT_PLACEHOLDER = "{text}"
    const val MAXIMUM_TEMPLATE_CHARACTERS = 512
    const val MAXIMUM_CHAT_ID_CHARACTERS = 128

    /**
     * Validate an owner-supplied template. Returns an error or
     * null. Rules: absolute URI, https or a custom scheme (never
     * http, file, content, intent, javascript, data), no
     * userinfo, no whitespace/control, at least one placeholder,
     * placeholders only {chatId}/{text}. The template is private
     * bridge state; this check is the authoring gate, and the
     * package-pinned resolve at open time is the runtime gate.
     */
    internal fun templateError(template: String): String? {
        if (template.isBlank() ||
            template.length > MAXIMUM_TEMPLATE_CHARACTERS
        ) {
            return "deepLinkTemplate must be 1.." +
                "$MAXIMUM_TEMPLATE_CHARACTERS characters"
        }
        if (template.any { it.isISOControl() || it.isWhitespace() }) {
            return "deepLinkTemplate must not contain whitespace " +
                "or control characters"
        }
        val scheme = template.substringBefore(':', "")
            .lowercase()
        if (!Regex("[a-z][a-z0-9+.-]{1,31}").matches(scheme)) {
            return "deepLinkTemplate must be an absolute URI"
        }
        if (scheme in setOf(
                "http", "file", "content", "intent", "javascript",
                "data", "blob", "about",
            )
        ) {
            return "deepLinkTemplate scheme $scheme is not allowed"
        }
        val rest = template.substringAfter(':', "")
        if (rest.isEmpty()) return "deepLinkTemplate has no path"
        // Userinfo (authority@host) can disguise the real host.
        val authority = rest.removePrefix("//")
            .substringBefore('/').substringBefore('?')
            .substringBefore('#')
        if ('@' in authority) {
            return "deepLinkTemplate must not contain userinfo"
        }
        if (scheme == "https" && authority.isEmpty()) {
            return "https deepLinkTemplate requires a host"
        }
        val placeholders = Regex("\\{[^}]*\\}").findAll(template)
            .map { it.value }.toList()
        if (placeholders.isEmpty()) {
            return "deepLinkTemplate must contain " +
                "$CHAT_ID_PLACEHOLDER and/or $TEXT_PLACEHOLDER"
        }
        if (placeholders.any {
                it != CHAT_ID_PLACEHOLDER && it != TEXT_PLACEHOLDER
            }
        ) {
            return "deepLinkTemplate placeholders are only " +
                "$CHAT_ID_PLACEHOLDER and $TEXT_PLACEHOLDER"
        }
        return null
    }

    internal fun chatIdError(chatId: String): String? = when {
        chatId.isBlank() -> "chatId must not be blank"
        chatId.length > MAXIMUM_CHAT_ID_CHARACTERS ->
            "chatId is too long"
        chatId.any { it.isISOControl() || it.isWhitespace() } ->
            "chatId must not contain whitespace or control characters"
        else -> null
    }

    /**
     * Expand [template] with URL-encoded values. Encoding is
     * path-segment safe: `/`, `?`, `#`, `&`, `=` in a chat id or
     * text can never reshape the URI. Returns null when a
     * placeholder has no value.
     */
    internal fun expand(
        template: String,
        chatId: String?,
        text: String?,
    ): String? {
        var expanded = template
        if (CHAT_ID_PLACEHOLDER in expanded) {
            val value = chatId?.takeIf { it.isNotEmpty() }
                ?: return null
            expanded = expanded.replace(
                CHAT_ID_PLACEHOLDER, encode(value),
            )
        }
        if (TEXT_PLACEHOLDER in expanded) {
            val value = text?.takeIf { it.isNotEmpty() }
                ?: return null
            expanded = expanded.replace(
                TEXT_PLACEHOLDER, encode(value),
            )
        }
        return expanded
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
            .replace("+", "%20")

    /**
     * Muse status projection shape (data widget): counts and
     * booleans only, never notification title/text, never chat
     * content. [museNotificationsPending] is null when the
     * notification gate/listener cannot report it — unknown is
     * not zero. [approvalsPending] counts Frecency policy
     * owner-confirmations waiting on the phone (the approvals
     * Frecency itself can see); Muse's own in-app approvals are
     * visible only as its notifications.
     */
    internal data class Status(
        val bridgeEnabled: Boolean,
        val installed: Boolean,
        val launchable: Boolean,
        val deepLinkConfigured: Boolean,
        val museNotificationsPending: Int?,
        val approvalsPending: Int,
    ) {
        val state: String
            get() = when {
                !installed -> "not_installed"
                !bridgeEnabled -> "bridge_disabled"
                (museNotificationsPending ?: 0) > 0 ||
                    approvalsPending > 0 -> "attention"
                else -> "ready"
            }
    }
}
