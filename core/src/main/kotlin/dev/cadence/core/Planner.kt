package dev.cadence.core

import java.time.LocalDate
import kotlin.math.roundToInt

/** What the app knows about the person training. */
data class Profile(
    val weightKg: Double = 70.0,
    val minutes: Int = 20,
    val maxDifficulty: Difficulty = Difficulty.Intermediate,
    val equipment: Set<String> = setOf(Equipment.Bodyweight)
)

/** One exercise in a session, with the prescription for today. */
data class PlannedBlock(
    val exercise: Exercise,
    val sets: Int,
    val reps: Int,
    val restSeconds: Int,
    /** Per-set duration for work measured in seconds rather than reps. 0 means reps. */
    val seconds: Int = 0,
    /** What the slot is for, when a program names it ("Main push", "Intervals"). */
    val role: String = "",
    /**
     * A conditioning block is one block with a shape inside it: a warm-up before the rounds and
     * a cool-down after them. Both count as working time, and neither has rest around it.
     */
    val warmupSeconds: Int = 0,
    val cooldownSeconds: Int = 0,
    /** The warm-up and the cool-down in words, for the row and the caption. Empty otherwise. */
    val structure: String = ""
) {
    val sides: Int get() = if (exercise.unilateral) 2 else 1

    val timed: Boolean get() = seconds > 0

    /** Working time only: reps at [tempo], both sides for a unilateral move, or the hold. */
    val workSeconds: Int
        get() = if (timed) sets * seconds + warmupSeconds + cooldownSeconds
        else (sets * reps * sides * tempo).roundToInt()

    /** Working time plus the rest between sets; the last set needs no rest after it. */
    val clockSeconds: Int get() = workSeconds + (sets - 1) * restSeconds

    /** Seconds of work per rep: a controlled rep, faster for a jump. */
    val tempo: Double
        get() = if (exercise.patterns.any { it == Pattern.Plyometric }) Planner.FAST_TEMPO else Planner.TEMPO

    /**
     * What the row reads: "3 × 8", "3 × 8 /side", "4 × 60s", and a duration for a single effort.
     *
     * "1 × 690s" is a set of a set, and for a steady conditioning block it is also the wrong
     * shape: there is one effort and it lasts eleven and a half minutes.
     */
    val prescription: String
        get() = when {
            timed && sets == 1 -> duration(seconds)
            timed -> "$sets × ${seconds}s"
            exercise.unilateral -> "$sets × $reps /side"
            else -> "$sets × $reps"
        }

    private fun duration(seconds: Int): String {
        val minutes = seconds / 60
        val rest = seconds % 60
        return when {
            minutes == 0 -> "$rest s"
            rest == 0 -> "$minutes min"
            else -> "$minutes min $rest s"
        }
    }
}

data class Session(
    val day: LocalDate,
    val blocks: List<PlannedBlock>,
    val workSeconds: Int,
    val clockSeconds: Int,
    val kcal: Double,
    /** Where the session came from: a program, a custom plan, or the generator. */
    val source: SessionSource = SessionSource.Generated,
    val title: String = "",
    val programId: String = "",
    val week: Int = 0
) {
    val minutes: Int get() = (clockSeconds + 30) / 60
    val muscles: List<Muscle> get() = blocks.flatMap { it.exercise.primary }.distinct()
    val sets: Int get() = blocks.sumOf { it.sets }
    val isEmpty: Boolean get() = blocks.isEmpty()

    /** True when any block's energy is an estimate rather than a measured MET. */
    val energyEstimated: Boolean get() = blocks.any { it.exercise.energyEstimated }
}

enum class SessionSource {
    /** Built by [Planner] from the week's gaps. */
    Generated,

    /** A day of a program. */
    Program,

    /** A day of a plan he built himself. */
    Custom
}

/**
 * Energy from MET values.
 *
 * kcal per minute = MET * 3.5 * kg / 200, the standard MET definition. Working
 * time uses the exercise's own MET; rest is billed at a resting rate so a
 * session that rests a lot is not silently cheap.
 */
