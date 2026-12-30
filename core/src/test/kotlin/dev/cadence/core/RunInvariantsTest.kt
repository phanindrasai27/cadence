package dev.cadence.core

import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The runner's invariants over random sessions and over the cases that are easy to get
 * quietly wrong.
 *
 * The number this protects is the week's volume: it is what the progress maths and the
 * plan adaptation both read, so a session that reports more or fewer sets than the person
 * actually did is a wrong number at the centre of the product.
 *
 * The random sweep is the wide instrument: 400 sessions with random plans, random
 * behaviour and random weights. The focused cases below it are the narrow one: each names
 * a rule a person would notice breaking (a skip that still counted, a swap that lost the
 * sets already done, rest offered after the last set). This file absorbed the sweep's
 * RunPropertyTest, which covered the same runner; one home for one runner.
 */
class RunInvariantsTest {

    private val catalog: List<Exercise> by lazy { Catalog.bundled() }

    private val today = LocalDate.of(2026, 12, 23)

    private fun exercise(timed: Boolean = false, unilateral: Boolean = false): Exercise =
        catalog.first { it.timed == timed && it.unilateral == unilateral && it.met > 0 }

    private fun block(
        sets: Int = 3,
        reps: Int = 10,
        rest: Int = 60,
        seconds: Int = 0,
        unilateral: Boolean = false
    ): PlannedBlock = PlannedBlock(
        exercise = exercise(timed = seconds > 0, unilateral = unilateral),
        sets = sets,
        reps = reps,
        restSeconds = rest,
        seconds = seconds,
        role = "Main"
    )

    private fun session(vararg blocks: PlannedBlock): Session = Session(
        day = today,
        blocks = blocks.toList(),
        workSeconds = blocks.sumOf { it.workSeconds },
        clockSeconds = blocks.sumOf { it.clockSeconds },
        kcal = 0.0
    )

    private fun run(vararg blocks: PlannedBlock) = SessionRun(session(*blocks))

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

    @Test
    fun `finishing every set logs the work that was prescribed`() {
        val blocks = arrayOf(block(), block(sets = 2, reps = 12), block(seconds = 30))
        val run = run(*blocks)
        var guard = 0
        while (!run.finished && guard++ < 200) run.completeSet()

        val log = run.log(72.0)
        assertTrue(run.finished, "the run never finished")
        assertTrue(run.doneSets == run.totalSets, "done ${run.doneSets} of ${run.totalSets} sets")
        assertTrue(log.blocks.size == blocks.size, "logged ${log.blocks.size} blocks for ${blocks.size}")
        log.blocks.zip(blocks).forEach { (logged, planned) ->
            assertTrue(!logged.skipped, "${logged.name} was logged as skipped after every set was done")
            assertTrue(
                logged.completedSets == planned.sets,
                "${logged.name}: logged ${logged.completedSets} sets of ${planned.sets}"
            )
            assertTrue(logged.workSeconds > 0, "${logged.name}: finished with no work recorded")
            assertTrue(logged.kcal > 0, "${logged.name}: finished with no energy recorded")
        }
        assertTrue(log.sets == run.totalSets, "the log credits ${log.sets} sets, the run did ${run.totalSets}")
    }

    @Test
    fun `a skipped exercise earns no volume and no energy`() {
        val run = run(block(), block(sets = 4))
        run.skipExercise() // the first block, untouched
        val log = run.log(72.0)
        val first = log.blocks.first()
        assertTrue(first.skipped, "the skipped block is not marked skipped")
        assertTrue(first.creditedSets == 0, "the skipped block credits ${first.creditedSets} sets")
        assertTrue(first.workSeconds == 0, "the skipped block records ${first.workSeconds} seconds of work")
        assertTrue(first.kcal == 0.0, "the skipped block records ${first.kcal} kcal")
        assertTrue(Balance.credits(first).isEmpty(), "the skipped block still credits muscles")
    }

