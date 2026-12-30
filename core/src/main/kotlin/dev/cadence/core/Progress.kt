package dev.cadence.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Planned against done, for one program. */
data class Adherence(val planned: Int, val done: Int) {
    val percent: Int get() = if (planned == 0) 0 else ((done.toDouble() / planned) * 100).roundToInt().coerceIn(0, 100)
    val isOnTrack: Boolean get() = planned == 0 || done >= planned - 1
}

/** One exercise's appearance in the log, newest first. */
data class ExerciseEntry(val day: LocalDate, val sets: Int, val workSeconds: Int)

/**
 * What the history is for: is he training, is he following the plan, and is any
 * one exercise moving. Definitions are stated here so the screens can be plain.
 */
object Progress {

    /**
     * Consecutive days with a session, ending today or yesterday.
     *
     * Yesterday counts as the end so a streak does not show as broken before the
     * day is over, which is the way every training app counts it.
     */
    fun streak(sessions: List<LoggedSession>, today: LocalDate): Int {
        val days = sessions.map { it.day }.toSet()
        if (days.isEmpty()) return 0
        var cursor = when {
            today in days -> today
            today.minusDays(1) in days -> today.minusDays(1)
            else -> return 0
        }
        var count = 0
        while (cursor in days) {
            count += 1
            cursor = cursor.minusDays(1)
        }
        return count
    }

    fun bestStreak(sessions: List<LoggedSession>): Int {
        val days = sessions.map { it.day }.distinct().sorted()
        if (days.isEmpty()) return 0
        var best = 1
        var run = 1
        days.zipWithNext { previous, next ->
            run = if (ChronoUnit.DAYS.between(previous, next) == 1L) run + 1 else 1
            if (run > best) best = run
        }
        return best
    }

    fun sessionsInWeek(sessions: List<LoggedSession>, weekOf: LocalDate): Int {
        val start = Balance.weekStart(weekOf)
        val end = start.plusDays(7)
        return sessions.count { !it.day.isBefore(start) && it.day.isBefore(end) }
    }

    /**
     * How much of the program he has done. Planned counts the scheduled weekdays
     * since the program started, capped at the program's own length, so starting
     * a program and doing nothing reads as 0% rather than as a divide by zero.
     */
    fun adherence(
        active: ActiveProgram,
        program: Program,
        sessions: List<LoggedSession>,
        today: LocalDate
    ): Adherence {
        val start = LocalDate.parse(active.startedOn)
        if (today.isBefore(start)) return Adherence(0, 0)
        val scheduled = active.weekdays.toSet()
        var planned = 0
        var cursor = start
        while (!cursor.isAfter(today) && planned < program.sessionCount) {
            if (cursor.dayOfWeek.value - 1 in scheduled) planned += 1
            cursor = cursor.plusDays(1)
        }
        // The program keeps offering sessions after its last week, and every one of them is
        // logged with the program's id, so counting them all printed "25 of 24 planned sessions
        // done". Sessions past the plan do not make him more than adherent to it.
        val done = sessions.count { it.programId == program.id && !it.day.isBefore(start) }
            .coerceAtMost(planned)
        return Adherence(planned = planned, done = done)
    }

    fun exerciseHistory(sessions: List<LoggedSession>, slug: String): List<ExerciseEntry> =
        sessions
            .mapNotNull { session ->
                val blocks = session.blocks.filter { it.slug == slug && !it.skipped }
                if (blocks.isEmpty()) null
                else ExerciseEntry(session.day, blocks.sumOf { it.creditedSets }, blocks.sumOf { it.workSeconds })
            }
            .sortedByDescending { it.day }

    fun lastTrained(sessions: List<LoggedSession>, slug: String): LocalDate? =
        exerciseHistory(sessions, slug).firstOrNull()?.day

    fun totalSessions(sessions: List<LoggedSession>): Int = sessions.size

    /**
     * Minutes trained, as the session rows print them: each row floors its own session, and the
     * total is the sum of those rows. The true total is larger, because the floors throw away up
     * to a minute per session, but a reader checks the total against the rows on the same screen
     * and a total that exceeds its parts reads as a bug even when it is the more accurate number.
     */
    fun totalMinutes(sessions: List<LoggedSession>): Int = sessions.sumOf { it.workSeconds / 60 }

    fun totalKcal(sessions: List<LoggedSession>): Int = sessions.sumOf { it.kcal }.roundToInt()

    /** Distinct days trained in the last [weeks] weeks, for a small activity strip. */
    fun trainedDays(sessions: List<LoggedSession>, today: LocalDate, weeks: Int = 8): Set<LocalDate> {
        val from = Balance.weekStart(today).minusWeeks((weeks - 1).toLong())
        return sessions.map { it.day }.filter { !it.isBefore(from) && !it.isAfter(today) }.toSet()
    }
}
