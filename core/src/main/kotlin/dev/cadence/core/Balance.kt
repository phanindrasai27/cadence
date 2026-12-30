package dev.cadence.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
data class LoggedBlock(
    val slug: String,
    val name: String,
    val primary: List<Muscle>,
    val secondary: List<Muscle> = emptyList(),
    val sets: Int,
    val workSeconds: Int,
    val restSeconds: Int = 0,
    val kcal: Double = 0.0,
    /** Sets actually finished. A block cut short logs what happened, not what was planned. */
    val completedSets: Int = sets,
    /** True when the block was skipped and earned no volume. */
    val skipped: Boolean = false,
    /**
     * True when the block is conditioning rather than strength work. A run credits no
     * muscle volume: it is training, but it is not sets for a band, and counting it made a
     * cardio day read as a leg day. Sessions logged before this field existed read as false.
     */
    val cardio: Boolean = false
) {
    val creditedSets: Int get() = if (skipped) 0 else completedSets
}

@Serializable
data class LoggedSession(
    val date: String,
    val blocks: List<LoggedBlock>,
    /** Set when the session came from a program, which is what adherence counts. */
    val programId: String = "",
    val week: Int = 0,
    val dayLabel: String = "",
    /**
     * The difficulty the session was run at, taken from the plan rather than guessed
     * afterwards from a set count. The next day reads this to decide whether yesterday
     * was hard; sessions logged before this field existed read as Intermediate.
     */
    val difficulty: Difficulty = Difficulty.Intermediate
) {
    val day: LocalDate get() = LocalDate.parse(date)
    val kcal: Double get() = blocks.sumOf { it.kcal }
    val workSeconds: Int get() = blocks.sumOf { it.workSeconds }
    val sets: Int get() = blocks.sumOf { it.creditedSets }

    companion object {
        fun of(day: LocalDate, blocks: List<LoggedBlock>) = LoggedSession(day.toString(), blocks)
    }
}

enum class BalanceStatus { Short, OnTrack, High }

/**
 * Weekly training volume per muscle.
 *
 * A muscle counts its working sets when it is the primary mover and half of them
 * when it assists, so a push-up adds to chest and a little to triceps. The bands
 * are ordinary training-volume guidance, not numbers from the dataset.
 *
 * The back band is wider than a single-muscle band because the shipped library
 * maps both lats and middle back onto [Muscle.Back]; the same training now
 * credits roughly twice the sets it used to, and the band follows the data
 * rather than reporting his back as permanently overtrained.
 */
object Balance {
    val targets: Map<Muscle, IntRange> = mapOf(
        Muscle.Chest to 10..20,
        Muscle.Back to 16..30,
        Muscle.Quadriceps to 10..20,
        Muscle.Glutes to 10..20,
        Muscle.Hamstrings to 8..16,
        Muscle.Shoulders to 8..18,
        Muscle.Core to 6..16,
        Muscle.Biceps to 6..14,
        Muscle.Triceps to 6..14,
        Muscle.Calves to 6..14,
        Muscle.Trapezius to 6..14,
        Muscle.Adductors to 4..12,
        Muscle.LowerBack to 4..12,
        Muscle.Forearms to 3..10,
        Muscle.Tibialis to 3..10,
        Muscle.Neck to 3..8
    )

    fun weekStart(day: LocalDate): LocalDate = day.with(DayOfWeek.MONDAY)

    fun credits(block: LoggedBlock): Map<Muscle, Double> {
        val sets = block.creditedSets
        if (sets <= 0) return emptyMap()
        // Conditioning is not strength volume: a run has a primary muscle in the dataset,
        // and crediting it filled the quadriceps band with minutes rather than sets.
        if (block.cardio) return emptyMap()
        val out = mutableMapOf<Muscle, Double>()
        block.primary.forEach { out[it] = (out[it] ?: 0.0) + sets }
        block.secondary.filter { it !in block.primary }
            .forEach { out[it] = (out[it] ?: 0.0) + sets * 0.5 }
        return out
    }

    /** Sets per muscle inside the week that contains [weekOf]. */
    fun weekly(sessions: List<LoggedSession>, weekOf: LocalDate): Map<Muscle, Double> {
        val start = weekStart(weekOf)
        val end = start.plusDays(7)
        val totals = mutableMapOf<Muscle, Double>()
        sessions
            .filter { !it.day.isBefore(start) && it.day.isBefore(end) }
            .flatMap { it.blocks }
            .forEach { block ->
                credits(block).forEach { (muscle, sets) ->
                    totals[muscle] = (totals[muscle] ?: 0.0) + sets
                }
            }
        return totals
    }

