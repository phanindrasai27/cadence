package dev.cadence.core

/**
 * One conditioning session, prescribed as the shape it is rather than as a movement and a
 * duration.
 *
 * The reason this type exists: "High Knees, 8 minutes" is a movement and a number, and a person
 * reading it still has to invent the session. A steady walk, a run with walking recoveries and a
 * set of short intervals are different sessions, and the difference has to survive into what the
 * app prescribes or the mode is only a label.
 */
data class Conditioning(
    val warmupSeconds: Int,
    val rounds: Int,
    val workSeconds: Int,
    val recoverySeconds: Int,
    val cooldownSeconds: Int
) {
    /** The work and the recovery between the rounds. The last round has nothing after it. */
    val workClockSeconds: Int get() = rounds * workSeconds + (rounds - 1) * recoverySeconds

    /** What the whole session takes, warm-up and cool-down included. */
    val clockSeconds: Int get() = warmupSeconds + workClockSeconds + cooldownSeconds

    /**
     * The warm-up and the cool-down in words, for the row and the caption, so one row carries
     * the whole prescription rather than the rounds alone.
     */
    val structure: String
        get() {
            // One unit for both parts. "warm-up 90 s, cool-down 1 min" is two measures of the same
            // kind of thing in one line, and this is the line a person reads every day. Minutes
            // when both are whole minutes, seconds otherwise, because a 90-second warm-up and a
            // one-minute cool-down cannot both be whole minutes.
            val wholeMinutes = warmupSeconds % 60 == 0 && cooldownSeconds % 60 == 0
            fun words(seconds: Int): String =
                if (wholeMinutes) "${seconds / 60} min" else "$seconds s"
            return listOf(
                if (warmupSeconds > 0) "warm-up ${words(warmupSeconds)}" else "",
                if (cooldownSeconds > 0) "cool-down ${words(cooldownSeconds)}" else ""
            ).filter { it.isNotBlank() }.joinToString(", ")
        }
}

/**
 * How a cardio movement is trained.
 *
 * Not a category, because every one of these is cardio: the library's own `patterns` say Cardio
 * for all thirty-five records, and that is exactly the field that cannot tell a walk from a
 * rower. This is the distinction the prescription needs and the dataset does not carry.
 */
enum class ConditioningMode(
    /**
     * What the mode is called where a person reads it. The constant's name is an identifier and
     * "ShortIntervals" is not a word anyone says, so the label is written once here rather than
     * derived by splitting capitals, which would turn Hiit into "Hiit".
     */
    val label: String
) {
    /** One continuous effort: a walk, a hike. */
    Steady("Steady"),

    /** Effort and a walking recovery: running, the treadmill. */
    RunWalk("Run/walk"),

    /** Long efforts with short easy spells: a bike, an elliptical. */
    LongIntervals("Long intervals"),

    /** Short hard efforts: a rower, a stair climb. */
    ShortIntervals("Short intervals"),

    /** Repeats with rest between them: a pool. */
    Sets("Sets"),

    /** Very short efforts, many rounds: a rope, burpees, jacks. */
    Hiit("HIIT"),

    /** A cardio record that is none of the above. */
    Mixed("Mixed");

    companion object {
        /**
         * The mode a library record declares. It is data, not inference: `mode` is written into
         * library.json by the builder from a table keyed by id, because a name is not a reliable
         * way to tell a prowler push from a rowing machine ("prowler" contains "row") and a
         * missed keyword silently prescribes the wrong session.
         */
        fun parse(value: String?): ConditioningMode? =
            entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) }
    }
}

/**
 * The prescription per mode, and the rule that fits it into the room a session has.
 *
 * Rounds scale with the room. The warm-up, the cool-down and the ratio between work and recovery
 * belong to the mode and do not scale: a steady walk that turned into intervals to fill a longer
 * session would be a different prescription wearing the same name.
 */
object ConditioningPrescriptions {

