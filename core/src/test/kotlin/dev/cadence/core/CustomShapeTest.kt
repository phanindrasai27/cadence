package dev.cadence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.time.LocalDate

/**
 * A plan he wrote himself is the same kind of object as a plan the app wrote for him.
 *
 * A hand-built item carries a warm-up and a cool-down now, so the runner walks it through the same
 * three phases a generated conditioning block goes through. Two things have to hold at once, and
 * the second is the one that would hurt a real person: a plan saved before these fields existed
 * still decodes, resolves and walks exactly as it did.
 */
class CustomShapeTest {

    private val library = Builtin.merge(Catalog.bundled())
    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight"))
    private val day = LocalDate.of(2026, 12, 23)

    // The bundled catalog carries no mode (mode is data from library.json), so the test takes a
    // cardio record when the full library is on disk and falls back to any record when it is not.
    private val slug = (library.firstOrNull { it.mode == ConditioningMode.RunWalk } ?: library.first()).slug

    /** A plan written by the version before a plan item had two ends. No warm-up, no cool-down. */
    private val oldShaped = """
        [{"id":"p1","name":"Mine","createdAt":"2026-01-04","days":[{"label":"Day 1","weekday":-1,
        "items":[{"slug":"$slug","name":"Run","sets":4,"reps":0,"seconds":120,"restSeconds":60}]}]}]
    """.trimIndent()

    private fun phases(run: SessionRun): List<SessionRun.Phase> {
        val walked = mutableListOf<SessionRun.Phase>()
        var guard = 0
        while (!run.finished && guard++ < 20) {
            walked += run.phase
            run.completeSet()
        }
        return walked
    }

    @Test
    fun aPlanSavedBeforeTheTwoEndsStillDecodesAndWalks() {
        val plans = CustomPlans.decode(oldShaped)
        assertEquals(1, plans.size, "the old plan did not decode")
        val plan = plans.first()
        val resolved = CustomPlans.resolve(plan, plan.days.first(), library, profile, day)

        val block = resolved.session.blocks.single()
        assertEquals(0, block.warmupSeconds, "an old item grew a warm-up it never had")
        assertEquals(0, block.cooldownSeconds, "an old item grew a cool-down it never had")

        val walked = phases(SessionRun(resolved.session))
        assertEquals(4, walked.size, "the old item no longer walks its four sets")
        assertTrue(
            walked.all { it == SessionRun.Phase.Work },
            "an old item now has a warm-up or cool-down to walk: $walked"
        )
    }

    @Test
    fun aPlanWithTheTwoEndsWalksThem() {
        val plan = CustomPlan(
            id = "p2",
            name = "Mine",
            days = listOf(
                CustomDay(
                    label = "Day 1",
                    items = listOf(
                        CustomItem(
                            slug = slug, name = "Run", sets = 3, seconds = 120, restSeconds = 60,
                            warmupSeconds = 90, cooldownSeconds = 60
                        )
                    )
                )
            )
        )
        val resolved = CustomPlans.resolve(plan, plan.days.first(), library, profile, day)
        val block = resolved.session.blocks.single()
        assertEquals(90, block.warmupSeconds)
        assertEquals(60, block.cooldownSeconds)
        assertEquals(
            "", block.role,
            "a hand-built block was given the generator's conditioning role, which the day " +
                "caption keys on: a set of push-ups with a warm-up would read as Conditioning"
        )
        assertTrue(
            block.structure.contains("warm-up 90 s") && block.structure.contains("cool-down 60 s"),
            "the block does not describe the two ends he set"
        )

        val walked = phases(SessionRun(resolved.session))
        assertEquals(
            listOf(
                SessionRun.Phase.Warmup,
                SessionRun.Phase.Work, SessionRun.Phase.Work, SessionRun.Phase.Work,
                SessionRun.Phase.Cooldown
            ),
            walked,
            "the runner did not walk his warm-up, his three rounds and his cool-down"
        )
    }
}
