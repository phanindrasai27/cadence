package dev.cadence.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The plain compose rule can host a screen in this repo.
 *
 * It could not before: `ui-test-manifest` was declared `testImplementation`, and Robolectric
 * reads the app's merged debug manifest, so the host ComponentActivity was never declared and
 * `createComposeRule()` failed with "Unable to resolve activity for ComponentActivity". Anyone
 * writing an interaction test here hit that and concluded the app could not be tested. The fix
 * is one line in app/build.gradle.kts; this test is what says the line is still doing its job.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PlainComposeHostTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aScreenCanBeHostedAndRead() {
        compose.setContent {
            CadenceTheme {
                ProgressScreen(
                    sessions = emptyList(),
                    today = LocalDate.of(2026, 12, 24),
                    active = null,
                    program = null,
                    mornings = 0,
                    hasWeight = true,
                    onBack = {}
                )
            }
        }
        compose.waitForIdle()
        val nodes = compose.onAllNodesWithText("Progress", substring = true).fetchSemanticsNodes()
        assertTrue("the plain compose rule hosted nothing", nodes.isNotEmpty())
    }
}
