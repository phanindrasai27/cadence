package dev.cadence.app

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import dev.cadence.core.Protocols
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * What the sheet puts on the screen. The library carries safety lines the app used to load
 * and drop, so this checks the words actually reach the sheet, above everything else, and
 * are not behind a control.
 */
@RunWith(RobolectricTestRunner::class)
class ProtocolSheetTest {

    @get:Rule
    // Hosted on the debug screenshot activity: createComposeRule cannot resolve its
    // own ComponentActivity in this module under Robolectric.
    val compose = createAndroidComposeRule<ScreenshotActivity>()

    private val library = Protocols.parse(File("../protocols/protocols.json").readText())

    @Test
    fun `every safety line the protocol carries reaches the sheet, above what he says`() {
        val light = library.byId("light.morning") ?: error("light.morning is missing")
        assertTrue("the fixture protocol carries no safety lines", light.safety.isNotEmpty())

        compose.setContent {
            // A fixed frame: Robolectric's default window has no size, and a node that is
            // laid out at zero pixels is "not displayed" whatever it contains.
            CadenceTheme {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.size(400.dp, 2400.dp)
                ) { ProtocolSheet(light, library.version, onClose = {}) }
            }
        }

        // The section label renders in caps; match it without case.
        compose.onNodeWithText("Before you do this", ignoreCase = true).assertExists()
        light.safety.forEach { line ->
            compose.onNodeWithText(line, substring = true).assertExists()
        }

        val heading = compose.onNodeWithText("Before you do this", ignoreCase = true).getUnclippedBoundsInRoot()
        val claim = compose.onNodeWithText("What he says", ignoreCase = true).getUnclippedBoundsInRoot()
        assertTrue(
            "the safety heading sits at ${heading.top}, below the claim heading at ${claim.top}",
            heading.top < claim.top
        )
    }

    @Test
    fun `the tier the sheet prints is the tier the library names`() {
        val light = library.byId("light.morning") ?: error("light.morning is missing")
        val meaning = library.evidenceMeanings[light.evidence.tier]
        assertTrue("no meaning for tier ${light.evidence.tier}", meaning != null)

        compose.setContent {
            CadenceTheme {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.size(400.dp, 2400.dp)
                ) { ProtocolSheet(light, library.version, onClose = {}) }
            }
        }
        // The sheet must print the library's own label for the tier. If the library renames
        // a tier, this fails until the sheet follows it.
        //
        // Exact, not substring: the sheet names the tier twice on purpose, once for the
        // entry ("How strong the evidence is") and once for each claim in parts
        // ("<tier>: “<claim>”"). A substring match finds both and cannot say which one the
        // assertion is about, so it broke the moment the claim-in-parts block landed.
        compose.onNodeWithText(meaning!!.label).assertExists()
    }
}
