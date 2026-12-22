package org.fossify.home.dikciz

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P5a offline evaluation corpus + replay harness (E6 Decision A,
 * 2026-12-22). Baseline measurement only: no scorer behavior is
 * asserted beyond the recorded baseline ledger in
 * search-eval-corpus.json. Desired outcomes and baseline
 * expectations are separate fields, so CI is green at baseline
 * and P5b (fen window channel, catalog aliases, new-install
 * boost, app-graph prior) flips known-fail entries explicitly
 * in the ledger, never silently.
 */
class DikcizSearchEvalHarnessTest {

    private data class FakeApp(
        val label: String,
        val packageName: String,
    ) {
        val component: String get() = "$packageName/$packageName.Main"
    }

    private fun corpus(): JSONObject {
        val stream = javaClass.getResourceAsStream(
            "/search-eval-corpus.json",
        )
        if (stream != null) {
            return JSONObject(
                stream.readBytes().toString(Charsets.UTF_8),
            )
        }
        val candidates = listOf(
            "src/testDikcizDebug/resources/search-eval-corpus.json",
            "app/src/testDikcizDebug/resources/" +
                "search-eval-corpus.json",
        )
        for (path in candidates) {
            val file = File(path)
            if (file.isFile) return JSONObject(file.readText())
        }
        throw AssertionError("search-eval-corpus.json not found")
    }

    private fun pool(corpus: JSONObject): List<FakeApp> {
        val array = corpus.getJSONArray("pool")
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            FakeApp(
                item.getString("label"),
                item.getString("packageName"),
            )
        }
    }

    private fun rank(
        pool: List<FakeApp>,
        query: String,
        scores: Map<String, Double> = emptyMap(),
        context: Map<String, Double> = emptyMap(),
    ): List<String> = DikcizFrecencyScoring.rankSearchMatchingBy(
        pool, query,
        label = { it.label },
        packageName = { it.packageName },
        component = { it.component },
        score = { scores[it.packageName] ?: 0.0 },
        contextMultiplier = { context[it.packageName] ?: 1.0 },
    ).map { it.label }

    private fun stringList(array: JSONArray?): List<String> =
        if (array == null) {
            emptyList()
        } else {
            (0 until array.length()).map { array.getString(it) }
        }

    private fun desiredMet(
        case: JSONObject,
        ranked: List<String>,
    ): Boolean {
        val top3 = stringList(case.optJSONArray("desiredInTop3"))
        if (top3.isNotEmpty()) {
            return ranked.take(3).containsAll(top3)
        }
        if (case.isNull("desiredTop1")) return ranked.isEmpty()
        return ranked.firstOrNull() == case.getString("desiredTop1")
    }

    @Test
    fun evalCorpusMatchesRecordedBaseline() {
        val corpus = corpus()
        val pool = pool(corpus)
        val cases = corpus.getJSONArray("cases")
        assertTrue("eval cases present", cases.length() >= 50)
        var desiredPass = 0
        var garbageTotal = 0
        var garbageEmpty = 0
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val ranked = rank(pool, case.getString("query"))
            val met = desiredMet(case, ranked)
            if (met) desiredPass++
            if (case.getString("category") == "garbage-negative") {
                garbageTotal++
                if (ranked.isEmpty()) garbageEmpty++
            }
            assertEquals(
                "${case.getString("id")} ${case.getString("query")} " +
                    "baseline ledger (ranked=$ranked); flip the " +
                    "ledger explicitly if this change is intended",
                case.getString("baseline") == "pass",
                met,
            )
            for (banned in stringList(
                case.optJSONArray("mustNotAppear"),
            )) {
                assertTrue(
                    "${case.getString("id")} must not surface $banned",
                    banned !in ranked,
                )
            }
        }
        // Baseline metrics are printed, not asserted to a target:
        // P5b gates (>=98% garbage precision etc.) live in the
        // P5A spec and flip ledger entries when they land.
        println(
            "P5A_BASELINE desired=$desiredPass/${cases.length()} " +
                "garbageEmpty=$garbageEmpty/$garbageTotal",
        )
    }

    @Test
    fun priorCasesRespectUnifiedCap() {
        assertTrue(
            "unified prior cap min(12,...) < minSubPenalty(14)",
            DikcizFrecencyScoring.MAX_PRIOR_BONUS == 12,
        )
        val corpus = corpus()
        val pool = pool(corpus)
        val cases = corpus.getJSONArray("priorCases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            fun doubles(name: String): Map<String, Double> {
                val obj = case.optJSONObject(name)
                    ?: return emptyMap()
                return obj.keys().asSequence().associateWith {
                    obj.getDouble(it)
                }
            }
            val ranked = rank(
                pool,
                case.getString("query"),
                doubles("scoresByPackage"),
                doubles("contextByPackage"),
            )
            assertEquals(
                "${case.getString("id")} cap case (ranked=$ranked)",
                case.getString("baseline") == "pass",
                ranked.firstOrNull() ==
                    case.getString("desiredTop1"),
            )
            for (banned in stringList(
                case.optJSONArray("mustNotAppear"),
            )) {
                assertTrue(
                    "${case.getString("id")} must not surface $banned",
                    banned !in ranked,
                )
            }
        }
    }

    @Test
    fun scenariosAreRecordedNotImplemented() {
        val scenarios = corpus().getJSONArray("scenarios")
        assertTrue(scenarios.length() >= 3)
        for (index in 0 until scenarios.length()) {
            val scenario = scenarios.getJSONObject(index)
            assertEquals(
                "not-implemented",
                scenario.getString("baseline"),
            )
            assertEquals("p5b-gate", scenario.getString("gate"))
        }
    }
}
