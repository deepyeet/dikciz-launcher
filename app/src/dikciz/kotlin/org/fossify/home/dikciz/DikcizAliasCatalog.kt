package org.fossify.home.dikciz

import android.content.Context
import android.util.Log
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONException
import org.json.JSONObject

/**
 * Static catalog aliases (P5b Add 6, Tier 2.5): a versioned,
 * checked-in asset (`assets/search/app-aliases.json`) mapping
 * base package names to controlled-vocabulary domain terms
 * (`chat`, `vpn`, `2fa`, ...) and official former/brand names
 * (`bard`, `twitter`). Catalog aliases are public APK
 * constants, never personal data: they stay Kotlin-only (never
 * shipped to the HTML widget), are never backed up.
 * Catalog aliases occupy Order Class 3: strictly below
 * Exact (0), Prefix/User-Alias (1), and Strong Literal
 * Fuzzy (2: score >= 64 or anchored window >= 52), and
 * above Weak Literal Fuzzy (4: non-window < 64). Maxed
 * priors (<= 12 < 14) never let a catalog match outrank
 * Classes 0–2.
 *
 * The [DikcizCatalogAliasEntry.weight] field is the v1.1
 * distilled-pipeline seam: v1.0 static entries all carry
 * weight 1.0, and a future calibrated catalog drops in with
 * no schema break.
 */
internal data class DikcizCatalogAliasEntry(
    val term: String,
    val weight: Double = 1.0,
    val locale: String = "en",
    /** `domain` (controlled vocabulary) or `rebrand`. */
    val kind: String = "domain",
)

internal interface DikcizAliasCatalogProvider {
    fun aliasesFor(packageName: String): List<DikcizCatalogAliasEntry>

    companion object {
        val EMPTY = object : DikcizAliasCatalogProvider {
            override fun aliasesFor(
                packageName: String,
            ): List<DikcizCatalogAliasEntry> = emptyList()
        }
    }
}

/** Immutable map-backed provider (installed-set pruned). */
internal class DikcizMapAliasCatalogProvider(
    private val byPackage: Map<String, List<DikcizCatalogAliasEntry>>,
) : DikcizAliasCatalogProvider {
    override fun aliasesFor(
        packageName: String,
    ): List<DikcizCatalogAliasEntry> =
        byPackage[DikcizAliasCatalog.basePackageName(packageName)]
            .orEmpty()
}

internal object DikcizAliasCatalog {
    const val SUPPORTED_SCHEMA_VERSION = 1
    const val ASSET_PATH = "search/app-aliases.json"
    const val MAX_ALIASES_PER_PACKAGE = 8
    const val MAX_REBRANDS_PER_PACKAGE = 2

    /** Binding v1.0 short-alias allowlist (E6 A6-3 trim). */
    val SHORT_ALIAS_ALLOWLIST = setOf("ai", "pw", "tv", "qr")

    private val PACKAGE_REGEX =
        Regex("^[a-zA-Z][a-zA-Z0-9_-]*(\\.[a-zA-Z][a-zA-Z0-9_-]*)+$")

    /**
     * Work-profile keys (`pkg#u10`) strip to the base package
     * so profile installs inherit catalog aliases while keeping
     * independent per-profile frecency/pins/user aliases.
     */
    fun basePackageName(packageName: String): String =
        packageName.substringBefore('#')

    data class ParseResult(
        val byPackage: Map<String, List<DikcizCatalogAliasEntry>>,
        val catalogVersion: String?,
        /** Non-null when the whole catalog was rejected. */
        val rejection: String?,
        /** NS-4: package -> catalog categoryHint, when present. */
        val categoryHintsByPackage: Map<String, String> = emptyMap(),
    )

