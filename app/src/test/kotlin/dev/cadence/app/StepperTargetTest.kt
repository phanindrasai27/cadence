package dev.cadence.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.cadence.core.CustomItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The item's controls are usable with a thumb and with a screen reader, at the width the app
 * claims.
 *
 * A render cannot answer either question: it shows where the glyph is drawn, not where the touch
 * area reaches, and it cannot see a content description at all. This test asks the semantics tree,
 * which is the first thing in this repo to do so.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class StepperTargetTest {

    @get:Rule
    val compose = createComposeRule()

    /** Every stepper at its ceiling, which is the widest the values ever get. */
    private val item = CustomItem(
        slug = "rower", name = "Rower", sets = 10, seconds = 600, restSeconds = 300,
        warmupSeconds = 300, cooldownSeconds = 300
    )

    private fun show() {
        compose.setContent {
            CadenceTheme {
                Column(modifier = Modifier.padding(16.dp)) {
                    Card(modifier = Modifier.fillMaxWidth().testTag("card")) {
                        PlanItemControls(item = item, onChange = {}, onRemove = {})
                    }
                }
            }
        }
    }

    @Test
    fun everyMinusAndPlusIsATouchableTarget() {
        show()
        val labels = listOf("sets", "sec", "rest", "warm-up", "cool-down")
        for (label in labels) {
            for (direction in listOf("decrease", "increase")) {
                val touch = compose.onNodeWithContentDescription("$direction $label")
                    .fetchSemanticsNode().touchBoundsInRoot
                val target = with(compose.density) { 48.dp.toPx() }
                assertEquals(
                    "$direction $label is ${touch.width} px wide, not the 48dp target of $target px",
                    target, touch.width, 0.5f
                )
                assertEquals(
                    "$direction $label is ${touch.height} px tall, not the 48dp target of $target px",
                    target, touch.height, 0.5f
                )
            }
        }
    }

    @Test
    fun everyTargetSitsInsideTheCard() {
        show()
        // The card is asked for by its own tag: what matters is that no target's touch area runs
        // past the surface the row is drawn on, where the rounded corner would clip it.
        val cardBounds = compose.onNodeWithTag("card").fetchSemanticsNode().boundsInRoot
        for (label in listOf("sets", "sec", "rest", "warm-up", "cool-down")) {
            for (direction in listOf("decrease", "increase")) {
                val touch = compose.onNodeWithContentDescription("$direction $label")
                    .fetchSemanticsNode().touchBoundsInRoot
                assertTrue(
                    "$direction $label reaches outside the card: $touch against $cardBounds",
                    touch.left >= cardBounds.left && touch.right <= cardBounds.right &&
                        touch.top >= cardBounds.top && touch.bottom <= cardBounds.bottom
                )
            }
        }
        assertTrue("the card was not found", cardBounds.width > 0f)
    }

    @Test
    fun everyControlSaysWhatItChanges() {
        show()
        for (label in listOf("sets", "sec", "rest", "warm-up", "cool-down")) {
            compose.onNodeWithContentDescription("decrease $label").assertIsDisplayed()
            compose.onNodeWithContentDescription("increase $label").assertIsDisplayed()
            compose.onNodeWithContentDescription("$label ${if (label == "sets") 10 else if (label == "sec") 600 else 300}")
                .assertIsDisplayed()
        }
    }
}
