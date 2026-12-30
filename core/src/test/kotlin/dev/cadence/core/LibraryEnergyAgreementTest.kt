package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The energy a record claims is the energy of the movement the record shows.
 *
 * A MET is not decoration: the exercise screen prints it as a measured value ("MET from the
 * exercise index"), and [Energy.kcal] multiplies it into the session total. So a MET from the
 * wrong movement is a wrong number on two screens, and it is the kind of wrong nothing checked:
 * the existing library tests hold the vocabulary, the counts and the art, and none of them asks
 * whether the number belongs to the movement beside it.
 *
 * One way it went wrong in the shipped data: Walking, Treadmill carried the running default,
 * 8.3, because the builder's cardio rule tested "treadmill" before "walk". The indoor walk was
 * billed at 2.2x the walking rate while Walking, Outdoor beside it was billed at 3.8.
 */
class LibraryEnergyAgreementTest {

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    @Test
    fun `a walking movement is not billed at a running intensity`() {
        val walking = library.filter { exercise ->
            val name = exercise.name.lowercase()
            exercise.category == Category.Cardio &&
                name.contains("walk") &&
                listOf("run", "jog", "sprint").none { name.contains(it) }
        }
        assertTrue(walking.size >= 2, "expected walking movements in the library, got ${walking.size}")
        val over = walking.filter { it.met > 4.5 }
        assertTrue(
            over.isEmpty(),
            "a walk billed as a run: " + over.joinToString {
                "${it.name} carries MET ${it.met} (${it.metSource})"
            }
        )
    }

}
