package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The graded numbers reach the app, and the library's own count of them reaches it too.
 *
 * Until #106 the parser dropped both: `dose_basis` was checked for unknown keys and then
 * discarded, a condition row's grade was not read at all, and `dose_summary` was a known root
 * key the app deliberately ignored. The data carried the answer to "was this number measured"
 * and no surface could ask for it.
 */
class DoseGradesTest {

    private val library = Protocols.parse(File("../protocols/protocols.json").readText())

    @Test
    fun everyGradedNumberInTheDataReachesTheApp() {
        val data = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
            .parseToJsonElement(File("../protocols/protocols.json").readText())
            .let { it as kotlinx.serialization.json.JsonObject }
        val protocols = data["protocols"] as kotlinx.serialization.json.JsonArray

        var expected = 0
        for (element in protocols) {
            val obj = element as kotlinx.serialization.json.JsonObject
            val practice = obj["practice"] as? kotlinx.serialization.json.JsonObject ?: continue
            expected += (practice["dose_basis"] as? kotlinx.serialization.json.JsonObject)?.size ?: 0
            expected += (practice["duration_by_condition"] as? kotlinx.serialization.json.JsonArray)
                ?.count { row ->
                    (row as? kotlinx.serialization.json.JsonObject)
                        ?.get("dose_basis") is kotlinx.serialization.json.JsonObject
                } ?: 0
        }
        val carried = library.protocols.sumOf { it.practice?.doseGrades?.size ?: 0 }
        assertEquals(expected, carried, "the app carries $carried of the data's $expected graded numbers")
        assertTrue(expected > 20, "the count is too small to be a check: $expected")
    }

    @Test
    fun aConditionRowsGradeIsCarriedUnderItsOwnFieldKey() {
        val walk = library.byId("food.post-meal-walk")!!
        val grade = walk.practice!!.doseGrades
            .firstOrNull { it.field == "duration_by_condition[after a meal]" }
        assertTrue(grade != null, "the walk's condition-row grade did not reach the app: ${walk.practice.doseGrades.map { it.field }}")
        assertEquals("his_heuristic", grade!!.basis, "the walk's grade lost its basis on the way in")
        assertTrue(
            grade.note?.contains("Ten minutes is enough to count") == true,
            "the grade's note did not reach the app, so the screen could not say where the number came from"
        )
    }

    @Test
    fun theLibrarysOwnCountReachesTheApp() {
        val summary = library.doseSummary
        assertTrue(summary != null, "the library's dose summary did not reach the app")
        assertTrue(
            summary!!.startsWith("Of ") && summary.contains("Huberman's judgement"),
            "the summary the app carries is not the library's own sentence: $summary"
        )
    }
}
