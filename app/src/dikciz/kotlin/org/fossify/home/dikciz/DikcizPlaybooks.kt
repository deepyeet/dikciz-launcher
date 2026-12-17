package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * T9 playbooks + per-app state machines (design §10.3).
 *
 * A playbook is a structured, versioned, executable-with-verification
 * workflow: named states with detection predicates, transitions with
 * one allowlisted action, a postcondition, a bounded timeout and a
 * failure policy. The executor (DikcizPlaybookCommands) detects the
 * current state before every step, aborts on an unknown or ambiguous
 * state (never guesses), dispatches each inner action through the
 * full actor pipeline under the originating actor (N1), and polls the
 * postcondition; a transition whose detection source is unavailable
 * is refused rather than run blind, unless the transition explicitly
 * declares `verification:"allowUnverified"`.
 *
 * An app state machine is the per-package declarative sibling: states
 * plus event-driven transitions derived from the durable event
 * journal. Derivation is passive (no unattended execution); a
 * transition carrying an action stops derivation and becomes pending
 * until a caller advances it through the same verified, allowlisted
 * action path as a playbook transition.
 *
 * Definitions are executable configuration on shared storage
 * (`/sdcard/Dikciz/playbooks/<id>.json`,
 * `/sdcard/Dikciz/app-state-machines/<id>.json`): authoring is
 * owner/explicit-grant, but a definition only runs when its exact
 * revision is hash-pinned in private storage by owner activation
 * (design §2.1 P1). A changed revision is inactive until re-activated;
 * there is no warning-only path for risky transitions.
 *
 * Closed action allowlist (design B12): `accessibilityAction`
 * (node actions except clipboard copy/paste), `appAction`
 * launch/appInfo, `selectPage`, `notificationManage` dismiss/snooze
 * (resolved by package at run time; reply is messaging and excluded),
 * and `wait` (no authority). Shell, SDK, config, token, privileged,
 * bridge, layout-mutation and intent types are excluded by
 * construction: a playbook can never exceed UI-automation authority.
 */
internal object DikcizPlaybooks {
    const val TYPE_LIST = "playbooksList"
    const val TYPE_READ = "playbookRead"
    const val TYPE_VALIDATE = "playbookValidate"
    const val TYPE_SAVE = "playbookSave"
    const val TYPE_DELETE = "playbookDelete"
    const val TYPE_ACTIVATE = "playbookActivate"
    const val TYPE_RUN = "playbookRun"
    const val TYPE_RUNS = "playbookRuns"
    const val TYPE_ROLLBACK = "playbookRollback"
    const val TYPE_MACHINE_LIST = "appStateMachinesList"
    const val TYPE_MACHINE_READ = "appStateMachineRead"
    const val TYPE_MACHINE_VALIDATE = "appStateMachineValidate"
    const val TYPE_MACHINE_SAVE = "appStateMachineSave"
    const val TYPE_MACHINE_DELETE = "appStateMachineDelete"
    const val TYPE_MACHINE_ACTIVATE = "appStateMachineActivate"
    const val TYPE_MACHINE_STATUS = "appStateMachineStatus"
    const val TYPE_MACHINE_ADVANCE = "appStateMachineAdvance"

    val TYPES = setOf(
        TYPE_LIST, TYPE_READ, TYPE_VALIDATE, TYPE_SAVE, TYPE_DELETE,
        TYPE_ACTIVATE, TYPE_RUN, TYPE_RUNS, TYPE_ROLLBACK,
        TYPE_MACHINE_LIST, TYPE_MACHINE_READ, TYPE_MACHINE_VALIDATE,
        TYPE_MACHINE_SAVE, TYPE_MACHINE_DELETE, TYPE_MACHINE_ACTIVATE,
        TYPE_MACHINE_STATUS, TYPE_MACHINE_ADVANCE,
    )

    /** Activation is owner-only and non-delegable (inert explicit grants). */
    val OWNER_ONLY_TYPES = setOf(TYPE_ACTIVATE, TYPE_MACHINE_ACTIVATE)

    /** Types the control plane intercepts for inner dispatch (N1). */
    val EXECUTOR_TYPES = setOf(TYPE_RUN, TYPE_ROLLBACK, TYPE_MACHINE_ADVANCE)

    const val KIND_PLAYBOOK = "playbook"
    const val KIND_MACHINE = "appStateMachine"

    const val DIRECTORY_PLAYBOOKS = "playbooks"
    const val DIRECTORY_MACHINES = "app-state-machines"

    const val MAXIMUM_DEFINITION_BYTES = 128 * 1024
    const val MAXIMUM_DEFINITIONS = 128
    const val MAXIMUM_STATES = 64
    const val MAXIMUM_TRANSITIONS = 128
    const val MAXIMUM_INPUTS = 16
    const val MAXIMUM_STEPS = 64
    const val MAXIMUM_RUN_MILLISECONDS = 600_000
    const val MAXIMUM_WAIT_MILLISECONDS = 60_000

    val ID_PATTERN = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
    private val PACKAGE_PATTERN =
        Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    private val INPUT_NAME = Regex("[a-zA-Z][a-zA-Z0-9_]{0,31}")
    private val PLACEHOLDER = Regex("\\{\\{([a-zA-Z][a-zA-Z0-9_]{0,31})\\}\\}")

    /** Closed inner-action allowlist (design B12). */
    val ACTION_TYPES = setOf(
        "accessibilityAction", "appAction", "selectPage",
        "notificationManage", "wait",
    )

    val ACCESSIBILITY_ACTIONS = setOf(
        "click", "longClick", "focus", "clearFocus", "scrollForward",
        "scrollBackward", "setText", "select",
    )

    val DETECT_KINDS = setOf(
        "always", "foregroundPackage", "launcherPage",
        "semanticNodePresent", "semanticNodeAbsent",
        "accessibilityNodePresent", "accessibilityNodeAbsent",
        "notificationPresent", "notificationAbsent", "deviceState",
        "packageInstalled", "packageAbsent", "configRevision",
    )

    /** Event types an app state machine may transition on. */
    val EVENT_TYPES = setOf(
        "notificationPosted", "notificationRemoved", "packageChanged",
        "appLaunched", "accessibilityWindow", "screen", "userPresent",
        "interruptionFilter", "connectivity", "charging", "battery",
        "mediaSession", "custom", "configChanged", "profileChanged",
        "contextModeChanged",
    )

