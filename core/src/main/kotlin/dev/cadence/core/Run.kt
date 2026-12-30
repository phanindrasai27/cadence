package dev.cadence.core

import java.time.LocalDate

/**
 * A session being trained, as opposed to a session being planned.
 *
 * It records what actually happened: sets finished, sets skipped, exercises
 * swapped. Everything the log needs comes from here, so a finished session
 * reports the work done rather than the work prescribed.
 */
class SessionRun(val session: Session) {

    /**
     * Where in a block the session is. A conditioning block has three parts: the warm-up, the
     * rounds and the cool-down. Every other block has one.
     */
    enum class Phase { Warmup, Work, Cooldown }

    class BlockRun(val block: PlannedBlock) {
        var completedSets: Int = 0
        var skipped: Boolean = false
        var warmupDone: Boolean = false
        var cooldownDone: Boolean = false
        val done: Boolean
            get() = skipped ||
                (completedSets >= block.sets && (block.cooldownSeconds == 0 || cooldownDone))
    }

    private val runs: MutableList<BlockRun> = session.blocks.map { BlockRun(it) }.toMutableList()

    /** Every block of the session, in order, with what has been done so far. */
    val blocks: List<BlockRun> get() = runs

    var index: Int = 0
        private set

    /** 1-based index of the set about to be done inside the current block. */
    var setIndex: Int = 1
        private set

    /**
     * The rest the set just finished earned, held here because the block it belongs to may not be
     * the current one: the last set of a block moves the runner on before anyone asks.
     */
    private var restNext: Int = 0

    val current: BlockRun? get() = runs.getOrNull(index)

    val finished: Boolean get() = index >= runs.size

    /**
     * The parts of a block that can be finished: a conditioning block's warm-up and cool-down
     * are parts of the session as much as its rounds are, and a progress bar that ignored them
     * reached the end while a minute of cool-down was still to come. The set counts stay sets of
     * work, because that is what "sets" means everywhere else in the app and in the log.
     */
    private fun parts(block: PlannedBlock): Int =
        (if (block.warmupSeconds > 0) 1 else 0) + block.sets + (if (block.cooldownSeconds > 0) 1 else 0)

    val totalParts: Int get() = session.blocks.sumOf { parts(it) }

    val doneParts: Int
        get() = runs.mapIndexed { position, run ->
            // A block he has already left is resolved, not pending. The sets he skipped are never
            // going to be done, so counting them as outstanding left the bar short of its end on a
            // session that was over - with one exercise skipped, or with one left part-way.
            if (position < index) parts(run.block)
            else (if (run.block.warmupSeconds > 0 && run.warmupDone) 1 else 0) + run.completedSets +
                (if (run.block.cooldownSeconds > 0 && run.cooldownDone) 1 else 0)
        }.sumOf { it }

    val totalSets: Int get() = session.blocks.sumOf { it.sets }

    val doneSets: Int get() = runs.sumOf { it.completedSets }

    /** Which part of the current block is being done now. */
    val phase: Phase
        get() {
            val run = current ?: return Phase.Work
            return when {
                run.block.warmupSeconds > 0 && !run.warmupDone -> Phase.Warmup
                run.completedSets < run.block.sets -> Phase.Work
                run.block.cooldownSeconds > 0 && !run.cooldownDone -> Phase.Cooldown
                else -> Phase.Work
            }
        }

    /** How long the part in progress lasts, which is what the runner counts down. */
    val phaseSeconds: Int
        get() {
            val run = current ?: return 0
            return when (phase) {
                Phase.Warmup -> run.block.warmupSeconds
                Phase.Cooldown -> run.block.cooldownSeconds
                Phase.Work -> run.block.seconds
            }
        }

    val progress: Float
        get() = if (totalParts == 0) 0f else (doneParts.toFloat() / totalParts).coerceIn(0f, 1f)

