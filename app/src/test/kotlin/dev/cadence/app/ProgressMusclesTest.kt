package dev.cadence.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.cadence.core.LoggedBlock
import dev.cadence.core.LoggedSession
import dev.cadence.core.Muscle
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The muscle list shows the muscles the week actually trained.
 *
 * The defect this is written against: the list was built from every block's primary muscle, so a
 * run put quadriceps on it. The bands deliberately credit a conditioning block nothing - 27 of the
 * library's 35 cardio records name quadriceps as their primary muscle, and counting a run as leg
 * sets is what made a cardio day read as a leg day - so the screen listed a muscle, gave it zero
 * sets, and told the person it was short of a band the app had just decided not to fill. The same
 * happened to every muscle in an exercise he never reached: a block with no sets done is not
 * training.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
class ProgressMusclesTest {

    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 23)

    private fun block(
        slug: String,
        primary: List<Muscle>,
        sets: Int,
        cardio: Boolean
    ) = LoggedBlock(
        slug = slug,
        name = slug,
        primary = primary,
        secondary = emptyList(),
        sets = sets,
        workSeconds = sets * 45,
        completedSets = sets,
        cardio = cardio
    )

    @Test
    fun `a run does not put quadriceps on the muscle list`() {
        val sessions = listOf(
            LoggedSession(
                date = today.toString(),
                blocks = listOf(
                    block("run", listOf(Muscle.Quadriceps), sets = 3, cardio = true),
                    block("push-up", listOf(Muscle.Chest), sets = 3, cardio = false)
                )
            )
        )

        compose.setContent {
            CadenceTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ProgressScreen(
                        sessions = sessions,
                        today = today,
                        active = null,
                        program = null,
                        mornings = 0,
                        hasWeight = true,
                        onBack = {}
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Chest").assertExists()
        compose.onNodeWithText("Quadriceps").assertDoesNotExist()
    }
}