    /** Payload keys that carry content; never matchable, never stored. */
    val CONTENT_MATCH_KEYS = setOf(
        "title", "text", "body", "description", "message", "messages",
        "album", "artist", "actionToken", "actionTokens", "location",
        "latitude", "longitude", "lat", "lng", "lon", "coordinates",
    )

    private fun invalid(message: String): Nothing =
        throw DikcizAutomationRequestException("validation_failed", message)

    internal data class Input(
        val name: String,
        val type: String,
        val required: Boolean,
        val default: Any?,
        val maximumLength: Int,
    )

    internal data class State(val id: String, val detect: JSONObject?)

    internal data class Transition(
        val id: String,
        val from: String,
        val to: String,
        val action: JSONObject?,
        val postcondition: JSONObject?,
        val timeoutMilliseconds: Int,
        val pollIntervalMilliseconds: Int,
        val onFailure: String,
        val rollbackAction: JSONObject?,
        val verification: String,
        val event: JSONObject?,
        val guard: JSONObject?,
    ) {
        val hasAction: Boolean get() = action != null
        val mutating: Boolean
            get() = action?.optString("type") != null &&
                action.optString("type") != "wait"
    }

    internal data class Definition(
        val kind: String,
        val document: JSONObject,
        val id: String,
        val title: String,
        val packageName: String?,
        val entry: String,
        val goal: String?,
        val maximumSteps: Int,
        val timeoutMilliseconds: Int,
        val inputs: List<Input>,
        val states: List<State>,
        val transitions: List<Transition>,
        val gates: JSONObject?,
    ) {
        fun state(id: String): State? = states.firstOrNull { it.id == id }
        fun transitionsFrom(id: String): List<Transition> =
            transitions.filter { it.from == id }
    }

    private fun exactKeys(
        value: JSONObject,
        allowed: Set<String>,
        label: String,
    ) {
        val unknown = value.keys().asSequence().filter { it !in allowed }
            .toList()
        if (unknown.isNotEmpty()) {
            invalid("$label has unknown fields: ${unknown.sorted()}")
        }
    }

    private fun boundedText(
        value: JSONObject,
        key: String,
        maximum: Int,
        label: String,
        required: Boolean = false,
    ): String? {
        if (!value.has(key) || value.isNull(key)) {
            if (required) invalid("$label.$key is required")
            return null
        }
        val text = value.opt(key) as? String
            ?: invalid("$label.$key must be a string")
        if (text.length > maximum || text.any(Char::isISOControl)) {
            invalid("$label.$key is too long or contains controls")
        }
        if (required && text.isBlank()) invalid("$label.$key is blank")
        return text
    }

    private fun boundedInt(
        value: JSONObject,
        key: String,
        range: IntRange,
        default: Int,
        label: String,
    ): Int {
        if (!value.has(key) || value.isNull(key)) return default
        val number = value.opt(key)
        if (number !is Int && number !is Long) {
            invalid("$label.$key must be an integer")
        }
        val int = (number as Number).toInt()
        if (int.toLong() != number.toLong() || int !in range) {
            invalid("$label.$key must be in ${range.first}..${range.last}")
        }
        return int
    }

    /**
     * Strict structural validation of one definition document. Pure:
     * no storage, no device reads. Returns the parsed definition.
     */
    fun parse(kind: String, document: JSONObject): Definition {
        val machine = kind == KIND_MACHINE
        exactKeys(
            document,
            setOf(
                "version", "id", "title", "description", "package",
                "entry", "goal", "maxSteps", "timeoutMilliseconds",
                "inputs", "states", "transitions", "gates",
            ),
            kind,
        )
        if (document.opt("version") != 1) {
            invalid("$kind version must be 1")
        }
        val id = boundedText(document, "id", 64, kind, required = true)!!
        if (!ID_PATTERN.matches(id)) {
            invalid("$kind id must be lowercase kebab-case")
        }
        val title = boundedText(
            document, "title", 120, kind, required = true,
        )!!
        boundedText(document, "description", 1024, kind)
        val packageName = boundedText(document, "package", 255, kind)
        if (packageName != null && !PACKAGE_PATTERN.matches(packageName)) {
            invalid("$kind package is not a package name")
        }
        if (machine && packageName == null) {
            invalid("appStateMachine package is required (per-app machine)")
        }
        val entry = boundedText(document, "entry", 64, kind, true)!!
        val goal = boundedText(document, "goal", 64, kind)
        if (!machine && goal == null) {
            invalid("playbook goal state is required")
        }
        val maximumSteps = boundedInt(
            document, "maxSteps", 1..MAXIMUM_STEPS, 20, kind,
        )
        val timeout = boundedInt(
            document, "timeoutMilliseconds",
            1000..MAXIMUM_RUN_MILLISECONDS, 120_000, kind,
        )
        val inputs = parseInputs(document, kind)
        val states = parseStates(document, kind, machine)
        val stateIds = states.map(State::id).toSet()
        if (entry !in stateIds) invalid("$kind entry is not a state")
        if (goal != null && goal !in stateIds) {
            invalid("$kind goal is not a state")
        }
        if (!machine && entry == goal) {
            invalid("playbook entry and goal must differ")
        }
        val transitions = parseTransitions(
            document, kind, machine, states, inputs,
        )
        val gates = document.optJSONObject("gates")?.also {
            exactKeys(
                it,
                setOf("requireScreenOn", "requireUnlocked", "forbidInHand"),
                "$kind.gates",
            )
            for (key in it.keys()) {
                if (it.opt(key) !is Boolean) {
                    invalid("$kind.gates.$key must be a boolean")
                }
            }
        }
        if (document.has("gates") && gates == null) {
            invalid("$kind.gates must be an object")
        }
        // Reachability: every state must be reachable from entry, and
        // a playbook goal must be reachable; dead states are authoring
        // errors, not runtime surprises.
        val reachable = mutableSetOf(entry)
        var grew = true
        while (grew) {
            grew = false
            for (transition in transitions) {
                if (transition.from in reachable &&
                    reachable.add(transition.to)
                ) {
                    grew = true
                }
            }
        }
        val unreachable = stateIds - reachable
        if (unreachable.isNotEmpty()) {
            invalid("$kind states unreachable from entry: " +
                unreachable.sorted())
        }
        return Definition(
            kind, document, id, title, packageName, entry, goal,
            maximumSteps, timeout, inputs, states, transitions, gates,
        )
    }

