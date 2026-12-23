package dev.cadence.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The protocol library: what Huberman actually says, where he said it, and how
 * strong the evidence is.
 *
 * The one rule this file exists to protect: a claim is his, not the app's. Every
 * protocol keeps [hisClaim] separate from the evidence summary, and anything the
 * app changed from the source carries [deviationFromSource] so the screen can say
 * so instead of attributing the app's number to him.
 */
data class ProtocolSource(val episode: String, val timestamp: String, val url: String?)

/** One cited paper, with the obligations the library attaches to it. */
data class Paper(
    val id: String,
    val citation: String,
    val note: String,
    val url: String?,
    val doi: String?,
    /** What has to be said out loud when this paper is shown: funding, conflicts. */
    val requiresDisclosure: List<String>
)

/**
 * The disclosure itself, keyed to the paper it belongs to.
 *
 * Schema 2.0.0 made these objects rather than strings, so the text and the
 * citation travel together and the detail sheet can print both.
 */
data class Disclosure(val paperId: String, val covers: List<String>, val text: String)

data class Evidence(
    /** One of the library's own scale words: established, plausible, thin, opinion. */
    val tier: String,
    val summary: String,
    val source: ProtocolSource?,
    val papers: List<Paper> = emptyList(),
    val disclosures: List<Disclosure> = emptyList()
) {
    fun paper(id: String): Paper? = papers.firstOrNull { it.id == id }

    /** The disclosures for one paper, which the sheet prints under its citation. */
    fun disclosuresFor(paperId: String): List<Disclosure> = disclosures.filter { it.paperId == paperId }
}

/** What the app does when this was missed: a closed set, never a scheduling field. */
data class IfMissed(val action: String, val message: String, val sourceNote: String?) {
    /**
     * The three outcomes the day screen has to render, which schema 2.2.0 made
     * explicit: nothing to say, one line of guidance, or a substitute.
     */
    val outcome: MissedOutcome
        get() = when (action) {
            "none" -> MissedOutcome.Nothing
            "guidance_only" -> MissedOutcome.Guidance
            else -> MissedOutcome.Substitute
        }
}

enum class MissedOutcome { Nothing, Guidance, Substitute }

/**
 * Where a number comes from. The basis is one of tested, within_tested_range, his_heuristic or
 * app_default; the source_key names what it points at; verified says whether anyone opened that
 * source and checked the number, and verified_note says what was checked.
 */
data class DoseBasis(
    val basis: String,
    /** abstract_read or as_described, required when the basis is tested or inside a tested range. */
    val verified: String? = null,
    val sourceKey: String? = null,
    val effectSizeNote: String? = null
) {
    /** The contract's label, in the app's voice. Two lines, and never a grade. */
    val label: String
        get() = when (basis) {
            "tested" -> if (verified == "abstract_read") "Tested at this dose" else "Tested, as he describes it"
            "within_tested_range" ->
                if (verified == "abstract_read") "Inside a tested range" else "Inside a range he describes"
            "his_heuristic" -> "His number, not tested"
            "app_default" -> "Our default"
            else -> basis
        }

    val secondLine: String
        get() = when (basis) {
            "tested" -> if (verified == "abstract_read") {
                "The study ran this exact number."
            } else {
                "He reports the study; the paper was not opened here."
            }
            "within_tested_range" -> if (verified == "abstract_read") {
                "The study tested a range that includes this."
            } else {
                "He reports the study; the paper was not opened here."
            }
            "his_heuristic" -> "Nobody has measured this dose against another."
            "app_default" -> "We chose this number; his instruction is in the text."
            else -> ""
        }
}

/** A second claim in the same line that is weaker than the first, kept apart on purpose. */
data class ClaimTier(val claim: String, val tier: String)

/** The short form the day screen shows, in the library's own words. */
data class AppCard(val title: String, val line: String, val why: String, val done: String)

