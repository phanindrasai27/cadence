package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A record's source link addresses the record it came from.
 *
 * `Exercise.sourceUrl` built a Free Exercise DB URL out of the *shipped* slug, but that dataset
 * addresses its files by its own id: the record for 3/4 Sit-Up lives at `exercises/3_4_Sit-Up.json`
 * and the library calls it `3-4-sit-up`, so the link 404s for every record whose shipped id was
 * ever renamed, which is nearly all of them. The mapping between the two vocabularies already
 * exists in `library/id-lock.json`; what the shipped data did not carry was the dataset id itself.
 *
 * Nothing in the app reads the link today, which is why nothing caught it. A dead wrong field is
 * the thing someone wires up in three months.
 */
class LibrarySourceLinkTest {

    private val root = File("..")

    private val records: List<Exercise> = run {
        val shipped = File(root, "library/library.json").let {
            if (it.exists()) Catalog.parse(it.readText()) else emptyList()
        }
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    /** The shipped id to the id Free Exercise DB uses for the same record. */
    private val fedbIdBySlug: Map<String, String> = run {
        val lock = Json.parseToJsonElement(File(root, "library/id-lock.json").readText()).jsonObject
        lock.entries.associate { (fedbId, value) -> value.jsonPrimitive.content to fedbId }
    }

    @Test
    fun `every shipped record links to the record it came from`() {
        val missing = records.filter { it.slug in fedbIdBySlug && it.sourceUrl == null }
        assertTrue(
            missing.isEmpty(),
            "${missing.size} records carry no dataset id, so their link cannot address the " +
                "record: " + missing.take(4).map { it.slug }
        )

        val wrong = records.mapNotNull { exercise ->
            val fedbId = fedbIdBySlug[exercise.slug] ?: return@mapNotNull null
            val url = exercise.sourceUrl ?: return@mapNotNull null
            if (url.endsWith("/$fedbId.json")) null
            else "${exercise.slug} links to $url, but the dataset calls it $fedbId"
        }
        assertTrue(
            wrong.isEmpty(),
            "${wrong.size} source links address a file the dataset does not have: " +
                wrong.take(4).joinToString("; ")
        )
    }

    @Test
    fun `a built-in movement has no dataset record to link to`() {
        val builtin = records.firstOrNull { it.slug == "builtin-run" }
        assertTrue(builtin != null, "the built-in movements are not in the library")
        assertTrue(
            builtin.sourceUrl == null,
            "Run is the app's own record from the Compendium, not a Free Exercise DB one, and " +
                "it links to ${builtin.sourceUrl}"
        )
    }
}
