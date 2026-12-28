package dev.cadence.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.cadence.core.ConditioningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The panel's controls change what they name, and pressing one does not touch the other.
 *
 * The minus glyph in the stepper is U+2212, not an ASCII hyphen. A test that looks for "-" finds
 * no node at all, which is the same shape as every defect this week: the assertion measured
 * something adjacent to the claim.
 *
 * The same shape as StepperTapTest, and for the same reason: a control is covered when pressing it
 * changes the right thing and nothing else. The mode and the room are two facts, so a chip that
 * also moved the room, or a stepper that also changed the mode, would be the fault this catches.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class ConditioningPanelTest {

    @get:Rule
    val compose = createComposeRule()

    private class Held {
        var mode = ConditioningMode.RunWalk
        var room = 20 * 60
        var picked = false
    }

    private fun mount(): Held {
        val held = Held()
        val mode = mutableStateOf(held.mode)
        val room = mutableStateOf(held.room)
        compose.setContent {
            CadenceTheme {
                ConditioningPanel(
                    mode = mode.value,
                    roomSeconds = room.value,
                    onMode = { mode.value = it; held.mode = it },
                    onRoom = { room.value = it; held.room = it },
                    onPickMovement = { held.picked = true }
                )
            }
        }
        return held
    }

    @Test
    fun aModeChipChangesTheModeAndNotTheRoom() {
        val held = mount()
        compose.onNodeWithText("Short intervals").performClick()
        compose.runOnIdle {
            assertEquals(ConditioningMode.ShortIntervals, held.mode)
            assertEquals("the mode chip moved the room", 20 * 60, held.room)
            assertTrue("the mode chip opened the picker", !held.picked)
        }
    }

    @Test
    fun theMinutesStepperChangesTheRoomInFiveMinuteStepsAndNotTheMode() {
        val held = mount()
        compose.onNodeWithText("+").performClick()
        compose.runOnIdle {
            assertEquals("the room did not move by five minutes", 25 * 60, held.room)
            assertEquals("the minutes stepper changed the mode", ConditioningMode.RunWalk, held.mode)
            assertTrue("the minutes stepper opened the picker", !held.picked)
        }
    }

    @Test
    fun theRoomIsClampedToTheRangeThePanelOffers() {
        val held = mount()
        compose.onNodeWithText("+").performClick()
        compose.runOnIdle { assertEquals(25 * 60, held.room) }
        compose.onNodeWithText("−").performClick()
        compose.onNodeWithText("−").performClick()
        compose.runOnIdle {
            assertEquals("the room left the range the panel offers", 15 * 60, held.room)
        }
    }

    @Test
    fun choosingTheMovementOpensThePicker() {
        val held = mount()
        compose.onNodeWithText("Choose the movement").performClick()
        compose.runOnIdle { assertTrue("the picker was not opened", held.picked) }
    }
}
