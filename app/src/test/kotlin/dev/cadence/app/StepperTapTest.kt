package dev.cadence.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dev.cadence.core.CustomItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pressing a stepper changes the number it names, and only that number.
 *
 * Every test that mounted this row passed `onChange = {}`, so the controls could be found and
 * described and never pressed. A reviewer proved what that costs: making the warm-up stepper
 * write `cooldownSeconds` left StepperTargetTest, PlanShapeRenderTest, SetupCommitTest and
 * StoreTest all green, so pressing "increase warm-up" could have raised the cool-down and shipped.
 * A control is covered when pressing it changes the right thing and nothing else.
 *
 * The starting values are all different on purpose, so a stepper writing its neighbour's field
 * cannot pass by coincidence.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class StepperTapTest {

    @get:Rule
    val compose = createComposeRule()

    private val start = CustomItem(
        slug = "rower",
        name = "Rower",
        sets = 4,
        seconds = 120,
        restSeconds = 45,
        warmupSeconds = 90,
        cooldownSeconds = 60
    )

    private fun mount() = mutableStateOf(start).also { holder ->
        compose.setContent {
            CadenceTheme {
                PlanItemControls(item = holder.value, onChange = { holder.value = it }, onRemove = {})
            }
        }
    }

    @Test
    fun increasingTheWarmUpRaisesTheWarmUpAndNothingElse() {
        val item = mount()
        compose.onNodeWithContentDescription("increase warm-up").performClick()
        compose.runOnIdle {
            assertEquals("the warm-up did not move by one step", 105, item.value.warmupSeconds)
            assertEquals("the warm-up stepper wrote the cool-down", 60, item.value.cooldownSeconds)
            assertEquals("the warm-up stepper wrote the sets", 4, item.value.sets)
            assertEquals("the warm-up stepper wrote the seconds", 120, item.value.seconds)
            assertEquals("the warm-up stepper wrote the rest", 45, item.value.restSeconds)
        }
    }

    @Test
    fun decreasingTheCoolDownLowersTheCoolDownAndNothingElse() {
        val item = mount()
        compose.onNodeWithContentDescription("decrease cool-down").performClick()
        compose.runOnIdle {
            assertEquals("the cool-down did not move by one step", 45, item.value.cooldownSeconds)
            assertEquals("the cool-down stepper wrote the warm-up", 90, item.value.warmupSeconds)
            assertEquals("the cool-down stepper wrote the sets", 4, item.value.sets)
        }
    }

    @Test
    fun increasingTheSetsRaisesTheSetsAndNothingElse() {
        val item = mount()
        compose.onNodeWithContentDescription("increase sets").performClick()
        compose.runOnIdle {
            assertEquals("the sets did not move", 5, item.value.sets)
            assertEquals("the sets stepper wrote the seconds", 120, item.value.seconds)
            assertEquals("the sets stepper wrote the rest", 45, item.value.restSeconds)
            assertEquals("the sets stepper wrote the warm-up", 90, item.value.warmupSeconds)
            assertEquals("the sets stepper wrote the cool-down", 60, item.value.cooldownSeconds)
        }
    }

    @Test
    fun increasingTheSecondsRaisesTheSecondsAndNothingElse() {
        val item = mount()
        compose.onNodeWithContentDescription("increase sec").performClick()
        compose.runOnIdle {
            assertEquals("the seconds did not move", 121, item.value.seconds)
            assertEquals("the seconds stepper wrote the sets", 4, item.value.sets)
            assertEquals("the seconds stepper wrote the rest", 45, item.value.restSeconds)
            assertEquals("the seconds stepper wrote the warm-up", 90, item.value.warmupSeconds)
        }
    }

    @Test
    fun increasingTheRestRaisesTheRestAndNothingElse() {
        val item = mount()
        compose.onNodeWithContentDescription("increase rest").performClick()
        compose.runOnIdle {
            assertEquals("the rest did not move", 46, item.value.restSeconds)
            assertEquals("the rest stepper wrote the seconds", 120, item.value.seconds)
            assertEquals("the rest stepper wrote the warm-up", 90, item.value.warmupSeconds)
        }
    }
}