    @Test
    fun `skipping after some sets keeps the sets that were done`() {
        val run = run(block(sets = 3))
        run.completeSet()
        run.completeSet()
        run.skipExercise()
        val logged = run.log(72.0).blocks.first()
        assertTrue(
            logged.creditedSets == 2,
            "two sets were done before the skip and ${logged.creditedSets} were credited"
        )
    }

    @Test
    fun `quitting mid-session credits only what was done`() {
        val run = run(block(sets = 3), block(sets = 3), block(sets = 3))
        run.completeSet()
        val log = run.log(72.0)
        assertTrue(log.sets == 1, "one set was done and the log credits ${log.sets}")
        assertTrue(
            log.blocks.drop(1).all { it.creditedSets == 0 },
            "an exercise that was never reached was credited"
        )
    }

    @Test
    fun `rest is offered between sets and never after the last one`() {
        val run = run(block(sets = 3, rest = 45))
        run.completeSet()
        assertTrue(run.restAfterSet() == 45, "no rest after the first set of three")
        run.completeSet()
        assertTrue(run.restAfterSet() == 45, "no rest after the second set of three")
        run.completeSet()
        assertTrue(run.restAfterSet() == 0, "rest was offered after the last set")
        assertTrue(run.restAfterSet() == 0, "rest was offered once the session had finished")
    }

    @Test
    fun `a swap keeps the prescription and never loses sets already done`() {
        val run = run(block(sets = 3, reps = 8, rest = 90))
        run.completeSet()
        run.completeSet()
        val replacement = catalog.first { it.slug != run.current!!.block.exercise.slug && !it.timed }
        run.swap(replacement)

        assertTrue(run.current!!.block.sets == 3, "the swap changed the number of sets")
        assertTrue(run.current!!.block.reps == 8, "the swap changed the reps")
        assertTrue(run.current!!.block.restSeconds == 90, "the swap changed the rest")
        assertTrue(run.current!!.block.exercise.slug == replacement.slug, "the swap did not take")
        assertTrue(
            run.current!!.completedSets == 2,
            "two sets were done before the swap and the new block shows ${run.current!!.completedSets}"
        )
        assertTrue(run.doneSets == 2, "the swap changed the sets done from 2 to ${run.doneSets}")
    }

    @Test
    fun `logging twice reports the same session`() {
        val run = run(block(), block())
        run.completeSet()
        val once = run.log(72.0)
        val twice = run.log(72.0)
        assertTrue(once.blocks == twice.blocks, "the log changed between two calls")
    }

    @Test
    fun `a swap keeps the warm-up that was already done`() {
        // A conditioning block is the only one with a warm-up, and the runner walks it before the
        // rounds. Swapping the movement mid-block is about the movement, not about the session's
        // shape: the warm-up happened, so it must not come back.
        val conditioning = PlannedBlock(
            exercise = exercise(timed = true),
            sets = 3,
            reps = 0,
            restSeconds = 30,
            seconds = 60,
            role = Planner.CONDITIONING_ROLE,
            warmupSeconds = 60,
            cooldownSeconds = 60
        )
        val run = run(conditioning)
        assertEquals(SessionRun.Phase.Warmup, run.phase, "the block does not open with its warm-up")
        run.completeSet()
        assertEquals(SessionRun.Phase.Work, run.phase, "the warm-up was not taken")
        val doneBefore = run.doneParts

        run.swap(conditioning.exercise.copy(slug = "brisk-walk", name = "Brisk Walk"))

        assertEquals(
            SessionRun.Phase.Work,
            run.phase,
            "after the swap the card is back on ${run.phase}: a warm-up already done has to be done again"
        )
        assertEquals("brisk-walk", run.current?.block?.exercise?.slug, "the swap did not take")
        assertEquals(doneBefore, run.doneParts, "the swap dropped a part of the session that was already done")
    }

