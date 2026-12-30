package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The muscle-first way into the library: every muscle a person can tap has something behind it,
 * and the list puts what drives the muscle above what only helps.
 *
 * The failure this guards is a picker where tapping "Tibialis" or "Neck" shows an empty list: the
 * data carries seventeen muscles and the library only has exercises for some of them, so a screen
 * that lists all seventeen and filters on them would show nothing for the rest. A muscle that
 * answers with nothing reads as "nothing trains this", which is the app telling a person something
 * false about their own training.
 */
class LibraryMuscleTest {

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }
    private val index = LibraryIndex(library)

    @Test
    fun everyMuscleThePickerOffersHasExercisesBehindIt() {
        val empty = index.musclesInUse().filter { index.byMuscle(it).isEmpty() }
        assertTrue(
            empty.isEmpty(),
            "these muscles are offered and have no exercises: ${empty.map { it.label }}"
        )
    }

    @Test
    fun thePickerIsBuiltFromTheDataAndNotFromTheEnum() {
        // Tibialis is the one enum value the shipped library never uses: its two exercises,
        // "Anterior Tibialis-SMR" and "Posterior Tibialis Stretch", are tagged Calves. So the
        // picker must not offer it, and this test fails the moment someone builds the row from
        // Muscle.entries instead of from the counts.
        assertTrue(
            Muscle.Tibialis !in index.musclesInUse(),
            "Tibialis has no exercises in the shipped library, so offering it would show an empty list"
        )
        // Sixteen values in the enum, fifteen in the shipped data: Tibialis is the only one with
        // nothing behind it. A floor of fifteen means a second muscle losing its exercises is a
        // red test, while Tibialis staying empty is the recorded state.
        assertTrue(
            index.musclesInUse().size >= 15,
            "the picker dropped to ${index.musclesInUse().size} muscles: the library lost data for one"
        )
    }

    @Test
    fun aMuscleReturnsExactlyTheExercisesThatListIt() {
        Muscle.entries.forEach { muscle ->
            val expected = library
                .filter { muscle in it.primary || muscle in it.secondary }
                .map { it.name }
                .sorted()
            val actual = index.byMuscle(muscle).map { it.name }.sorted()
            assertEquals(expected, actual, "byMuscle(${muscle.label}) is not the library's own answer")
        }
    }

    @Test
    fun whatDrivesTheMuscleComesBeforeWhatHelps() {
        Muscle.entries.forEach { muscle ->
            val ordered = index.byMuscle(muscle)
            val lastPrimary = ordered.indexOfLast { muscle in it.primary }
            val firstSecondary = ordered.indexOfFirst { muscle !in it.primary }
            if (lastPrimary >= 0 && firstSecondary >= 0) {
                assertTrue(
                    lastPrimary < firstSecondary,
                    "${muscle.label}: a secondary hit outranks a primary one at position $firstSecondary"
                )
            }
        }
    }

    @Test
    fun theCountsAreTheListsThePickerWouldShow() {
        val counts = index.muscleCounts()
        assertEquals(Muscle.entries.toSet(), counts.keys)
        Muscle.entries.forEach { muscle ->
            assertEquals(index.byMuscle(muscle).size, counts.getValue(muscle), "${muscle.label} count")
        }
    }
}
