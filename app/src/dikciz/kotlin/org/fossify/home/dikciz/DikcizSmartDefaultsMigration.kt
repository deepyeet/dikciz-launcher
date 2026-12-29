package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * The smart-defaults stamp (D29-8, plan 3.3): the
 * record of "already done" travels with the config in
 * a sibling `launcher.smartDefaults` namespace that
 * 0.115-0.117 keep unchanged, because a private
 * marker is lost on reinstall and knows nothing about
 * restores. A private mirror in install state records
 * that this phone has seen a stamp; it is a fallback,
 * never the authority.
 */
internal data class DikcizSmartDefaultsStamp(
    val version: Int,
    val state: State,
    val noticePending: Boolean,
    val changes: Map<String, Any?>,
) {
    enum class State { Applied, Offer, Declined }
}

internal object DikcizSmartDefaultsMigration {
    const val NAMESPACE_KEY = "smartDefaults"

    enum class Decision {
        Nothing, ShowNotice, ShowOffer, Migrate, WriteOffer,
    }

    /**
     * One resolver at Home start. A malformed stamp
     * counts as absent with the mirror set, so it leads
     * to an offer, not a change: callers pass
     * [stampMalformed] into [seenOnThisPhone].
     */
    fun decide(
        stamp: DikcizSmartDefaultsStamp?,
        seenOnThisPhone: Boolean,
    ): Decision = when {
        stamp != null && stamp.noticePending &&
            stamp.state == DikcizSmartDefaultsStamp.State.Applied ->
            Decision.ShowNotice
        stamp != null && stamp.noticePending &&
            stamp.state == DikcizSmartDefaultsStamp.State.Offer ->
            Decision.ShowOffer
        stamp != null -> Decision.Nothing
        seenOnThisPhone -> Decision.WriteOffer
        else -> Decision.Migrate
    }

    /**
     * Tell first, then record (I-16): while a notice is
     * pending, graph/query recording is held until the
     * card has been laid out on a resumed Home in this
     * process.
     */
    fun recordingHeld(
        stamp: DikcizSmartDefaultsStamp?,
        noticeShownInProcess: Boolean,
    ): Boolean = stamp != null && stamp.noticePending &&
        stamp.state == DikcizSmartDefaultsStamp.State.Applied &&
        !noticeShownInProcess

