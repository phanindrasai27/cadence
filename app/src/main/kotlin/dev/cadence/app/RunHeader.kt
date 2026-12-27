package dev.cadence.app

import dev.cadence.core.SessionRun

/**
 * The sub-line under "EXERCISE n OF m", as one function rather than an expression inside the
 * screen.
 *
 * It is here so a test can read it. The line was the third way the runner and the bar disagreed:
 * during the cool-down the header said "8 of 8 sets done" while the bar sat at nine tenths with a
 * minute still owed, and during the warm-up it said "0 of 8" while a part was under way. Both are
 * true statements about sets and both misstate how far through the session he is, because the bar
 * counts parts. The line is now the phase at the two ends and the set count only in the work
 * rounds, and RunPromiseTest holds it to that.
 */
internal fun runSubLine(run: SessionRun): String = when {
    run.current == null -> "${run.totalSets} sets logged"
    run.phase == SessionRun.Phase.Warmup -> "Warm-up"
    run.phase == SessionRun.Phase.Cooldown -> "Cool-down"
    else -> "${run.doneSets} of ${run.totalSets} sets done"
}
