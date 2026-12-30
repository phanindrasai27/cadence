package dev.cadence.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import android.app.NotificationManager
import android.os.Looper
import java.time.Duration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.cadence.core.Catalog
import dev.cadence.core.Exercise
import dev.cadence.core.PlannedBlock
import dev.cadence.core.Profile
import dev.cadence.core.Session
import dev.cadence.core.SessionRun
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The rest countdown belongs to the session, so ending the session must end it.
 *
 * The defect this is written against: the screen held the timer and the service held the
 * countdown, and nothing stopped the service when the screen went away. Ending a session during a
 * rest left a foreground service counting down to a phone that had finished training, and it then
 * posted "Rest over" at the person who had already put the phone down.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h700dp-xxhdpi")
class RestOutlivesSessionTest {

    @get:Rule
    val compose = createComposeRule()

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight"))

    private val exercise: Exercise = Catalog.bundled().first { it.met > 0 && !it.timed }

    /** Two exercises with a rest between the sets, so a rest is running before the session ends. */
    private fun session(): Session {
        val blocks = listOf(
            PlannedBlock(exercise, sets = 3, reps = 10, restSeconds = 60),
            PlannedBlock(exercise.copy(slug = exercise.slug + "-second", name = exercise.name + " (second)"), sets = 3, reps = 10, restSeconds = 60)
        )
        return Session(
            day = LocalDate.of(2026, 12, 23),
            blocks = blocks,
            workSeconds = blocks.sumOf { it.workSeconds },
            clockSeconds = blocks.sumOf { it.clockSeconds },
            kcal = 0.0
        )
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `ending the session stops the rest that was running`() {
        val run = SessionRun(session())
        val application = RuntimeEnvironment.getApplication()
        var running by mutableStateOf(true)

        compose.setContent {
            CadenceTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (running) {
                        RunScreen(
                            run = run,
                            profile = profile,
                            alternatives = { emptyList() },
                            hasWeight = true,
                            onFinish = { running = false },
                            onQuit = { running = false }
                        )
                    } else {
                        androidx.compose.material3.Text("today")
                    }
                }
            }
        }

        compose.waitUntilAtLeastOneExists(hasText("Set done"), 10_000)
        compose.onNodeWithText("Set done").performClick()
        // The rest is running: the screen offers to skip it, and the service was started.
        compose.waitUntilAtLeastOneExists(hasText("Skip rest"), 10_000)
        val started = shadowOf(application).nextStartedService
        assertNotNull("the rest never reached the service, so this test proves nothing", started)

        // End the session the way the app ends one: the screen goes away.
        compose.onNodeWithText("End").performClick()
        compose.waitUntilAtLeastOneExists(hasText("End and log"), 10_000)
        compose.onNodeWithText("End and log").performClick()
        compose.waitUntilAtLeastOneExists(hasText("today"), 10_000)
        compose.waitForIdle()

        val stopped = shadowOf(application).nextStoppedService
        assertNotNull(
            "the session ended during a rest and nothing stopped the rest service: it keeps " +
                "counting down and then posts \"Rest over\" after the session is over",
            stopped
        )
        assertEquals(RestService::class.java.name, stopped.component?.className)

        // Stopping the service is only half of it: the person is not waiting for a buzz after the
        // session is over. Let the rest's whole length pass, and check that nothing was started
        // again and nothing was posted to the phone.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(120))
        assertNull(
            "the rest was started again after the session ended",
            shadowOf(application).nextStartedService
        )
        val manager = application.getSystemService(NotificationManager::class.java)
        val posted = shadowOf(manager).allNotifications
        assertTrue("a rest notification was posted after the session ended: $posted", posted.isEmpty())
    }
}
