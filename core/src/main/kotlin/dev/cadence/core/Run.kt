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

    class BlockRun(val block: PlannedBlock) {
        var completedSets: Int = 0
        var skipped: Boolean = false
        val done: Boolean get() = skipped || completedSets >= block.sets
    }

    private val runs: MutableList<BlockRun> = session.blocks.map { BlockRun(it) }.toMutableList()

    /** Every block of the session, in order, with what has been done so far. */
    val blocks: List<BlockRun> get() = runs

    var index: Int = 0
        private set

    /** 1-based index of the set about to be done inside the current block. */
    var setIndex: Int = 1
        private set

    val current: BlockRun? get() = runs.getOrNull(index)

    val finished: Boolean get() = index >= runs.size

    val totalSets: Int get() = session.blocks.sumOf { it.sets }

    val doneSets: Int get() = runs.sumOf { it.completedSets }

    val progress: Float
        get() = if (totalSets == 0) 0f else (doneSets.toFloat() / totalSets).coerceIn(0f, 1f)

    /** Mark the set just finished. Moves on when the block is complete. */
    fun completeSet() {
        val block = current ?: return
        if (block.skipped) { advance(); return }
        block.completedSets = (block.completedSets + 1).coerceAtMost(block.block.sets)
        if (block.completedSets >= block.block.sets) {
            advance()
        } else {
            setIndex = block.completedSets + 1
        }
    }

    /** Skip the remaining sets of the current exercise. It earns no volume. */
    fun skipExercise() {
        val block = current ?: return
        if (block.completedSets == 0) block.skipped = true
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
        runs[at] = fresh
        setIndex = if (fresh.completedSets > 0) fresh.completedSets + 1 else 1
    }

    /** Seconds of rest to run after the set just finished, 0 when the block is done. */
    fun restAfterSet(): Int {
        val block = current ?: return 0
        return if (block.completedSets in 1 until block.block.sets) block.block.restSeconds else 0
    }

    private fun advance() {
        index += 1
        setIndex = 1
    }

    /** What the session actually was, for the log. */
    fun log(weightKg: Double, day: LocalDate = session.day): LoggedSession {
        val blocks = runs.map { run ->
            val block = run.block
            val sets = if (run.skipped) 0 else run.completedSets
            val work = if (sets == 0) 0 else when {
                block.timed -> sets * block.seconds + block.warmupSeconds + block.cooldownSeconds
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
