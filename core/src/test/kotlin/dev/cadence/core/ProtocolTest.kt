package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The protocol library is the app's honesty layer: every entry has to carry what
 * he said, how strong the evidence is, and where it came from. These tests fail
 * if a record arrives without them.
 */
class ProtocolTest {

    private val library = Protocols.parse(File("../protocols/protocols.json").readText())

    @Test
    fun `the shipped library parses`() {
        assertTrue(library.protocols.size >= 20, "expected the full library, got ${library.protocols.size}")
        assertTrue(library.evidenceScale.isNotEmpty(), "no evidence scale")
        assertEquals(library.protocols.size, library.protocols.map { it.id }.distinct().size)
    }

    @Test
    fun `every protocol says what he claims and how strong it is`() {
        library.protocols.forEach { protocol ->
            assertTrue(protocol.hisClaim.isNotBlank(), "${protocol.id} has no claim")
            assertTrue(protocol.oneLiner.isNotBlank(), "${protocol.id} has no one-liner")
            assertTrue(
                protocol.evidence.tier in library.evidenceScale,
                "${protocol.id} has tier ${protocol.evidence.tier}, which is not on the scale"
            )
            assertTrue(protocol.evidence.summary.isNotBlank(), "${protocol.id} has no evidence summary")
        }
    }

    @Test
    fun `a claim that carries two strengths keeps them apart`() {
        val split = library.protocols.filter { it.claimTiers.isNotEmpty() }
        assertTrue(split.isNotEmpty(), "no protocol kept its weaker claim separate")
        split.forEach { protocol ->
            val parent = library.evidenceScale.indexOf(protocol.evidence.tier)
            protocol.claimTiers.forEach { tier ->
                assertTrue(tier.claim.isNotBlank())
                val index = library.evidenceScale.indexOf(tier.tier)
                assertTrue(index >= 0, "${protocol.id}: ${tier.tier} is off the scale")
                // The scale runs strongest first, so a sub-claim may never sit above its parent.
                assertTrue(
                    index >= parent,
                    "${protocol.id}: sub-claim tier ${tier.tier} is stronger than its parent ${protocol.evidence.tier}"
                )
                assertTrue(
                    !tier.claim.equals(protocol.hisClaim, ignoreCase = true),
                    "${protocol.id}: the sub-claim repeats the whole claim"
                )
            }
        }
    }

    @Test
    fun `the app's own numbers are marked as the app's`() {
        // The three the design names: the wind-down temperature and timing, the
        // bedtime-derived caffeine cut-off, and the missed-morning-light rule.
        val expected = setOf("sleep.winddown", "caffeine.cutoff", "light.morning")
        val deviating = library.protocols.filter { it.deviationFromSource != null }.map { it.id }.toSet()
        expected.forEach { id ->
            assertTrue(id in deviating, "$id shows the app's number without saying so")
        }
        library.protocols.filter { it.deviationFromSource != null }.forEach {
            assertTrue(it.deviationFromSource!!.isNotBlank(), "${it.id} has an empty deviation note")
        }
    }

    @Test
    fun `a reference-only entry is never scheduled`() {
        val reference = library.protocols.filter { it.isReferenceOnly }
        reference.forEach { protocol ->
            assertTrue(
                protocol.practice?.windowMin == null,
                "${protocol.id} is reference-only but carries a window"
            )
        }
        assertTrue(library.schedulable.none { it.isReferenceOnly })
    }

    @Test
    fun `every schedulable protocol has an anchor and a window`() {
        library.schedulable.forEach { protocol ->
            val practice = protocol.practice
            assertTrue(practice != null && practice.anchor != null, "${protocol.id} has no anchor")
            assertTrue(practice!!.windowMin != null, "${protocol.id} has no window")
        }
    }

    @Test
    fun `a disclosure is tied to the paper it belongs to`() {
        val withDisclosure = library.protocols.filter { it.evidence.disclosures.isNotEmpty() }
        assertTrue(withDisclosure.isNotEmpty(), "no protocol carries a disclosure")
        withDisclosure.forEach { protocol ->
            protocol.evidence.disclosures.forEach { disclosure ->
                assertTrue(disclosure.text.isNotBlank(), "${protocol.id}: a disclosure with no text")
                val paper = protocol.evidence.paper(disclosure.paperId)
                assertTrue(paper != null, "${protocol.id}: disclosure points at ${disclosure.paperId}, which is not in its papers")
                assertTrue(paper!!.citation.isNotBlank(), "${protocol.id}: a paper with no citation")
                assertTrue(paper.url != null || paper.doi != null, "${protocol.id}: ${paper.id} has neither url nor doi")
            }
        }
    }

    @Test
    fun `a paper that requires a disclosure has one`() {
        library.protocols.forEach { protocol ->
            protocol.evidence.papers.filter { it.requiresDisclosure.isNotEmpty() }.forEach { paper ->
                assertTrue(
                    protocol.evidence.disclosuresFor(paper.id).isNotEmpty(),
                    "${protocol.id}: ${paper.id} requires a disclosure and has none"
                )
            }
        }
    }

    @Test
    fun `every protocol says what happens when it is missed`() {
        library.protocols.forEach { protocol ->
            val missed = protocol.ifMissed
            assertTrue(missed != null, "${protocol.id} has no if_missed")
            assertTrue(missed!!.action.isNotBlank())
            if (protocol.isReferenceOnly || missed.action == "none") {
                assertEquals("none", missed.action, "${protocol.id} should not be missable")
            } else {
                assertTrue(missed.message.isNotBlank(), "${protocol.id} has no missed message")
            }
        }
    }

