package dev.cadence.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.cadence.core.Builtin
import dev.cadence.core.Catalog
import dev.cadence.core.Exercise
import dev.cadence.core.Profile
import dev.cadence.core.ProgramResolver
import dev.cadence.core.Programs
import dev.cadence.core.SessionRun
import java.io.File
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * The action band stays where the thumb is, whatever the scroll above it is doing.
 *
 * The defect this is written against: opening the swap list pushed "Set done" below the fold, so a
 * person out of breath had to scroll to finish a set. A render of the default state cannot see it,
 * because the default state is short. This drives the real screen at a short viewport, opens the
 * swap list, scrolls it, and asserts the band's bounds are identical throughout.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h700dp-xxhdpi")
class RunnerBandTest {

    @get:Rule
    val compose = createComposeRule()

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight", "Dumbbell", "Band"))
    private val today = LocalDate.of(2026, 12, 23)

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `the action band does not move when the swap list opens and scrolls`() {
        val session = ProgramResolver.resolve(Programs.firstPullUp, 1, 0, library, profile, today).session
        val run = SessionRun(session)
        // A long list, so the scroll has somewhere to go. The real one is a handful, and the defect
        // only shows when what is above the band is taller than the space it has.
        val many: (Exercise) -> List<Exercise> =
            { exercise -> (1..30).map { exercise.copy(slug = exercise.slug + "-alt-" + it) } }

        compose.setContent {
            RunScreen(
                run = run,
                profile = profile,
                alternatives = many,
                // Passed rather than defaulted: this test is about the action band and the
                // fixture is a 72 kg profile, so the screen under test is the one that shows
                // energy. Naming it here also means removing the default cannot break this file.
                hasWeight = true,
                onFinish = {},
                onQuit = {}
            )
        }

        // Wait for the screen rather than for the clock. Read immediately after setContent,
        // the node can still be missing on a busy machine, and the matcher then throws
        // "could not find any node" - an IllegalArgumentException that says nothing about the
        // action band. That is how this test went red on the first CI run of ac4ef4c and green
        // on the re-run of the same commit (#111).
        compose.waitUntilAtLeastOneExists(hasText("Set done"), 10_000)
        compose.waitForIdle()

        val root = compose.onRoot().getBoundsInRoot()
        val before = compose.onNodeWithText("Set done").getBoundsInRoot()
        println("BAND root=${root} setDone=${before}")
        assertTrue(
            "the band sits at ${before} inside a root of ${root}, so it is not on screen at h700dp",
            before.top.value >= 0f && before.bottom.value <= root.bottom.value
        )

        compose.onNodeWithText("Swap").performClick()
        // The button's own label flips when the list is open, which is proof the state changed
        // without depending on where the section label happens to sit in the scroll. Waited for
        // as a condition, so the assertion below is about the band once the list is open rather
        // than about how fast the composition got there.
        compose.waitUntilAtLeastOneExists(hasText("Hide swaps"), 10_000)
        compose.waitForIdle()
        val opened = compose.onNodeWithText("Set done").getBoundsInRoot()
        assertEquals("opening the swap list moved the action band", before, opened)

        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()
        val scrolled = compose.onNodeWithText("Set done").getBoundsInRoot()
        assertEquals("scrolling the swap list moved the action band", before, scrolled)
        assertTrue("the band is at the top of the screen, which is not a band", before.top.value > 0f)
    }
}
