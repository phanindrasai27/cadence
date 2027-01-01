package dev.cadence.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The card about an unreadable log is the store's condition, not the memory of an event.
 *
 * The defect this is written against (#236): the card was driven by a remembered boolean set when a
 * save was refused. That reports a moment rather than a state - the unreadable log is still there
 * on the next launch and the boolean is not - so the person saw the explanation once, closed the
 * app, reopened it to an empty history, and nothing said why. An unparseable log reads as nothing,
 * and the one path where the app knowingly keeps no sessions was the path where the explanation
 * disappeared.
 *
 * These two tests host the real app root, so they are about the derivation rather than about a
 * parameter: a single test that passes the flag would have been green against the broken version.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
class LogUnreadableCardTest {

    @get:Rule
    val compose = createComposeRule()

    private val application get() = RuntimeEnvironment.getApplication()
    private fun prefs() = application.getSharedPreferences("cadence", 0)

    private fun hostApp() {
        compose.setContent {
            CadenceTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CadenceApp()
                }
            }
        }
        // The day is assembled off the main thread, so wait for the screen the card sits on
        // rather than for the composition to be idle.
        compose.waitUntil(15_000) {
            compose.onAllNodesWithText("Slept fine", substring = true).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithText("Short night", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `a log this build cannot read says so at launch, with no session in between`() {
        prefs().edit().putString("log", """{"date": "2026-12-22", "blocks": [""").commit()

        hostApp()

        compose.onNodeWithText(LOG_UNREADABLE_TITLE, substring = true).assertExists()
    }

    @Test
    fun `a log this build can read says nothing about reading it`() {
        prefs().edit().remove("log").commit()

        hostApp()

        compose.onNodeWithText(LOG_UNREADABLE_TITLE, substring = true).assertDoesNotExist()
    }
}
