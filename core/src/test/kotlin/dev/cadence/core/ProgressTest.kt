package dev.cadence.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProgressTest {

    private fun block(slug: String = "push-up", sets: Int = 3, primary: List<Muscle> = listOf(Muscle.Chest)) =
        LoggedBlock(slug, slug, primary, emptyList(), sets, workSeconds = 90, kcal = 12.0)

    private fun logged(date: String, programId: String = "", vararg blocks: LoggedBlock) =
        LoggedSession(date, blocks.toList(), programId = programId)

    @Test
    fun `a streak counts back from today`() {
        val sessions = listOf(
            logged("2026-12-21", "", block()),
            logged("2026-12-22", "", block()),
            logged("2026-12-23", "", block())
        )
        assertEquals(3, Progress.streak(sessions, LocalDate.of(2026, 12, 23)))
    }

    @Test
    fun `total minutes is the sum of the rows, not the sum divided once`() {
        // Two sessions of ninety seconds each. Every row floors to one minute, so the total the
        // screen shows is two, and a reader can add it up. Summing the seconds first and dividing
        // once gives three: the more accurate number, and the one that reads as a bug beside the
        // rows it claims to total.
        val sessions = listOf(logged("2026-12-21", "", block()), logged("2026-12-22", "", block()))
        assertEquals(
            1, Progress.totalMinutes(listOf(logged("2026-12-21", "", block()))),
            "one row of ninety seconds floors to a minute"
        )
        assertEquals(2, Progress.totalMinutes(sessions), "two rows of ninety seconds total two minutes")
    }

    @Test
    fun `a streak survives until the end of the day it is shown on`() {
        val sessions = listOf(logged("2026-12-21", "", block()), logged("2026-12-22", "", block()))
        // Nothing trained yet on the 23rd: the streak still reads two, not zero.
        assertEquals(2, Progress.streak(sessions, LocalDate.of(2026, 12, 23)))
        assertEquals(0, Progress.streak(sessions, LocalDate.of(2026, 12, 25)))
    }

    @Test
    fun `a missed day breaks the streak`() {
        val sessions = listOf(logged("2026-12-18", "", block()), logged("2026-12-21", "", block()))
        assertEquals(1, Progress.streak(sessions, LocalDate.of(2026, 12, 21)))
        assertEquals(1, Progress.bestStreak(sessions))
    }

    @Test
    fun `no sessions is no streak`() {
        assertEquals(0, Progress.streak(emptyList(), LocalDate.of(2026, 12, 23)))
        assertEquals(0, Progress.bestStreak(emptyList()))
    }

    @Test
    fun `adherence counts the scheduled days since the program started`() {
        val active = ActiveProgram(
            programId = "first-pull-up",
            startedOn = "2026-12-07",
            weekdays = listOf(0, 2, 4),
            sessionsDone = 3
        )
        val program = Programs.firstPullUp
        val sessions = listOf(
            logged("2026-12-07", "first-pull-up", block()),
            logged("2026-12-09", "first-pull-up", block()),
            logged("2026-12-11", "first-pull-up", block())
        )
        // Mon 7, Wed 9, Fri 11, Mon 14, Wed 16, Fri 18, Mon 21 are scheduled up to the 21st.
        val adherence = Progress.adherence(active, program, sessions, LocalDate.of(2026, 12, 21))
        assertEquals(7, adherence.planned)
        assertEquals(3, adherence.done)
        assertEquals(43, adherence.percent)
    }

    @Test
    fun `adherence never reports more sessions than the program planned`() {
        // The program keeps offering sessions after its last week - the day resolver wraps around -
        // and every one of them is logged with the program's id, so the count the Progress screen
        // prints grew past the plan it is measured against: "25 of 24 planned sessions done".
        val active = ActiveProgram(
            programId = "first-pull-up",
            startedOn = "2026-12-07",
            weekdays = listOf(0, 2, 4),
            sessionsDone = 25
        )
        val program = Programs.firstPullUp
        val sessions = (0 until 25).map { day ->
            logged(LocalDate.of(2026, 12, 7).plusDays(day.toLong()).toString(), "first-pull-up", block())
        }

        val adherence = Progress.adherence(active, program, sessions, LocalDate.of(2027, 3, 1))

        assertEquals(program.sessionCount, adherence.planned, "the plan runs out at its own length")
        assertEquals(
            adherence.planned,
            adherence.done,
            "the screen reads done of planned: ${adherence.done} of ${adherence.planned}"
        )
        assertEquals(100, adherence.percent)
    }

    @Test
    fun `adherence never divides by zero`() {
        val active = ActiveProgram(programId = "first-pull-up", startedOn = "2026-12-23")
        val adherence = Progress.adherence(active, Programs.firstPullUp, emptyList(), LocalDate.of(2026, 12, 20))
        assertEquals(0, adherence.planned)
        assertEquals(0, adherence.percent)
    }

    @Test
    fun `history keeps the days an exercise was trained, newest first`() {
        val sessions = listOf(
            logged("2026-12-14", "", block("push-up")),
            logged("2026-12-21", "", block("push-up"), block("squat")),
            logged("2026-12-22", "", block("squat"))
        )
        val history = Progress.exerciseHistory(sessions, "push-up")
        assertEquals(2, history.size)
        assertEquals(LocalDate.of(2026, 12, 21), history.first().day)
        assertEquals(3, history.first().sets)
        assertEquals(LocalDate.of(2026, 12, 21), Progress.lastTrained(sessions, "push-up"), "the most recent day trained")
    }

    @Test
    fun `a skipped exercise does not appear in its history`() {
        val skipped = LoggedBlock("push-up", "push-up", listOf(Muscle.Chest), emptyList(), 3, 0, skipped = true)
        val sessions = listOf(logged("2026-12-21", "", skipped))
        assertTrue(Progress.exerciseHistory(sessions, "push-up").isEmpty())
    }

    @Test
    fun `trained days stay inside the window`() {
        val sessions = (1..10).map { logged("2026-12-%02d".format(it), "", block()) }
        val days = Progress.trainedDays(sessions, LocalDate.of(2026, 12, 21), weeks = 4)
        assertTrue(days.isNotEmpty())
        // Four weeks back from the week of the 21st starts on 30 November.
        assertTrue(days.all { !it.isBefore(LocalDate.of(2026, 11, 30)) })
        assertTrue(days.none { it.isAfter(LocalDate.of(2026, 12, 21)) })
    }
}
