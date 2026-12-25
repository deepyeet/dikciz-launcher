package org.fossify.home.dikciz

import android.content.res.Resources
import org.fossify.home.R
import org.json.JSONObject

/**
 * 7.5b: a policy rule as sentences. Read-only over the parsed
 * [DikcizPolicy.Rule]; it decides nothing and shows no JSON.
 * A part this viewer does not know is named as such rather than
 * left out, so a rule never reads weaker than it is.
 */
internal object DikcizPolicyUx {

    data class RuleText(val title: String, val lines: List<String>)

    fun describe(resources: Resources, rule: DikcizPolicy.Rule): RuleText {
        if (rule.invalid) {
            return RuleText(
                resources.getString(R.string.dikciz_policy_rule_broken_title, rule.id),
                listOf(resources.getString(R.string.dikciz_policy_rule_broken)),
            )
        }
        val title = resources.getString(
            when (rule.effect) {
                "deny" -> R.string.dikciz_policy_rule_deny
                "require" -> R.string.dikciz_policy_rule_require
                else -> R.string.dikciz_policy_rule_allow
            },
            rule.id,
        )
        val lines = mutableListOf<String>()
        lines += resources.getString(R.string.dikciz_policy_applies, targets(resources, rule))
        lines += resources.getString(R.string.dikciz_policy_for, actors(resources, rule))
        rule.whenClause?.let { clause ->
            val parts = conditions(resources, clause)
            if (parts.isNotEmpty()) {
                lines += resources.getString(R.string.dikciz_policy_when, parts.joinToString("; "))
            }
        }
        rule.requireClause?.let { clause ->
            val parts = requirements(resources, clause)
            if (parts.isNotEmpty()) {
                lines += resources.getString(R.string.dikciz_policy_needs, parts.joinToString("; "))
            }
        }
        rule.reason?.takeIf { it.isNotBlank() }?.let {
            lines += resources.getString(R.string.dikciz_policy_reason, it)
        }
        if (!rule.enabled) lines += resources.getString(R.string.dikciz_policy_rule_off)
        return RuleText(title, lines)
    }

    private fun targets(resources: Resources, rule: DikcizPolicy.Rule): String {
        val commands = rule.commands.map { target ->
            if (target.selectors.isEmpty()) {
                target.type
            } else {
                resources.getString(
                    R.string.dikciz_policy_target_selected,
                    target.type,
                    target.selectors.entries.joinToString(", ") { (field, value) ->
                        resources.getString(R.string.dikciz_policy_selector, field, value)
                    },
                )
            }
        }
        val families = rule.families.map {
            resources.getString(R.string.dikciz_policy_family, it)
        }
        val actions = rule.actions.map {
            resources.getString(R.string.dikciz_policy_action, it)
        }
        return (commands + families + actions).joinToString(", ")
    }

    private fun actors(resources: Resources, rule: DikcizPolicy.Rule): String {
        val kinds = rule.actorKinds.orEmpty().sorted().joinToString(", ") { kind ->
            actorKind(resources, kind)
        }
        val ids = rule.actorIds.orEmpty().sorted().joinToString(", ")
        return when {
            kinds.isEmpty() && ids.isEmpty() ->
                resources.getString(R.string.dikciz_policy_actor_everyone)
            ids.isEmpty() -> kinds
            kinds.isEmpty() -> resources.getString(R.string.dikciz_policy_actor_ids, ids)
            else -> resources.getString(R.string.dikciz_policy_actor_kinds_and_ids, kinds, ids)
        }
    }

    private fun actorKind(resources: Resources, kind: String): String = when (kind) {
        "ownerUi" -> resources.getString(R.string.dikciz_policy_actor_owner_ui)
        "ownerToken" -> resources.getString(R.string.dikciz_policy_actor_owner_token)
        else -> kind
    }