    /**
     * Minutes of conditioning inside the week that contains [weekOf].
     *
     * This is what the generator reads to decide whether today still needs a conditioning
     * block, so it counts the work actually logged, not what a session was planned to be.
     */
    fun cardioMinutes(sessions: List<LoggedSession>, weekOf: LocalDate): Int {
        val start = weekStart(weekOf)
        val end = start.plusDays(7)
        return sessions
            .filter { !it.day.isBefore(start) && it.day.isBefore(end) }
            .flatMap { it.blocks }
            .filter { it.cardio && !it.skipped }
            .sumOf { it.workSeconds } / 60
    }

    /** How far each muscle still is from the bottom of its band. */
    fun deficits(weekly: Map<Muscle, Double>): Map<Muscle, Double> = Muscle.entries.associateWith { muscle ->
        val floor = targets.getValue(muscle).first
        max(0.0, floor - (weekly[muscle] ?: 0.0))
    }

    fun status(muscle: Muscle, sets: Double): BalanceStatus {
        val band = targets.getValue(muscle)
        // Read against the number the row prints. Half sets come from the assisting muscle, so
        // 9.5 prints as "10 sets, band 10-20"; a status taken from the unrounded total put
        // "short of the band" on that line, beside the 10 that says otherwise.
        val shown = sets.roundToInt()
        return when {
            shown < band.first -> BalanceStatus.Short
            shown > band.last -> BalanceStatus.High
            else -> BalanceStatus.OnTrack
        }
    }

    /** Muscles worth leading today's session with, biggest gap first. */
    fun shortlist(weekly: Map<Muscle, Double>, limit: Int = 3): List<Pair<Muscle, Double>> =
        deficits(weekly)
            .filterValues { it > 0.0 }
            .entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key to it.value }

    /** Muscles the shipped library can actually train, in the order the UI shows them. */
    fun covered(library: List<Exercise>): List<Muscle> {
        val present = library.flatMap { it.primary }.toSet()
        return Muscle.entries.filter { it in present }
    }
}

object SessionLog {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(sessions: List<LoggedSession>): String =
        json.encodeToString(ListSerializer(LoggedSession.serializer()), sessions)

    /**
     * The log as this build can read it, and whether anything was left behind.
     * [dropped] is true when the stored text held a record this build cannot read, or was not a log
     * at all. The write path reads it before it saves: a log this build could not read in full is
     * not one it may write over, or one unreadable record takes every session with it.
     */
    data class Read(val sessions: List<LoggedSession>, val dropped: Boolean)

    /**
     * One record the app cannot read costs that record, not the log. Decoding the whole string at
     * once returned an empty list for a single bad entry, and the next session saved over the
     * history it had just failed to read.
     */
    fun read(text: String): Read {
        if (text.isBlank()) return Read(emptyList(), dropped = false)
        val rows = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonArray
            ?: return Read(emptyList(), dropped = true)
        var dropped = false
        val sessions = rows.mapNotNull { row ->
            val session = runCatching { json.decodeFromJsonElement(LoggedSession.serializer(), row) }
                .getOrNull()
                // The screens read .day on every session they are given. A date that does not parse
                // throws there, so a record the app cannot place in time is not one it can show.
                ?.takeIf { runCatching { LocalDate.parse(it.date) }.isSuccess }
            if (session == null) dropped = true
            session
        }
        return Read(sessions, dropped)
    }

    fun decode(text: String): List<LoggedSession> = read(text).sessions

    fun from(session: Session, weightKg: Double): LoggedSession = LoggedSession(
        date = session.day.toString(),
        blocks = session.blocks.map { block ->
            LoggedBlock(
                slug = block.exercise.slug,
                name = block.exercise.name,
                primary = block.exercise.primary,
                secondary = block.exercise.secondary,
                sets = block.sets,
                workSeconds = block.workSeconds,
                restSeconds = block.clockSeconds - block.workSeconds,
                kcal = Energy.kcal(
                    block.exercise.met,
                    weightKg,
                    block.workSeconds,
                    block.clockSeconds - block.workSeconds
                ),
                cardio = block.exercise.category == Category.Cardio
            )
        },
        programId = session.programId,
        week = session.week,
        dayLabel = session.title
    )
}
