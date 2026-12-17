package org.fossify.home.dikciz

import java.security.MessageDigest

internal enum class DikcizWidgetOriginKind(val persistedValue: String) {
    Widget("widget"),
    CustomApp("app"),
    Preview("preview"),
}

/**
 * Per-instance WebView origin for HTML widgets, custom apps and package
 * previews. All three used to share `https://appassets.androidplatform.net`,
 * so IndexedDB, Cache Storage and BroadcastChannel were cross-readable
 * between unrelated placed widgets even though localStorage was disabled.
 * Each instance now loads from its own hashed host under the reserved
 * `.invalid` TLD, which never resolves: `loadDataWithBaseURL` does not fetch
 * the document, subresource network loads stay blocked, and the https scheme
 * keeps the origin a secure context with normal storage isolation semantics.
 *
 * Documented widget state (config `state`/`itemStates` and instance files)
 * is unaffected. Anything a widget stored in the old shared origin's
 * IndexedDB or Cache Storage is orphaned rather than migrated: it was
 * cross-readable and undocumented, so there is no safe owner to migrate to.
 */
internal object DikcizWidgetOrigin {
    private const val HOST_PREFIX = "w"
    private const val HOST_SUFFIX = ".invalid"
    private const val HASH_HEX_CHARACTERS = 32

    fun host(kind: DikcizWidgetOriginKind, id: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${kind.persistedValue}:$id".toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { byte -> "%02x".format(byte) }
        return HOST_PREFIX + hex.take(HASH_HEX_CHARACTERS) + HOST_SUFFIX
    }

    fun origin(kind: DikcizWidgetOriginKind, id: String): String =
        "https://${host(kind, id)}"
}
