package dev.cadence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.io.File

/**
 * A window is a rule unless the entry says in writing that it is a preference, and saying so badly
 * is a load error rather than a quiet default.
 *
 * `train.timing` is the case: its own text calls the 0-to-660 window "the app's construction, not a
 * tested dose" and lists preferred windows inside it, so an evening session outside it violates
 * nothing the source claims. Before this field the app could not tell a rule from a preference and
 * a test had to carry the difference as a hand-written pin.
 */
class WindowKindTest {

    private val shipped = Protocols.parse(File("../protocols/protocols.json").readText())

    /**
     * The shipped library with `train.timing`'s window changed, rather than a hand-written
     * document: a fixture that is missing a key the schema requires fails for a reason that has
     * nothing to do with this test, which is how the first version of it failed.
     */
    private fun libraryWith(kind: String?, note: String?): ProtocolLibrary {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(
            File("../protocols/protocols.json").readText()
        ) as kotlinx.serialization.json.JsonObject
        val protocols = (root["protocols"] as kotlinx.serialization.json.JsonArray).map { element ->
            val entry = element as kotlinx.serialization.json.JsonObject
            if ((entry["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content != "train.timing") {
                return@map entry
            }
            val practice = (entry["practice"] as kotlinx.serialization.json.JsonObject).toMutableMap()
            if (kind == null) practice.remove("window_kind")
            else practice["window_kind"] = kotlinx.serialization.json.JsonPrimitive(kind)
            if (note == null) practice.remove("window_note")
            else practice["window_note"] = kotlinx.serialization.json.JsonPrimitive(note)
            kotlinx.serialization.json.JsonObject(
                entry.toMutableMap().apply { this["practice"] = kotlinx.serialization.json.JsonObject(practice) }
            )
        }
        val edited = kotlinx.serialization.json.JsonObject(
            root.toMutableMap().apply {
                this["protocols"] = kotlinx.serialization.json.JsonArray(protocols)
            }
        )
        return Protocols.parse(edited.toString())
    }

    @Test
    fun theShippedTrainTimingWindowIsAPreference() {
        val practice = shipped.byId("train.timing")!!.practice!!
        assertEquals(
            BoundaryKind.Preferred, practice.windowKind,
            "train.timing's window is back to being a rule, and its own text says it is not"
        )
        assertTrue(shipped.valid, "the shipped library does not load: ${shipped.errors}")
    }

    @Test
    fun anEntryThatSaysPreferredMustAlsoSayWhy() {
        val bare = libraryWith(kind = "preferred", note = null)
        assertTrue(
            bare.errors.any { it.contains("window_note") },
            "an entry made its window advisory without saying why and the library still loaded: " +
                bare.errors
        )
    }

    @Test
    fun aPreferredWindowWithItsReasonLoads() {
        val stated = libraryWith(kind = "preferred", note = "the app's construction")
        assertTrue(stated.valid, "a correctly stated preferred window did not load: ${stated.errors}")
        assertEquals(BoundaryKind.Preferred, stated.byId("train.timing")!!.practice!!.windowKind)
    }

    @Test
    fun aValueTheSchemaDoesNotNameIsALoadError() {
        val typo = libraryWith(kind = "prefered", note = "the app's construction")
        assertTrue(
            typo.errors.any { it.contains("neither required nor preferred") },
            "a misspelled window_kind was accepted, which is how an entry opts out quietly: ${typo.errors}"
        )
    }

    @Test
    fun aWindowWithNoKindIsARule() {
        val plain = libraryWith(kind = null, note = "nothing said")
        assertTrue(plain.valid, "a library without the field did not load: ${plain.errors}")
        assertEquals(
            BoundaryKind.Required, plain.byId("train.timing")!!.practice!!.windowKind,
            "a window nobody classified became advisory by omission"
        )
    }
}