    private fun parseInputs(
        document: JSONObject,
        kind: String,
    ): List<Input> {
        val array = document.optJSONArray("inputs") ?: return emptyList()
        if (document.has("inputs") && document.isNull("inputs")) {
            invalid("$kind.inputs must be an array")
        }
        if (array.length() > MAXIMUM_INPUTS) {
            invalid("$kind declares too many inputs")
        }
        val inputs = mutableListOf<Input>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index)
                ?: invalid("$kind.inputs[$index] must be an object")
            exactKeys(
                item,
                setOf("name", "type", "required", "default", "maxLength"),
                "$kind.inputs[$index]",
            )
            val name = boundedText(
                item, "name", 32, "$kind.inputs[$index]", true,
            )!!
            if (!INPUT_NAME.matches(name)) {
                invalid("$kind input name is invalid: $name")
            }
            if (inputs.any { it.name == name }) {
                invalid("$kind input is duplicated: $name")
            }
            val type = boundedText(
                item, "type", 16, "$kind.inputs[$index]", true,
            )!!
            if (type !in setOf("string", "number", "boolean")) {
                invalid("$kind input type must be string, number or boolean")
            }
            val required = item.opt("required")?.also {
                if (it !is Boolean) invalid("$kind input required must be boolean")
            } as? Boolean ?: false
            val maximumLength = boundedInt(
                item, "maxLength", 1..4096, 512, "$kind.inputs[$index]",
            )
            val default = if (item.has("default") && !item.isNull("default")) {
                checkInputValue(name, type, maximumLength, item.opt("default"))
            } else {
                null
            }
            if (required && default != null) {
                invalid("$kind input $name is required and has a default")
            }
            inputs += Input(name, type, required, default, maximumLength)
        }
        return inputs
    }

    private fun checkInputValue(
        name: String,
        type: String,
        maximumLength: Int,
        value: Any?,
    ): Any = when (type) {
        "string" -> {
            val text = value as? String
                ?: invalid("input $name must be a string")
            if (text.length > maximumLength ||
                text.any { it == '\u0000' }
            ) {
                invalid("input $name exceeds its bound")
            }
            text
        }
        "number" -> {
            val number = value as? Number
                ?: invalid("input $name must be a number")
            if (!number.toDouble().isFinite()) {
                invalid("input $name must be finite")
            }
            number
        }
        else -> value as? Boolean
            ?: invalid("input $name must be a boolean")
    }

    private fun parseStates(
        document: JSONObject,
        kind: String,
        machine: Boolean,
    ): List<State> {
        val array = document.optJSONArray("states")
            ?: invalid("$kind.states is required")
        if (array.length() !in 1..MAXIMUM_STATES) {
            invalid("$kind must declare 1..$MAXIMUM_STATES states")
        }
        val states = mutableListOf<State>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index)
                ?: invalid("$kind.states[$index] must be an object")
            exactKeys(item, setOf("id", "detect"), "$kind.states[$index]")
            val id = boundedText(
                item, "id", 64, "$kind.states[$index]", true,
            )!!
            if (!ID_PATTERN.matches(id)) {
                invalid("$kind state id must be lowercase kebab-case: $id")
            }
            if (states.any { it.id == id }) {
                invalid("$kind state is duplicated: $id")
            }
            val detect = item.optJSONObject("detect")
            if (item.has("detect") && detect == null) {
                invalid("$kind.states[$index].detect must be an object")
            }
            if (!machine && detect == null) {
                invalid("playbook state $id needs a detect predicate")
            }
            detect?.let { validateDetect(it, "$kind state $id") }
            states += State(id, detect)
        }
        return states
    }

    /** Detection/postcondition predicate validation (closed kinds). */
    fun validateDetect(detect: JSONObject, label: String) {
        exactKeys(
            detect,
            setOf(
                "kind", "packageName", "pageId", "semanticId", "text",
                "contentDescription", "viewIdResourceName", "field",
                "value", "revision", "state",
            ),
            "$label.detect",
        )
        val kind = boundedText(detect, "kind", 32, label, true)!!
        if (kind == "state") {
            val state = boundedText(detect, "state", 64, label, true)!!
            if (!ID_PATTERN.matches(state)) {
                invalid("$label.detect.state is invalid")
            }
            return
        }
        if (kind !in DETECT_KINDS) {
            invalid("$label.detect kind is not supported: $kind")
        }
        when (kind) {
            "foregroundPackage", "notificationPresent",
            "notificationAbsent", "packageInstalled", "packageAbsent",
            -> {
                val pkg = boundedText(
                    detect, "packageName", 255, label, true,
                )!!
                if (!PACKAGE_PATTERN.matches(pkg)) {
                    invalid("$label.detect.packageName is invalid")
                }
            }
            "launcherPage" ->
                boundedText(detect, "pageId", 128, label, true)
            "semanticNodePresent", "semanticNodeAbsent" -> {
                if (detect.optString("semanticId").isEmpty() &&
                    detect.optString("text").isEmpty()
                ) {
                    invalid("$label.detect needs semanticId or text")
                }
                boundedText(detect, "semanticId", 256, label)
                boundedText(detect, "text", 512, label)
            }
            "accessibilityNodePresent", "accessibilityNodeAbsent" -> {
                if (detect.optString("text").isEmpty() &&
                    detect.optString("contentDescription").isEmpty() &&
                    detect.optString("viewIdResourceName").isEmpty()
                ) {
                    invalid(
                        "$label.detect needs text, contentDescription " +
                            "or viewIdResourceName",
                    )
                }
                boundedText(detect, "text", 512, label)
                boundedText(detect, "contentDescription", 512, label)
                boundedText(detect, "viewIdResourceName", 512, label)
                boundedText(detect, "packageName", 255, label)?.let {
                    if (!PACKAGE_PATTERN.matches(it)) {
                        invalid("$label.detect.packageName is invalid")
                    }
                }
            }
            "deviceState" -> {
                val field = boundedText(detect, "field", 32, label, true)!!
                if (field !in setOf("screenOn", "keyguardLocked", "charging")) {
                    invalid("$label.detect.field is not supported")
                }
                if (detect.opt("value") !is Boolean) {
                    invalid("$label.detect.value must be a boolean")
                }
            }
            "configRevision" ->
                boundedText(detect, "revision", 128, label, true)
            else -> Unit
        }
    }

    private fun parseTransitions(
        document: JSONObject,
        kind: String,
        machine: Boolean,
        states: List<State>,
        inputs: List<Input>,
    ): List<Transition> {
        val stateIds = states.map(State::id).toSet()
        val detectable = states.filter { it.detect != null }
            .map(State::id).toSet()
        val array = document.optJSONArray("transitions")
            ?: invalid("$kind.transitions is required")
        if (array.length() !in 1..MAXIMUM_TRANSITIONS) {
            invalid("$kind must declare 1..$MAXIMUM_TRANSITIONS transitions")
        }
        val transitions = mutableListOf<Transition>()
        val seenIds = mutableSetOf<String>()
        val seenEdges = mutableSetOf<String>()
        for (index in 0 until array.length()) {
            val label = "$kind.transitions[$index]"
            val item = array.optJSONObject(index)
                ?: invalid("$label must be an object")
            exactKeys(
                item,
                setOf(
                    "id", "from", "to", "action", "postcondition",
                    "timeoutMilliseconds", "pollIntervalMilliseconds",
                    "onFailure", "rollbackAction", "verification", "event", "guard",
                ),
                label,
            )
            val from = boundedText(item, "from", 64, label, true)!!
            val to = boundedText(item, "to", 64, label, true)!!
            if (from !in stateIds || to !in stateIds) {
                invalid("$label references an unknown state")
            }
            val id = boundedText(item, "id", 64, label)
                ?: "$from-to-$to-$index"
            if (!ID_PATTERN.matches(id)) {
                invalid("$label.id must be lowercase kebab-case")
            }
            if (!seenIds.add(id)) invalid("$kind transition id duplicated: $id")
            val action = item.optJSONObject("action")
            if (item.has("action") && action == null) {
                invalid("$label.action must be an object")
            }
            val rollback = item.optJSONObject("rollbackAction")
            if (item.has("rollbackAction") && rollback == null) {
                invalid("$label.rollbackAction must be an object")
            }
            val event = item.optJSONObject("event")
            if (item.has("event") && event == null) {
                invalid("$label.event must be an object")
            }
            if (machine) {
                if (event == null) {
                    invalid("$label needs an event (app state machines " +
                        "transition from events)")
                }
                validateEvent(event, label)
            } else {
                if (event != null) {
                    invalid("$label.event is only for app state machines")
                }
                if (action == null) {
                    invalid("$label.action is required for a playbook")
                }
            }
            action?.let { validateAction(it, label, inputs) }
            rollback?.let {
                if (action == null) {
                    invalid("$label.rollbackAction needs an action")
                }
                validateAction(it, "$label.rollbackAction", inputs)
            }
            val postcondition = item.optJSONObject("postcondition")
            if (item.has("postcondition") && postcondition == null) {
                invalid("$label.postcondition must be an object")
            }
            postcondition?.let {
                validateDetect(it, label)
                if (it.optString("kind") == "state") {
                    val referenced = it.optString("state")
                    if (referenced !in stateIds) {
                        invalid(
                            "$label.postcondition references unknown state",
                        )
                    }
                    if (referenced !in detectable) {
                        invalid(
                            "$label.postcondition references state " +
                                "$referenced, which has no detect " +
                                "predicate to verify against",
                        )
                    }
                }
            }
            val guard = item.optJSONObject("guard")
            if (item.has("guard") && guard == null) {
                invalid("$label.guard must be an object")
            }
            guard?.let {
                validateDetect(it, label)
                if (it.optString("kind") == "state") {
                    val referenced = it.optString("state")
                    if (referenced !in stateIds) {
                        invalid("$label.guard references unknown state")
                    }
                    if (referenced !in detectable) {
                        invalid(
                            "$label.guard references state $referenced, " +
                                "which has no detect predicate to " +
                                "evaluate",
                        )
                    }
                }
            }
            val onFailure = boundedText(item, "onFailure", 80, label)
                ?: "abort"
            if (onFailure !in setOf("abort", "retryOnce") &&
                !(onFailure.startsWith("goto:") &&
                    onFailure.removePrefix("goto:") in stateIds)
            ) {
                invalid("$label.onFailure must be abort, retryOnce or goto:<state>")
            }
            val verification = boundedText(item, "verification", 32, label)
                ?: "required"
            if (verification !in setOf("required", "allowUnverified")) {
                invalid("$label.verification must be required or allowUnverified")
            }
            // B2: an action transition that requires verification
            // must be verifiable by construction — an explicit
            // postcondition, or a target state with a detect
            // predicate. Otherwise every advance would refuse as
            // unverifiable and the transition could never complete;
            // authors who accept that declare allowUnverified, and
            // the outcome is then completed_unverified, never
            // verified. Passive (action-less) machine transitions
            // have nothing to verify, so postcondition and
            // allowUnverified on them are authoring errors, not
            // silently ignored fields.
            if (action == null) {
                if (postcondition != null) {
                    invalid(
                        "$label.postcondition needs an action; passive " +
                            "transitions are derived, not verified",
                    )
                }
                if (verification == "allowUnverified") {
                    invalid(
                        "$label.verification allowUnverified needs an " +
                            "action",
                    )
                }
            } else if (verification == "required" &&
                postcondition == null && to !in detectable
            ) {
                invalid(
                    "$label action transition requires verification " +
                        "but neither a postcondition nor a detectable " +
                        "target state ($to has no detect); add one or " +
                        "declare verification allowUnverified",
                )
            }
            // Determinism: one outgoing edge per (from,event/action
            // identity) is not required, but two transitions from the
            // same state with the same event matcher would make
            // derivation ambiguous.
            val edgeKey = if (machine) {
                from + "|" + canonical(event!!)
            } else {
                from + "|" + to
            }
            if (machine && !seenEdges.add(edgeKey)) {
                invalid("$label duplicates an event transition from $from")
            }
            transitions += Transition(
                id = id,
                from = from,
                to = to,
                action = action,
                postcondition = postcondition,
                timeoutMilliseconds = boundedInt(
                    item, "timeoutMilliseconds", 100..60_000, 15_000, label,
                ),
                pollIntervalMilliseconds = boundedInt(
                    item, "pollIntervalMilliseconds", 50..5000, 250, label,
                ),
                onFailure = onFailure,
                rollbackAction = rollback,
                verification = verification,
                event = event,
                guard = guard,
            )
        }
        return transitions
    }

    private fun validateEvent(event: JSONObject, label: String) {
        exactKeys(event, setOf("type", "packageName", "match"), "$label.event")
        val type = boundedText(event, "type", 48, label, true)!!
        if (type !in EVENT_TYPES) {
            invalid("$label.event type is not supported: $type")
        }
        boundedText(event, "packageName", 255, label)?.let {
            if (!PACKAGE_PATTERN.matches(it)) {
                invalid("$label.event.packageName is invalid")
            }
        }
        val match = event.optJSONObject("match")
        if (event.has("match") && match == null) {
            invalid("$label.event.match must be an object")
        }
        if (match != null) {
            if (match.length() > 8) invalid("$label.event.match is too wide")
            for (key in match.keys()) {
                if (key.length > 64 || key.any(Char::isISOControl) ||
                    key in CONTENT_MATCH_KEYS
                ) {
                    invalid("$label.event.match key is not matchable: $key")
                }
                val value = match.opt(key)
                if (value !is String && value !is Number &&
                    value !is Boolean
                ) {
                    invalid("$label.event.match values must be scalars")
                }
                if (value is String && value.length > 256) {
                    invalid("$label.event.match value is too long")
                }
            }
        }
    }

    /**
     * Closed action allowlist validation. [action] is
     * `{type, request}`; the request shape is fixed per type so a
     * definition can never smuggle fields into the inner command.
     */
    fun validateAction(
        action: JSONObject,
        label: String,
        inputs: List<Input> = emptyList(),
    ) {
        exactKeys(action, setOf("type", "request"), "$label.action")
        val type = boundedText(action, "type", 32, label, true)!!
        if (type !in ACTION_TYPES) {
            invalid(
                "$label.action type is not allowlisted for playbooks: " +
                    "$type (allowed: ${ACTION_TYPES.sorted()})",
            )
        }
        val request = action.optJSONObject("request") ?: JSONObject()
        if (action.has("request") && action.optJSONObject("request") == null) {
            invalid("$label.action.request must be an object")
        }
        when (type) {
            "accessibilityAction" -> {
                exactKeys(
                    request, setOf("action", "target", "text"),
                    "$label.action.request",
                )
                val verb = boundedText(request, "action", 32, label, true)!!
                if (verb !in ACCESSIBILITY_ACTIONS) {
                    invalid("$label accessibility action is not allowlisted: $verb")
                }
                val target = request.optJSONObject("target")
                    ?: invalid("$label accessibilityAction needs a target")
                exactKeys(
                    target,
                    setOf("text", "contentDescription", "viewIdResourceName"),
                    "$label.action.request.target",
                )
                if (target.optString("text").isEmpty() &&
                    target.optString("contentDescription").isEmpty() &&
                    target.optString("viewIdResourceName").isEmpty()
                ) {
                    invalid("$label target needs text, contentDescription " +
                        "or viewIdResourceName")
                }
                boundedText(target, "text", 512, label)
                boundedText(target, "contentDescription", 512, label)
                boundedText(target, "viewIdResourceName", 512, label)
                if (verb == "setText") {
                    boundedText(request, "text", 4096, label, true)
                } else if (request.has("text")) {
                    invalid("$label text is only for setText")
                }
            }
            "appAction" -> {
                exactKeys(
                    request, setOf("action", "component"),
                    "$label.action.request",
                )
                val verb = boundedText(request, "action", 16, label, true)!!
                if (verb !in setOf("launch", "appInfo")) {
                    invalid("$label appAction is limited to launch and appInfo")
                }
                val component = boundedText(
                    request, "component", 512, label, true,
                )!!
                if ('/' !in component) {
                    invalid("$label component must be package/class")
                }
            }
            "selectPage" -> {
                exactKeys(request, setOf("pageId"), "$label.action.request")
                boundedText(request, "pageId", 128, label, true)
            }
            "notificationManage" -> {
                exactKeys(
                    request,
                    setOf("action", "packageName", "durationMilliseconds"),
                    "$label.action.request",
                )
                val verb = boundedText(request, "action", 16, label, true)!!
                if (verb !in setOf("dismiss", "snooze")) {
                    invalid(
                        "$label notificationManage is limited to dismiss " +
                            "and snooze (reply is messaging)",
                    )
                }
                val pkg = boundedText(
                    request, "packageName", 255, label, true,
                )!!
                if (!PACKAGE_PATTERN.matches(pkg)) {
                    invalid("$label packageName is invalid")
                }
                if (verb == "snooze") {
                    boundedInt(
                        request, "durationMilliseconds",
                        1000..604_800_000, 0, label,
                    )
                    if (!request.has("durationMilliseconds")) {
                        invalid("$label snooze needs durationMilliseconds")
                    }
                } else if (request.has("durationMilliseconds")) {
                    invalid("$label durationMilliseconds is only for snooze")
                }
            }
            "wait" -> {
                exactKeys(
                    request, setOf("milliseconds"), "$label.action.request",
                )
                boundedInt(
                    request, "milliseconds",
                    0..MAXIMUM_WAIT_MILLISECONDS, 0, label,
                )
                if (!request.has("milliseconds")) {
                    invalid("$label wait needs milliseconds")
                }
            }
        }
        // Every placeholder must name a declared input.
        val declared = inputs.map(Input::name).toSet()
        for (name in placeholders(request)) {
            if (name !in declared) {
                invalid("$label uses undeclared input {{" + name + "}}")
            }
        }
    }

    fun placeholders(value: Any?): Set<String> = when (value) {
        is JSONObject -> value.keys().asSequence()
            .flatMap { placeholders(value.opt(it)) }.toSet()
        is JSONArray -> (0 until value.length())
            .flatMap { placeholders(value.opt(it)) }.toSet()
        is String -> PLACEHOLDER.findAll(value).map { it.groupValues[1] }
            .toSet()
        else -> emptySet()
    }

    /**
     * Resolve run inputs against declarations: unknown supplied keys,
     * missing required values and type/bound violations are errors.
     * Returns the complete value map (defaults applied).
     */
    fun resolveInputs(
        definition: Definition,
        supplied: JSONObject?,
    ): Map<String, Any> {
        val values = mutableMapOf<String, Any>()
        val declared = definition.inputs.associateBy(Input::name)
        if (supplied != null) {
            for (key in supplied.keys()) {
                if (key !in declared) invalid("unknown input: $key")
            }
        }
        for (input in definition.inputs) {
            val raw = supplied?.opt(input.name)
            when {
                raw != null && raw != JSONObject.NULL -> values[input.name] =
                    checkInputValue(
                        input.name, input.type, input.maximumLength, raw,
                    )
                input.default != null -> values[input.name] = input.default
                input.required -> invalid("missing required input: ${input.name}")
            }
        }
        return values
    }

    /**
     * Substitute `{{name}}` placeholders in action-request string
     * fields only. A whole-string placeholder keeps the input's type;
     * embedded placeholders interpolate scalars. Substitution never
     * touches detect predicates, ids or structure.
     */
    fun substitute(value: Any?, inputs: Map<String, Any>): Any? =
        when (value) {
            is JSONObject -> JSONObject().also { copy ->
                for (key in value.keys()) {
                    copy.put(key, substitute(value.opt(key), inputs))
                }
            }
            is JSONArray -> JSONArray().also { copy ->
                for (index in 0 until value.length()) {
                    copy.put(substitute(value.opt(index), inputs))
                }
            }
            is String -> {
                val whole = PLACEHOLDER.matchEntire(value)
                if (whole != null) {
                    inputs[whole.groupValues[1]]
                        ?: invalid("missing input: ${whole.groupValues[1]}")
                } else {
                    PLACEHOLDER.replace(value) { match ->
                        val input = inputs[match.groupValues[1]]
                            ?: invalid("missing input: ${match.groupValues[1]}")
                        input.toString()
                    }
                }
            }
            else -> value
        }

    /**
     * Substitute inputs into one action and revalidate the result
     * against the closed allowlist (B7). Every dispatch and every
     * pre-check — action and rollback alike — goes through here
     * before anything acts, so an input that widens a verb or type
     * is refused up front, never discovered after the forward
     * action already applied.
     */
    fun substitutedAction(
        action: JSONObject,
        inputs: Map<String, Any>,
        label: String = "transition",
    ): JSONObject {
        val substituted = substitute(action, inputs) as JSONObject
        validateAction(substituted, label)
        return substituted
    }

    /** Canonical JSON text (sorted keys) for digests and edge keys. */
    fun canonical(value: Any?): String = when (value) {
        is JSONObject -> value.keys().asSequence().sorted()
            .joinToString(",", "{", "}") { key ->
                JSONObject.quote(key) + ":" + canonical(value.opt(key))
            }
        is JSONArray -> (0 until value.length())
            .joinToString(",", "[", "]") { canonical(value.opt(it)) }
        is String -> JSONObject.quote(value)
        null, JSONObject.NULL -> "null"
        else -> value.toString()
    }

    internal data class Observation(
        val holds: Boolean,
        /** False when the source cannot prove the condition. */
        val verifiable: Boolean,
        val observed: JSONObject,
        val unavailableReason: String? = null,
    )

    /**
     * Pure detection evaluation over already-read state. [sections]
     * is the grant-filtered state-snapshot sections document;
     * [semantic] the launcher semantic snapshot; [accessibility] the
     * accessibility snapshot document or null when unavailable;
     * [packageInstalled] resolves package presence (null = unknown).
     */
    fun evaluateDetect(
        detect: JSONObject,
        sections: JSONObject,
        semantic: JSONObject?,
        accessibility: JSONObject?,
        packageInstalled: (String) -> Boolean?,
    ): Observation {
        val kind = detect.optString("kind")
        return when (kind) {
            "always" -> Observation(true, true, JSONObject())
            "foregroundPackage" -> {
                val foreground = sections.optJSONObject("foreground")
                    ?: JSONObject()
                val observedPackage = foreground.optString("package")
                    .takeIf {
                        it.isNotEmpty() && !foreground.isNull("package")
                    }
                val exact = foreground.optString("confidence") == "exact"
                Observation(
                    holds = observedPackage ==
                        detect.optString("packageName"),
                    verifiable = exact && observedPackage != null,
                    observed = JSONObject()
                        .put("package", observedPackage ?: JSONObject.NULL)
                        .put(
                            "confidence",
                            foreground.optString("confidence")
                                .ifEmpty { JSONObject.NULL },
                        ),
                    unavailableReason = if (exact) null else
                        "foreground_source_coarse",
                )
            }
            "launcherPage" -> {
                val launcher = sections.optJSONObject("launcher")
                    ?: JSONObject()
                val selected = semantic?.optString("selectedPageId")
                    ?.takeIf { it.isNotEmpty() }
                    ?: launcher.optString("selectedPageId").takeIf {
                        it.isNotEmpty() && !launcher.isNull("selectedPageId")
                    }
                Observation(
                    holds = selected == detect.optString("pageId"),
                    verifiable = selected != null,
                    observed = JSONObject().put(
                        "selectedPageId", selected ?: JSONObject.NULL,
                    ),
                    unavailableReason = if (selected != null) null else
                        "launcher_state_unavailable",
                )
            }
            "semanticNodePresent", "semanticNodeAbsent" -> {
                val nodes = semantic?.optJSONArray("nodes")
                val semanticId = detect.optString("semanticId")
                val text = detect.optString("text")
                var present = false
                // B8: a truncated or redaction-filtered snapshot
                // can prove presence (positive evidence) but a
                // not-found result proves neither absence nor a
                // false Present predicate — the matching node may
                // be exactly the one that was cut or redacted.
                var filtered = semantic?.optBoolean("truncated") == true ||
                    semantic?.optBoolean("filtered") == true
                if (nodes != null) {
                    for (index in 0 until nodes.length()) {
                        val node = nodes.optJSONObject(index) ?: continue
                        val nodeId = node.optString("semanticId")
                        if (nodeId.contains(":redacted") ||
                            (nodeId.startsWith("launcher:dock") &&
                                node.isNull("text") &&
                                node.isNull("contentDescription"))
                        ) {
                            filtered = true
                        }
                        if ((semanticId.isNotEmpty() &&
                                nodeId == semanticId) ||
                            (text.isNotEmpty() &&
                                node.optString("text").contains(text))
                        ) {
                            present = true
                        }
                    }
                }
                val notFound = !present
                Observation(
                    holds = if (kind == "semanticNodePresent") present
                    else !present,
                    verifiable = semantic != null &&
                        !(notFound && filtered),
                    observed = JSONObject().put("present", present)
                        .put("filtered", filtered),
                    unavailableReason = when {
                        semantic == null ->
                            "semantic_snapshot_unavailable"
                        notFound && filtered ->
                            "semantic_snapshot_filtered"
                        else -> null
                    },
                )
            }
            "accessibilityNodePresent", "accessibilityNodeAbsent" -> {
                if (accessibility == null) {
                    return Observation(
                        holds = false,
                        verifiable = false,
                        observed = JSONObject().put("available", false),
                        unavailableReason =
                            "accessibility_service_unavailable",
                    )
                }
                val present =
                    findAccessibilityNode(accessibility, detect) != null
                // B8: node-capped (truncated) or redaction-filtered
                // trees prove presence; not-found proves neither
                // absence nor a false Present predicate.
                val incomplete =
                    accessibility.optBoolean("truncated") ||
                        accessibility.optBoolean("filtered")
                val notFound = !present
                Observation(
                    holds = if (kind == "accessibilityNodePresent") present
                    else !present,
                    verifiable = !(notFound && incomplete),
                    observed = JSONObject()
                        .put("available", true)
                        .put("present", present)
                        .put("truncated", incomplete)
                        .put(
                            "packageName",
                            accessibility.optString("packageName"),
                        ),
                    unavailableReason = if (notFound && incomplete) {
                        "accessibility_snapshot_truncated"
                    } else {
                        null
                    },
                )
            }
            "notificationPresent", "notificationAbsent" -> {
                val notifications = sections.optJSONObject("notifications")
                    ?: JSONObject()
                val available = notifications.optBoolean("available")
                val byPackage = notifications.optJSONObject("byPackage")
                val count = byPackage
                    ?.optInt(detect.optString("packageName"), 0) ?: 0
                // B8: byPackage detail is capped (top packages) and
                // hidden/policy-filtered packages leave the counts.
                // A package missing from a truncated or filtered
                // section is neither proven absent nor a verified
                // false Present predicate; a present count is
                // positive evidence and still verifies. The sum
                // check catches truncation even without the marker.
                val detailed = byPackage?.keys()?.asSequence()
                    ?.sumOf { byPackage.optInt(it, 0) } ?: 0
                val total = notifications.optInt("count", detailed)
                val incomplete =
                    notifications.optBoolean("byPackageTruncated") ||
                        notifications.optBoolean("filtered") ||
                        total > detailed
                val notFound = count == 0
                Observation(
                    holds = available && (
                        if (kind == "notificationPresent") {
                            count > 0
                        } else {
                            count == 0
                        }
                    ),
                    verifiable = available && !(notFound && incomplete),
                    observed = JSONObject()
                        .put("available", available)
                        .put("count", count)
                        .put("filtered", incomplete),
                    unavailableReason = when {
                        !available ->
                            "notification_listener_unavailable"
                        notFound && incomplete ->
                            "notification_detail_filtered"
                        else -> null
                    },
                )
            }
            "deviceState" -> {
                val device = sections.optJSONObject("device") ?: JSONObject()
                val field = detect.optString("field")
                Observation(
                    holds = device.has(field) &&
                        device.optBoolean(field) ==
                        detect.optBoolean("value"),
                    verifiable = device.has(field),
                    observed = JSONObject().put(
                        field, device.opt(field) ?: JSONObject.NULL,
                    ),
                    unavailableReason = if (device.has(field)) null else
                        "device_state_unavailable",
                )
            }
            "packageInstalled", "packageAbsent" -> {
                val installed = packageInstalled(
                    detect.optString("packageName"),
                )
                Observation(
                    holds = if (kind == "packageInstalled") {
                        installed == true
                    } else {
                        installed == false
                    },
                    verifiable = installed != null,
                    observed = JSONObject()
                        .put("packageName", detect.optString("packageName"))
                        .put("installed", installed ?: JSONObject.NULL),
                    unavailableReason = if (installed != null) null else
                        "package_state_unknown",
                )
            }
            "configRevision" -> {
                val launcher = sections.optJSONObject("launcher")
                    ?: JSONObject()
                val revision = launcher.optString("configRevision")
                    .takeIf {
                        it.isNotEmpty() && !launcher.isNull("configRevision")
                    }
                Observation(
                    holds = revision == detect.optString("revision"),
                    verifiable = revision != null,
                    observed = JSONObject().put(
                        "configRevision", revision ?: JSONObject.NULL,
                    ),
                    unavailableReason = if (revision != null) null else
                        "launcher_state_unavailable",
                )
            }
            else -> Observation(
                false, false, JSONObject(), "unknown_detect_kind",
            )
        }
    }

    /**
     * First accessibility node matching a target/detect selector, or
     * null. Matching is exact on viewIdResourceName and substring on
     * text/contentDescription; a packageName selector additionally
     * requires the snapshot package to match, so a playbook for one
     * app cannot act on another app's identical label.
     */
    fun findAccessibilityNode(
        accessibility: JSONObject,
        selector: JSONObject,
    ): JSONObject? {
        val wantedPackage = selector.optString("packageName")
        if (wantedPackage.isNotEmpty() &&
            accessibility.optString("packageName") != wantedPackage
        ) {
            return null
        }
        val text = selector.optString("text")
        val description = selector.optString("contentDescription")
        val viewId = selector.optString("viewIdResourceName")
        val nodes = accessibility.optJSONArray("nodes") ?: return null
        for (index in 0 until nodes.length()) {
            val node = nodes.optJSONObject(index) ?: continue
            if (text.isNotEmpty() &&
                !node.optString("text").contains(text)
            ) {
                continue
            }
            if (description.isNotEmpty() &&
                !node.optString("contentDescription").contains(description)
            ) {
                continue
            }
            if (viewId.isNotEmpty() &&
                node.optString("viewIdResourceName") != viewId
            ) {
                continue
            }
            return node
        }
        return null
    }

    /**
     * Which declared states currently detect as holding. A state is
     * only "detected" when its predicate holds through a verifiable
     * source; unverifiable predicates are reported separately so the
     * executor can refuse to run blind instead of guessing.
     */
    internal data class Detection(
        val detected: List<String>,
        val unverifiable: List<String>,
        val observations: Map<String, Observation>,
    )

    fun detectStates(
        definition: Definition,
        sections: JSONObject,
        semantic: JSONObject?,
        accessibility: JSONObject?,
        packageInstalled: (String) -> Boolean?,
    ): Detection {
        val detected = mutableListOf<String>()
        val unverifiable = mutableListOf<String>()
        val observations = mutableMapOf<String, Observation>()
        for (state in definition.states) {
            val detect = state.detect ?: continue
            val observation = evaluateDetect(
                detect, sections, semantic, accessibility,
                packageInstalled,
            )
            observations[state.id] = observation
            when {
                observation.holds && observation.verifiable ->
                    detected += state.id
                !observation.verifiable -> unverifiable += state.id
            }
        }
        return Detection(detected, unverifiable, observations)
    }

    /**
     * Does one journal event fire [transition] for [definition]?
     * Package scoping: an explicit event packageName must match the
     * payload package; without one, a payload package must equal the
     * machine's package (per-app machines never react to other apps).
     * Match fields are scalar equality over the stripped payload.
     */
    fun eventMatches(
        definition: Definition,
        transition: Transition,
        eventName: String,
        payload: JSONObject,
    ): Boolean {
        val event = transition.event ?: return false
        if (event.optString("type") != eventName) return false
        val payloadPackage = payload.optString("packageName")
            .takeIf { it.isNotEmpty() }
        val wantedPackage = event.optString("packageName")
            .takeIf { it.isNotEmpty() }
        when {
            wantedPackage != null ->
                if (payloadPackage != wantedPackage) return false
            payloadPackage != null ->
                if (payloadPackage != definition.packageName) return false
        }
        val match = event.optJSONObject("match") ?: return true
        for (key in match.keys()) {
            val expected = match.opt(key)
            val actual = payload.opt(key)
            val equal = when {
                expected is Number && actual is Number ->
                    expected.toDouble() == actual.toDouble()
                else -> expected == actual
            }
            if (!equal) return false
        }
        return true
    }

    internal data class Derivation(
        val state: String,
        val appliedSequences: List<Long>,
        val pending: Transition?,
        val pendingSequence: Long?,
        val lastSequence: Long,
        /** Transition whose guard could not be evaluated (B2). */
        val guardBlocked: Transition? = null,
        val guardBlockedSequence: Long? = null,
        val guardReason: String? = null,
    )

    /**
     * Replay journal events (sequence, name, payload) from
     * [startState] after [afterSequence]. Derivation stops before the
     * first action-bearing transition: that transition is pending a
     * caller advance, never executed unattended. Pure and
     * deterministic, so status reads are idempotent.
     *
     * Guards (B2) are live conditions evaluated at derivation time
     * through [guardObservation] — the journal carries no historical
     * detection snapshot, so a guard cannot be evaluated as of the
     * event. A verifiably false guard means the event does not take
     * that transition (derivation continues past it); an
     * unverifiable guard stops derivation at that event and reports
     * it guard-blocked, so the event is never silently consumed and
     * an advance never acts past a guard it could not check.
     */
    fun derive(
        definition: Definition,
        startState: String,
        afterSequence: Long,
        events: List<Triple<Long, String, JSONObject>>,
        guardObservation: (Transition) -> Observation? = { null },
    ): Derivation {
        var state = startState
        val applied = mutableListOf<Long>()
        var last = afterSequence
        for ((sequence, name, payload) in events) {
            if (sequence <= afterSequence) continue
            val transition = definition.transitionsFrom(state)
                .firstOrNull {
                    eventMatches(definition, it, name, payload)
                } ?: continue
            if (transition.guard != null) {
                val observation = guardObservation(transition)
                if (observation == null || !observation.verifiable) {
                    return Derivation(
                        state, applied, null, null, last,
                        guardBlocked = transition,
                        guardBlockedSequence = sequence,
                        guardReason = observation?.unavailableReason
                            ?: "guard_unverifiable",
                    )
                }
                if (!observation.holds) continue
            }
            if (transition.hasAction) {
                return Derivation(state, applied, transition, sequence, last)
            }
            state = transition.to
            applied += sequence
            last = sequence
        }
        return Derivation(state, applied, null, null, last)
    }

    /**
     * Journal-gap accounting (B3): sequences in
     * `(afterSequence, lastSequence]` that retention pruning or
     * byte-limit omission removed. [firstSequence] is the oldest
     * retained sequence; [omittedSequences] are retained-range
     * entries whose payloads were omitted. A positive count means
     * derivation from a cursor at [afterSequence] missed events.
     */
    fun journalGapLost(
        afterSequence: Long,
        firstSequence: Long,
        lastSequence: Long,
        omittedSequences: Collection<Long>,
    ): Long {
        val pruned = maxOf(0L, firstSequence - afterSequence - 1)
        val omitted = omittedSequences.count {
            it > afterSequence && it <= lastSequence
        }
        return pruned + omitted
    }

    internal data class RunResolution(
        /** Current state to transition from, or null. */
        val current: String?,
        val goalReached: Boolean,
    )

    /**
     * Resolve the executor's current state from detected states
     * (B6). The expected state wins over the goal when predicates
     * overlap: after a verified step to a non-goal state whose
     * detect overlaps the goal's, the run continues from the
     * expected state instead of declaring the goal reached. The
     * goal counts only when it is the expected state, or at the
     * start when the entry state does not also detect (entry wins
     * an entry/goal overlap, so the workflow still runs). An
     * expected state that does not detect is a mismatch (null
     * current), never a goal shortcut.
     */
    fun resolveRunState(
        definition: Definition,
        detected: Collection<String>,
        expected: String?,
    ): RunResolution {
        val goal = definition.goal
        if (expected != null) {
            return when {
                expected !in detected -> RunResolution(null, false)
                expected == goal -> RunResolution(null, true)
                else -> RunResolution(expected, false)
            }
        }
        if (definition.entry in detected) {
            return RunResolution(definition.entry, false)
        }
        if (goal != null && goal in detected) {
            return RunResolution(null, true)
        }
        val resumed = definition.states.map(State::id).firstOrNull {
            it in detected &&
                definition.transitionsFrom(it).isNotEmpty()
        }
        return RunResolution(resumed, false)
    }

    /** Inner command types a definition can dispatch (grant pre-check). */
    fun innerTypes(definition: Definition): Set<String> =
        definition.transitions.flatMap { transition ->
            listOfNotNull(transition.action, transition.rollbackAction)
        }.map { it.optString("type") }
            .filter { it != "wait" }
            .toSet()

    /** Summary row for list/status surfaces; never the full document. */
    fun summary(
        definition: Definition,
        revision: String,
        active: Boolean,
    ): JSONObject = JSONObject()
        .put("id", definition.id)
        .put("kind", definition.kind)
        .put("title", definition.title)
        .put("package", definition.packageName ?: JSONObject.NULL)
        .put("entry", definition.entry)
        .put("goal", definition.goal ?: JSONObject.NULL)
        .put("states", JSONArray(definition.states.map(State::id)))
        .put("transitionCount", definition.transitions.size)
        .put(
            "actionTypes",
            JSONArray(innerTypes(definition).sorted()),
        )
        .put("revision", revision)
        .put("active", active)
        .put("valid", true)
}
