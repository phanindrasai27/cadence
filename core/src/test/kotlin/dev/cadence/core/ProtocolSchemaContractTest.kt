package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * The contract between the schema and the app's closed key sets.
 *
 * The app rejects a key it does not know, which is what makes it a detector: when the
 * library adds a field, the app stops loading instead of silently dropping it. The other
 * half of that deal is this test — every key the schema defines must be a key the app
 * accepts, checked against the schema itself rather than against anyone's memory.
 *
 * This is the test that would have caught the 1.0.0 migration before it reached a bundle:
 * condition_vocabulary, contraindications, paper key, disclosure covers, per_week.
 */
class ProtocolSchemaContractTest {

    private val repo = File(System.getProperty("cadence.repoRoot") ?: "..")
    private val schema: JsonObject =
        Json.parseToJsonElement(File(repo, "protocols/protocols.schema.json").readText()).jsonObject

    private fun definition(name: String): JsonObject =
        (schema["definitions"] as? JsonObject)?.get(name)?.jsonObject
            ?: error("the schema has no definition called $name")

    /** The properties a schema node declares, following a $ref into definitions. */
    private fun properties(node: JsonObject): Set<String> {
        val ref = (node["\$ref"] as? JsonPrimitive)?.content
        val resolved = if (ref != null) definition(ref.removePrefix("#/definitions/")) else node
        return (resolved["properties"] as? JsonObject)?.keys ?: emptySet()
    }

    private fun check(what: String, schemaKeys: Set<String>, appKeys: Set<String>) {
        val missing = schemaKeys - appKeys
        assertTrue(
            missing.isEmpty(),
            "$what: the schema defines $missing, which the app's closed key set rejects. " +
                "The app would refuse to load a library that carries them."
        )
        // The app may know keys the current schema does not (forward-compatible additions),
        // so the other direction is reported rather than asserted.
        val extra = appKeys - schemaKeys
        if (extra.isNotEmpty()) println("$what: the app also accepts $extra, which this schema does not define")
    }

    @Test
    fun `every key the schema defines is a key the app accepts`() {
        check("library", properties(schema), Protocols.ROOT_KEYS)

        val protocol = definition("protocol")
        check("protocol", properties(protocol), Protocols.PROTOCOL_KEYS)

        val props = protocol["properties"] as? JsonObject ?: error("the protocol definition has no properties")
        (props["practice"] as? JsonObject)?.let { check("practice", properties(it), Protocols.PRACTICE_KEYS) }
        (props["if_missed"] as? JsonObject)?.let { check("if_missed", properties(it), Protocols.IF_MISSED_KEYS) }
        (props["app"] as? JsonObject)?.let { check("app", properties(it), Protocols.APP_KEYS) }
        (props["sources"] as? JsonObject)?.let { sources ->
            val items = sources["items"] as? JsonObject
            if (items != null) check("source", properties(items), Protocols.SOURCE_KEYS)
        }

        val evidence = props["evidence"] as? JsonObject ?: error("the protocol definition has no evidence")
        check("evidence", properties(evidence), Protocols.EVIDENCE_KEYS)
        val evidenceProps = evidence["properties"] as? JsonObject ?: error("evidence has no properties")
        (evidenceProps["papers"] as? JsonObject)?.let { papers ->
            (papers["items"] as? JsonObject)?.let { check("paper", properties(it), Protocols.PAPER_KEYS) }
        }
        (evidenceProps["disclosures"] as? JsonObject)?.let { disclosures ->
            (disclosures["items"] as? JsonObject)?.let { check("disclosure", properties(it), Protocols.DISCLOSURE_KEYS) }
        }
    }

    @Test
    fun `the shipped library only carries keys the schema defines`() {
        val library = Protocols.parse(File(repo, "protocols/protocols.json").readText())
        assertTrue(
            library.valid,
            "the shipped library does not parse: ${library.errors.take(5)}"
        )
    }
}
