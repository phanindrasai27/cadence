package dev.cadence.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.cadence.core.Catalog
import dev.cadence.core.Exercise
import dev.cadence.core.PlannedBlock
import dev.cadence.core.Profile
import dev.cadence.core.Session
import dev.cadence.core.SessionRun
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A session that could not be saved says so, on the screen, where the person is standing.
 *
 * The defect this is written against: `Store.log` refused a write when it could not read the log,
 * returned `Unit`, and the caller threw the answer away. A person finished a session, tapped
 * "Finish and log it", landed on Today, and the session was never written - they found out by
 * noticing the day said they had not trained. Silent data loss in a training log is the worst
 * failure this app can have, because the log is the only record of the work.
 *
 * The test drives the real button, the real store and the real Today screen. Only the two lines of
 * wiring that `MainActivity` also has are local to the host: the refusal comes back from
 * `endSession`, and Today is given it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
class SessionSaveTest {

    @get:Rule
    val compose = createComposeRule()

    private val application get() = RuntimeEnvironment.getApplication()
    private fun prefs() = application.getSharedPreferences("cadence", 0)
    private fun stored() = prefs().getString("log", "") ?: ""

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight"))
    private val exercise: Exercise = Catalog.bundled().first { it.met > 0 && !it.timed }

    private fun session(programId: String = "") = Session(
        day = LocalDate.of(2026, 12, 23),
        blocks = listOf(PlannedBlock(exercise, sets = 3, reps = 10, restSeconds = 60)),
        workSeconds = 0,
        clockSeconds = 0,
        kcal = 0.0,
        programId = programId
    )

    /** A run taken all the way to its end the way a person takes it, set by set. */
    private fun finishedRun(programId: String = ""): SessionRun {
        val run = SessionRun(session(programId))
        var guard = 0
        while (!run.finished && guard++ < 100) run.completeSet()
        return run
    }

    /** Hosts the run screen, and Today after it, wired the way the activity wires them. */
    private fun host(store: Store, run: SessionRun) {
        compose.setContent {
            CadenceTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var running by remember { mutableStateOf(true) }
                    if (running) {
                        RunScreen(
                            run = run,
                            profile = profile,
                            alternatives = { emptyList() },
                            hasWeight = true,
                            onFinish = {
                                endSession(store, run, profile)
                                running = false
                            },
                            onQuit = { running = false }
                        )
                    } else {
                        TodayScreen(
                            session = null,
                            loggedToday = null,
                            profile = profile,
                            activeProgram = null,
                            active = null,
                            librarySize = 0,
                            needsWeight = false,
                            // The card is the store's condition, not the return value: that is the
                            // point of #236. The real derivation is hosted in LogUnreadableCardTest.
                            logUnreadable = store.logUnreadable(),
                            onSetWeight = {},
                            onStart = {},
                            onSetup = {},
                            onPlans = {},
                            onLibrary = {}
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `a session that could not be saved says so on Today`() {
        val halfWritten = """{"date": "2026-12-22", "blocks": ["""
        prefs().edit().putString("log", halfWritten).commit()

        host(Store(application), finishedRun())

        compose.onNodeWithText("Finish and log it").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Your history cannot be read").assertExists()
        assertEquals(
            "the refused save rewrote a log this build could not read, which takes every session with it",
            halfWritten,
            stored()
        )
    }

    @Test
    fun `a session that saved says nothing about saving and is in the log`() {
        host(Store(application), finishedRun())

        compose.onNodeWithText("Finish and log it").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Your history cannot be read").assertDoesNotExist()
        assertTrue(
            "the session that was written is not in the log: ${stored()}",
            stored().contains("2026-12-23")
        )
    }

    @Test
    fun `a session that could not be saved does not move the program on`() {
        prefs().edit().putString("log", """{"date": "2026-12-22", "blocks": [""").commit()
        val store = Store(application)
        store.startProgram("p1", "2026-12-20", listOf(1, 3, 5))

        assertFalse(endSession(store, finishedRun("p1"), profile))
        assertEquals(
            "the program counted a session that was never written",
            0,
            store.active?.sessionsDone
        )
    }

    @Test
    fun `a session that was written moves the program on`() {
        val store = Store(application)
        store.startProgram("p1", "2026-12-20", listOf(1, 3, 5))

        assertTrue(endSession(store, finishedRun("p1"), profile))
        assertEquals(1, store.active?.sessionsDone)
    }
}
