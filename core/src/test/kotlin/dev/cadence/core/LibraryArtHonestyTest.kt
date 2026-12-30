package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A drawing of a similar movement does not claim to be a drawing of this one.
 *
 * The library ships 166 Everkinetic drawings, and the builder finds them by name: 124 are the
 * movement's own drawing and 42 are a close name match, so the picture on the screen is of a
 * movement that resembles this one rather than of this one - the worst is
 * Incline Cable Chest Press, which is drawn from the plate titled "Decline Chest Press". Both
 * kinds shipped as `everkinetic`, and the exercise screen printed the credit line for a drawing
 * of the exact movement over the top of it, so the page said the right thing about the wrong
 * picture.
 *
 * The builder already records which is which, in `library/tools/art-map.json` (`kind`: `exact`
 * or `fuzzy`), and nothing read it. This test reads it and holds the shipped `artSource` to it.
 */
class LibraryArtHonestyTest {

    private val root = File("..")
    private val records = Catalog.parse(File(root, "library/library.json").readText())

    /** Art id (the number in `ek-0226-0.webp`) to the kind of match that produced it. */
    private val kindByArtId: Map<String, String> = run {
        val map = Json.parseToJsonElement(File(root, "library/tools/art-map.json").readText()).jsonObject
        map.entries.mapNotNull { (_, value) ->
            val entry = value.jsonObject
            val num = entry["num"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val kind = entry["kind"]?.jsonPrimitive?.content ?: return@mapNotNull null
            num to kind
        }.toMap()
    }

    /** The art id a record's frames point at, when they point at an Everkinetic drawing. */
    private fun artIdOf(exercise: Exercise): String? {
        val file = exercise.images.firstOrNull() ?: return null
        if (!file.substringAfterLast('/').startsWith("ek-")) return null
        return file.substringAfterLast('/').removePrefix("ek-").substringBefore('-')
    }

    @Test
    fun `the shipped art source is the kind of match the map records`() {
        val wrong = records.mapNotNull { exercise ->
            val kind = artIdOf(exercise)?.let { kindByArtId[it] } ?: return@mapNotNull null
            val expected = if (kind == "exact") ArtSource.Everkinetic else ArtSource.EverkineticSimilar
            if (exercise.artSource == expected) null
            else "${exercise.slug} (${exercise.name}): the map says '$kind', shipped as ${exercise.artSource}"
        }
        assertTrue(
            wrong.isEmpty(),
            "${wrong.size} drawings are not what the record says they are: " +
                wrong.take(6).joinToString("; ")
        )
    }

    @Test
    fun `every Everkinetic drawing carries its credit, exact or similar`() {
        val drawn = records.filter { it.artSource != ArtSource.Setlist }
        assertTrue(drawn.isNotEmpty(), "no Everkinetic drawings in the library")
        assertTrue(
            drawn.all { it.artCredit != null },
            "a CC BY-SA drawing with no credit line: " +
                drawn.filter { it.artCredit == null }.take(5).map { it.slug }
        )
    }

    @Test
    fun `the line under the frames says which of the three the picture is`() {
        val similar = records.firstOrNull { it.artSource == ArtSource.EverkineticSimilar }
        assertTrue(similar != null, "no drawing of a similar movement is marked as one")
        assertTrue(
            similar.artLine.contains("matched by name") && similar.artLine.contains("CC BY-SA"),
            "a drawing of a similar movement says '${similar.artLine}'"
        )

        val exact = records.firstOrNull { it.artSource == ArtSource.Everkinetic }
        assertTrue(exact != null, "no drawing of a movement's own self is marked as one")
        assertTrue(
            !exact.artLine.contains("matched by name") && exact.artLine.contains("CC BY-SA"),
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
            incline.artLine.contains("matched by name"),
            "Incline Cable Chest Press shows a drawing of a decline press and says '${incline.artLine}'"
        )
    }
}
