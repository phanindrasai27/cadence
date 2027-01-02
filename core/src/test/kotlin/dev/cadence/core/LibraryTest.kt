package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Checks the library that actually ships, not a fixture.
 *
 * If the library is not in the tree these fail loudly rather than passing
 * quietly: the app's whole exercise surface is that file.
 */
class LibraryTest {

    private val root = File("../library")
    private val records = Catalog.parse(File(root, "library.json").readText())

    private val holdWords = listOf("hold", "plank", "carry", "walk", "isometric", "pinch", "squeeze", "hang", "stretch")

    @Test
    fun `the shipped library parses into exercises`() {
        assertTrue(records.size >= 800, "expected the full library, got ${records.size}")
        assertEquals(records.size, records.map { it.slug }.distinct().size, "ids must be unique")
        assertTrue(records.all { it.name.isNotBlank() })
        assertTrue(records.all { it.primary.isNotEmpty() }, "an exercise with no primary muscle")
        assertTrue(records.all { it.met > 0.0 }, "an exercise with no MET")
    }

    @Test
    fun `every category the app shows is covered`() {
        val categories = records.groupingBy { it.category }.eachCount()
        assertTrue((categories[Category.Strength] ?: 0) > 100, "thin strength coverage")
        assertTrue((categories[Category.Calisthenics] ?: 0) > 50, "thin calisthenics coverage")
        assertTrue((categories[Category.Cardio] ?: 0) > 10, "thin cardio coverage")
        assertTrue((categories[Category.Mobility] ?: 0) > 50, "thin mobility coverage")
    }

    @Test
    fun `every record has two frames and both files are on disk`() {
        val missing = records.filter { exercise ->
            exercise.images.size != 2 || exercise.images.any { !File(root, it).isFile }
        }
        assertTrue(missing.isEmpty(), "missing art for ${missing.take(5).map { it.slug }}")
    }

    @Test
    fun `equipment is the twelve strings and nothing else`() {
        val allowed = Equipment.all.toSet()
        val stray = records.flatMap { it.equipment }.distinct().filter { it !in allowed }
        assertTrue(stray.isEmpty(), "unmapped equipment: $stray")
    }

    @Test
    fun `energy says where it came from`() {
        val measured = records.count { it.metSource == MetSource.Movekit }
        val estimated = records.count { it.metSource == MetSource.Default }
        assertEquals(records.size, measured + estimated)
        assertTrue(measured > 200, "expected MoveKit METs on a large minority, got $measured")
        assertTrue(estimated > 400, "expected documented defaults on the rest, got $estimated")
        // The flag the UI uses to label a number as an estimate.
        assertTrue(records.first { it.metSource == MetSource.Default }.energyEstimated)
        assertTrue(!records.first { it.metSource == MetSource.Movekit }.energyEstimated)
    }

    @Test
    fun `timed is only for work that is actually timed`() {
        val timedStrength = records.filter {
            it.timed && it.category != Category.Cardio && it.category != Category.Mobility
        }
        assertTrue(timedStrength.size <= 20, "${timedStrength.size} strength records are timed")
        val unexplained = timedStrength.filter { exercise ->
            holdWords.none { word -> exercise.name.lowercase().contains(word) }
        }
        assertTrue(
            unexplained.isEmpty(),
            "timed strength movements with no hold in the name: ${unexplained.map { it.slug }}"
        )
    }

    @Test
    fun `the muscle vocabulary maps cleanly`() {
        val muscles = records.flatMap { it.primary + it.secondary }.toSet()
        // Every value in the model is used by the library, and the library names nothing the model
        // does not have. Tibialis used to be the one value with nothing behind it: the two records
        // that named it are tagged Calves in the source dataset, so the value is gone rather than
        // offered as a muscle that answers with nothing (#225).
        assertEquals(Muscle.entries.toSet(), muscles, "the library's muscles and the model's values are not the same set")
        assertTrue(Muscle.Back in muscles)
        val back = records.count { Muscle.Back in it.primary }
        assertTrue(back > 40, "expected lats and middle back to land on Back, got $back")
    }

    @Test
    fun `art credit follows the art source`() {
        val drawn = records.filter { it.artSource != ArtSource.Setlist }
        val ours = records.filter { it.artSource == ArtSource.Setlist }
        assertEquals(records.size, drawn.size + ours.size)
        assertTrue(drawn.all { it.artCredit != null }, "a drawing with no credit line")
        assertTrue(ours.all { it.artCredit == null })
        assertTrue(
            records.any { it.artSource == ArtSource.EverkineticSimilar },
            "no drawing of a similar movement is marked as one, so the third value is unused"
        )
    }

    @Test
    fun `every exercise can be found by a name search`() {
        val index = LibraryIndex(records)
        assertEquals(1, index.search("push up").count { it.slug == "pushups" || it.name.equals("Pushups", true) } .coerceAtMost(1))
        assertTrue(index.search("bench press").isNotEmpty())
        assertTrue(index.search("zzzz").isEmpty())
        assertTrue(index.search("").size == records.size, "an empty search should not filter")
    }
}
