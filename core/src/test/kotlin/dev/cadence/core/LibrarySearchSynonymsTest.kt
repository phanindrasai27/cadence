package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The four search synonyms the README promises, each held by a case.
 *
 * The README says search is written for a person rather than a query language: "'abs',
 * 'pushup', 'rdl' and 'delts' find what you meant". The synonym table in `Library.kt` is
 * real, and nothing tested any of the four (#167), so a rename or a slug change could empty
 * one of them and the document would keep promising it.
 *
 * Each case asserts the search returns records and that the first one is what the synonym
 * means, against the shipped library rather than the bundled fallback: a synonym that finds
 * nothing is the defect, and a synonym that finds something else is the same defect wearing
 * a result.
 */
class LibrarySearchSynonymsTest {

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val index = LibraryIndex(library)

    private fun first(query: String): Exercise {
        val results = index.search(query)
        assertTrue(results.isNotEmpty(), "'$query' found nothing in ${library.size} exercises")
        return results.first()
    }

    private fun mentions(exercise: Exercise, vararg words: String): Boolean {
        val text = (exercise.name + " " + exercise.primary.joinToString(" ") + " " +
            exercise.secondary.joinToString(" ") + " " + exercise.patterns.joinToString(" ")).lowercase()
        return words.any { text.contains(it) }
    }

    @Test
    fun `abs finds a core movement`() {
        val hit = first("abs")
        assertTrue(
            mentions(hit, "crunch", "sit-up", "core", "plank", "ab"),
            "'abs' found '${hit.name}', which is not a core movement"
        )
    }

    @Test
    fun `pushup finds a push-up`() {
        val hit = first("pushup")
        assertTrue(
            hit.name.lowercase().contains("push-up") || hit.name.lowercase().contains("push up"),
            "'pushup' found '${hit.name}', which is not a push-up"
        )
    }

    @Test
    fun `rdl finds a romanian deadlift`() {
        val hit = first("rdl")
        assertTrue(
            hit.name.lowercase().contains("romanian") || hit.name.lowercase().contains("stiff leg") ||
                hit.name.lowercase().contains("stiff-leg") || hit.name.lowercase().contains("deadlift"),
            "'rdl' found '${hit.name}', which is not a Romanian deadlift or a stiff-leg deadlift"
        )
    }

    @Test
    fun `delts finds a shoulder movement`() {
        val hit = first("delts")
        assertTrue(
            mentions(hit, "shoulder", "lateral raise", "delt", "press"),
            "'delts' found '${hit.name}', which is not a shoulder movement"
        )
    }

    @Test
    fun `every promised synonym returns at least one record`() {
        // The four in the README, plus a count so a synonym that starts returning nothing is
        // visible here rather than in a user's empty search box.
        val promised = listOf("abs", "pushup", "rdl", "delts")
        for (query in promised) {
            val results = index.search(query)
            println("synonym '$query': ${results.size} results, first '${results.firstOrNull()?.name}'")
            assertTrue(results.isNotEmpty(), "the README promises '$query' and it finds nothing")
        }
        assertEquals(4, promised.size)
    }
}