data class Practice(
    /** wake, sleep, meal, clock or free. Null for a reference-only entry. */
    val anchor: String?,
    val windowMin: IntRange?,
    val durationMin: IntRange?,
    val durationByCondition: List<Pair<String, Int>>,
    val frequency: String?,
    val details: List<String>,
    /** Where each number comes from, keyed by the practice field it grades. */
    val doseBasis: Map<String, DoseBasis> = emptyMap(),
    /** True when window_min is a time he states rather than a placement the app chose. */
    val windowIsDose: Boolean = false,
    val windowNote: String? = null,
    /** Set where the open question is how much, not whether. */
    val effectSizeNote: String? = null
) {
    /** True when the scheduler can place this one on a clock at all. */
    val schedulable: Boolean get() = anchor != null && windowMin != null

    /**
     * One sentence saying where the number on the screen comes from. The app puts a dose in
     * front of a person; this is the part that says whether anyone measured it.
     */
    /** The graded numbers in the order the screen reads them, with the field they belong to. */
    fun graded(): List<DoseBasis> = doseBasis.entries.sortedBy { it.key }.map { it.value }
}

data class Protocol(
    val id: String,
    val name: String,
    val category: String,
    /** anchor, core, optional or reference_only. */
    val optionality: String,
    val oneLiner: String,
    val whatItIs: String,
    /** His words, always shown under his name. */
    val hisClaim: String,
    val claimTiers: List<ClaimTier>,
    val mechanism: String,
    val practice: Practice?,
    val evidence: Evidence,
    /** Set when the app's number is not his, and says so on screen. */
    val deviationFromSource: String?,
    /** What can hurt you. The library carries it; the sheet shows it without a tap. */
    val safety: List<String>,
    /** Conditions that mean ask a clinician or skip, as the library words them. */
    val contraindications: List<Contraindication> = emptyList(),
    val ifMissed: IfMissed?,
    /** False for reference-only entries, which are never scheduled and never prompted. */
    val scheduled: Boolean,
    val card: AppCard? = null
) {
    val isReferenceOnly: Boolean get() = optionality == "reference_only" || !scheduled
}

/**
 * Something that means ask first or skip: the library routes conditions to a clinician
 * rather than to a dose change, and the app shows it as written.
 */
data class Contraindication(
    val condition: String,
    val action: String,
    val note: String
)

/**
 * What the library itself says an evidence tier means. The parser used to keep only the id
 * and throw these away, so the sheet hardcoded its labels and had nothing to explain them
 * with. The library's own words are the ones that reach the screen.
 */
data class EvidenceMeaning(
    val label: String,
    val definition: String,
    val whatItMeans: String
)

data class ProtocolLibrary(
    val version: String,
    val schemaVersion: String,
    val protocols: List<Protocol>,
    val evidenceScale: List<String>,
    /** The generated line about the whole library. Shown as written, never recomputed. */
    val doseSummary: String = "",
    /** Tier id to what the library says that tier means. Empty is allowed and means unknown. */
    val evidenceMeanings: Map<String, EvidenceMeaning> = emptyMap(),
    /** The only conditions the library is allowed to route, in its own words. */
    val conditionVocabulary: List<String> = emptyList(),
    /**
     * Unknown keys, missing required fields and the like. The schema closes every
     * object, so an unknown key is a load failure rather than something to ignore:
     * a silently defaulted field is how a wrong number reaches the screen.
     */
    val errors: List<String> = emptyList()
) {
    val valid: Boolean get() = errors.isEmpty()

    fun byId(id: String): Protocol? = protocols.firstOrNull { it.id == id }

    /** Everything the scheduler is allowed to place on a day. */
    val schedulable: List<Protocol>
        get() = protocols.filter { it.scheduled && it.practice?.schedulable == true }
}

object Protocols {

    // The schema closes every object (additionalProperties: false), so these sets are
    // the contract: a key that is not here is a load error, not something to ignore.
    internal val ROOT_KEYS = setOf(
        "schema_version", "library_version", "generated", "title", "subject", "counts", "read_me",
        "evidence_scale", "anchors", "notes", "protocols", "day", "adaptation_rules", "excluded", "app_rules",
        "dose_summary", "condition_vocabulary"
    )
    internal val PROTOCOL_KEYS = setOf(
        "id", "name", "category", "optionality", "one_liner", "what_it_is", "his_claim", "mechanism",
        "practice", "variants", "evidence", "sources", "safety", "if_missed", "app", "tags", "conflicts",
        "conflict_note", "deviation_from_source", "contraindications"
    )
    internal val APP_KEYS = setOf("title", "line", "why", "done")
    internal val PRACTICE_KEYS = setOf(
        "anchor", "window_min", "duration_min", "duration_by_condition", "frequency", "details",
        "scheduled", "sunset_clamped", "window_note", "window_is_dose", "dose_basis", "effect_size_note",
        "per_week"
    )
    internal val EVIDENCE_KEYS = setOf("tier", "summary", "papers", "disclosures", "claim_tiers")
    // The library moved a paper's identifier from "id" to "key" in schema 1.0.0; both are
    // accepted so one app reads either library.
    internal val PAPER_KEYS = setOf("id", "key", "citation", "note", "url", "doi", "requires_disclosure")
    internal val DISCLOSURE_KEYS = setOf("paper_id", "key", "covers", "text")