    @Test
    fun `an unknown key is a load error, not something to ignore`() {
        assertTrue(library.valid, "the shipped library reports errors: ${library.errors.take(3)}")
        // The version is stamped so a stale asset is visible rather than assumed.
        assertTrue(library.version.startsWith("2026."), "no library version: ${library.version}")
        assertTrue(library.schemaVersion.startsWith("2."), "unexpected schema: ${library.schemaVersion}")
        val broken = File("../protocols/protocols.json").readText()
            .replaceFirst("\"his_claim\"", "\"a_key_the_schema_does_not_know\": 1, \"his_claim\"")
        val parsed = Protocols.parse(broken)
        assertTrue(!parsed.valid, "an unknown key parsed without complaint")
        assertTrue(parsed.errors.any { it.contains("a_key_the_schema_does_not_know") })
    }

    @Test
    fun `a number carries where it came from, and the library says so in a closed key set`() {
        assertTrue(library.valid, "the shipped library reports errors: ${library.errors.take(3)}")
        // The schema the library loop is adding: dose_basis on the parameter, window_is_dose where
        // window_min is a time he states, and the two notes that carry the reason.
        val withBasis = File("../protocols/protocols.json").readText().replaceFirst(
            "\"anchor\": \"wake\",",
            "\"anchor\": \"wake\", \"dose_basis\": {\"duration_min\": {\"basis\": \"his_heuristic\", " +
                "\"source_key\": \"page-daily-blueprint\", " +
                "\"effect_size_note\": \"How much longer helps is unmeasured.\"}}, " +
                "\"window_is_dose\": true, \"window_note\": \"His boundary, not a tested one.\","
        )
        val parsed = Protocols.parse(withBasis)
        assertTrue(parsed.valid, "a practice carrying the basis keys is a load error: ${parsed.errors.take(3)}")
        val practice = parsed.protocols.first { it.practice?.doseBasis?.isNotEmpty() == true }.practice!!
        assertEquals(true, practice.windowIsDose)
        val basis = practice.graded().single()
        assertEquals("His number, not tested", basis.label)
        assertEquals("Nobody has measured this dose against another.", basis.secondLine)
        assertEquals("How much longer helps is unmeasured.", basis.effectSizeNote)
        assertEquals("page-daily-blueprint", basis.sourceKey)
    }

    @Test
    fun `safety is carried into the model, so the screen can show it without a tap`() {
        assertTrue(library.valid, "the shipped library reports errors: ${library.errors.take(3)}")
        val withSafety = library.protocols.filter { it.safety.isNotEmpty() }
        assertTrue(withSafety.size >= 10, "only ${withSafety.size} protocols carry safety lines")
        val lines = withSafety.sumOf { it.safety.size }
        assertTrue(lines >= 20, "only $lines safety lines reached the model")
        val light = library.protocols.first { it.id == "light.morning" }
        assertTrue(
            light.safety.any { it.contains("Never look directly at the sun") },
            "the sun warning did not reach the model: ${light.safety}"
        )
    }

    @Test
    fun `a missed protocol has three outcomes, not two`() {
        val outcomes = library.protocols.mapNotNull { it.ifMissed?.outcome }.toSet()
        assertTrue(MissedOutcome.Guidance in outcomes, "no protocol uses guidance_only")
        assertTrue(MissedOutcome.Substitute in outcomes, "no protocol offers a substitute")
        library.protocols.filter { it.ifMissed?.action == "guidance_only" }.forEach { protocol ->
            assertTrue(protocol.ifMissed!!.message.isNotBlank(), "${protocol.id}: guidance with no line")
        }
        library.protocols.filter { it.ifMissed?.action == "none" }.forEach { protocol ->
            assertTrue(protocol.ifMissed!!.message.isBlank(), "${protocol.id}: nothing to say, but it says something")
        }
    }

    @Test
    fun `the morning anchors the day`() {
        val light = library.byId("light.morning")
        assertTrue(light != null, "the morning light protocol is missing")
        assertEquals("wake", light!!.practice?.anchor)
        assertEquals(0, light.practice?.windowMin?.first)
        assertTrue(library.byId("caffeine.cutoff")?.practice?.anchor == "sleep")
        assertTrue(library.byId("light.evening-dim")?.practice?.anchor == "sleep")
    }
    @Test
    fun `the library's own words for each evidence tier reach the model`() {
        assertTrue(library.valid, "the shipped library reports errors: ${library.errors.take(3)}")
        val meanings = library.evidenceMeanings
        assertTrue(meanings.isNotEmpty(), "no evidence meanings were parsed")
        // Every tier the protocols actually use must have words behind it.
        val used = library.protocols.map { it.evidence.tier }.toSet()
        val missing = used - meanings.keys
        assertTrue(missing.isEmpty(), "tiers used by the library with no meaning parsed: $missing")
        meanings.forEach { (id, meaning) ->
            assertTrue(meaning.label.isNotBlank(), "$id has no label")
            assertTrue(meaning.definition.isNotBlank(), "$id has no definition")
            assertTrue(meaning.whatItMeans.isNotBlank(), "$id has no plain-words meaning")
        }
    }

}
