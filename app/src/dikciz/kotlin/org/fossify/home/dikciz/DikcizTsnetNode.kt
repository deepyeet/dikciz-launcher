package org.fossify.home.dikciz

import android.content.Context
import android.os.Build
import java.io.File
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * Embedded Tailscale node (tsnet via gomobile), default OFF.
 *
 * When enabled on the phone, Frecency joins the tailnet as its own node
 * (own hostname/IP/cert, tagged identity) and proxies TLS on :443/:8443
 * to the existing loopback MCP/WebSocket listeners. This replaces the
 * ingress reverse-proxy hop; until it is proven on device, ingress stays
 * as the fallback and this stays disabled.
 *
 * Trust boundaries, deliberately:
 * - Config lives in private app storage (filesDir/control/tsnet.json),
 *   never in /sdcard/Dikciz, so no remote file/config tool can enable it.
 * - The auth key is entered on the phone, passed straight to the Go
 *   node for first enrollment, and never persisted or logged here.
 *   Node state (the node key) lives in filesDir/tsnet; allowBackup is
 *   false, so it cannot be restored onto another device.
 * - The Go AAR is a build artifact (scripts/build-tsnet-aar.sh), not
 *   committed. Builds without it compile and run identically with the
 *   feature absent; the bridge is reflection so there is no compile-time
 *   dependency. [isCompiledIn] distinguishes the two.
 * - Enabling requires remote bearer auth to be enabled and valid, the
 *   same interlock as binding a non-loopback address: the tailnet must
 *   never reach an unauthenticated control plane.
 */
internal object DikcizTsnetNode {

    data class Config(
        val enabled: Boolean = false,
        val hostname: String = DEFAULT_HOSTNAME,
        val tags: String = DEFAULT_TAGS,
    )

    const val DEFAULT_HOSTNAME = "frecency"
    const val DEFAULT_TAGS = "tag:frecency"

    private const val CONFIG_DIRECTORY = "control"
    private const val CONFIG_FILE = "tsnet.json"
    private const val STATE_DIRECTORY = "tsnet"
    private const val BRIDGE_CLASS = "eu.psyb0t.dikciz.tsnetmobile.Tsnetmobile"

    // Start/stop are serialized: a control-plane restart stops the node
    // (proxy target ports may have changed) and immediately starts it
    // again, and the Go side rejects overlapping starts.
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dikciz-tsnet").apply { isDaemon = true }
    }

    private val hostnamePattern = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
    private val tagPattern = Regex("^tag:[a-z0-9][a-z0-9-]*$")

    fun isValidHostname(hostname: String): Boolean = hostnamePattern.matches(hostname)

    fun isValidTags(tags: String): Boolean =
        tags.split(",").map { it.trim() }.let { parts ->
            parts.isNotEmpty() && parts.all { tagPattern.matches(it) }
        }

    /** The AAR currently ships arm64 only; other ABIs must not load it. */
    fun isSupportedAbi(): Boolean =
        Build.SUPPORTED_ABIS?.firstOrNull() == "arm64-v8a"

    fun isCompiledIn(): Boolean = try {
        Class.forName(BRIDGE_CLASS)
        true
    } catch (_: ClassNotFoundException) {
        false
    } catch (_: LinkageError) {
        false
    }

    fun config(context: Context): Config {
        val file = configFile(context)
        if (!file.isFile) return Config()
        return try {
            val json = JSONObject(file.readText())
            Config(
                enabled = json.optBoolean("enabled", false),
                hostname = json.optString("hostname", DEFAULT_HOSTNAME)
                    .takeIf { isValidHostname(it) } ?: DEFAULT_HOSTNAME,
                tags = json.optString("tags", DEFAULT_TAGS)
                    .takeIf { isValidTags(it) } ?: DEFAULT_TAGS,
            )
        } catch (_: Exception) {
            // A corrupt record must fail closed: disabled, defaults.
            Config()
        }
    }

    fun saveConfig(context: Context, config: Config) {
        require(isValidHostname(config.hostname)) { "invalid tsnet hostname" }
        require(isValidTags(config.tags)) { "invalid tsnet tags" }
        val file = configFile(context)
        file.parentFile?.mkdirs()
        val json = JSONObject()
            .put("enabled", config.enabled)
            .put("hostname", config.hostname)
            .put("tags", config.tags)
        val tmp = File(file.parentFile, "$CONFIG_FILE.tmp")
        tmp.writeText(json.toString())
        check(tmp.renameTo(file)) { "could not persist tsnet config" }
    }

    /** True once enrollment state exists; later starts need no auth key. */
    fun isEnrolled(context: Context): Boolean =
        File(stateDir(context), "tailscaled.state").isFile

    fun stateDir(context: Context): File = File(context.filesDir, STATE_DIRECTORY)

    private fun configFile(context: Context): File =
        File(File(context.filesDir, CONFIG_DIRECTORY), CONFIG_FILE)

    /**
     * Starts the node on a background thread if (and only if) it is
     * enabled, compiled in, on a supported ABI, and either enrolled or
     * given a one-time [authKey]. [onResult] receives null on success or
     * a short error string; it is called on the background thread.
     */
    fun startAsync(
        context: Context,
        mcpPort: Int,
        wsPort: Int,
        authKey: String = "",
        onResult: (String?) -> Unit = {},
    ) {
        val config = config(context)
        if (!config.enabled) {
            onResult("disabled")
            return
        }
        if (!isSupportedAbi()) {
            onResult("unsupported_abi")
            return
        }
        if (!isCompiledIn()) {
            onResult("not_compiled_in")
            return
        }
        if (authKey.isEmpty() && !isEnrolled(context)) {
            onResult("not_enrolled")
            return
        }
        val appContext = context.applicationContext
        executor.execute {
            val error = try {
                val bridge = Class.forName(BRIDGE_CLASS)
                bridge.getMethod(
                    "start",
                    String::class.java, String::class.java, String::class.java,
                    String::class.java, Long::class.javaPrimitiveType,
                    Long::class.javaPrimitiveType,
                ).invoke(
                    null,
                    stateDir(appContext).absolutePath,
                    config.hostname,
                    authKey,
                    config.tags,
                    mcpPort.toLong(),
                    wsPort.toLong(),
                )
                null
            } catch (exception: Exception) {
                // InvocationTargetException wraps the Go error; its cause
                // message is diagnostic, never the auth key.
                (exception.cause ?: exception).message ?: exception.javaClass.simpleName
            }
            onResult(error)
        }
    }

    fun stopAsync() {
        if (!isCompiledIn()) return
        executor.execute {
            runCatching {
                Class.forName(BRIDGE_CLASS).getMethod("stop").invoke(null)
            }
        }
    }

    /** JSON status from the Go node, or a local stub when absent/off. */
    fun statusJson(context: Context): String {
        if (!isCompiledIn()) {
            return JSONObject()
                .put("running", false)
                .put("compiledIn", false)
                .put("enabled", config(context).enabled)
                .put("enrolled", isEnrolled(context))
                .toString()
        }
        return try {
            val raw = Class.forName(BRIDGE_CLASS)
                .getMethod("status").invoke(null) as String
            JSONObject(raw)
                .put("compiledIn", true)
                .put("enabled", config(context).enabled)
                .put("enrolled", isEnrolled(context))
                .toString()
        } catch (exception: Exception) {
            JSONObject()
                .put("running", false)
                .put("compiledIn", true)
                .put("lastError", exception.javaClass.simpleName)
                .toString()
        }
    }
}