    private data class Shape(
        val warmupSeconds: Int,
        val workSeconds: Int,
        val recoverySeconds: Int,
        val minRounds: Int,
        val maxRounds: Int,
        val cooldownSeconds: Int
    )

    /**
     * Seven shapes, and they differ in kind, not only in label. At the 540 seconds a
     * twenty-minute session gives conditioning they come out as: a 300-second walk with no
     * recovery; two 120-second runs with a minute of walking between; two 150-second bike
     * efforts; five 60-second rows with 30 seconds between; three 90-second swim repeats; seven
     * 30-second bursts; three 100-second mixed efforts. The ratios are what make them different
     * sessions, and they are coaching defaults rather than values from the dataset.
     */
    private val shapes: Map<ConditioningMode, Shape> = mapOf(
        ConditioningMode.Steady to Shape(warmupSeconds = 60, workSeconds = 300, recoverySeconds = 0, minRounds = 1, maxRounds = 4, cooldownSeconds = 60),
        ConditioningMode.RunWalk to Shape(warmupSeconds = 90, workSeconds = 120, recoverySeconds = 60, minRounds = 2, maxRounds = 8, cooldownSeconds = 60),
        ConditioningMode.LongIntervals to Shape(warmupSeconds = 60, workSeconds = 150, recoverySeconds = 60, minRounds = 2, maxRounds = 6, cooldownSeconds = 60),
        ConditioningMode.ShortIntervals to Shape(warmupSeconds = 60, workSeconds = 60, recoverySeconds = 30, minRounds = 3, maxRounds = 12, cooldownSeconds = 60),
        ConditioningMode.Sets to Shape(warmupSeconds = 60, workSeconds = 90, recoverySeconds = 60, minRounds = 2, maxRounds = 8, cooldownSeconds = 60),
        ConditioningMode.Hiit to Shape(warmupSeconds = 60, workSeconds = 30, recoverySeconds = 30, minRounds = 4, maxRounds = 16, cooldownSeconds = 60),
        ConditioningMode.Mixed to Shape(warmupSeconds = 60, workSeconds = 100, recoverySeconds = 40, minRounds = 2, maxRounds = 10, cooldownSeconds = 60)
    )

    /** Every mode the app can prescribe, so a test can walk them rather than list them. */
    fun modes(): List<ConditioningMode> = shapes.keys.toList()

        /**
     * The prescription for [mode] inside [availableSeconds], or null when even its shortest
     * version does not fit. A mode that does not fit is not replaced by another mode: the caller
     * plans no conditioning rather than a session of a kind it did not ask for.
     */
    fun forMode(mode: ConditioningMode, availableSeconds: Int): Conditioning? {
        val shape = shapes[mode] ?: return null
        fun clock(rounds: Int): Int =
            shape.warmupSeconds + rounds * shape.workSeconds +
                (rounds - 1) * shape.recoverySeconds + shape.cooldownSeconds
        if (clock(shape.minRounds) > availableSeconds) return null
        // A shape with no recovery between its rounds has one round. Two rounds with nothing
        // between them is one longer effort with a line break in it, and the app printed it as
        // "2 x 5 min" on a thirty-minute day, which is a walk in sets of five minutes that nobody
        // would do. The room goes into the effort instead, which is what steady means.
        if (shape.recoverySeconds == 0) {
            val effort = (availableSeconds - shape.warmupSeconds - shape.cooldownSeconds)
                .coerceAtLeast(shape.workSeconds)
            return Conditioning(
                warmupSeconds = shape.warmupSeconds,
                rounds = 1,
                workSeconds = effort,
                recoverySeconds = 0,
                cooldownSeconds = shape.cooldownSeconds
            )
        }
        var rounds = shape.maxRounds
        while (rounds > shape.minRounds && clock(rounds) > availableSeconds) rounds--
        return Conditioning(
            warmupSeconds = shape.warmupSeconds,
            rounds = rounds,
            workSeconds = shape.workSeconds,
            recoverySeconds = shape.recoverySeconds,
            cooldownSeconds = shape.cooldownSeconds
        )
    }
}
