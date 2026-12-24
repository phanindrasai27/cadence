package dev.cadence.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import dev.cadence.core.ActiveProgram
import dev.cadence.core.Builtin
import dev.cadence.core.Catalog
import dev.cadence.core.Exercise
import dev.cadence.core.LibraryIndex
import dev.cadence.core.Profile
import dev.cadence.core.ProgramResolver
import dev.cadence.core.Programs
import dev.cadence.core.SessionRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/**
 * Two rules the screens now hold, tested by driving them rather than by reading them.
 *
 * The first: the back arrow on Setup is the exit a thumb reaches without scrolling past the
 * credits block, so it must keep what was set. Before this, back left the screen and the change
 * went with it, silently.
 *
 * The second: no weight, no energy figure. Store states it ("False until he sets it, so the app
 * never shows energy from a number he never gave") and Progress printed kcal anyway, computed
 * from a 72 kg default the person never entered.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class SetupCommitTest {

    @get:Rule
    val compose = createAndroidComposeRule<ScreenshotActivity>()

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight", "Dumbbell"))
    private val today = LocalDate.of(2026, 12, 24)

    @Test
    fun backFromSetupKeepsTheWeightHeSet() {
        var saved: Profile? = null
        var left = false
        compose.setContent {
            CadenceTheme {
                SetupScreen(
                    profile = profile,
                    equipmentOptions = LibraryIndex(library).equipmentInUse().filter { it != "Bodyweight" },
                    trainingHour = 18,
                    lateTraining = false,
                    wake = java.time.LocalTime.of(7, 0),
                    bed = java.time.LocalTime.of(23, 0),
                    onSave = { saved = it },
                    onTrainingHour = {},
                    onLateTraining = {},
                    onWake = {},
                    onBed = {},
                    sunset = java.time.LocalTime.of(17, 49),
                    hasSunset = true,
                    onUseLocation = {},
                    onForgetSunset = {},
                    onBack = { left = true }
                )
            }
        }
        compose.waitForIdle()

        // Two taps down: the stepper moves in 2.5 kg steps, so 72 becomes 67.
        compose.onNodeWithText("\u2212").performClick()
        compose.onNodeWithText("\u2212").performClick()
        compose.waitForIdle()

        // The back arrow, not the Save button at the bottom of the scroll.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()

        assertNotNull("back did not commit at all, so the edit was dropped", saved)
        assertEquals("back committed a weight other than the one on screen", 67.0, saved!!.weightKg, 0.001)
        assertEquals("back committed and then did not leave the screen", true, left)
    }

    @Test
    fun progressShowsNoKcalUntilThereIsAWeight() {
        val run = SessionRun(ProgramResolver.resolve(Programs.firstPullUp, 1, 0, library, profile, today).session)
        while (!run.finished) run.completeSet()
        val logged = listOf(run.log(profile.weightKg), run.log(profile.weightKg, today.minusDays(2)))

        compose.setContent {
            CadenceTheme {
                ProgressScreen(
                    sessions = logged,
                    today = today,
                    active = ActiveProgram(
                        programId = Programs.firstPullUp.id,
                        startedOn = "2026-12-07",
                        weekdays = listOf(0, 2, 4)
                    ),
                    program = Programs.firstPullUp,
                    mornings = 3,
                    hasWeight = false,
                    onBack = {}
                )
            }
        }
        compose.waitForIdle()

        val kcalNodes = compose.onAllNodesWithText("kcal", substring = true).fetchSemanticsNodes()
        assertEquals("Progress printed an energy figure from a weight he never gave", 0, kcalNodes.size)
        val rowNodes = compose.onAllNodesWithText("sets", substring = true).fetchSemanticsNodes()
        assertTrue("no session row rendered at all, so the empty kcal check proved nothing", rowNodes.isNotEmpty())
    }
}
