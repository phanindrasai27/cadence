package dev.cadence.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RunTest {

    private val day = LocalDate.of(2026, 12, 21)
    private val catalog = Catalog.bundled()

    private fun exercise(name: String = "Push-Up") = Exercise(
        slug = name.lowercase().replace(" ", "-"),
        name = name,
        primary = listOf(Muscle.Chest),
        secondary = listOf(Muscle.Triceps),
        equipment = listOf(Equipment.Bodyweight),
        patterns = listOf(Pattern.Push),
        difficulty = Difficulty.Beginner,
        met = 5.0,
        mechanic = Mechanic.Compound,
        force = Force.Push,
        unilateral = false
    )

    private fun session(vararg blocks: PlannedBlock) = Session(
        day = day,
        blocks = blocks.toList(),
        workSeconds = blocks.sumOf { it.workSeconds },
        clockSeconds = blocks.sumOf { it.clockSeconds },
        kcal = blocks.sumOf { Energy.kcal(it.exercise.met, 72.0, it.workSeconds, it.clockSeconds - it.workSeconds) }
    )

    @Test
    fun `a session starts on the first set of the first exercise`() {
        val run = SessionRun(session(PlannedBlock(exercise(), 3, 10, 45)))
        assertEquals(0, run.index)
        assertEquals(1, run.setIndex)
        assertFalse(run.finished)
        assertEquals(3, run.totalSets)
    }

    @Test
    fun `finishing every set ends the session`() {
        val run = SessionRun(session(PlannedBlock(exercise(), 2, 10, 45), PlannedBlock(exercise("Squat"), 2, 10, 45)))
        repeat(4) { run.completeSet() }
        assertTrue(run.finished)
        assertEquals(4, run.doneSets)
        assertEquals(1f, run.progress)
    }

    @Test
    fun `a block cut short logs the sets that were done`() {
        val run = SessionRun(session(PlannedBlock(exercise(), 3, 10, 45)))
        run.completeSet()
        run.completeSet()
        run.skipExercise()
        val logged = run.log(72.0)
        assertEquals(1, logged.blocks.size)
        assertEquals(3, logged.blocks.first().sets, "the planned sets are kept for context")
        assertEquals(2, logged.blocks.first().completedSets)
        assertEquals(2, logged.sets)
        assertTrue(logged.workSeconds > 0)
    }

    @Test
    fun `a skipped exercise earns no volume`() {
        val run = SessionRun(session(PlannedBlock(exercise(), 3, 10, 45)))
        run.skipExercise()
        val logged = run.log(72.0)
        assertEquals(0, logged.sets)
        assertEquals(0, logged.workSeconds)
        assertEquals(0.0, logged.kcal)
        assertTrue(Balance.credits(logged.blocks.first()).isEmpty())
    }

    @Test
    fun `a swapped exercise is logged as the one that was actually done`() {
        val run = SessionRun(session(PlannedBlock(exercise("Push-Up"), 2, 10, 45)))
        run.swap(exercise("Diamond Push-Up"))
        repeat(2) { run.completeSet() }
        val logged = run.log(72.0)
        assertEquals("diamond-push-up", logged.blocks.first().slug)
        assertEquals(2, logged.sets)
    }

    @Test
    fun `timed work logs seconds rather than reps`() {
        val plank = exercise("Plank").copy(patterns = listOf(Pattern.Core), timed = true)
        val run = SessionRun(session(PlannedBlock(plank, 3, 0, 30, seconds = 45)))
        repeat(3) { run.completeSet() }
        val logged = run.log(72.0)
        assertEquals(135, logged.blocks.first().workSeconds)
        assertEquals(60, logged.blocks.first().restSeconds, "two rests between three sets")
        assertTrue(logged.kcal > 0)
    }

    @Test
    fun `the rest timer follows the set that just finished`() {
        val run = SessionRun(session(PlannedBlock(exercise(), 2, 10, 60)))
        assertEquals(0, run.restAfterSet(), "nothing has been done yet")
        run.completeSet()
        assertEquals(60, run.restAfterSet())
        run.completeSet()
        assertTrue(run.finished)
        assertEquals(0, run.restAfterSet(), "the last set needs no rest")
    }

    @Test
    fun `a finished run keeps the program it came from`() {
        val planned = session(PlannedBlock(exercise(), 1, 10, 45)).copy(
            programId = "first-pull-up",
            week = 2,
            title = "First Pull-Up · Push and core"
        )
        val run = SessionRun(planned)
        run.completeSet()
        val logged = run.log(72.0)
        assertEquals("first-pull-up", logged.programId)
        assertEquals(2, logged.week)
        assertEquals("First Pull-Up · Push and core", logged.dayLabel)
    }

    @Test
    fun `a real generated session can be trained end to end`() {
        val profile = Profile(weightKg = 72.0, minutes = 20, equipment = setOf(Equipment.Bodyweight))
        val planned = Planner.plan(catalog, profile, day)
        val run = SessionRun(planned)
        while (!run.finished) run.completeSet()
        val logged = run.log(profile.weightKg)
        assertEquals(planned.blocks.size, logged.blocks.size)
        assertEquals(planned.workSeconds, logged.workSeconds)
        assertTrue(logged.sets > 0)
        assertTrue(logged.kcal > 0)
    }
    @Test
    fun `a swap keeps the sets already done in the week's volume`() {
        val session = Planner.plan(Catalog.bundled(), Profile(weightKg = 72.0, minutes = 20), LocalDate.of(2026, 12, 23))
        val run = SessionRun(session)
        val first = run.current ?: error("no first block")
        val planned = first.block.sets
        if (planned < 2) return // a one-set block cannot show the loss
        run.completeSet()
        run.completeSet()
        val doneBefore = run.doneSets
        run.swap(exercise("Diamond Push-Up"))
        assertEquals(
            doneBefore,
            run.doneSets,
            "the swap dropped ${doneBefore - run.doneSets} completed sets from the session"
        )
        val logged = run.log(72.0)
        assertEquals(
            doneBefore,
            logged.blocks.first().creditedSets,
            "the log recorded fewer sets than he did: ${logged.blocks.first().creditedSets} of $doneBefore"
        )
    }

    @Test
    fun `a conditioning block is walked through its warm-up, its rounds and its cool-down`() {
        // Before this the runner walked the rounds only: the warm-up and the cool-down were
        // fields on the block that nothing stepped through, so the two minutes the card
        // promised at each end never appeared in the session he was following.
        val exercise = Catalog.bundled().first()
        val block = PlannedBlock(
            exercise = exercise,
            sets = 3,
            reps = 0,
            restSeconds = 30,
            seconds = 60,
            role = Planner.CONDITIONING_ROLE,
            warmupSeconds = 60,
            cooldownSeconds = 60
        )
        val run = SessionRun(Session(LocalDate.of(2026, 12, 23), listOf(block), 180, 300, 10.0))

        assertEquals(SessionRun.Phase.Warmup, run.phase, "the session opens with the warm-up")
        assertEquals(60, run.phaseSeconds)
        assertEquals(5, run.totalParts, "warm-up, three rounds, cool-down")

        run.completeSet()
        assertEquals(SessionRun.Phase.Work, run.phase, "then the first round")

        run.completeSet()
        run.completeSet()
        run.completeSet()
        assertEquals(SessionRun.Phase.Cooldown, run.phase, "the last round is not the end")
        assertEquals(60, run.phaseSeconds)

        run.completeSet()
        assertTrue(run.finished, "the cool-down closes the block")
        assertEquals(5, run.doneParts)
        assertEquals(1f, run.progress, "the bar cannot fill before the cool-down is done")
        assertEquals(3, run.doneSets, "and the sets are sets of work, not of parts")
    }
}
