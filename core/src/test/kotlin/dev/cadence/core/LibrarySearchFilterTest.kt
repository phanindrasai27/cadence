package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The property belongs to the search, not to one filter: adding any filter can only remove rows.
 *
 * Both chip bugs were the same defect - a filter applied to the pool the words were matched
 * against, which emptied the every-word set, sent the search to its single-word fallback, and let
 * "back" match inside "backstroke". The muscle chip turned 8 rows into 39 that way; the pattern chip
 * did it too, 13 times out of 210, which is why this test does not know what a muscle is. It sweeps
 * every dimension [Filters.variants] offers against a grid of queries, and the sweep comes from the
 * code: a new dimension that is not added to [Filters.DIMENSIONS] and to `variants` fails the first
 * test below rather than slipping through unmeasured.
 */
class LibrarySearchFilterTest {

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }
    private val index = LibraryIndex(library)

    private val queries = listOf(
        "lower back", "pull-up", "push up", "chest", "core", "back", "row", "squat",
        "glutes", "press", "curl", "calf", "run", "stretch", "band", "abs", ""
    )

    @Test
    fun everyDimensionTheFiltersDeclareIsSweptBelow() {
        val swept = Filters.variants(library).map { it.first }.distinct().toSet()
        assertEquals(
            Filters.DIMENSIONS.toSet(),
            swept,
            "Filters.DIMENSIONS and Filters.variants disagree, so a filter dimension is unmeasured"
        )
        // The guard the reviewer asked for: a field added to Filters and not to the sweep fails
        // here, without anyone having to remember. `toString` on a data class prints every field,
        // so the count is the number of fields the type has - no reflection, and no list to keep
        // in step by hand that could itself go stale.
        val fields = Filters().toString().split("(").last().split("=").size - 1
        assertEquals(
            fields,
            Filters.DIMENSIONS.size,
            "Filters declares $fields fields and DIMENSIONS lists ${Filters.DIMENSIONS.size} " +
                "(${Filters.DIMENSIONS}), so a filter dimension is not being swept"
        )
    }

    @Test
    fun noFilterEverAddsARow() {
        val failures = mutableListOf<String>()
        queries.forEach { query ->
            val open = index.search(query)
            Filters.variants(library).forEach { (dimension, filters) ->
                val narrowed = index.search(query, filters)
                if (narrowed.size > open.size) {
                    failures += "\"$query\" + $dimension ${describe(filters)}: ${narrowed.size} rows " +
                        "against ${open.size} without it"
                }
            }
        }
        assertTrue(failures.isEmpty(), "a filter widened the answer:\n" + failures.joinToString("\n"))
    }

    @Test
    fun everyRowAFilterReturnsIsARowTheQueryAloneReturns() {
        val failures = mutableListOf<String>()
        queries.forEach { query ->
            val open = index.search(query).map { it.slug }.toSet()
            Filters.variants(library).forEach { (dimension, filters) ->
                val extra = index.search(query, filters).map { it.slug }.filterNot { it in open }
                if (extra.isNotEmpty()) failures += "\"$query\" + $dimension: $extra"
            }
        }
        assertTrue(failures.isEmpty(), "a filter returned rows the query does not:\n" + failures.joinToString("\n"))
    }

    @Test
    fun theTwoCasesTheReviewMeasuredStayNarrow() {
        val lowerBack = index.search("lower back")
        val push = index.search("lower back", Filters(patterns = setOf(Pattern.Push)))
        assertTrue(push.size <= lowerBack.size, "Push widened lower back: ${push.size} against ${lowerBack.size}")
        val pull = index.search("lower back", Filters(patterns = setOf(Pattern.Pull)))
        assertTrue(pull.size <= lowerBack.size, "Pull widened lower back: ${pull.size} against ${lowerBack.size}")
        val pullUp = index.search("pull-up")
        val hinge = index.search("pull-up", Filters(patterns = setOf(Pattern.Hinge)))
        assertTrue(hinge.size <= pullUp.size, "Hinge widened pull-up: ${hinge.size} against ${pullUp.size}")
        val back = index.search("lower back", Filters(muscles = setOf(Muscle.Back)))
        assertTrue(back.size <= lowerBack.size, "Back widened lower back: ${back.size} against ${lowerBack.size}")
    }

    @Test
    fun filtersCombineAndStillOnlyRemove() {
        queries.forEach { query ->
            val open = index.search(query).map { it.slug }.toSet()
            val two = index.search(
                query,
                Filters(patterns = setOf(Pattern.Pull), muscles = setOf(Muscle.Back))
            )
            assertTrue(two.size <= open.size, "\"$query\" widened with two filters")
            assertTrue(two.all { it.slug in open }, "\"$query\" with two filters returned new rows")
        }
    }

    private fun describe(filters: Filters): String = when {
        filters.category != null -> filters.category!!.label
        filters.equipment.isNotEmpty() -> filters.equipment.joinToString()
        filters.patterns.isNotEmpty() -> filters.patterns.joinToString { it.name }
        filters.muscles.isNotEmpty() -> filters.muscles.joinToString { it.label }
        else -> "none"
    }
}
