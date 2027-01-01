package dev.cadence.app

import dev.cadence.core.Profile
import dev.cadence.core.SessionRun

/**
 * The end of a session: write it, and say whether it was written.
 *
 * The app used to do this inline in the run screen's `onFinish` and throw the answer away, so a
 * save the store refused left the person on Today believing they had trained. The answer is the
 * point of this function: Today reads it and says something when it is false.
 *
 * The program only moves on when the session was written. A session that could not be saved is not
 * one the program may count, or the app's own record of the week would disagree with the log, and
 * the week would move on around a session that does not exist.
 */
fun endSession(store: Store, run: SessionRun, profile: Profile): Boolean {
    val logged = run.log(profile.weightKg)
    // No completed sets is not a refusal: there was nothing to save, and saying "not saved" about
    // an empty session would be the app complaining about nothing.
    if (logged.blocks.none { it.completedSets > 0 }) return true
    val written = store.log(logged.copy(difficulty = profile.maxDifficulty))
    if (written && run.session.programId.isNotEmpty()) store.advanceProgram(run.session.programId)
    return written
}