    /**
     * Parse the catalog asset. Fail-safe: a missing/corrupt
     * document or an unsupported schema version rejects the
     * whole catalog (Tier 2.5 cleanly disabled); a malformed
     * individual entry is skipped while valid siblings load.
     * Unknown extra fields are ignored (forward compatible).
     */
    fun parse(text: String): ParseResult {
        val root = try {
            JSONObject(text)
        } catch (error: JSONException) {
            return ParseResult(
                emptyMap(), null,
                "malformed JSON: ${error.javaClass.simpleName}",
            )
        }
        val schema = root.optInt("schemaVersion", -1)
        if (schema < 1 || schema > SUPPORTED_SCHEMA_VERSION) {
            return ParseResult(
                emptyMap(), null,
                "unsupported schemaVersion $schema",
            )
        }
        // Hard allowlist (AN-W1a): a runtime asset may
        // narrow the 2-char set, never widen it past the
        // compiled {ai, pw, tv, qr}.
        val allowlist = root.optJSONArray("shortAliasAllowlist")
            ?.let { array ->
                (0 until array.length())
                    .mapNotNull { array.optString(it).takeIf(String::isNotEmpty) }
                    .toSet()
                    .intersect(SHORT_ALIAS_ALLOWLIST)
            } ?: SHORT_ALIAS_ALLOWLIST
        val entries = root.optJSONArray("entries")
            ?: return ParseResult(
                emptyMap(), null, "missing entries array",
            )
        val byPackage =
            linkedMapOf<String, List<DikcizCatalogAliasEntry>>()
        val categoryHints = linkedMapOf<String, String>()
        for (index in 0 until entries.length()) {
            val row = entries.optJSONObject(index) ?: continue
            val packageName = row.optString("packageName")
            if (!PACKAGE_REGEX.matches(packageName) ||
                packageName in byPackage
            ) {
                continue
            }
            val aliases = parseAliases(row, allowlist)
            if (aliases.isNotEmpty()) {
                byPackage[packageName] = aliases
            }
            val hint = row.optString("categoryHint").trim()
            if (hint.isNotEmpty() && hint.length <= 40) {
                categoryHints[packageName] = hint
            }
        }
        return ParseResult(
            byPackage,
            root.optString("catalogVersion").takeIf(String::isNotEmpty),
            null,
            categoryHints,
        )
    }

    private fun parseAliases(
        row: JSONObject,
        allowlist: Set<String>,
    ): List<DikcizCatalogAliasEntry> {
        val array = row.optJSONArray("aliases") ?: return emptyList()
        val out = mutableListOf<DikcizCatalogAliasEntry>()
        var rebrands = 0
        for (index in 0 until array.length()) {
            if (out.size >= MAX_ALIASES_PER_PACKAGE) break
            val item = array.optJSONObject(index) ?: continue
            val term = item.optString("term").trim().lowercase()
            val weight = item.optDouble("weight", 1.0)
            val kind = item.optString("kind", "domain")
            if (!isValidTerm(term, allowlist) ||
                !weight.isFinite() || weight <= 0.0 || weight > 1.0 ||
                kind !in setOf("domain", "rebrand") ||
                out.any { it.term == term }
            ) {
                continue
            }
            if (kind == "rebrand") {
                if (rebrands >= MAX_REBRANDS_PER_PACKAGE) continue
                rebrands++
            }
            out += DikcizCatalogAliasEntry(
                term = term,
                weight = weight,
                locale = item.optString("locale", "en")
                    .takeIf(String::isNotEmpty) ?: "en",
                kind = kind,
            )
        }
        return out
    }

    private fun isValidTerm(term: String, allowlist: Set<String>): Boolean {
        if (term.length !in 2..24) return false
        if (term.length == 2 && term !in allowlist) return false
        if (term.split(' ').size > 3) return false
        return term.all { it.isLetterOrDigit() || it == ' ' || it == '-' }
    }

    /**
     * Intersect a parsed catalog with the installed base
     * package set: only the installed subset is retained in
     * RAM (the raw JSON is dropped by the caller).
     */
    /**
     * The single gate between the loaded catalog and
     * search (AN-W1a): `catalogAliasesEnabled` alone
     * decides. Off means no catalog aliases reach any
     * search surface, whatever the loader holds.
     */
    fun gatedAliases(
        catalogAliasesEnabled: Boolean,
        byPackage: Map<String, List<DikcizCatalogAliasEntry>>,
    ): Map<String, List<DikcizCatalogAliasEntry>> =
        if (catalogAliasesEnabled) byPackage else emptyMap()

    fun pruneToInstalled(
        byPackage: Map<String, List<DikcizCatalogAliasEntry>>,
        installedBasePackages: Set<String>,
    ): Map<String, List<DikcizCatalogAliasEntry>> =
        byPackage.filterKeys { it in installedBasePackages }
}

