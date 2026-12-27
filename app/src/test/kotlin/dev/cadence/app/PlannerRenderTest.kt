package dev.cadence.app

import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import dev.cadence.core.Builtin
import dev.cadence.core.Catalog
import dev.cadence.core.Category
import dev.cadence.core.Exercise
import dev.cadence.core.Planner
import dev.cadence.core.Profile
import dev.cadence.core.Session
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The generator's session reaches the screen, and this is the only render that says so.
 *
 * The defect this is written against (#164): every render in ScreenshotTest builds its session
 * with `ProgramResolver.resolve`, so the app's real path, `Schedule.today` falling through to
 * `Planner.plan`, had never been drawn. When the generator started adding a conditioning block
 * (#163), that row reached the screen through code no render had ever exercised, and the app
 * job's green tick implied coverage it did not have.
 *
 * It asks the screen rather than the planner: the caption and the prescription are found as laid
 * out text, and their bounds are checked against the root, because a row that exists in the
 * semantics tree can still be laid out below the fold. Printing a number is not asserting it.
 *
 * The session is the shipped library at a twenty-minute bodyweight profile, which is the shortest
 * session a conditioning block is due for: the block is 540 seconds of clock and the ceiling is
 * 45% of the session. Measured at f87ce07, that profile plans six blocks and the conditioning
 * block is the sixth, so it is the last row the card draws. That is one row of headroom, which is
 * why the index is asserted rather than assumed: a shorter prescription would push the row behind
 * the card's six-row cut and the test would be asking about a row the screen never had.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PlannerRenderTest {

    @get:Rule
    // Hosted on the debug screenshot activity: createComposeRule cannot resolve its own
    // ComponentActivity in this module under Robolectric.
    val compose = createAndroidComposeRule<ScreenshotActivity>()

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    /** Twenty minutes, because a conditioning block is due and the day's rows still fit. */
    private val profile = Profile(weightKg = 72.0, minutes = 20, equipment = setOf("Bodyweight"))
    private val today = LocalDate.of(2026, 12, 23)

    @Test
    fun `the generator's conditioning row is drawn, with its prescription`() {
        val session: Session = Planner.plan(library, profile, today, cardioMinutesThisWeek = 0)

        // The row has to exist before the screen can be asked about it, or this test would pass
        // by asking about a row that was never planned.
        val conditioning = session.blocks.filter { it.role == Planner.CONDITIONING_ROLE }
        assertEquals(
            "the generator planned no conditioning block, so there is no row to look for: " +
                session.blocks.joinToString { it.exercise.name },
            1,
            conditioning.size
        )
        val block = conditioning.single()

        // TodayScreen draws the first six blocks and the last two. A row outside both would be
        // behind the elision line, and the test would then be asserting about a row the screen
        // never had.
        val at = session.blocks.indexOf(block)
        assertTrue(
            "the conditioning block is at index $at of ${session.blocks.size}, behind the elision " +
                "line the card draws",
            at < 6 || at >= session.blocks.size - 2
        )

        compose.setContent {
            TodayScreen(
                session = session,
                loggedToday = null,
                profile = profile,
                activeProgram = null,
                active = null,
                librarySize = library.size,
                needsWeight = false,
                onSetWeight = {},
                onStart = {},
                onSetup = {},
                onPlans = {},
                onLibrary = {}
            )
        }

        // The caption and the numbers, as the screen lays them out. The prescription is taken
        // from the block rather than written out here, so the test follows the planner instead of
        // pinning a number that could legitimately change.
        // This line is what catches a change to the row's role: with the role emptied the test
        // fails here, before the render, so the mutation never reaches the screen. Delete it as
        // redundant and a role change goes through to the render, where onNodeWithText("") is not
        // a check that a row is captioned.
        assertEquals("the row's caption is the block's role", "Conditioning", block.role)
        // Substring: the row prints the role and the shape on one line.
        val caption = compose.onNodeWithText(block.role, substring = true)
        val prescription = compose.onNodeWithText(block.prescription)
        caption.fetchSemanticsNode()
        prescription.fetchSemanticsNode()

        // #79's rule: a node in the tree can still be laid out off the screen, so the row's bounds
        // are asserted against the root rather than its existence alone.
        val root = compose.onRoot().getBoundsInRoot()
        val row = caption.getBoundsInRoot()
        assertTrue(
            "the Conditioning row sits at $row inside a root of $root, so it is not on screen",
            row.top.value >= 0f && row.bottom.value <= root.bottom.value
        )
    }
}
