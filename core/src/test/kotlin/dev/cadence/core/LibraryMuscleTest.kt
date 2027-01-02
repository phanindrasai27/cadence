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
 * data carries sixteen muscles and the library only has exercises for some of them, so a screen
 * that lists all sixteen and filters on them would show nothing for the rest. A muscle that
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
        // Whatever the library records as unused is what the picker must not offer, so this fails
        // the moment someone builds the row from Muscle.entries instead of from the counts. The
        // named fact lives in the declaration rather than here: if the tibialis records are ever
        // relabelled, the fix is one line in unusedMuscles and no test edit.
        LibraryIndex.unusedMuscles.keys.forEach { muscle ->
            assertTrue(
                muscle !in index.musclesInUse(),
                "${muscle.label} is recorded as unused, so offering it would show an empty list"
            )
        }
        // The picker's size is the enum less whatever the library records as unused, so there is
        // no hand-kept floor to keep in step with the data. A second muscle losing its exercises is
        // still red, in everyMuscleIsEitherTrainedOrListedUnusedWithAReason, and it names the
        // muscle rather than a count.
        assertEquals(
            Muscle.entries.size - LibraryIndex.unusedMuscles.size,
            index.musclesInUse().size,
            "the picker offers ${index.musclesInUse().size} muscles, which is not the enum less the ones recorded as unused"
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
    fun everyMuscleIsEitherTrainedOrListedUnusedWithAReason() {
        // The check #225 asks for: a muscle value with nothing behind it has to be a written
        // statement rather than a fact somebody noticed. Both directions matter. Untrained and
        // unlisted is a value the app cannot reach and nobody has accounted for; listed and
        // trained is a reason that has outlived its data, which is what this says the moment the
        // tibialis records are relabelled.
        val counts = index.muscleCounts()
        val untrained = Muscle.entries.filter { (counts[it] ?: 0) == 0 }.toSet()
        assertEquals(
            untrained,
            LibraryIndex.unusedMuscles.keys,
            "the muscles with no exercises behind them are not the muscles recorded as unused"
        )
        val unexplained = LibraryIndex.unusedMuscles.filterValues { it.isBlank() }.keys
        assertTrue(
            unexplained.isEmpty(),
            "these muscles are recorded as unused with no reason: ${unexplained.map { it.name }}"
        )
    }

    @Test
    fun theTibialisRecordsSayWhyTheyAreFiledUnderCalves() {
        // The source dataset names a muscle the app does not model. The records keep the source's
        // Calves tag and carry the discrepancy in a note, so a reader meets it rather than a merge
        // that looks like agreement (#225).
        val tibialis = library.filter { it.name.contains("Tibialis", ignoreCase = true) }
        assertEquals(2, tibialis.size, "the library no longer holds the two tibialis records this note is about")
        tibialis.forEach { exercise ->
            assertEquals(
                listOf(Muscle.Calves),
                exercise.primary,
                "${exercise.name} no longer claims Calves, so its note is about the wrong thing"
            )
            assertTrue(
                exercise.note.contains("tibialis", ignoreCase = true),
                "${exercise.name} carries no note about the muscle the source dataset names, so the discrepancy is silent"
            )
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
