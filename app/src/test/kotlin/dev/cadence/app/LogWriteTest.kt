package dev.cadence.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.cadence.core.LoggedBlock
import dev.cadence.core.LoggedSession
import dev.cadence.core.Muscle
import dev.cadence.core.SessionLog
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A log this build cannot read in full is not a log this build may write over.
 *
 * The defect this is written against: the read path dropped what it could not read and the write
 * path then saved a log that held only what was left, so one unreadable record - or a log that is
 * not a log at all - cost every session the person had, permanently, with nothing said. The minimum
 * fix is to make the write refuse: keep the stored text and skip the save, so the person loses the
 * session they just did rather than all of them.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LogWriteTest {

    private val application get() = RuntimeEnvironment.getApplication()
    private fun prefs() = application.getSharedPreferences("cadence", 0)
    private fun stored() = prefs().getString("log", "") ?: ""

    private fun session(date: String = "2026-12-23") = LoggedSession(
        date = date,
        blocks = listOf(
            LoggedBlock("push-up", "Push-Up", listOf(Muscle.Chest), emptyList(), sets = 3, workSeconds = 90)
        )
    )

    @Test
    fun `a log this build cannot read at all is not written over`() {
        val halfWritten = """{"date": "2026-12-22", "blocks": ["""
        prefs().edit().putString("log", halfWritten).commit()

        Store(application).log(session())

        assertEquals(
            "the session saved over a log this build could not read, which takes every session with it",
            halfWritten,
            stored()
        )
    }

    @Test
    fun `a record this build drops does not cost the rest of the log on the next save`() {
        val readable = SessionLog.encode(listOf(session("2026-12-22")))
        // The date is an instant rather than a day: this build cannot place it, so decode drops it.
        val withOneDrop = "[" +
            """{"date":"2026-12-21T10:00:00Z","blocks":[]}""" + "," +
            readable.removePrefix("[")
        prefs().edit().putString("log", withOneDrop).commit()

        Store(application).log(session("2026-12-23"))

        assertEquals(
            "the save rewrote a log that held a record it had dropped, so that record is gone for good",
            withOneDrop,
            stored()
        )
    }
}
