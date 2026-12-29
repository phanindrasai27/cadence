package dev.cadence.core

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A graded number's basis has words a person can read, and a basis with no words is a load
 * error rather than a schema token on a screen.
 *
 * The words themselves live in one map here and one in `protocols/build.py`, because the sheet
 * is generated in Python; `protocols/tests/dose-labels.py` holds the two together. What these
 * tests hold is the app's own end: that the map covers what the data grades, and that the
 * parser refuses a library whose grade names a basis nobody wrote words for (#218).
 *
 * The refusal exists twice, once for a grade in a `practice.dose_basis` map and once for a
 * grade on a `duration_by_condition` row, and the two are different code paths. The first
 * version of this test renamed the first `"basis": "his_heuristic"` in the file, which sits
 * inside a condition row, so it only ever reached the second path: the map's refusal could be
 * deleted and the suite stayed green (#220). Each test below builds its fixture by walking the
 * JSON to the place it means and changes that place, then asserts the error *names that place*,
 * so a test cannot pass by exercising the other refusal.
 */
class DoseLabelsTest {

    private val protocolsText = File("../protocols/protocols.json").readText()
    private val library = Protocols.parse(protocolsText)
    private val json = Json { prettyPrint = false }

    /**
     * The library with the basis at [keys] replaced, where [keys] is the protocol id followed by
     * the path to the string: `practice, dose_basis, duration_min, basis` for a field-keyed
     * grade, or `practice, duration_by_condition, dose_basis, basis` for a condition row.
     *
     * Written by walking the parsed JSON rather than by replacing text, because the two paths
     * this file has to tell apart share the same shape in the file: a text replace that means
     * the map can land on a condition row, which is exactly the mistake #220 found.
     */
    private fun withBasisAt(keys: List<String>, basis: String): String =
        rewriteProtocol(json.parseToJsonElement(protocolsText).jsonObject, keys, basis)

    private fun rewriteProtocol(root: JsonObject, keys: List<String>, basis: String): String {
        val id = keys.first()
        val rest = keys.drop(1)
        val protocols = root["protocols"] as JsonArray
        val rewritten = protocols.map { element ->
            val obj = element.jsonObject
            if (obj["id"]?.jsonPrimitive?.content != id) {
                element
            } else {
                setAt(obj, rest, JsonPrimitive(basis))
            }
        }
        val out = buildJsonObject {
            root.forEach { (k, v) -> if (k == "protocols") put(k, JsonArray(rewritten)) else put(k, v) }
        }
        return out.toString()
    }

    private fun setAt(node: JsonObject, keys: List<String>, value: kotlinx.serialization.json.JsonElement): JsonObject =
        buildJsonObject {
            node.forEach { (k, v) ->
                when {
                    k != keys.first() -> put(k, v)
                    keys.size == 1 -> put(k, value)
                    v is JsonObject -> put(k, setAt(v, keys.drop(1), value))
                    v is JsonArray -> put(
                        k,
                        JsonArray(
                            v.map { row ->
                                if (row is JsonObject) setAt(row, keys.drop(1), value) else row
                            }
                        )
                    )
                    else -> put(k, v)
                }
            }
        }

    @Test
    fun everyBasisTheDataUsesHasWordsInTheApp() {
        val bases = library.protocols
            .flatMap { it.practice?.doseGrades.orEmpty() }
            .map { it.basis }
            .toSet()
        assertTrue(bases.isNotEmpty(), "the data grades no number, so this test proves nothing")
        val unlabelled = bases.filter { DoseBasis.label(it) == null }
        assertEquals(
            emptyList(), unlabelled,
            "the app has no words for $unlabelled, so a screen would print the schema's token"
        )
    }

    @Test
    fun aGradeInTheDoseBasisMapWithNoWordsIsALoadError() {
        // light.morning's duration_min is graded in the field-keyed map, not on a condition row.
        val broken = Protocols.parse(
            withBasisAt(listOf("light.morning", "practice", "dose_basis", "duration_min", "basis"), "his_estimate")
        )
        val hit = broken.errors.filter { it.startsWith("light.morning.practice.dose_basis.duration_min:") }
        assertTrue(
            hit.any { it.contains("has no label") && it.contains("his_estimate") },
            "the map's refusal did not fire: ${broken.errors}"
        )
        assertTrue(
            broken.errors.none { it.contains("duration_by_condition") },
            "this fixture reached the condition-row refusal instead of the map's: ${broken.errors}"
        )
    }

    @Test
    fun aGradeOnAConditionRowWithNoWordsIsALoadError() {
        // The walk's ten minutes are graded on a condition row, not in the map.
        val broken = Protocols.parse(
            withBasisAt(
                listOf("food.post-meal-walk", "practice", "duration_by_condition", "dose_basis", "basis"),
                "his_estimate"
            )
        )
        val hit = broken.errors.filter { it.startsWith("food.post-meal-walk.practice.duration_by_condition:") }
        assertTrue(
            hit.any { it.contains("has no label") && it.contains("his_estimate") },
            "the condition row's refusal did not fire: ${broken.errors}"
        )
        assertTrue(
            broken.errors.none { it.contains("practice.dose_basis.") },
            "this fixture reached the map's refusal instead of the condition row's: ${broken.errors}"
        )
    }
}
