package dev.cadence.app

import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.runtime.mutableStateOf
import dev.cadence.core.Builtin
import dev.cadence.core.Catalog
import dev.cadence.core.Category
import dev.cadence.core.CustomDay
import dev.cadence.core.CustomItem
import dev.cadence.core.CustomPlan
import dev.cadence.core.CustomPlans
import dev.cadence.core.DayInputs
import dev.cadence.core.DayPlanner
import dev.cadence.core.Exercise
import dev.cadence.core.PlannedBlock
import dev.cadence.core.Planner
import dev.cadence.core.Profile
import dev.cadence.core.Protocols
import dev.cadence.core.Session
import dev.cadence.core.TrainingWindow
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The day screen says what the session ends with, and this is what proves it.
 *
 * The defect: the generator adds a conditioning block to the end of a session, and the screen a
 * person actually opens showed the session as "N exercises · X min" and never named a block. The
 * block existed, was planned, was logged and was run, and on the day screen it was invisible.
 *
 * Three cases, because a caption that appears is only half the job. The first proves the line is
 * there on the session the generator plans. The second and third are sessions a person built,
 * where the order is theirs: one ends with strength and must carry no line at all, and one has
 * two conditioning blocks and must name the last of them. A line that reads "Ends with High
 * Knees" over a session that ends with a squat is the same defect one layer down.
 *
 * The generated session comes from the planner rather than a program, because that is the path
 * that adds conditioning. Twenty minutes of bodyweight is the shortest session a conditioning
 * block is due for: the block is 540 seconds of clock and the ceiling is 45% of the session.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ConditioningVisibleTest {

    @get:Rule
    val compose = createAndroidComposeRule<ScreenshotActivity>()

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val profile = Profile(weightKg = 72.0, minutes = 20, equipment = setOf("Bodyweight"))
    private val today = LocalDate.of(2026, 12, 23)

    private val cardio: List<Exercise> = library.filter { it.category == Category.Cardio && it.timed }
    private val strength: Exercise =
        library.first { it.category == Category.Strength && !it.timed && !it.unilateral }

    private fun day(wake: LocalTime, now: LocalTime, training: TrainingWindow?) = DayPlanner.assemble(
        Protocols.parse(File("../protocols/protocols.json").readText()),
        DayInputs(
            wake = wake,
            bed = LocalTime.of(23, 0),
            now = now,
            sunset = LocalTime.of(17, 49),
            done = setOf("light.morning"),
            training = training
        )
    )

    /** The day screen as a person opens it, at nine in the morning, with [session] on the card. */
    private fun show(session: Session) {
        compose.setContent {
            DayScreen(
                day = day(
                    LocalTime.of(7, 0),
                    LocalTime.of(9, 0),
                    TrainingWindow(LocalTime.of(18, 0), LocalTime.of(18, 45))
                ),
                date = today,
                now = LocalTime.of(9, 0),
                bed = LocalTime.of(23, 0),
                training = session,
                version = "test",
                shortNight = false,
                hotDay = false,
                onShortNight = {},
                onHotDay = {},
                onDone = {},
                onUndo = {},
                onOpenProtocol = {},
                onStartTraining = {},
                onPlans = {},
                onProgress = {},
                onLibrary = {},
                onSetup = {}
            )
        }
    }

    /** One item of a plan he built, in the order he put it in. */
    private fun item(ex: Exercise, sets: Int, seconds: Int = 0) = CustomItem(
        slug = ex.slug,
        name = ex.name,
        sets = sets,
        reps = if (seconds > 0) 0 else 10,
        seconds = seconds,
        restSeconds = 60
    )

    /** A session resolved from a plan he built, which keeps his order rather than the planner's. */
    private fun planned(vararg items: CustomItem): Session {
        val customDay = CustomDay(label = "Day 1", weekday = -1, items = items.toList())
        val plan = CustomPlan(id = "test-plan", name = "Test plan", days = listOf(customDay))
        return CustomPlans.resolve(plan, customDay, library, profile, today).session
    }

    private fun line(block: PlannedBlock): String =
        "Ends with ${block.exercise.name}: ${block.sets} × ${block.seconds / 60} min"

    @Test
    fun `the day screen names the conditioning the session ends with`() {
        val session: Session = Planner.plan(library, profile, today, cardioMinutesThisWeek = 0)
        val conditioning = session.blocks.filter { it.exercise.category == Category.Cardio }
        assertEquals(
            "the generator planned no conditioning block, so there is nothing for the card to name",
            1,
            conditioning.size
        )
        val block = conditioning.single()

        show(session)

        // The line the card carries: the movement and its dose in minutes, not the runner's
        // "2 × 240s". Asked for by the text the screen would print, so a change to the wording
        // fails here rather than passing on a substring nobody reads.
        val node = compose.onNodeWithText(line(block))
        node.fetchSemanticsNode()

        // #79's rule: a node in the tree can still be laid out off the screen. The training card
        // sits under the card for the slot that is open now, so this is the assertion that says
        // the line is where a person can read it.
        val root = compose.onRoot().getBoundsInRoot()
        val bounds = node.getBoundsInRoot()
        assertTrue(
            "the conditioning line sits at $bounds inside a root of $root, so it is not on screen",
            bounds.top.value >= 0f && bounds.bottom.value <= root.bottom.value
        )
    }

    @Test
    fun `a session that ends with strength carries no line about its ending`() {
        assertTrue("the library ships no timed cardio movement to put first", cardio.isNotEmpty())
        val first = cardio.first()
        val session = planned(item(first, sets = 2, seconds = 240), item(strength, sets = 3))
        assertEquals(
            "the fixture has to end with strength, or it proves nothing",
            Category.Strength,
            session.blocks.last().exercise.category
        )

        show(session)

        // The first cardio block is in this session. Keying the line off it rather than off the
        // last block prints "Ends with <the first movement>" over a session that ends with a
        // squat, which is the defect this whole change is about, one layer down. Counted the way
        // the other screen tests count, so an absence is a number and not an assertion helper
        // this module has never used.
        val lines = compose.onAllNodesWithText("Ends with", substring = true).fetchSemanticsNodes()
        assertTrue(
            "the card claims an ending on a session that ends with strength: " +
                "${lines.size} line(s) beginning " +
                "\"Ends with\"",
            lines.isEmpty()
        )
    }

    @Test
    fun `a plan with two conditioning blocks names the last one`() {
        assertTrue(
            "the library ships fewer than two timed cardio movements, so the case cannot be built",
            cardio.size >= 2
        )
        val first = cardio[0]
        val second = cardio[1]
        assertTrue("the two conditioning movements are the same one", first.slug != second.slug)
        val session = planned(
            item(first, sets = 2, seconds = 240),
            item(second, sets = 2, seconds = 300)
        )
        assertEquals(
            "the fixture has to end with the second movement, or it proves nothing",
            second.slug,
            session.blocks.last().exercise.slug
        )

        show(session)

        compose.onNodeWithText(line(session.blocks.last())).fetchSemanticsNode()
    }

    /**
     * The card's shape, which is the other half of this change: it draws the first six blocks and
     * always the last one, and says "and N more" only when something is actually left out. Six and
     * seven blocks fit whole; eight leaves one out, nine leaves two.
     *
     * The last block's name is counted rather than looked for: a card that drew it twice would
     * pass a presence check, and drawing it twice is the failure this shape could grow. Changing
     * the elision from `> 7` to `>= 7` passes every other test in this file and fails here at
     * seven, which is the whole reason the case exists.
     */
    @Test
    fun `the card draws six blocks and the last, and elides only what is left out`() {
        val movements = library.filter { !it.timed }.distinctBy { it.name }.take(9)
        assertEquals(
            "the library ships fewer than nine distinct untimed movements, so the case cannot be built",
            9,
            movements.size
        )

        val shown = mutableStateOf(6)
        compose.setContent {
            TodayScreen(
                session = planned(*movements.take(shown.value).map { item(it, sets = 3) }.toTypedArray()),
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

        for (blocks in 6..9) {
            compose.runOnIdle { shown.value = blocks }
            compose.waitForIdle()

            val last = movements[blocks - 1]
            assertEquals(
                "a card of $blocks blocks drew \"${last.name}\" more than once",
                1,
                compose.onAllNodesWithText(last.name).fetchSemanticsNodes().size
            )

            if (blocks <= 7) {
                assertEquals(
                    "a card of $blocks blocks leaves nothing out, so it must print no elision line",
                    0,
                    compose.onAllNodesWithText(" more", substring = true).fetchSemanticsNodes().size
                )
            } else {
                assertEquals(
                    "a card of $blocks blocks leaves ${blocks - 7} out and has to say so once",
                    1,
                    compose.onAllNodesWithText("and ${blocks - 7} more").fetchSemanticsNodes().size
                )
            }
        }
    }
}
