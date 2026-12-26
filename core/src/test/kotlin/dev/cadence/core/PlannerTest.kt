package dev.cadence.core

import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlannerTest {

    private val catalog: List<Exercise> = Catalog.bundled()
    private val day = LocalDate.of(2026, 12, 23)

    private val homeProfile = Profile(weightKg = 72.0, minutes = 20, equipment = setOf("Bodyweight"))
    private val kitProfile = Profile(
        weightKg = 72.0,
        minutes = 25,
        maxDifficulty = Difficulty.Intermediate,
        equipment = setOf("Bodyweight", "Dumbbell", "Chair", "Wall")
    )

    @Test
    fun `catalogue loads with usable values`() {
        assertTrue(catalog.size >= 300, "expected the full portable-kit catalogue, got ${catalog.size}")
        assertTrue(catalog.all { it.met > 0.0 })
        assertTrue(catalog.all { it.primary.isNotEmpty() })
        assertEquals(catalog.size, catalog.map { it.slug }.distinct().size)
    }

    @Test
    fun `every pick is something the profile can do`() {
        val session = Planner.plan(catalog, homeProfile, day)
        assertTrue(session.blocks.isNotEmpty())
        session.blocks.forEach { block ->
            assertTrue(
                homeProfile.equipment.containsAll(block.exercise.equipment),
                "${block.exercise.name} needs ${block.exercise.equipment}"
            )
            assertTrue(homeProfile.maxDifficulty.allows(block.exercise.difficulty))
        }
    }

    @Test
    fun `a beginner ceiling never plans advanced work`() {
        val beginner = Profile(maxDifficulty = Difficulty.Beginner)
        val session = Planner.plan(catalog, beginner, day)
        assertTrue(session.blocks.all { it.exercise.difficulty == Difficulty.Beginner })
    }

    @Test
    fun `session length lands near the requested time`() {
        listOf(10, 20, 30, 45, 60).forEach { minutes ->
            val profile = kitProfile.copy(minutes = minutes)
            val session = Planner.plan(catalog, profile, day)
            val target = minutes * 60
            assertTrue(
                session.clockSeconds >= target * 0.8 && session.clockSeconds <= target * 1.2,
                "$minutes min asked, ${session.clockSeconds / 60.0} min planned"
            )
        }
    }

    @Test
    fun `a long session is not capped at a short one`() {
        val short = Planner.plan(catalog, kitProfile.copy(minutes = 20), day)
        val long = Planner.plan(catalog, kitProfile.copy(minutes = 60), day)
        assertTrue(
            long.clockSeconds > short.clockSeconds * 2,
            "60 min gave ${long.clockSeconds / 60.0} min against ${short.clockSeconds / 60.0} for 20"
        )
    }

    @Test
    fun `the same day always plans the same session`() {
        val first = Planner.plan(catalog, kitProfile, day)
        val second = Planner.plan(catalog, kitProfile, day)
        assertContentEquals(first.blocks.map { it.exercise.slug }, second.blocks.map { it.exercise.slug })
        assertContentEquals(first.blocks.map { it.reps }, second.blocks.map { it.reps })
    }

    @Test
    fun `different days plan different sessions`() {
        val week = (0L..6L).map { Planner.plan(catalog, kitProfile, day.plusDays(it)) }
        val distinct = week.map { session -> session.blocks.map { it.exercise.slug } }.distinct().size
        assertTrue(distinct >= 5, "expected variety across a week, got $distinct distinct sessions")
    }

    @Test
    fun `the week's gaps lead the session`() {
        val gap = Muscle.entries.associateWith { muscle ->
            if (muscle == Muscle.Back) 20.0 else 0.0
        }
        val session = Planner.plan(catalog, kitProfile, day, shortOn = gap)
        assertTrue(
            session.blocks.any { Muscle.Back in it.exercise.primary },
            "no back work planned while back was the biggest gap: ${session.blocks.map { it.exercise.name }}"
        )
    }

    @Test
    fun `no exercise is planned twice in one session`() {
        val session = Planner.plan(catalog, kitProfile, day)
        assertEquals(session.blocks.size, session.blocks.map { it.exercise.slug }.distinct().size)
    }

    @Test
    fun `recent work is pushed down the list`() {
        val first = Planner.plan(catalog, kitProfile, day)
        val recent = first.blocks.map { it.exercise.slug }.toSet()
        val next = Planner.plan(catalog, kitProfile, day, recent = recent)
        val repeated = next.blocks.count { it.exercise.slug in recent }
        assertTrue(repeated <= 1, "the same exercises came back $repeated times")
    }

    @Test
    fun `energy follows the met formula`() {
        // 6 MET at 70 kg for 10 minutes of work.
        val expected = 6.0 * 3.5 * 70.0 / 200.0 * 10.0
        assertEquals(expected, Energy.kcal(6.0, 70.0, 600), 1e-9)
        assertEquals(0.0, Energy.kcal(6.0, 70.0, 0), 1e-9)
        assertTrue(Energy.kcal(8.0, 70.0, 600) > Energy.kcal(4.0, 70.0, 600))
    }

    @Test
    fun `the rest between sets is not billed at zero`() {
        val work = Energy.kcal(6.0, 70.0, 600)
        val withRest = Energy.kcal(6.0, 70.0, 600, restSeconds = 600)
        assertTrue(withRest > work, "a session with rest cost no more than the same work without it")
        val restOnly = Energy.kcalPerMinute(Energy.REST_MET, 70.0) * 10.0
        assertEquals(work + restOnly, withRest, 1e-9)
    }

    @Test
    fun `session energy is the sum of its blocks`() {
        val session = Planner.plan(catalog, kitProfile, day)
        val summed = session.blocks.sumOf {
            Energy.kcal(
                it.exercise.met,
                kitProfile.weightKg,
                it.workSeconds,
                it.clockSeconds - it.workSeconds
            )
        }
        assertEquals(summed, session.kcal, 1e-9)
        assertTrue(session.kcal > 0.0)
        assertTrue(session.workSeconds > 0)
        assertTrue(session.minutes > 0)
    }

    @Test
    fun `no muscle leads three days running`() {
        var log = emptyList<LoggedSession>()
        val ledByDay = mutableListOf<List<Muscle>>()
        (0L..6L).forEach { offset ->
            val today = day.plusDays(offset)
            val weekly = Balance.weekly(log, today)
            val gaps = Balance.deficits(weekly)
            val recent = log.sortedByDescending { it.date }.take(3)
                .flatMap { it.blocks }.map { it.slug }.toSet()
            val rested = log.filter { !it.day.isBefore(today.minusDays(2)) }
                .flatMap { it.blocks }.flatMap { it.primary }.toSet()
            val session = Planner.plan(catalog, kitProfile, today, gaps, recent, rested)
            // Conditioning is not muscle-led work: it earns no volume, so it does not
            // count as leading a day for the rotation rule either.
            ledByDay += session.blocks.filter { it.exercise.category != Category.Cardio }
                .flatMap { it.exercise.primary }.distinct()
            log = log + SessionLog.from(session, kitProfile.weightKg)
        }
        Muscle.entries.forEach { muscle ->
            var streak = 0
            var worst = 0
            ledByDay.forEach { day ->
                streak = if (muscle in day) streak + 1 else 0
                worst = maxOf(worst, streak)
            }
            assertTrue(worst <= 2, "${muscle.label} was trained on $worst days in a row")
        }
    }

    @Test
    fun `an impossible profile plans nothing instead of inventing work`() {
        val nothing = Profile(equipment = setOf("Sled"))
        assertTrue(Planner.plan(catalog, nothing, day).isEmpty)
    }

    // The conditioning tests read the library that ships, because the portable fallback in
    // `catalog.json` carries no cardio at all: a test of conditioning against it would pass
    // by planning nothing.
    private val shipped: List<Exercise> = Catalog.parse(File("../library/library.json").readText())

    @Test
    fun `a week with no conditioning gets one block of it, last`() {
        val session = Planner.plan(shipped, homeProfile, day, cardioMinutesThisWeek = 0)
        val cardio = session.blocks.filter { it.exercise.category == Category.Cardio }
        assertEquals(
            1,
            cardio.size,
            "expected one conditioning block, got " + session.blocks.joinToString { it.exercise.name }
        )
        assertTrue(cardio.single().timed, "conditioning is prescribed in seconds, not reps")
        assertEquals(cardio.single(), session.blocks.last(), "conditioning is the finisher, not the warm-up")
    }

    @Test
    fun `a week that already carries its conditioning gets none`() {
        val session = Planner.plan(
            shipped,
            homeProfile,
            day,
            cardioMinutesThisWeek = Planner.CONDITIONING_TARGET_MINUTES
        )
        assertTrue(
            session.blocks.none { it.exercise.category == Category.Cardio },
            "the week already had its minutes"
        )
    }

    @Test
    fun `a session too short to hold both keeps the strength work`() {
        val session = Planner.plan(shipped, homeProfile.copy(minutes = 10), day, cardioMinutesThisWeek = 0)
        assertTrue(session.blocks.isNotEmpty(), "a short session still has to plan something")
        assertTrue(
            session.blocks.none { it.exercise.category == Category.Cardio },
            "ten minutes cannot hold a strength session and a conditioning block"
        )
    }
}