    /** Parsed stamp, or null when absent or malformed. */
    fun stampOf(
        configuration: HomeConfiguration,
    ): DikcizSmartDefaultsStamp? {
        val raw = configuration.launcherNamespaces
            .opt(NAMESPACE_KEY) as? JSONObject ?: return null
        val version = raw.optInt("version", -1)
        // A stamp from another version is malformed here:
        // its semantics are not this build's to guess, so
        // it leads to an offer, never to silent trust.
        if (version != DikcizSmartDefaults.VERSION) return null
        val state = when (raw.optString("state")) {
            "applied" -> DikcizSmartDefaultsStamp.State.Applied
            "offer" -> DikcizSmartDefaultsStamp.State.Offer
            "declined" -> DikcizSmartDefaultsStamp.State.Declined
            else -> return null
        }
        val notice = when (raw.optString("notice")) {
            "pending" -> true
            "done" -> false
            else -> return null
        }
        val changesObject = raw.optJSONObject("changes")
            ?: return null
        val changes = mutableMapOf<String, Any?>()
        val keys = changesObject.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            // Only ids apply() can write; anything else is
            // a forged or future stamp, treated malformed.
            if (key !in DikcizSmartDefaults.classifiedIds) {
                return null
            }
            changes[key] = when (val value =
                changesObject.opt(key)) {
                is Boolean, is String -> value
                JSONObject.NULL, null -> null
                else -> return null
            }
        }
        return DikcizSmartDefaultsStamp(
            version, state, notice, changes,
        )
    }

    /** True when a stamp key exists but does not parse. */
    fun stampMalformed(
        configuration: HomeConfiguration,
    ): Boolean = configuration.launcherNamespaces
        .has(NAMESPACE_KEY) && stampOf(configuration) == null

    fun withStamp(
        configuration: HomeConfiguration,
        stamp: DikcizSmartDefaultsStamp,
    ): HomeConfiguration {
        val namespaces = copyObject(
            configuration.launcherNamespaces,
        )
        val changes = JSONObject()
        for ((key, value) in stamp.changes) {
            changes.put(key, value ?: JSONObject.NULL)
        }
        namespaces.put(
            NAMESPACE_KEY,
            JSONObject()
                .put("version", stamp.version)
                .put(
                    "state",
                    when (stamp.state) {
                        DikcizSmartDefaultsStamp.State.Applied ->
                            "applied"
                        DikcizSmartDefaultsStamp.State.Offer ->
                            "offer"
                        DikcizSmartDefaultsStamp.State.Declined ->
                            "declined"
                    },
                )
                .put(
                    "notice",
                    if (stamp.noticePending) "pending" else "done",
                )
                .put("changes", changes),
        )
        return configuration.copy(launcherNamespaces = namespaces)
    }

    /**
     * The stamp is never lost by accident: undo,
     * configReplace, last-good recovery and Settings
     * saves keep the current stamp and ignore one in
     * the incoming document, so an MCP caller cannot
     * forge or clear it.
     */
    fun carryStamp(
        before: HomeConfiguration,
        after: HomeConfiguration,
    ): HomeConfiguration {
        val stamp = stampOf(before)
        val namespaces = copyObject(after.launcherNamespaces)
        if (stamp == null) {
            // A malformed current stamp is preserved raw:
            // dropping it would turn the resolver's offer
            // into an automatic migration. No stamp at
            // all means the incoming one is ignored.
            val raw = before.launcherNamespaces
                .opt(NAMESPACE_KEY)
            if (raw == null) {
                namespaces.remove(NAMESPACE_KEY)
            } else {
                namespaces.put(NAMESPACE_KEY, raw)
            }
            return after.copy(launcherNamespaces = namespaces)
        }
        return withStamp(
            after.copy(launcherNamespaces = namespaces),
            stamp,
        )
    }

    /**
     * Snackbar Undo for Turn on all (D30-6): revert only
     * while the live stamp is still exactly the stamp the
     * confirmation wrote ([appliedStamp]); a stamp changed
     * since (notice finished, restore, another confirm)
     * means this Undo no longer owns the state, so return
     * null and change nothing. [DikcizSmartDefaults.revert]
     * itself only puts back fields still holding the value
     * apply wrote, so owner edits after the confirmation
     * survive. The prior stamp is restored exactly,
     * including no stamp at all ([priorStamp] null removes
     * the namespace) and a Declined stamp; callers clear
     * the seen flags so a restored Offer/notice is shown
     * again instead of being treated as already seen.
     */
    fun undoTurnOnAll(
        current: HomeConfiguration,
        appliedStamp: DikcizSmartDefaultsStamp,
        priorStamp: DikcizSmartDefaultsStamp?,
        changes: List<DikcizSmartDefaults.Change>,
    ): HomeConfiguration? {
        if (stampOf(current) != appliedStamp) return null
        val reverted = DikcizSmartDefaults.revert(
            current, changes,
        )
        return if (priorStamp == null) {
            withoutStamp(reverted)
        } else {
            withStamp(reverted, priorStamp)
        }
    }

    /** Incoming document with any stamp removed. */
    fun withoutStamp(
        configuration: HomeConfiguration,
    ): HomeConfiguration {
        if (!configuration.launcherNamespaces
                .has(NAMESPACE_KEY)
        ) {
            return configuration
        }
        val namespaces = copyObject(
            configuration.launcherNamespaces,
        )
        namespaces.remove(NAMESPACE_KEY)
        return configuration.copy(
            launcherNamespaces = namespaces,
        )
    }

    /**
     * Restore (plan 3.3): a stamped backup keeps its own
     * state with the notice done and changes emptied; an
     * unstamped one gets an offer and changes nothing.
     * Share restores merge the live stamp first
     * (DikcizBackupV3.mergeLiveLearning), so they arrive
     * here already carrying the phone's state.
     */
    fun restored(
        configuration: HomeConfiguration,
    ): HomeConfiguration {
        val stamp = stampOf(configuration)
        return if (stamp != null) {
            withStamp(
                configuration,
                stamp.copy(
                    noticePending = false,
                    changes = emptyMap(),
                ),
            )
        } else {
            withStamp(
                configuration,
                DikcizSmartDefaultsStamp(
                    version = DikcizSmartDefaults.VERSION,
                    state = DikcizSmartDefaultsStamp.State.Offer,
                    noticePending = true,
                    changes = emptyMap(),
                ),
            )
        }
    }

    /** Stamp for a completed apply, notice pending if any change. */
    fun appliedStamp(
        changes: List<DikcizSmartDefaults.Change>,
    ): DikcizSmartDefaultsStamp = DikcizSmartDefaultsStamp(
        version = DikcizSmartDefaults.VERSION,
        state = DikcizSmartDefaultsStamp.State.Applied,
        noticePending = changes.isNotEmpty(),
        changes = if (changes.isEmpty()) {
            emptyMap()
        } else {
            changes.associate { it.id to it.previous }
        },
    )

    /** Changes as revert input, labels rebuilt by id. */
    fun changesOf(
        stamp: DikcizSmartDefaultsStamp,
    ): List<DikcizSmartDefaults.Change> =
        stamp.changes.entries
            .sortedBy { entry ->
                // Keyboard first, then the matrix order
                // the notice was written in is not stored;
                // id order is stable and keyboard leads.
                if (entry.key == "drawer.openKeyboard") {
                    ""
                } else {
                    entry.key
                }
            }
            .map { (id, previous) ->
                DikcizSmartDefaults.Change(
                    id,
                    DikcizSmartDefaults.labelFor(id),
                    previous,
                )
            }

    private fun copyObject(source: JSONObject): JSONObject {
        val copy = JSONObject()
        val keys = source.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            copy.put(key, source.opt(key))
        }
        return copy
    }
}
