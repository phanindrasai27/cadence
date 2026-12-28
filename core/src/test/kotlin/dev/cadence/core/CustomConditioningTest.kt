package dev.cadence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import java.time.LocalDate

/**
 * A conditioning item is the app's own prescription, not a set of numbers he typed.
 *
 * "Twenty minutes of short intervals" is two facts: the mode, which decides the shape, and the
 * room, which decides the rounds. The item stores those two and not the dose, so the plan is
 * resolved through the same `ConditioningPrescriptions` the generator uses and the two cannot
 * drift apart.
 */
class CustomConditioningTest {

    private val library = Builtin.merge(Catalog.bundled())
    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight"))
    private val day = LocalDate.of(2026, 12, 23)
    private val slug = library.first().slug

    private fun planWith(item: CustomItem) = CustomPlan(
        id = "p",
        name = "Mine",
        days = listOf(CustomDay(label = "Day 1", items = listOf(item)))
    )

    private fun resolve(item: CustomItem) =
        CustomPlans.resolve(planWith(item), planWith(item).days.first(), library, profile, day).session

    private fun phases(run: SessionRun): List<SessionRun.Phase> {
        val walked = mutableListOf<SessionRun.Phase>()
        var guard = 0
        while (!run.finished && guard++ < 200) {
            walked += run.phase
            run.completeSet()
        }
        return walked
    }

    @Test
    fun aConditioningItemIsResolvedThroughTheAppPrescription() {
        val room = 20 * 60
        val dose = ConditioningPrescriptions.forMode(ConditioningMode.ShortIntervals, room)!!
        // The item's own numbers are deliberately wrong for the prescription, so a resolve that
        // ignored the mode would produce them and this test would say so.
        val item = CustomItem(
            slug = slug, name = "Rower", sets = 99, seconds = 7, restSeconds = 3,
            mode = "ShortIntervals", roomSeconds = room
        )
        val block = resolve(item).blocks.single()

        assertEquals(dose.rounds, block.sets, "the rounds are not the prescription's")
        assertEquals(dose.workSeconds, block.seconds, "the effort is not the prescription's")
        assertEquals(dose.recoverySeconds, block.restSeconds, "the recovery is not the prescription's")
        assertEquals(dose.warmupSeconds, block.warmupSeconds, "the warm-up is not the prescription's")
        assertEquals(dose.cooldownSeconds, block.cooldownSeconds, "the cool-down is not the prescription's")
        assertEquals(dose.structure, block.structure, "the structure line is not the prescription's")
        assertNotEquals(99, block.sets, "the item's own sets were used instead of the prescription")
    }

    @Test
    fun theRunnerWalksAConditioningItemThroughItsThreeParts() {
        val room = 20 * 60
        val dose = ConditioningPrescriptions.forMode(ConditioningMode.ShortIntervals, room)!!
        val item = CustomItem(slug = slug, name = "Rower", mode = "ShortIntervals", roomSeconds = room)
        val walked = phases(SessionRun(resolve(item)))

        assertEquals(SessionRun.Phase.Warmup, walked.first(), "the walk does not open with the warm-up")
        assertEquals(SessionRun.Phase.Cooldown, walked.last(), "the walk does not end with the cool-down")
        assertEquals(
            dose.rounds, walked.count { it == SessionRun.Phase.Work },
            "the runner walks a different number of rounds than the prescription"
        )
    }

    @Test
    fun theRoomChangesTheRoundsAndTheModeChangesTheShape() {
        // The two rooms used to be twenty and forty minutes, and both saturate at the mode's
        // twelve rounds, so replacing the room with a constant left this test green: it could not
        // see the thing it was named for. Nine minutes is short enough to produce fewer rounds
        // than the ceiling, so the count below is the room speaking.
        val tight = ConditioningPrescriptions.forMode(ConditioningMode.ShortIntervals, 9 * 60)!!
        val roomy = ConditioningPrescriptions.forMode(ConditioningMode.ShortIntervals, 40 * 60)!!
        val short = resolve(
            CustomItem(slug = slug, name = "Rower", mode = "ShortIntervals", roomSeconds = 9 * 60)
        ).blocks.single()
        val long = resolve(
            CustomItem(slug = slug, name = "Rower", mode = "ShortIntervals", roomSeconds = 40 * 60)
        ).blocks.single()
        assertTrue(
            tight.rounds < roomy.rounds,
            "the two rooms produce ${tight.rounds} and ${roomy.rounds} rounds, so the tighter one " +
                "is not actually tighter and this test cannot see the room"
        )
        assertEquals(tight.rounds, short.sets)
        assertEquals(roomy.rounds, long.sets)
        assertTrue(long.sets > short.sets, "a longer room did not buy more rounds")

        val steady = resolve(
            CustomItem(slug = slug, name = "Walk", mode = "Steady", roomSeconds = 20 * 60)
        ).blocks.single()
        assertEquals(1, steady.sets, "steady mode is not one effort")
        assertEquals(0, steady.restSeconds, "steady mode grew a recovery it does not have")
    }

    @Test
    fun anItemWithNoModeIsStillTheNumbersHeTyped() {
        val item = CustomItem(slug = slug, name = "Push-Up", sets = 3, reps = 10, restSeconds = 60)
        val block = resolve(item).blocks.single()
        assertEquals(3, block.sets)
        assertEquals(10, block.reps)
        assertEquals(60, block.restSeconds)
        assertEquals(0, block.seconds)
        assertEquals("", block.role)
        assertEquals("", block.structure)
    }

    @Test
    fun aPlanSavedBeforeModesExistedStillDecodes() {
        val old = """
            [{"id":"p1","name":"Mine","createdAt":"2026-01-04","days":[{"label":"Day 1","weekday":-1,
            "items":[{"slug":"$slug","name":"Run","sets":4,"reps":0,"seconds":120,"restSeconds":60}]}]}]
        """.trimIndent()
        val plan = CustomPlans.decode(old).single()
        val block = CustomPlans.resolve(plan, plan.days.first(), library, profile, day).session.blocks.single()
        assertEquals(4, block.sets)
        assertEquals(120, block.seconds)
        assertEquals(0, block.warmupSeconds)
        assertEquals(0, block.cooldownSeconds)
    }
}
