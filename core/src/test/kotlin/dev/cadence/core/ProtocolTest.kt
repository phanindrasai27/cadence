package dev.cadence.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    fun `only a funding disclosure is called industry funding`() {
        val byId = library.protocols.associateBy { it.id }
        // The four entries that carry a disclosure, and what each one is about. Only
        // light.morning's is money; the other three declare an affiliation or a published
        // criticism, and the sheet labelled all four as an industry-funded source.
        assertTrue(
            byId.getValue("light.morning").evidence.industryFunded(),
            "light.morning's cited paper is industry-funded and is not labelled"
        )
        listOf("rest.nsdr", "breath.cyclic-sighing", "sleep.alcohol").forEach { id ->
            val protocol = byId.getValue(id)
            assertTrue(
                protocol.evidence.disclosures.isNotEmpty(),
                "$id carries no disclosure at all, so the assertion below would hold for the wrong reason"
            )
            assertFalse(
                protocol.evidence.industryFunded(),
                "$id is labelled industry-funded, and none of its disclosures covers funding"
            )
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

    /**
     * The library already on his phone is a 2.3.0 file: papers carry `id`, disclosures carry
     * `paper_id`, practice has no dose grade. The parser has to read both shapes, because
     * accepting only the new one is the same defect in the other direction, and it would not
     * show up until a phone held an older file than the one in the tree.
     */
    @Test
    fun `a library from the older shape still loads`() {
        val old = """
            {
              "schema_version": "2.3.0",
              "library_version": "2026.12.23.9",
              "evidence_scale": [{"id": "established", "label": "Well established"}],
              "protocols": [
                {
                  "id": "light.morning",
                  "name": "Morning light",
                  "optionality": "core",
                  "one_liner": "Ten minutes outside after waking.",
                  "his_claim": "It sets the day.",
                  "practice": {"anchor": "wake", "window_min": [0, 60], "scheduled": true},
                  "evidence": {
                    "tier": "established",
                    "summary": "Morning light advances the clock.",
                    "papers": [
                      {"id": "brown-2022-plos-biology", "citation": "Brown TM et al., 2022",
                       "requires_disclosure": ["funding"]}
                    ],
                    "disclosures": [
                      {"paper_id": "brown-2022-plos-biology", "covers": ["funding"],
                       "text": "Funded by a foundation with no stake in the result."}
                    ]
                  },
                  "sources": [{"kind": "paper", "title": "Brown 2022"}]
                }
              ]
            }
        """.trimIndent()
        val parsed = Protocols.parse(old)
        assertTrue(parsed.valid, "a 2.3.0 library does not load: ${parsed.errors.take(3)}")
        val protocol = parsed.protocols.single()
        assertEquals("brown-2022-plos-biology", protocol.evidence.papers.single().id)
        val disclosure = protocol.evidence.disclosures.single()
        assertTrue(
            protocol.evidence.paper(disclosure.paperId) != null,
            "a 2.3.0 disclosure names ${disclosure.paperId}, which does not resolve to its paper"
        )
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
    fun `each boundary says what it is allowed to do`() {
        val lib = Protocols.parse(File("../protocols/protocols.json").readText())
        // A cut-off is a deadline at both ends: earlier is stricter, later lies.
        assertEquals(BoundaryKind.Required, lib.byId("caffeine.cutoff")!!.practice!!.windowStartKind)
        assertEquals(BoundaryKind.Required, lib.byId("caffeine.cutoff")!!.practice!!.windowEndKind)
        // A window splits: the close is a deadline ("last food two to three hours before sleep"),
        // the start is a hunger signal rather than a time, so it may move either way.
        assertEquals(BoundaryKind.Preferred, lib.byId("food.window")!!.practice!!.windowStartKind)
        assertEquals(BoundaryKind.Required, lib.byId("food.window")!!.practice!!.windowEndKind)
        // States may move either way.
        listOf("light.evening-dim", "sleep.environment", "sleep.consistency").forEach { id ->
            assertEquals(BoundaryKind.Preferred, lib.byId(id)!!.practice!!.windowStartKind, id)
            assertEquals(BoundaryKind.Preferred, lib.byId(id)!!.practice!!.windowEndKind, id)
        }
    }
}
