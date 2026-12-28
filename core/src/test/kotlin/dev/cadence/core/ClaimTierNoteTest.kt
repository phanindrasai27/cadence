package dev.cadence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.io.File

/**
 * The caveat that comes with a grade reaches the model, so it can reach the screen.
 *
 * `claim_tiers` entries carry a `note` in the library, and `ClaimTier` did not have a field for
 * it: the parser's `ignoreUnknownKeys` dropped every one without a word, so five of the ten
 * notes never reached the app. A grade without its reason reads as more confident than the data
 * is, which is the one thing this library exists not to do.
 */
class ClaimTierNoteTest {

    private val text = File("../protocols/protocols.json").readText()
    private val library = Protocols.parse(text)

    /** The notes as the file states them, read here without going through the parser. */
    private fun notesInTheFile(): Map<String, String> {
        val json = kotlinx.serialization.json.Json.parseToJsonElement(text)
        val found = mutableMapOf<String, String>()
        fun walk(node: kotlinx.serialization.json.JsonElement) {
            when (node) {
                is kotlinx.serialization.json.JsonObject -> {
                    node["claim_tiers"]?.let { tiers ->
                        (tiers as? kotlinx.serialization.json.JsonArray)?.forEach { tier ->
                            val obj = tier as? kotlinx.serialization.json.JsonObject ?: return@forEach
                            val claim = (obj["claim"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                            val note = (obj["note"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                            if (claim != null && note != null) found[claim] = note
                        }
                    }
                    node.values.forEach { walk(it) }
                }
                is kotlinx.serialization.json.JsonArray -> node.forEach { walk(it) }
                else -> Unit
            }
        }
        walk(json)
        return found
    }

    @Test
    fun everyNoteInTheFileReachesTheModel() {
        val inFile = notesInTheFile()
        assertTrue(inFile.isNotEmpty(), "the file states no claim-tier notes, so this test proves nothing")
        val inModel = library.protocols
            .flatMap { it.claimTiers }
            .mapNotNull { tier -> tier.note?.let { tier.claim to it } }
            .toMap()
        for ((claim, note) in inFile) {
            assertEquals(
                note, inModel[claim],
                "the note on \"$claim\" never reached the model, so it cannot reach the screen"
            )
        }
        assertEquals(
            inFile.size, inModel.size,
            "the file states ${inFile.size} notes and the model holds ${inModel.size}"
        )
    }
}