object Energy {
    /**
     * What a minute of standing between sets costs. Not from the dataset: the
     * ordinary resting rate, so the rest a session makes you take is not billed
     * at zero and the session total is not silently a third too low.
     */
    const val REST_MET = 1.5

    fun kcalPerMinute(met: Double, weightKg: Double): Double = met * 3.5 * weightKg / 200.0

    fun kcal(met: Double, weightKg: Double, workSeconds: Int, restSeconds: Int = 0): Double =
        kcalPerMinute(met, weightKg) * (workSeconds / 60.0) +
            kcalPerMinute(REST_MET, weightKg) * (restSeconds / 60.0)
}

object Planner {
    /** A controlled repetition: down and up, about three seconds. */
    const val TEMPO = 3.0

    /** Plyometric work is quicker than a controlled strength rep. */
    const val FAST_TEMPO = 2.0

    const val REST_SECONDS = 45

    /** A session is exercises, not a fixed number of them: longer asks need more blocks. */
    private fun maxBlocks(minutes: Int): Int = (minutes / 3).coerceIn(5, 14)

    /**
     * Movements the muscle queue never asks for. Mobility and stretching are not training
     * volume, a carry has no rep prescription worth guessing, and cardio is not a muscle:
     * it is added deliberately by [plan] when the week is short of it, so letting the queue
     * pick it would both displace strength work and credit a muscle for a run.
     */
    private val skippedPatterns = setOf(Pattern.Mobility, Pattern.Stretch, Pattern.Cardio, Pattern.Carry)

    /**
     * Minutes of conditioning a week should carry before the generator stops adding it.
     *
     * A coaching default, not a number from the dataset: ordinary guidance for a mixed
     * programme is 75-150 minutes of moderate work a week, and a phone session of about
     * twenty minutes cannot carry that alone. Thirty is the share the app asks the daily
     * session for, so a week of short sessions still adds up to something.
     */
    const val CONDITIONING_TARGET_MINUTES = 30

    /**
     * The role [plan] puts on the conditioning block it adds, and the only thing that tells that
     * block apart from a cardio block a program or a plan brought with it. The day screen reads it
     * to decide whether the session ends with a finisher worth naming, so the definition lives
     * where the block is built rather than as a matching literal in the UI: two literals that
     * happen to agree drift the day one side is edited, and the caption would then name a block
     * nobody added or stop naming the one that is there.
     */
    const val CONDITIONING_ROLE = "Conditioning"

    /**
     * The share of a session conditioning may take. A session that is half conditioning is a
     * conditioning session with strength work attached, which is not what the generator is for;
     * this is the ceiling that keeps the finisher a finisher.
     */
    private const val CONDITIONING_SHARE = 0.45

    /** Exercises this profile can actually do today, in the movements the queue asks for. */
    fun eligible(
        catalog: List<Exercise>,
        profile: Profile,
        skip: Set<Pattern> = skippedPatterns
    ): List<Exercise> = catalog.filter { ex ->
        profile.maxDifficulty.allows(ex.difficulty) &&
            profile.equipment.containsAll(ex.equipment) &&
            ex.patterns.none { it in skip }
    }

