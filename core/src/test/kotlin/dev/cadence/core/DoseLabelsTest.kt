package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A graded number's basis has words a person can read, and a basis with no words is a load
 * error rather than a schema token on a screen.
 *
 * The words themselves live in one map here and one in `protocols/build.py`, because the sheet
 * is generated in Python; `protocols/tests/dose-labels.py` holds the two together. What this
 * test holds is the app's own end: that the map covers what the data grades, and that the
 * parser refuses a library whose grade names a basis nobody wrote words for (#218).
 */
class DoseLabelsTest {

    private val protocolsText = File("../protocols/protocols.json").readText()
    private val library = Protocols.parse(protocolsText)

    @Test
    fun everyBasisTheDataUsesHasWordsInTheApp() {
        val bases = library.protocols
            .flatMap { it.practice?.doseGrades.orEmpty() }
            .map { it.basis }
            .toSet()
        assertTrue(bases.isNotEmpty(), "the data grades no number, so this test proves nothing")
        val unlabelled = bases.filter { DoseBasis.label(it) == null }
        assertEquals(
            emptyList(), unlabelled,
            "the app has no words for $unlabelled, so a screen would print the schema's token"
        )
    }

    @Test
    fun aBasisWithNoWordsIsALoadError() {
        // A sixth basis, in the shape the data would carry it.
        val changed = protocolsText.replaceFirst(
            Regex("(\"basis\": )\"his_heuristic\""),
            "$1\"his_estimate\""
        )
        assertTrue(changed != protocolsText, "the fixture could not find a basis to rename")
        val broken = Protocols.parse(changed)
        assertTrue(
            broken.errors.any { it.contains("has no label") && it.contains("his_estimate") },
            "a grade with an unlabelled basis loaded without an error: ${broken.errors}"
        )
    }
}
