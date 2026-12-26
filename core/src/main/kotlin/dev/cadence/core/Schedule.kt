package dev.cadence.core

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A program he has started, and where he is in it. */
@Serializable
data class ActiveProgram(
    val programId: String,
    val startedOn: String,
    /** 0 for Monday through 6 for Sunday. */
    val weekdays: List<Int> = listOf(0, 2, 4),
    /** Sessions finished, which decides which day of the program is next. */
    val sessionsDone: Int = 0
) {
    fun start(): LocalDate = LocalDate.parse(startedOn)

    /** 1-based program week for a date, counted in weeks since the start. */
    fun weekOn(day: LocalDate): Int {
        val weeks = (ChronoUnit.DAYS.between(Balance.weekStart(start()), Balance.weekStart(day)) / 7).toInt()
        return (weeks + 1).coerceAtLeast(1)
    }

    fun isScheduledOn(day: LocalDate): Boolean = day.dayOfWeek.value - 1 in weekdays
}

/** Everything the app needs to answer "what am I doing today". */
data class TrainingState(
    val active: ActiveProgram? = null,
    val plans: List<CustomPlan> = emptyList(),
    val selectedPlanId: String? = null,
    val sessions: List<LoggedSession> = emptyList()
)

/**
 * Today's session, in the order the app resolves it: a program he is running,
 * then a plan he built, then the generator. One entry point, so the zero-tap
 * promise holds whichever of the three is in play.
 */
object Schedule {

    fun today(
        state: TrainingState,
        programs: List<Program>,
        library: List<Exercise>,
        profile: Profile,
        day: LocalDate
    ): Session {
        val active = state.active
        if (active != null) {
            val program = programs.firstOrNull { it.id == active.programId }
            if (program != null) {
                val week = active.weekOn(day).coerceAtMost(program.weekCount)
                if (active.isScheduledOn(day) && week <= program.weekCount) {
                    val dayIndex = if (program.daysPerWeek == 0) 0 else active.sessionsDone % program.daysPerWeek
                    val resolved = ProgramResolver.resolve(program, week, dayIndex, library, profile, day)
                    if (resolved.session.blocks.isNotEmpty()) return resolved.session
                }
            }
        }

        val plan = state.plans.firstOrNull { it.id == state.selectedPlanId }
        val planDay = plan?.dayFor(day)
        if (plan != null && planDay != null && planDay.items.isNotEmpty()) {
            val resolved = CustomPlans.resolve(plan, planDay, library, profile, day)
            if (resolved.session.blocks.isNotEmpty()) return resolved.session
        }

        return generated(state.sessions, library, profile, day)
    }

    /** The generator, which is what today was before programs existed. */
    fun generated(
        sessions: List<LoggedSession>,
        library: List<Exercise>,
        profile: Profile,
        day: LocalDate
    ): Session {
        val weekly = Balance.weekly(sessions, day)
        val gaps = Balance.deficits(weekly)
        val recent = sessions
            .filter { it.day.isBefore(day) }
            .sortedByDescending { it.date }
            .take(3)
            .flatMap { it.blocks }
            .map { it.slug }
            .toSet()
        val rested = sessions
            .filter { !it.day.isBefore(day.minusDays(2)) }
            .flatMap { it.blocks }
            .flatMap { it.primary }
            .toSet()
        return Planner.plan(library, profile, day, gaps, recent, rested, Balance.cardioMinutes(sessions, day))
    }

    /** The next program day, for the "up next" line. */
    fun nextDay(active: ActiveProgram, program: Program): ProgramDay? {
        if (program.daysPerWeek == 0) return null
        val week = program.week(active.weekOn(LocalDate.parse(active.startedOn)).coerceAtMost(program.weekCount))
        return week.days.getOrNull(active.sessionsDone % week.days.size)
    }

    /** The weekday schedule a program suggests for its number of days. */
    fun defaultWeekdays(daysPerWeek: Int): List<Int> = when (daysPerWeek) {
        1 -> listOf(0)
        2 -> listOf(0, 3)
        3 -> listOf(0, 2, 4)
        4 -> listOf(0, 1, 3, 4)
        5 -> listOf(0, 1, 2, 4, 5)
        6 -> listOf(0, 1, 2, 3, 4, 5)
        else -> DayOfWeek.entries.map { it.value - 1 }
    }
}