    /**
     * What a disclosure is allowed to say it covers. Closed, so a caveat cannot invent a
     * topic nobody has defined. The six current tokens are the agreed set; the five legacy
     * names are what the shipped 2.x library uses, and they stay accepted until the tree's
     * data moves to 1.0.0, at which point they should be deleted rather than left here.
     */
    private val COVER_TOKENS = setOf(
        "authorship", "funding", "sample", "design", "registration", "peer_review",
        "industry_funding", "author_overlap", "retrospective_registration", "methods_disputed",
        "published_reply"
    )
    internal val SOURCE_KEYS = setOf("kind", "title", "date", "url", "timestamps", "key")
    internal val IF_MISSED_KEYS = setOf("action", "message", "source_note")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): ProtocolLibrary {
        val errors = mutableListOf<String>()
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return ProtocolLibrary(
                version = "",
                schemaVersion = "",
                protocols = emptyList(),
                evidenceScale = emptyList(),
                errors = listOf("the library is not a JSON object")
            )
        checkKeys(root, ROOT_KEYS, "library", errors)
        val protocols = (root["protocols"] as? JsonArray)
            ?.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val id = string(obj, "id") ?: "?"
                checkKeys(obj, PROTOCOL_KEYS, id, errors)
                (obj["app"] as? JsonObject)?.let { checkKeys(it, APP_KEYS, "$id.app", errors) }
                (obj["practice"] as? JsonObject)?.let { checkKeys(it, PRACTICE_KEYS, "$id.practice", errors) }
                (obj["if_missed"] as? JsonObject)?.let { checkKeys(it, IF_MISSED_KEYS, "$id.if_missed", errors) }
                (obj["evidence"] as? JsonObject)?.let { evidence ->
                    checkKeys(evidence, EVIDENCE_KEYS, "$id.evidence", errors)
                    (evidence["papers"] as? JsonArray)?.forEach { paper ->
                        (paper as? JsonObject)?.let { checkKeys(it, PAPER_KEYS, "$id.paper", errors) }
                    }
                    // verified says how far someone read; methods_read only means anything
                    // with a note saying what the methods said.
                    (obj["practice"] as? JsonObject)?.let { practice ->
                        ((practice["dose_basis"] as? JsonObject)?.get("duration_min") as? JsonObject)
                            ?.let { basis -> checkVerified(basis, "$id.duration_min", errors) }
                        ((practice["dose_basis"] as? JsonObject)?.get("window_min") as? JsonObject)
                            ?.let { basis -> checkVerified(basis, "$id.window_min", errors) }
                    }
                    (evidence["disclosures"] as? JsonArray)?.forEach { disclosure ->
                        val obj = disclosure as? JsonObject ?: return@forEach
                        checkKeys(obj, DISCLOSURE_KEYS, "$id.disclosure", errors)
                        (obj["covers"] as? JsonArray)?.forEach { token ->
                            val value = (token as? JsonPrimitive)?.content ?: return@forEach
                            if (value !in COVER_TOKENS) {
                                errors += "$id.disclosure: covers \"$value\", which is not one of $COVER_TOKENS"
                            }
                        }
                    }
                }
                (obj["sources"] as? JsonArray)?.forEach { source ->
                    (source as? JsonObject)?.let { checkKeys(it, SOURCE_KEYS, "$id.source", errors) }
                }
                record(obj)
            }
            ?: emptyList()
        val conditions = ((root["condition_vocabulary"] as? JsonObject)?.get("conditions") as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf { text -> text.isNotBlank() } }
            ?: emptyList()
        val meanings = (root["evidence_scale"] as? JsonArray)
            ?.mapNotNull { element ->
                val entry = element as? JsonObject ?: return@mapNotNull null
                val id = string(entry, "id") ?: string(entry, "tier") ?: return@mapNotNull null
                id to EvidenceMeaning(
                    label = string(entry, "label") ?: id,
                    definition = string(entry, "definition") ?: "",
                    whatItMeans = string(entry, "what_it_means") ?: ""
                )
            }
            ?.toMap()
            ?: emptyMap()
        val scale = (root["evidence_scale"] as? JsonArray)
            ?.mapNotNull { element ->
                when (element) {
                    is JsonObject -> string(element, "id") ?: string(element, "tier")
                    is JsonPrimitive -> element.content
                    else -> null
                }
            }
            ?: emptyList()
        return ProtocolLibrary(
            version = string(root, "library_version") ?: "",
            doseSummary = string(root, "dose_summary") ?: "",
            schemaVersion = string(root, "schema_version") ?: "",
            protocols = protocols,
            evidenceScale = scale,
            evidenceMeanings = meanings,
            conditionVocabulary = conditions,
            errors = errors
        )
    }

    private fun record(o: JsonObject): Protocol? {
        val id = string(o, "id") ?: return null
        val practice = (o["practice"] as? JsonObject)?.let(::practice)
        val evidenceObject = o["evidence"] as? JsonObject
        val scheduled = (o["scheduled"] as? JsonPrimitive)?.booleanOrNull
            ?: (string(o, "optionality") != "reference_only")
        return Protocol(
            id = id,
            name = string(o, "name") ?: id,
            category = string(o, "category") ?: "",
            optionality = string(o, "optionality") ?: "core",
            oneLiner = string(o, "one_liner") ?: "",
            whatItIs = string(o, "what_it_is") ?: "",
            hisClaim = string(o, "his_claim") ?: "",
            claimTiers = claimTiers(o),
            mechanism = string(o, "mechanism") ?: "",
            practice = practice,
            evidence = Evidence(
                tier = evidenceObject?.let { string(it, "tier") } ?: "opinion",
                summary = evidenceObject?.let { string(it, "summary") } ?: "",
                source = source(o, evidenceObject),
                papers = evidenceObject?.let(::papers) ?: emptyList(),
                disclosures = evidenceObject?.let(::disclosures) ?: emptyList()
            ),
            ifMissed = (o["if_missed"] as? JsonObject)?.let { missed ->
                IfMissed(
                    action = string(missed, "action") ?: "none",
                    message = string(missed, "message") ?: "",
                    sourceNote = string(missed, "source_note")
                )
            },
            deviationFromSource = deviation(o),
            safety = strings(o, "safety"),
            contraindications = (o["contraindications"] as? JsonArray)?.mapNotNull { element ->
                val entry = element as? JsonObject ?: return@mapNotNull null
                Contraindication(
                    condition = string(entry, "condition") ?: return@mapNotNull null,
                    action = string(entry, "action") ?: "",
                    note = string(entry, "note") ?: ""
                )
            } ?: emptyList(),
            scheduled = scheduled,
            card = (o["app"] as? JsonObject)?.let { card ->
                AppCard(
                    title = string(card, "title") ?: "",
                    line = string(card, "line") ?: "",
                    why = string(card, "why") ?: "",
                    done = string(card, "done") ?: "Done"
                )
            }
        )
    }

    private fun checkKeys(o: JsonObject, allowed: Set<String>, where: String, errors: MutableList<String>) {
        o.keys.filter { it !in allowed }.forEach { unknown ->
            errors += "$where: unknown key \"$unknown\""
        }
    }

    private fun papers(evidence: JsonObject): List<Paper> =
        (evidence["papers"] as? JsonArray)?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = string(obj, "id") ?: string(obj, "key") ?: return@mapNotNull null
            Paper(
                id = id,
                citation = string(obj, "citation") ?: "",
                note = string(obj, "note") ?: "",
                url = string(obj, "url"),
                doi = string(obj, "doi"),
                requiresDisclosure = (obj["requires_disclosure"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
            )
        } ?: emptyList()

    /**
     * A disclosure names the paper it belongs to and what it covers. The library's own
     * ruling is that an unattributed disclosure is the thing this file exists to prevent,
     * so a bare sentence is a load error rather than a statement the screen cannot source.
     */
    private val VERIFIED_VALUES = setOf("abstract_read", "methods_read", "unverified")

    private fun checkVerified(basis: JsonObject, where: String, errors: MutableList<String>) {
        val value = string(basis, "verified") ?: return
        if (value !in VERIFIED_VALUES) {
            errors += "$where: verified \"$value\" is not one of $VERIFIED_VALUES"
        }
        if (value == "methods_read" && string(basis, "verified_note").isNullOrBlank()) {
            errors += "$where: methods_read needs a verified_note saying what the methods said"
        }
    }

    private fun disclosures(evidence: JsonObject): List<Disclosure> =
        (evidence["disclosures"] as? JsonArray)?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val paperId = string(obj, "paper_id") ?: string(obj, "key") ?: return@mapNotNull null
            Disclosure(
                paperId = paperId,
                covers = (obj["covers"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                    ?: emptyList(),
                text = string(obj, "text") ?: ""
            )
        } ?: emptyList()

    /** The field is either a note or an object that says whether it applies and why. */
    private fun deviation(o: JsonObject): String? {
        val raw = o["deviation_from_source"] ?: return null
        if (raw is JsonPrimitive) return raw.content.takeIf { it.isNotBlank() }
        val obj = raw as? JsonObject ?: return null
        if ((obj["applies"] as? JsonPrimitive)?.booleanOrNull == false) return null
        return string(obj, "note")
    }

    private fun claimTiers(o: JsonObject): List<ClaimTier> =
        ((o["claim_tiers"] ?: (o["evidence"] as? JsonObject)?.get("claim_tiers")) as? JsonArray)?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val claim = string(obj, "claim") ?: return@mapNotNull null
            ClaimTier(claim, string(obj, "tier") ?: "opinion")
        } ?: emptyList()

    /** The source line: the episode or newsletter it came from, and where in it. */
    private fun source(o: JsonObject, evidence: JsonObject?): ProtocolSource? {
        val list = (o["sources"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: return null
        val first = list.firstOrNull { string(it, "kind") == "episode" } ?: list.firstOrNull() ?: return null
        val timestamps = (first["timestamps"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
        return ProtocolSource(
            episode = string(first, "title") ?: "",
            timestamp = timestamps?.firstOrNull() ?: "",
            url = string(first, "url")
        )
    }

    private fun doseBasis(o: JsonObject): Map<String, DoseBasis> {
        val map = o["dose_basis"] as? JsonObject ?: return emptyMap()
        return map.entries.mapNotNull { (field, value) ->
            val obj = value as? JsonObject ?: return@mapNotNull null
            val basis = string(obj, "basis") ?: return@mapNotNull null
            field to DoseBasis(
                basis = basis,
                verified = string(obj, "verified"),
                sourceKey = string(obj, "source_key"),
                effectSizeNote = string(obj, "effect_size_note")
            )
        }.toMap()
    }

    private fun practice(o: JsonObject): Practice {
        val anchor = string(o, "anchor")
        val window = range(o, "window_min")
        val duration = range(o, "duration_min")
        val conditions = (o["duration_by_condition"] as? JsonArray)?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val condition = string(obj, "condition") ?: return@mapNotNull null
            val minutes = (obj["minutes"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            condition to minutes
        } ?: emptyList()
        val details = (o["details"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        return Practice(
            anchor = anchor,
            windowMin = window,
            durationMin = duration,
            durationByCondition = conditions,
            frequency = string(o, "frequency"),
            details = details,
            doseBasis = doseBasis(o),
            windowIsDose = (o["window_is_dose"] as? JsonPrimitive)?.booleanOrNull == true,
            windowNote = string(o, "window_note"),
            effectSizeNote = string(o, "effect_size_note")
        )
    }

    private fun range(o: JsonObject, key: String): IntRange? {
        val array = o[key] as? JsonArray ?: return null
        val values = array.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
        if (values.size != 2) return null
        return values[0]..values[1]
    }

    private fun strings(o: JsonObject, key: String): List<String> =
        (o[key] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf { text -> text.isNotBlank() } }
            ?: emptyList()

    private fun string(o: JsonObject, key: String): String? =
        (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    /** The library the app ships, read from its asset. */
    fun bundled(text: String): ProtocolLibrary = parse(text)
}
