package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A record's MET and pattern belong to the movement the record shows.
 *
 * The builder joins Free Exercise DB to MoveKit by name and by MoveKit's aliases. Two names
 * collide with a different movement, and nothing on either side of the join said so:
 *
 * - MoveKit's "Air Bike" is an alias for the Assault Bike (machine, quadriceps, cardio), so
 *   Free Exercise DB's Air Bike - an abdominal crunch on the floor - shipped with 8.0 METs and
 *   the Cardio pattern.
 * - MoveKit's "Butterfly" is an alias for the butterfly swim, so the machine chest fly of the
 *   same name shipped with 7.0 METs and the Cardio pattern.
 *
 * The app prints the MET as measured ("MET from the exercise index") and multiplies it into the
 * session's kcal, and it reads the pattern to decide whether a record is conditioning. Both
 * records are pinned here because both are data: the fix is the generator refusing the two
 * joins, and this is the check that would have seen it.
 */
class LibraryMovementJoinTest {

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val index = LibraryIndex(library)

    @Test
    fun `a movement is not billed at another movement's MET`() {
        val butterfly = index.bySlug("butterfly")
        assertTrue(butterfly != null, "Butterfly is gone from the library")
        assertTrue(
            butterfly.patterns.none { it == Pattern.Cardio },
            "Butterfly is a machine chest fly and is shipped as ${butterfly.patterns}"
        )
        assertTrue(
            butterfly.met <= 4.0,
            "Butterfly is a machine chest fly and is billed at MET ${butterfly.met} (${butterfly.metSource})"
        )

        val airBike = index.bySlug("air-bike")
        assertTrue(airBike != null, "Air Bike is gone from the library")
        assertTrue(
            airBike.patterns.none { it == Pattern.Cardio },
            "Air Bike is an abdominal movement and is shipped as ${airBike.patterns}"
        )
        assertTrue(
            airBike.met <= 5.0,
            "Air Bike is an abdominal movement and is billed at MET ${airBike.met} (${airBike.metSource})"
        )
    }
}