    /** Mark the set just finished. Moves on when the block is complete. */
    fun completeSet() {
        val block = current ?: return
        if (block.skipped) { advance(); return }
        when (phase) {
            Phase.Warmup -> { block.warmupDone = true; restNext = 0 }
            Phase.Cooldown -> { block.cooldownDone = true; restNext = 0; advance() }
            Phase.Work -> {
                block.completedSets = (block.completedSets + 1).coerceAtMost(block.block.sets)
                if (block.completedSets >= block.block.sets) {
                    // The cool-down is the rest of this block, not the next one. With no cool-down
                    // the block is over, and another block behind it still needs a rest first: the
                    // next set is a set of a different exercise.
                    restNext = if (block.block.cooldownSeconds == 0 && index + 1 < runs.size) {
                        block.block.restSeconds
                    } else 0
                    if (block.block.cooldownSeconds == 0) advance()
                } else {
                    setIndex = block.completedSets + 1
                    restNext = block.block.restSeconds
                }
            }
        }
    }

    /** Skip the remaining sets of the current exercise. It earns no volume. */
    fun skipExercise() {
        val block = current ?: return
        // Skipped means nothing of the block was done. A block whose warm-up was walked and then
        // left is cut short: it earned those minutes, and the log must not call it skipped while
        // it carries the work and the energy for them.
        if (block.completedSets == 0 && !block.warmupDone && !block.cooldownDone) block.skipped = true
        restNext = 0
        advance()
    }

    /** Swap the current exercise for another, keeping sets, reps and rest. */
    /**
     * Swap the movement mid-block. The sets already done carry over to the new block:
     * the log records one block per slot, so a fresh BlockRun would erase work that
     * happened, and the week's volume is what the progress maths and the plan adaptation
     * both read. The movement name is the one he finished on, which is the honest reading
     * of "what did you do" when the answer is two sets of one and one of the other.
     */
    fun swap(exercise: Exercise) {
        val at = index
        val block = runs.getOrNull(at) ?: return
        val done = block.completedSets
        val fresh = BlockRun(block.block.copy(exercise = exercise))
        fresh.completedSets = done.coerceAtMost(fresh.block.sets)
        // The warm-up and the cool-down belong to the block, not to the movement. Dropping them
        // sent the runner back to the top of a warm-up that had already been done.
        fresh.warmupDone = block.warmupDone
        fresh.cooldownDone = block.cooldownDone
        runs[at] = fresh
        setIndex = if (fresh.completedSets > 0) fresh.completedSets + 1 else 1
    }

    /**
     * Seconds of rest to run after the set just finished, 0 when there is nothing to rest for.
     *
     * Read after [completeSet], and held rather than recomputed: the set that was finished may
     * have ended its block, and the runner has already moved on to the next exercise by the time
     * the screen asks. A finished block with another behind it earns the block's own rest, which
     * is what the app's "Next: <exercise>" label has always claimed was being offered.
     */
    fun restAfterSet(): Int = restNext

    private fun advance() {
        index += 1
        setIndex = 1
    }

    /** What the session actually was, for the log. */
    fun log(weightKg: Double, day: LocalDate = session.day): LoggedSession {
        val blocks = runs.map { run ->
            val block = run.block
            val sets = if (run.skipped) 0 else run.completedSets
            val work = if (sets == 0 && !run.warmupDone && !run.cooldownDone) 0 else when {
                block.timed -> sets * block.seconds +
                    (if (run.warmupDone) block.warmupSeconds else 0) +
                    (if (run.cooldownDone) block.cooldownSeconds else 0)
                else -> (sets * block.reps * block.sides * block.tempo).toInt()
            }
            val rest = if (sets <= 1) 0 else (sets - 1) * block.restSeconds
            LoggedBlock(
                slug = block.exercise.slug,
                name = block.exercise.name,
                primary = block.exercise.primary,
                secondary = block.exercise.secondary,
                sets = block.sets,
                workSeconds = work,
                restSeconds = rest,
                kcal = Energy.kcal(block.exercise.met, weightKg, work, rest),
                completedSets = sets,
                skipped = run.skipped,
                cardio = block.exercise.category == Category.Cardio
            )
        }
        return LoggedSession(
            date = day.toString(),
            blocks = blocks,
            programId = session.programId,
            week = session.week,
            dayLabel = session.title
        )
    }
}
