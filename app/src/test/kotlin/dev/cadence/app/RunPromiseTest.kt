package dev.cadence.app

import dev.cadence.core.Builtin
import dev.cadence.core.Catalog
import dev.cadence.core.ConditioningMode
import dev.cadence.core.ConditioningPrescriptions
import dev.cadence.core.Conditioning
import dev.cadence.core.Exercise
import dev.cadence.core.PlannedBlock
import dev.cadence.core.Planner
import dev.cadence.core.Session
import dev.cadence.core.SessionRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * The runner spends exactly what the block promised, walks the phases the day screen printed, and
 * never lets the header and the bar disagree about how far through he is.
 *
 * Three defects were found in one day by comparing what the app said to what it did, and each was
 * invisible to the test suite that existed at the time: a steady block printed as N rounds, a
 * warm-up and cool-down the card promised and the runner skipped, and a header reading "8 of 8
 * sets done" over a bar that was not full. They are one fault, a promise in the model that the
 * runner does not spend, so one test walks the promise and the walk side by side.
 *
 * The renders stay a separate habit. The clipped button was invisible to any string comparison,
 * and so will the next one be.
 */
class RunPromiseTest {

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private fun session(mode: ConditioningMode, roomSeconds: Int): Pair<Session, Conditioning> {
        val exercise = library.first { it.mode == mode }
        val dose = ConditioningPrescriptions.forMode(mode, roomSeconds)
            ?: error("no $mode prescription in $roomSeconds s")
        val block = PlannedBlock(
            exercise = exercise,
            sets = dose.rounds,
            reps = 0,
            restSeconds = dose.recoverySeconds,
            seconds = dose.workSeconds,
            role = Planner.CONDITIONING_ROLE,
            warmupSeconds = dose.warmupSeconds,
            cooldownSeconds = dose.cooldownSeconds,
            structure = dose.structure
        )
        return Session(
            day = LocalDate.of(2026, 12, 23),
            blocks = listOf(block),
            workSeconds = block.workSeconds,
            clockSeconds = dose.clockSeconds,
            kcal = 200.0
        ) to dose
    }

    /** One step of the session as the runner would spend it. */
    private class Step(val phase: SessionRun.Phase, val seconds: Int, val header: String, val progress: Float)

    /** Walk the block the way the screen does, recording each part before it is completed. */
    private fun walk(run: SessionRun): List<Step> {
        val steps = mutableListOf<Step>()
        var guard = 0
        while (!run.finished && guard++ < 100) {
            val before = run.phase
            steps += Step(before, run.phaseSeconds, runSubLine(run), run.progress)
            run.completeSet()
            // The rest the runner starts between rounds is time he also spends.
            if (!run.finished) {
                val pause = run.restAfterSet()
                if (pause > 0) steps += Step(SessionRun.Phase.Work, pause, "rest", run.progress)
            }
            // The phase legitimately stays Work from one round to the next, so the guard is the
            // step count above, not a change of phase.
        }
        return steps
    }

    @Test
    fun theRunnerSpendsExactlyWhatTheBlockPromised() {
        for ((mode, room) in listOf(
            ConditioningMode.RunWalk to 30 * 60,
            ConditioningMode.Steady to 20 * 60,
            ConditioningMode.ShortIntervals to 40 * 60
        )) {
            val (session, dose) = session(mode, room)
            val run = SessionRun(session)
            // Rest is in the walk as its own step, so the plain sum is the whole spend.
            val total = walk(run).sumOf { it.seconds }
            assertEquals(
                "$mode at $room s: the runner spends $total s and the block promised ${dose.clockSeconds} s",
                dose.clockSeconds,
                total
            )
            assertTrue("$mode at $room s spent nothing", total > 0)
        }
    }

    @Test
    fun thePhasesItWalksAreTheStructureTheDayScreenPrints() {
        val (session, dose) = session(ConditioningMode.RunWalk, 30 * 60)
        val run = SessionRun(session)
        val phases = walk(run).filter { it.header != "rest" }.map { it.phase to it.seconds }

        assertTrue("the structure the day prints promises a warm-up", dose.structure.contains("warm-up"))
        assertTrue("the structure the day prints promises a cool-down", dose.structure.contains("cool-down"))

        assertEquals("the walk does not start with the warm-up", SessionRun.Phase.Warmup, phases.first().first)
        assertEquals("the warm-up is not the seconds the block carries", dose.warmupSeconds, phases.first().second)
        assertEquals("the walk does not end with the cool-down", SessionRun.Phase.Cooldown, phases.last().first)
        assertEquals("the cool-down is not the seconds the block carries", dose.cooldownSeconds, phases.last().second)

        val work = phases.filter { it.first == SessionRun.Phase.Work }
        assertEquals("the runner walks ${work.size} rounds and the block promises ${dose.rounds}", dose.rounds, work.size)
        assertTrue("a round is not the seconds the block carries", work.all { it.second == dose.workSeconds })
    }

    @Test
    fun theHeaderAndTheBarAgreeAtEveryBoundary() {
        val (session, _) = session(ConditioningMode.RunWalk, 30 * 60)
        val run = SessionRun(session)
        for (step in walk(run)) {
            if (step.header == "rest") continue
            val where = "${step.phase} saying \"${step.header}\" at ${step.progress}"
            when (step.phase) {
                SessionRun.Phase.Warmup -> {
                    assertEquals("the header does not name the warm-up: $where", "Warm-up", step.header)
                    assertTrue("the bar has already moved in the warm-up: $where", step.progress < 1f)
                }
                SessionRun.Phase.Cooldown -> {
                    assertEquals("the header does not name the cool-down: $where", "Cool-down", step.header)
                    assertTrue("the bar is full before the cool-down is done: $where", step.progress < 1f)
                    assertTrue("the bar has not moved by the cool-down: $where", step.progress > 0f)
                }
                SessionRun.Phase.Work -> {
                    assertTrue(
                        "the header counts sets outside the work rounds: $where",
                        Regex("""^\d+ of \d+ sets done$""").matches(step.header)
                    )
                    val setsDone = Regex("""^(\d+) of (\d+) sets done$""").find(step.header)!!.groupValues
                    assertTrue(
                        "the header says every set is done while the bar is not full: $where",
                        !(setsDone[1] == setsDone[2] && step.progress < 1f)
                    )
                }
            }
        }
    }
}
