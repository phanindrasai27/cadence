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
        val compared = records.count { kindBySlug.containsKey(it.slug) }
        assertTrue(
            compared >= 160,
            "only $compared of ${records.size} records were compared, so a pass over this check " +
                "would mean the join found nothing rather than that the data is right"
        )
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

    /**
     * One drawing, one claim.
     *
     * The per-record answer above is derived from the two names, so it cannot see this: a plate
     * whose title names no kit ("Bench Press", "Bent Arm Pullover", "Walking Lunges") passes the
     * one-sided-kit rule for every variant that uses it, and four records then each say "a drawing
     * of this movement" over one drawing that can only be one of them. When the records claiming a
     * plate disagree about kit or posture, at most one of them can be exact.
     *
     * The kit and posture words are read here, not imported: the point of the case is to be a
     * second opinion on the shipped data rather than a call into the function that produced it.
     * Two records that name the same movement under different spellings (Pushups and Pushups
     * (Close and Wide Hand Positions)) carry the same kit and posture and are allowed to share.
     */
    @Test
    fun `a plate claimed by records that disagree is exact for at most one of them`() {
        val plates = Json.parseToJsonElement(File(root, "library/tools/art-map.json").readText()).jsonObject
        val lock = Json.parseToJsonElement(File(root, "library/id-lock.json").readText()).jsonObject
        val titleBySlug = lock.entries.mapNotNull { (sourceId, shipped) ->
            val title = plates[sourceId]?.jsonObject?.get("title")?.jsonPrimitive?.content
                ?: return@mapNotNull null
            shipped.jsonPrimitive.content to title
        }.toMap()
        val bySlug = records.associateBy { it.slug }

        fun signature(name: String, category: String): Triple<Set<String>, Set<String>, String> {
            val words = name.lowercase().split(" ", "-", "/", "(", ")").filter { it.isNotBlank() }.toSet()
            val kit = mapOf(
                "barbell" to "barbell", "barbells" to "barbell", "dumbbell" to "dumbbell",
                "dumbbells" to "dumbbell", "db" to "dumbbell", "cable" to "cable",
                "cables" to "cable", "pulley" to "cable", "machine" to "machine",
                "band" to "band", "bands" to "band", "kettlebell" to "kettlebell",
                "kettlebells" to "kettlebell", "smith" to "smith", "ez" to "ez",
                "ball" to "ball", "bodyweight" to "bodyweight", "rope" to "rope",
                "plate" to "plate", "sled" to "sled"
            ).filterKeys { it in words }.values.toSet()
            val posture = setOf("seated", "standing", "lying", "prone", "supine", "kneeling", "half")
                .filter { it in words }.toSet()
            return Triple(kit, posture, category)
        }

        val overclaimed = titleBySlug.entries
            .groupBy({ it.value }, { bySlug[it.key] })
            .filterValues { claimants -> claimants.size > 1 }
            .mapValues { (_, claimants) ->
                val exact = claimants.filterNotNull().filter { it.artSource.name == "Everkinetic" }
                // Several records that name the same movement in different words are one claim,
                // not several: the case is records that disagree, not records that share.
                if (exact.groupBy { signature(it.name, it.category.name) }.size > 1) exact else emptyList()
            }
            .filterValues { clashing -> clashing.isNotEmpty() }

        assertTrue(
            overclaimed.isEmpty(),
            overclaimed.entries.joinToString("; ") { (title, clashing) ->
                "\"$title\" is claimed as this movement's own drawing by variants of it: " +
                    clashing.joinToString(", ") { it.name }
            }
        )
    }
}