    @Test
    fun `the bar fills when the session is over, even with an exercise skipped`() {
        val run = run(block(sets = 3), block(sets = 3))
        run.skipExercise()
        run.completeSet()
        assertTrue(run.progress < 1f, "the bar is already full a set into the session")
        var guard = 0
        while (!run.finished && guard++ < 50) run.completeSet()

        assertTrue(run.finished, "the session never finished")
        assertEquals(
            1f,
            run.progress,
            "the session is over and the bar reads ${run.progress}, because a skipped block has parts nothing can fill"
        )
    }

    @Test
    fun `an exercise left after its warm-up is not logged as skipped work`() {
        // A conditioning block carries its warm-up as part of the block. Walking the warm-up and
        // then leaving the exercise is not a skip: the minutes happened, the log records them, and
        // the summary tells the person that skipped exercises are logged as skipped. A block the
        // log calls skipped while it holds work and energy is two different stories in one row.
        val conditioning = PlannedBlock(
            exercise = exercise(timed = true),
            sets = 3,
            reps = 0,
            restSeconds = 30,
            seconds = 60,
            role = Planner.CONDITIONING_ROLE,
            warmupSeconds = 60,
            cooldownSeconds = 60
        )
        val run = run(conditioning)
        run.completeSet() // the warm-up
        run.skipExercise()

        val logged = run.log(72.0).blocks.first()
        assertTrue(logged.workSeconds > 0, "the warm-up was walked and the log holds no work for it")
        assertFalse(
            logged.skipped,
            "the log calls it skipped while it carries ${logged.workSeconds}s of work and ${logged.kcal} kcal"
        )
        assertEquals(0, logged.creditedSets, "a block left before its rounds still earns no sets")
    }

    @Test
    fun `the bar fills when the session is over, even with an exercise left part-way`() {
        val run = run(block(sets = 3), block(sets = 3))
        run.completeSet()
        run.completeSet()
        assertTrue(run.progress < 1f, "the bar is already full with a set still to do")
        run.skipExercise() // the third set of the first block is left undone
        var guard = 0
        while (!run.finished && guard++ < 50) run.completeSet()

        assertTrue(run.finished, "the session never finished")
        assertEquals(
            1f,
            run.progress,
            "the session is over and the bar reads ${run.progress}, because the sets he left are counted as pending"
        )
    }

    @Test
    fun `rest is offered before the next exercise, not only between sets`() {
        // The rest between sets is the block's, but the app offers it with the label "Next:
        // <exercise>", which in a session of more than one exercise is the next exercise. The
        // runner returned 0 at every block boundary, so that label could only ever name the
        // exercise the person was already on, and a three-exercise session walked from the last
        // set of one straight into the next.
        val run = run(block(sets = 2, rest = 45), block(sets = 2, rest = 45))
        run.completeSet()
        assertEquals(45, run.restAfterSet(), "no rest after the first set of the first exercise")
        run.completeSet() // the last set of the first exercise
        assertEquals(
            45,
            run.restAfterSet(),
            "another exercise follows the set just finished and no rest was offered"
        )
        run.completeSet()
        run.completeSet()
        assertEquals(0, run.restAfterSet(), "rest was offered after the last set of the session")
    }

    @Test
    fun `nothing in a log is negative`() {
        val run = run(block(), block(seconds = 20))
        run.completeSet()
        run.skipExercise()
        val log = run.log(72.0)
        log.blocks.forEach { b ->
            assertTrue(b.workSeconds >= 0, "${b.name}: negative work")
            assertTrue(b.restSeconds >= 0, "${b.name}: negative rest")
            assertTrue(b.kcal >= 0.0, "${b.name}: negative energy")
            assertTrue(b.completedSets in 0..b.sets, "${b.name}: ${b.completedSets} completed of ${b.sets}")
        }
        assertTrue(run.doneSets <= run.totalSets, "${run.doneSets} sets done of ${run.totalSets}")
        assertTrue(run.progress in 0f..1f, "progress ${run.progress}")
    }
}