/**
 * Lazy background loader for the catalog asset. Returns
 * [DikcizAliasCatalogProvider.EMPTY] behavior (no aliases)
 * until the first load lands; never blocks startup. On
 * package-added the single new package is looked up
 * asynchronously and the immutable map is swapped atomically;
 * on package-removed the key drops in RAM with zero IO.
 * Every mutation (load, add, remove) runs on the one
 * serial [executor] in call order (AN-W1a), so a load
 * started before an uninstall cannot resurrect the
 * package: the queued removal lands after it. Host
 * wiring subscribes through `DikcizHomePackageEvents.kt`
 * (no new receiver); this class stays pure-JVM testable
 * through the [readAsset] seam.
 */
internal class DikcizAssetAliasCatalogLoader(
    private val readAsset: () -> String,
    private val executor: Executor = Executors.newSingleThreadExecutor(),
    private val logWarning: (String) -> Unit = { message ->
        Log.w(LOG_TAG, message)
    },
) : DikcizAliasCatalogProvider {
    private val installed = AtomicReference<
        Map<String, List<DikcizCatalogAliasEntry>>
        >(emptyMap())

    private val installedHints = AtomicReference<
        Map<String, String>
        >(emptyMap())

    // Full parsed catalog retained only until the first
    // installed-set prune; package-added lookups after that
    // re-read the asset on the IO executor (rare event).
    @Volatile
    private var loaded = false

    override fun aliasesFor(
        packageName: String,
    ): List<DikcizCatalogAliasEntry> =
        installed.get()[DikcizAliasCatalog.basePackageName(packageName)]
            .orEmpty()

    fun isLoaded(): Boolean = loaded

    /** Snapshot of the pruned installed map (diagnostics). */
    fun installedSnapshot():
        Map<String, List<DikcizCatalogAliasEntry>> = installed.get()

    /** Pruned category hints for the classifier (NS-4). */
    fun installedCategoryHints(): Map<String, String> =
        installedHints.get()

    fun loadAsync(installedBasePackages: Set<String>) {
        executor.execute {
            val result = parseResultOrLog() ?: return@execute
            installed.set(
                DikcizAliasCatalog.pruneToInstalled(
                    result.byPackage, installedBasePackages,
                ),
            )
            installedHints.set(
                result.categoryHintsByPackage.filterKeys {
                    it in installedBasePackages
                },
            )
            loaded = true
        }
    }

    fun onPackageAdded(packageName: String) {
        val base = DikcizAliasCatalog.basePackageName(packageName)
        executor.execute {
            val result = parseResultOrLog() ?: return@execute
            val aliases = result.byPackage[base]
            if (aliases != null) {
                installed.updateAndGet { current ->
                    current + (base to aliases)
                }
            }
            result.categoryHintsByPackage[base]?.let { hint ->
                installedHints.updateAndGet { it + (base to hint) }
            }
            loaded = true
        }
    }

    fun onPackageRemoved(packageName: String) {
        val base = DikcizAliasCatalog.basePackageName(packageName)
        // Serial with loads/adds, never synchronous: a
        // removal racing a queued load must land after
        // that load, not before it (AN-W1a). Callers that
        // need the package gone from displayed search
        // inputs immediately prune their snapshot too.
        executor.execute {
            installed.updateAndGet { current -> current - base }
            installedHints.updateAndGet { it - base }
        }
    }

    // detekt: host asset read may fail with any exception type; loader contract is fail-safe EMPTY + one warning
    @Suppress("TooGenericExceptionCaught")
    private fun parseResultOrLog():
        DikcizAliasCatalog.ParseResult? {
        val text = try {
            readAsset()
        } catch (error: Exception) {
            logWarning(
                "catalog aliases unavailable: " +
                    error.javaClass.simpleName,
            )
            return null
        }
        val result = DikcizAliasCatalog.parse(text)
        if (result.rejection != null) {
            logWarning("catalog aliases disabled: ${result.rejection}")
            return null
        }
        return result
    }

    companion object {
        private const val LOG_TAG = "DikcizAliasCatalog"

        fun fromAssets(context: Context): DikcizAssetAliasCatalogLoader {
            val appContext = context.applicationContext
            return DikcizAssetAliasCatalogLoader(
                readAsset = {
                    appContext.assets
                        .open(DikcizAliasCatalog.ASSET_PATH)
                        .bufferedReader()
                        .use { it.readText() }
                },
            )
        }
    }
}
