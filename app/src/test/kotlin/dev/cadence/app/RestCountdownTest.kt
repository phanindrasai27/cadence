package dev.cadence.app

import android.os.Looper
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The rest countdown the screen draws and the countdown the notification holds are the same rest,
 * so they have to be the same number.
 *
 * The defect this is written against: the screen held a counter and subtracted one from it every
 * time it looked, while the service held a deadline. Two things followed. A screen that was away
 * for half a minute came back showing a number that was half a minute too high, and when the
 * screen's counter reached zero first it stopped the service - which removed the "Rest over"
 * notification the person was waiting for.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestCountdownTest {

    private val application get() = RuntimeEnvironment.getApplication()

    @Test
    fun `the countdown reads the clock, not the number of times the screen looked`() {
        val timer = RestTimer(application)
        timer.start(60, "Next: push-up")
        assertEquals(60, timer.remaining)

        // The screen was away for thirty seconds: backgrounded, screen off, a paused composition.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        timer.tick()

        assertEquals(
            "the countdown reads ${timer.remaining}s when thirty seconds of the rest are left",
            30,
            timer.remaining
        )
    }

    @Test
    fun `the countdown does not stop the service that holds the alert`() {
        val timer = RestTimer(application)
        timer.start(5, "Next: push-up")
        assertNotNull("the rest never reached the service", shadowOf(application).nextStartedService)

        // Six looks at a five second rest, with no time passed on the clock. The service's deadline
        // has not arrived, so nothing may take the alert away.
        repeat(6) { timer.tick() }

        assertNull(
            "the screen's counter stopped the service, which removes the \"Rest over\" alert the " +
                "person is waiting for",
            shadowOf(application).nextStoppedService
        )
    }
}