    /**
     * Build today's session.
     *
     * [shortOn] is the weekly gap per muscle from [Balance]; the session leans on
     * whatever the week is missing. The result is deterministic for a given day,
     * profile and gap, so the same session comes back all day without storing it.
     */
    fun plan(
        catalog: List<Exercise>,
        profile: Profile,
        day: LocalDate,
        shortOn: Map<Muscle, Double> = emptyMap(),
        recent: Set<String> = emptySet(),
        restedMuscles: Set<Muscle> = emptySet(),
        cardioMinutesThisWeek: Int = 0
    ): Session {
        val pool = eligible(catalog, profile)
        if (pool.isEmpty()) return Session(day, emptyList(), 0, 0, 0.0)

        val targetSeconds = profile.minutes * 60
        // Muscles trained in the last two days go to the back of the queue: they are
        // still available if the session needs more work than the rested ones can
        // fill, but they do not lead the day.
        val byGap = compareByDescending<Muscle> { shortOn[it] ?: 0.0 }
            .thenBy { rotationKey(day, it.name) }
        val queue = (
            Muscle.entries.filter { it !in restedMuscles }.sortedWith(byGap) +
                Muscle.entries.filter { it in restedMuscles }.sortedWith(byGap)
            ).toMutableList()

        val used = mutableSetOf<String>()
        val usedPatterns = mutableSetOf<Pattern>()
        val usedForces = mutableSetOf<Force>()
        val load = mutableMapOf<Muscle, Double>()
        val picks = mutableListOf<PlannedBlock>()
        var clock = 0

        val blockLimit = maxBlocks(profile.minutes)
        // Conditioning is due when the week is short of it and the mode's shortest prescription
        // fits inside the share of the session it may take. The prescription is the mode's own
        // (ConditioningPrescriptions): a walk is one effort, a run is efforts with walking
        // recoveries, a rope is many short bursts. What the room decides is the number of
        // rounds, never the shape.
        //
        // The room is 45% of the session, so at twenty minutes it is 540 seconds and anything
        // shorter keeps the strength work and goes without. An earlier version of this rule was
        // a single fixed block of 540 seconds and its commit message claimed a twelve-minute
        // floor. Twelve was never the rule. That message is not on main to edit, because the
        // branch was squashed into f87ce07 through #163, so the correction lives here instead.
        // The tests pin what is: `a session too short to hold both keeps the strength work`
        // plans ten minutes and expects no conditioning.
        val conditioningRoom = (targetSeconds * CONDITIONING_SHARE).toInt()
        val conditioningExercise = if (cardioMinutesThisWeek < CONDITIONING_TARGET_MINUTES) {
            eligible(catalog, profile, skip = skippedPatterns - Pattern.Cardio)
                .filter { it.category == Category.Cardio && it.slug !in used }
                .maxByOrNull { rotationKey(day, it.slug) }
        } else null
        val conditioning = conditioningExercise?.let { exercise ->
            ConditioningPrescriptions.forMode(
                exercise.mode ?: ConditioningMode.Mixed,
                conditioningRoom
            )
        }
        val strengthBudget = targetSeconds
        while (queue.isNotEmpty() && picks.size < blockLimit && clock < strengthBudget) {
            val muscle = queue.removeAt(0)
            val open = pool.filter { it.slug !in used && it.involves(muscle) }
            if (open.isEmpty()) continue
            // Prefer work that does not also hammer a muscle trained in the last two
            // days; fall back to it only when nothing else can fill the slot.
            val fresh = open.filter { candidate -> candidate.primary.none { it in restedMuscles } }
            if (fresh.isEmpty() && muscle in restedMuscles) continue
            val candidates = fresh.ifEmpty { open }

            val best = candidates.maxWith(
                compareBy<Exercise> { score(it, muscle, usedPatterns, usedForces, recent, restedMuscles) }
                    .thenBy { rotationKey(day, it.slug) }
            )

            val block = prescribe(best, profile.minutes)
            picks += block
            used += best.slug
            usedPatterns += best.patterns
            usedForces += best.force
            clock += block.clockSeconds
            load[muscle] = (load[muscle] ?: 0.0) + block.sets

            if ((shortOn[muscle] ?: 0.0) > (load[muscle] ?: 0.0)) queue += muscle
        }

        // A session that overshoots the requested time by more than a quarter is
        // worse than one that lands a little under it.
        while (picks.size > 1 && clock > targetSeconds * 1.15) {
            val dropped = picks.removeAt(picks.lastIndex)
            clock -= dropped.clockSeconds
        }

        // Conditioning, once, when the week is short of it: a warm-up, the rounds the mode
        // prescribes, and a cool-down, as three blocks of the same movement. Three rather than
        // one because a single block can only carry one duration, and the warm-up, the effort
        // and the cool-down are three different durations of the same session. Only the middle
        // block carries CONDITIONING_ROLE, which is what the day screen names and what tells
        // this apart from cardio a program brought with it.
        if (conditioningExercise != null && conditioning != null) {
            // The last strength block can overshoot the budget by a whole block, so the tail
            // gives way until the sequence fits inside the same ceiling the session already
            // lives under. One strength block always stays.
            while (picks.size > 1 && clock + conditioning.clockSeconds > targetSeconds * 1.15) {
                val dropped = picks.removeAt(picks.lastIndex)
                clock -= dropped.clockSeconds
            }
            if (clock + conditioning.clockSeconds <= targetSeconds * 1.15) {
                // One block, one row. The warm-up, the rounds and the cool-down are the shape of
                // the block rather than three rows of the same movement: a person reading the
                // session sees "High Knees, 7 x 30s, warm-up 1 min, cool-down 1 min", and the
                // header counts one exercise because it is one.
                picks += PlannedBlock(
                    exercise = conditioningExercise,
                    sets = conditioning.rounds,
                    reps = 0,
                    restSeconds = conditioning.recoverySeconds,
                    seconds = conditioning.workSeconds,
                    role = CONDITIONING_ROLE,
                    warmupSeconds = conditioning.warmupSeconds,
                    cooldownSeconds = conditioning.cooldownSeconds,
                    structure = conditioning.structure
                )
                used += conditioningExercise.slug
                clock += conditioning.clockSeconds
            }
        }

        val work = picks.sumOf { it.workSeconds }
        val kcal = picks.sumOf {
            Energy.kcal(it.exercise.met, profile.weightKg, it.workSeconds, it.clockSeconds - it.workSeconds)
        }
        return Session(day, picks, work, clock, kcal)
    }

