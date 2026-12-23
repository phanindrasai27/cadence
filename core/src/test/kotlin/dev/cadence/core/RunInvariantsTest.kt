package dev.cadence.core

import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The runner's invariants over random sessions and random behaviour.
 *
 * The number this protects is the week's volume: it is what the progress maths and the
 * plan adaptation both read, so a session that reports more or fewer sets than the person
 * actually did is a wrong number at the centre of the product.
 */
class RunInvariantsTest {

    private val catalog: List<Exercise> by lazy { Catalog.bundled() }

    @Test
    fun `what the log records is what he actually did`() {
        val random = Random(20261224)
        var swaps = 0
        var skips = 0
        var completed = 0
        repeat(400) { index ->
            val profile = Profile(
                weightKg = 50.0 + random.nextInt(60),
                minutes = listOf(10, 15, 20, 30, 45)[random.nextInt(5)],
                maxDifficulty = Difficulty.entries[random.nextInt(3)],
                equipment = setOf("Bodyweight")
            )
            val session = Planner.plan(catalog, profile, LocalDate.of(2026, 12, 23))
            val run = SessionRun(session)
            var done = 0
            var guard = 0
            while (!run.finished && guard < 500) {
                guard++
                // Count the difference every time, whatever happened: an earlier version
                // counted in some branches only, which is the instrument reporting fewer
                // sets than the log held and looking like an engine defect.
                val before = run.doneSets
                when (random.nextInt(10)) {
                    6 -> {
                        if (run.current != null) { run.swap(catalog[random.nextInt(catalog.size)]); swaps++ }
                    }
                    7 -> {
                        if (run.current != null) { run.skipExercise(); skips++ }
                    }
                    else -> run.completeSet()
                }
                done += run.doneSets - before
            }
            completed += done
            val logged = run.log(profile.weightKg)
            val label = "run $index (${profile.minutes} min, ${profile.maxDifficulty})"

            assertEquals(
                done,
                logged.sets,
                "$label: he completed $done sets and the log holds ${logged.sets}"
            )
            assertTrue(logged.workSeconds >= 0, "$label: negative work seconds")
            assertTrue(logged.kcal >= 0.0, "$label: negative energy")
            assertTrue(
                logged.blocks.all { it.creditedSets in 0..it.sets },
                "$label: a block credits more sets than it prescribed: " +
                    logged.blocks.joinToString { "${it.slug}=${it.creditedSets}/${it.sets}" }
            )
            assertTrue(
                logged.blocks.all { it.name.isNotBlank() && it.slug.isNotBlank() },
                "$label: a logged block has no name"
            )
            // The log survives storage, which is where a number usually stops being true.
            val roundTrip = SessionLog.decode(SessionLog.encode(listOf(logged))).single()
            assertEquals(logged.sets, roundTrip.sets, "$label: the set count changed through storage")
            assertEquals(logged.workSeconds, roundTrip.workSeconds, "$label: work seconds changed through storage")
        }
        println("run invariants: 400 random sessions, $completed sets completed, $swaps swaps, $skips skips")
        assertTrue(swaps > 0 && skips > 0, "the sweep never exercised a swap ($swaps) or a skip ($skips)")
    }
}
