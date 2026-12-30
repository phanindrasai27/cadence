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
 * The library ships 166 Everkinetic drawings, and the builder matches them to records by name and
 * then asks whether the two names are the same movement: 156 are, and 10 are not, so the picture
 * on the screen is of a movement that resembles this one - the worst is Incline Cable Chest Press,
 * which is drawn from the plate titled "Decline Chest Press". Both kinds shipped as `everkinetic`,
 * and the exercise screen printed the credit line for a drawing of the exact movement over the top
 * of it, so the page said the right thing about the wrong picture.
 *
 * The builder records the answer in `library/tools/art-map.json` (`kind`: `exact` or `similar`),
 * and nothing read it. This test reads it and holds the shipped `artSource` to it.
 */
class LibraryArtHonestyTest {

    private val root = File("..")
    private val records = Catalog.parse(File(root, "library/library.json").readText())

    /**
     * Free Exercise DB's id to the answer the builder recorded: `exact` when the plate's name and
     * the record's are the same movement, `similar` when they are not.
     *
     * The map is keyed by the dataset's id and the shipped record is keyed by its own, so the
     * repo's id lock is what joins them. Two records can share a drawing (the Barbell Squat plate
     * is used for the Bodyweight Squat too), and a lookup by the drawing would give both of them
     * the same answer, which is why the join is by record and not by picture.
     */
    private val kindBySlug: Map<String, String> = run {
        val map = Json.parseToJsonElement(File(root, "library/tools/art-map.json").readText()).jsonObject
        val lock = Json.parseToJsonElement(File(root, "library/id-lock.json").readText()).jsonObject
        lock.entries.mapNotNull { (sourceId, shipped) ->
            val kind = map[sourceId]?.jsonObject?.get("kind")?.jsonPrimitive?.content
                ?: return@mapNotNull null
            shipped.jsonPrimitive.content to kind
        }.toMap()
    }

    @Test
    fun `the shipped art source is the kind of match the map records`() {
        val wrong = records.mapNotNull { exercise ->
            val kind = kindBySlug[exercise.slug] ?: return@mapNotNull null
            // By name rather than by the enum constant: this check has to compile and fail on the
            // tree before the fix, which is the tree where the constant does not exist yet.
            val expected = if (kind == "exact") "Everkinetic" else "EverkineticSimilar"
            if (exercise.artSource.name == expected) null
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
}
