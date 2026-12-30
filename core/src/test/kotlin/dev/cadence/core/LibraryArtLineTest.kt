package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The sentence the exercise screen prints under the two frames.
 *
 * This is the half of the art check that cannot compile on the tree before the fix, because it
 * pins a property the fix adds ([Exercise.artLine]) and a value it adds
 * ([ArtSource.EverkineticSimilar]). The other half, in `LibraryArtHonestyTest`, is a data check
 * that compiles and fails against the unmodified tree.
 */
class LibraryArtLineTest {

    private val records: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    @Test
    fun `the line under the frames says which of the three the picture is`() {
        val similar = records.firstOrNull { it.artSource == ArtSource.EverkineticSimilar }
        assertTrue(similar != null, "no drawing of a similar movement is marked as one")
        assertTrue(
            similar.artLine.contains("not this exact movement") && similar.artLine.contains("CC BY-SA"),
            "a drawing of a similar movement says '${similar.artLine}'"
        )

        val exact = records.firstOrNull { it.artSource == ArtSource.Everkinetic }
        assertTrue(exact != null, "no drawing of a movement's own self is marked as one")
        assertTrue(
            !exact.artLine.contains("not this exact movement") && exact.artLine.contains("CC BY-SA"),
            "a drawing of the movement itself says '${exact.artLine}'"
        )

        val pictogram = records.firstOrNull { it.artSource == ArtSource.Setlist && it.images.isNotEmpty() }
        assertTrue(pictogram != null, "no pictogram in the library")
        assertTrue(
            pictogram.artLine.contains("pictogram"),
            "a pictogram says '${pictogram.artLine}'"
        )

        // The one that made the case: an incline press drawn from a decline press plate.
        val incline = records.firstOrNull { it.slug == "incline-cable-chest-press" }
        assertTrue(incline != null, "Incline Cable Chest Press is gone from the library")
        assertTrue(
            incline.artLine.contains("not this exact movement"),
            "Incline Cable Chest Press shows a drawing of a decline press and says '${incline.artLine}'"
        )
    }
}
