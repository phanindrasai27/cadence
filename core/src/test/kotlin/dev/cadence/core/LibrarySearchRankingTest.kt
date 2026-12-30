package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A search returns the thing it names first.
 *
 * The screen's placeholder promises a person can type what they mean ("Search: press, pull,
 * abs, plank"), and the synonym table covers the one-word cases. The two-word cases are the
 * ones people actually type, and they were scored as an OR: every word in the query was
 * scored on its own and the best single hit won, so "bench press" put Bench Dips first,
 * "push up" put Push Press first, and "lower back" - a muscle the library trains with 26
 * exercises - put Back Flyes first, ahead of all 26. The record the query named was in the
 * list and never near the top, which is why nothing caught it: a check can see a missing
 * record, and none of these were missing.
 */
class LibrarySearchRankingTest {

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val index = LibraryIndex(library)

    private fun top(query: String): Exercise {
        val results = index.search(query)
        assertTrue(results.isNotEmpty(), "'$query' found nothing in ${library.size} exercises")
        return results.first()
    }

    @Test
    fun `a muscle named by two words leads with that muscle`() {
        val lowerBack = library.filter { Muscle.LowerBack in it.primary }
        assertTrue(lowerBack.size >= 20, "the library should train the lower back, got ${lowerBack.size}")
        val hit = top("lower back")
        assertTrue(
            Muscle.LowerBack in hit.primary,
            "'lower back' found '${hit.name}' first, whose primary muscles are ${hit.primary}; " +
                "the library has ${lowerBack.size} exercises that train the lower back and " +
                "${index.search("lower back").size} results in total"
        )
    }

    @Test
    fun `an exercise named by two words leads with that exercise`() {
        val hit = top("bench press")
        assertTrue(
            hit.name.lowercase().contains("bench press"),
            "'bench press' found '${hit.name}' first, out of ${index.search("bench press").size} results"
        )
    }

    @Test
    fun `push up leads with a push-up`() {
        val hit = top("push up")
        assertTrue(
            hit.name.lowercase().replace("-", " ").let { it.contains("push up") || it.contains("pushup") },
            "'push up' found '${hit.name}' first, out of ${index.search("push up").size} results"
        )
    }

    @Test
    fun `pull up leads with a pull-up`() {
        val hit = top("pull up")
        assertTrue(
            hit.name.lowercase().replace("-", " ").let { it.contains("pull up") || it.contains("pullup") },
            "'pull up' found '${hit.name}' first, out of ${index.search("pull up").size} results"
        )
    }

    @Test
    fun `a query that names nothing still finds nothing`() {
        assertTrue(index.search("zzzz").isEmpty(), "a query that names nothing must not invent a result")
    }
}
