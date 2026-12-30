package dev.cadence.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BalanceTest {

    private val monday = LocalDate.of(2026, 12, 21)

    private fun block(
        slug: String = "push-up",
        primary: List<Muscle> = listOf(Muscle.Chest),
        secondary: List<Muscle> = listOf(Muscle.Triceps),
        sets: Int = 3
    ) = LoggedBlock(slug, slug, primary, secondary, sets, workSeconds = 90, kcal = 12.0)

    @Test
    fun `a muscle gets full credit when it drives the movement and half when it assists`() {
        val credits = Balance.credits(block())
        assertEquals(3.0, credits.getValue(Muscle.Chest))
        assertEquals(1.5, credits.getValue(Muscle.Triceps))
    }

    @Test
    fun `a muscle that both drives and assists is not counted twice`() {
        val credits = Balance.credits(block(primary = listOf(Muscle.Chest), secondary = listOf(Muscle.Chest)))
        assertEquals(3.0, credits.getValue(Muscle.Chest))
        assertEquals(1, credits.size)
    }

    @Test
    fun `the week is monday to sunday`() {
        assertEquals(LocalDate.of(2026, 12, 21), Balance.weekStart(LocalDate.of(2026, 12, 23)))
        assertEquals(LocalDate.of(2026, 12, 21), Balance.weekStart(LocalDate.of(2026, 12, 27)))
        assertEquals(LocalDate.of(2026, 12, 21), Balance.weekStart(LocalDate.of(2026, 12, 21)))
    }

    @Test
    fun `sessions outside the week are left out`() {
        val sessions = listOf(
            LoggedSession.of(monday, listOf(block())),
            LoggedSession.of(monday.minusDays(1), listOf(block(sets = 10))),
            LoggedSession.of(monday.plusDays(7), listOf(block(sets = 10)))
        )
        val weekly = Balance.weekly(sessions, monday.plusDays(2))
        assertEquals(3.0, weekly.getValue(Muscle.Chest))
    }

    @Test
    fun `deficits only report muscles under the floor of their band`() {
        val weekly = mapOf(Muscle.Chest to 14.0, Muscle.Back to 2.0)
        val deficits = Balance.deficits(weekly)
        assertEquals(0.0, deficits.getValue(Muscle.Chest))
        // The back band follows the shipped library, which maps lats and middle back
        // onto one muscle, so the floor is read from the band rather than hard-coded.
        assertEquals(Balance.targets.getValue(Muscle.Back).first - 2.0, deficits.getValue(Muscle.Back))
        assertEquals(Muscle.entries.size, deficits.size)
    }

    @Test
    fun `status follows the band edges`() {
        val band = Balance.targets.getValue(Muscle.Chest)
        assertEquals(BalanceStatus.Short, Balance.status(Muscle.Chest, band.first - 1.0))
        assertEquals(BalanceStatus.OnTrack, Balance.status(Muscle.Chest, band.first.toDouble()))
        assertEquals(BalanceStatus.OnTrack, Balance.status(Muscle.Chest, band.last.toDouble()))
        assertEquals(BalanceStatus.High, Balance.status(Muscle.Chest, band.last + 1.0))
    }

    @Test
    fun `the shortlist leads with the biggest gap`() {
        val weekly = mapOf(
            Muscle.Chest to 2.0,
            Muscle.Back to 0.0,
            Muscle.Calves to 4.0,
            Muscle.Core to 20.0
        )
        val shortlist = Balance.shortlist(weekly, limit = 3)
        assertEquals(3, shortlist.size)
        assertEquals(shortlist.map { it.second }.sortedDescending(), shortlist.map { it.second })
        assertTrue(shortlist.all { it.second > 0.0 })
        assertTrue(shortlist.none { it.first == Muscle.Core }, "core is over its band, not short")
        assertTrue(shortlist.any { it.first == Muscle.Back })
    }

    @Test
    fun `a logged session survives a round trip through storage`() {
        val session = LoggedSession.of(monday, listOf(block(), block(slug = "squat", primary = listOf(Muscle.Quadriceps), secondary = listOf(Muscle.Glutes))))
        val decoded = SessionLog.decode(SessionLog.encode(listOf(session)))
        assertEquals(1, decoded.size)
        assertEquals(monday, decoded.first().day)
        assertEquals(2, decoded.first().blocks.size)
        assertEquals(session.blocks.first().slug, decoded.first().blocks.first().slug)
        assertEquals(session.blocks.first().sets, decoded.first().blocks.first().sets)
    }

    @Test
    fun `one unreadable entry does not take the rest of the log with it`() {
        // A log is the only thing the app keeps that cannot be rebuilt. A single record it cannot
        // read - a field from a build that wrote a different shape, a string cut short - used to
        // turn the whole history into an empty list, and the next session saved over it.
        val good = SessionLog.encode(listOf(LoggedSession.of(monday, listOf(block()))))
        // The bad row comes FIRST. With it last, an implementation that stops at the first row it
        // cannot read passes this test while losing every record after it.
        val withOneBadRow = "[" +
            """{"date":"2026-12-20","blocks":"not a list of blocks"}""" + "," + good.removePrefix("[")

        val decoded = SessionLog.decode(withOneBadRow)

        assertEquals(1, decoded.size, "one unreadable entry took the whole log with it")
        assertEquals(monday, decoded.first().day, "the readable entry did not survive")
    }

    @Test
    fun `a muscle at the floor of its band is not reported short of it`() {
        // The row prints the total rounded to whole sets, because half sets come from the
        // assisting muscle. The status has to be read off the same number: nine and a half sets
        // of chest print as "10 sets, band 10-20", and calling that short of the band puts two
        // different numbers on one line.
        val floor = Balance.targets.getValue(Muscle.Chest).first
        assertEquals(BalanceStatus.OnTrack, Balance.status(Muscle.Chest, floor - 0.5))
        assertEquals(BalanceStatus.Short, Balance.status(Muscle.Chest, floor - 0.6))
    }

    @Test
    fun `a record with a date nothing can read does not reach the screens`() {
        // The Progress screen reads .day on every session it is handed. A record whose date does
        // not parse survives decode as a string and throws on the first read, so one bad record
        // took the whole Progress tab down. It is the same class of loss as an unreadable record:
        // one row the app cannot use must cost that row.
        val text = """[{"date":"2026-12-21","blocks":[]},{"date":"not-a-date","blocks":[]}]"""
        val decoded = SessionLog.decode(text)

        assertEquals(1, decoded.size, "a record whose date cannot be parsed was kept")
        val week = runCatching { Progress.sessionsInWeek(decoded, monday) }
        assertTrue(
            week.isSuccess,
            "reading the week throws on the record that was kept: ${week.exceptionOrNull()}"
        )
        assertEquals(1, week.getOrNull())
    }

    @Test
    fun `broken storage does not crash the app`() {
        assertEquals(emptyList(), SessionLog.decode("not json"))
        assertEquals(emptyList(), SessionLog.decode(""))
    }

    @Test
    fun `a planned session converts into a logged one with the same work`() {
        val catalog = Catalog.bundled()
        val profile = Profile(weightKg = 80.0, minutes = 15, equipment = setOf("Bodyweight"))
        val session = Planner.plan(catalog, profile, monday)
        val logged = SessionLog.from(session, profile.weightKg)
        assertEquals(session.blocks.size, logged.blocks.size)
        assertEquals(session.workSeconds, logged.workSeconds)
        assertEquals(session.kcal, logged.kcal, 1e-9)
        assertEquals(monday, logged.day)
    }
    @Test
    fun `a session keeps the difficulty it was run at`() {
        val catalog = Catalog.bundled()
        val profile = Profile(weightKg = 80.0, minutes = 15, equipment = setOf("Bodyweight"))
        val session = Planner.plan(catalog, profile, monday)
        val logged = SessionLog.from(session, profile.weightKg)
            .copy(difficulty = Difficulty.Advanced)
        val decoded = SessionLog.decode(SessionLog.encode(listOf(logged))).single()
        assertEquals(Difficulty.Advanced, decoded.difficulty)
        // A log written before the field existed reads as Intermediate rather than failing.
        val older = SessionLog.encode(listOf(logged)).replace(",\"difficulty\":\"advanced\"", "")
        assertEquals(Difficulty.Intermediate, SessionLog.decode(older).single().difficulty)
    }
    @Test
    fun `conditioning credits no strength volume`() {
        val run = LoggedBlock(
            slug = "run",
            name = "Run",
            primary = listOf(Muscle.Quadriceps),
            sets = 2,
            workSeconds = 480,
            cardio = true
        )
        assertTrue(Balance.credits(run).isEmpty(), "a run is not quadriceps sets")
        val week = listOf(LoggedSession.of(monday, listOf(run)))
        assertEquals(0.0, Balance.weekly(week, monday)[Muscle.Quadriceps] ?: 0.0)
        assertEquals(8, Balance.cardioMinutes(week, monday), "eight minutes of work was logged")
    }

}