    private fun conditions(resources: Resources, clause: JSONObject): List<String> {
        fun flag(key: String, yes: Int, no: Int): String =
            resources.getString(if (clause.optBoolean(key)) yes else no)
        return clause.keys().asSequence().toList().sorted().map { key ->
            when (key) {
                "timeWindow" -> clause.getJSONObject(key).let {
                    resources.getString(
                        R.string.dikciz_policy_when_time,
                        it.optString("from"),
                        it.optString("to"),
                    )
                }
                "daysOfWeek" -> {
                    val names = resources.getStringArray(R.array.dikciz_policy_days)
                    val days = clause.getJSONArray(key)
                    resources.getString(
                        R.string.dikciz_policy_when_days,
                        (0 until days.length()).map { days.optInt(it) }
                            .sorted()
                            .joinToString(", ") { names.getOrElse(it - 1) { _ -> it.toString() } },
                    )
                }
                "screenOn" -> flag(
                    key,
                    R.string.dikciz_policy_when_screen_on,
                    R.string.dikciz_policy_when_screen_off,
                )
                "keyguardLocked" -> flag(
                    key,
                    R.string.dikciz_policy_when_locked,
                    R.string.dikciz_policy_when_unlocked,
                )
                "phoneInHand" -> flag(
                    key,
                    R.string.dikciz_policy_when_in_hand,
                    R.string.dikciz_policy_when_not_in_hand,
                )
                "charging" -> flag(
                    key,
                    R.string.dikciz_policy_when_charging,
                    R.string.dikciz_policy_when_not_charging,
                )
                "safeMode" -> flag(
                    key,
                    R.string.dikciz_policy_when_safe_mode,
                    R.string.dikciz_policy_when_not_safe_mode,
                )
                "mutating" -> flag(
                    key,
                    R.string.dikciz_policy_when_mutating,
                    R.string.dikciz_policy_when_not_mutating,
                )
                "batteryBelow" -> resources.getString(
                    R.string.dikciz_policy_when_battery_below, clause.optInt(key),
                )
                "batteryAbove" -> resources.getString(
                    R.string.dikciz_policy_when_battery_above, clause.optInt(key),
                )
                "foregroundPackage" -> resources.getString(
                    R.string.dikciz_policy_when_foreground, clause.optString(key),
                )
                "foregroundPackageIn" -> {
                    val packages = clause.getJSONArray(key)
                    resources.getString(
                        R.string.dikciz_policy_when_foreground,
                        (0 until packages.length())
                            .joinToString(", ") { packages.optString(it) },
                    )
                }
                "activeProfileId" -> resources.getString(
                    R.string.dikciz_policy_when_profile, clause.optString(key),
                )
                "activeContextModeId" -> resources.getString(
                    R.string.dikciz_policy_when_mode, clause.optString(key),
                )
                "grantHeld" -> resources.getString(
                    R.string.dikciz_policy_when_grant, clause.optString(key),
                )
                else -> resources.getString(R.string.dikciz_policy_unknown_part, key)
            }
        }
    }

    private fun requirements(resources: Resources, clause: JSONObject): List<String> =
        clause.keys().asSequence().toList().sorted().map { key ->
            when (key) {
                "ownerConfirmation" ->
                    resources.getString(R.string.dikciz_policy_needs_confirmation)
                "dryRunFirst" -> resources.getString(R.string.dikciz_policy_needs_dry_run)
                "undoJournalEnabled" -> resources.getString(R.string.dikciz_policy_needs_undo)
                "snapshotWithinSeconds" -> resources.getString(
                    R.string.dikciz_policy_needs_snapshot, clause.optInt(key),
                )
                "rateLimit" -> clause.getJSONObject(key).let { rate ->
                    resources.getString(
                        if (rate.optString("scope") == "global") {
                            R.string.dikciz_policy_needs_rate_global
                        } else {
                            R.string.dikciz_policy_needs_rate_actor
                        },
                        rate.optInt("maxCalls"),
                        rate.optInt("windowSeconds"),
                    )
                }
                else -> resources.getString(R.string.dikciz_policy_unknown_part, key)
            }
        }
}
