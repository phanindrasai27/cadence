package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A muscle chip narrows the answer; it never widens it.
 *
 * The chip was applied to the pool the words were matched against, so it made a different query
 * rather than a smaller one: "lower back" with the Back chip emptied the every-word set, the search
 * fell to its single-word fallback, and "back" matched inside "backstroke" - 8 rows became 39, led
 * by backstroke-swim and band-assisted-pull-up. "pull-up" with the Glutes chip gave step-ups and
 * Turkish get-ups where no chip gives strict pull-ups.
 *
 * Two test classes missed it because neither pairs a query with a muscle: LibraryMuscleTest only
 * asks `byMuscle`, and the ranking test passes no muscles. So the property here is the one that
 * cannot be argued with, over a real grid of queries and every muscle, and the named cases are the
 * ones the review measured.
 */
class LibraryMuscleSearchTest {

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }
    private val index = LibraryIndex(library)

    private val queries = listOf(
        "lower back", "pull-up", "chest", "core", "back", "row", "squat", "glutes",
        "press", "curl", "calf", "tibialis", "run", "stretch", "band", "abs", ""
    )

    @Test
    fun aChipNeverReturnsMoreRowsThanTheSameQueryWithoutIt() {
        val failures = mutableListOf<String>()
        queries.forEach { query ->
            val open = index.search(query).map { it.slug }
            Muscle.entries.forEach { muscle ->
                val chip = index.search(query, muscles = setOf(muscle)).map { it.slug }
                if (chip.size > open.size) {
                    failures += "\"$query\" + ${muscle.label}: ${chip.size} rows with the chip, " +
                        "${open.size} without it"
                }
            }
        }
        assertTrue(failures.isEmpty(), "a chip widened the answer:\n" + failures.joinToString("\n"))
    }

    @Test
    fun everythingAChipReturnsIsAlsoWhatTheQueryReturns() {
        queries.forEach { query ->
            val open = index.search(query).map { it.slug }.toSet()
            Muscle.entries.forEach { muscle ->
                val chip = index.search(query, muscles = setOf(muscle)).map { it.slug }
                val extra = chip.filterNot { it in open }
                assertTrue(
                    extra.isEmpty(),
                    "\"$query\" + ${muscle.label} returned rows the query alone does not: $extra"
                )
            }
        }
    }

    @Test
    fun theCaseTheReviewMeasuredStaysNarrow() {
        // 8 rows without a chip, and the chip may only take rows away.
        val open = index.search("lower back")
        val back = index.search("lower back", muscles = setOf(Muscle.Back))
        assertTrue(back.size <= open.size, "the Back chip returned ${back.size} rows against ${open.size}")
        val swims = back.filter { it.name.contains("swim", ignoreCase = true) }
        assertEquals(
            emptyList(),
            swims.map { it.name },
            "a swimming exercise answered a lower-back query with the Back chip on"
        )

        val pullOpen = index.search("pull-up")
        val pullGlutes = index.search("pull-up", muscles = setOf(Muscle.Glutes))
        assertTrue(
            pullGlutes.size <= pullOpen.size,
            "the Glutes chip returned ${pullGlutes.size} rows against ${pullOpen.size}"
        )
    }

    @Test
    fun twoChipsAreTheUnionOfTheirRowsAndStillASubset() {
        val open = index.search("row").map { it.slug }.toSet()
        val two = index.search("row", muscles = setOf(Muscle.Back, Muscle.Biceps))
        assertTrue(two.all { it.slug in open }, "two chips returned rows the query alone does not")
        val back = index.search("row", muscles = setOf(Muscle.Back)).map { it.slug }.toSet()
        val biceps = index.search("row", muscles = setOf(Muscle.Biceps)).map { it.slug }.toSet()
        assertEquals(
            (back + biceps).size,
            two.size,
            "two chips are not the union of their two answers"
        )
    }
}