    private fun score(
        ex: Exercise,
        muscle: Muscle,
        patterns: Set<Pattern>,
        forces: Set<Force>,
        recent: Set<String>,
        restedMuscles: Set<Muscle>
    ): Double {
        var s = if (muscle in ex.primary) 3.0 else 1.0
        if (ex.patterns.none { it in patterns }) s += 1.0
        if (ex.force !in forces) s += 0.5
        if (ex.mechanic == Mechanic.Compound) s += 0.5
        if (ex.slug in recent) s -= 4.0
        if (ex.primary.any { it in restedMuscles }) s -= 2.5
        s -= 0.4 * ex.difficulty.ordinal
        return s
    }

    /**
     * Sets and reps for one exercise. Reps follow the movement pattern, which is a
     * coaching default rather than data from the dataset.
     */
    private fun prescribe(ex: Exercise, minutes: Int): PlannedBlock {
        if (ex.timed) {
            val seconds = when (ex.category) {
                Category.Cardio -> 120
                Category.Mobility -> 30
                else -> 30
            }
            val sets = if (minutes >= 40) 3 else 2
            return PlannedBlock(ex, sets, 0, 30, seconds = seconds)
        }
        val reps = when {
            ex.patterns.any { it == Pattern.Plyometric } -> 6
            ex.patterns.any { it == Pattern.Core } -> 12
            ex.patterns.any { it == Pattern.Pull } -> 8
            ex.mechanic == Mechanic.Isolation -> 12
            else -> 10
        }
        val sets = when {
            ex.difficulty == Difficulty.Advanced -> 2
            minutes >= 40 -> 4
            else -> 3
        }
        return PlannedBlock(ex, sets, reps, REST_SECONDS)
    }

    /** Stable pseudo-random key: same day and name always give the same number. */
    internal fun rotationKey(day: LocalDate, name: String): Long {
        var h = day.toEpochDay() * 1_000_003L
        for (c in name) h = h * 31 + c.code
        h = h xor (h ushr 33)
        h *= -0xae502812aa7333L
        h = h xor (h ushr 29)
        return h and 0x7fffffffL
    }
}
