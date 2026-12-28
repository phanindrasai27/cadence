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

    /**
     * Whether any of this evidence's papers carries an industry-funding disclosure.
     *
     * Not "has a disclosure": the disclosures cover authorship, funding, sample, design,
     * registration and peer review, and only one of those is a financial stake. The sheet
     * printed "industry-funded source" for any disclosure at all, which was true of one of
     * the four entries that have one - the other three declare an affiliation (the trial's
     * senior author ran it) or a published criticism of its design. The topic is already in
     * the data as [Disclosure.covers]; this reads it rather than inferring a stake from the
     * presence of prose.
     */
    fun industryFunded(): Boolean =
        papers.any { paper -> disclosuresFor(paper.id).any { FUNDING in it.covers } }

    companion object {
        /** The one [Disclosure.covers] topic that is a financial stake. */
        const val FUNDING = "funding"
    }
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

/** A second claim in the same line that is weaker than the first, kept apart on purpose. */
/**
 * One part of a claim and the grade it carries, with the note that says why.
 *
 * The note is the caveat: the reason a part is graded the way it is. The library carries five of
 * them, and until this field existed the parser dropped every one, so the app showed the grade and
 * not the reason for it.
 */
data class ClaimTier(val claim: String, val tier: String, val note: String? = null)

/**
 * One graded number: the field that carries it, what the grade says it rests on, and the note
 * the library wrote for it.
 *
 * The field is the library's own key, `duration_min` or `duration_by_condition[cloud cover]`,
 * so a row on the screen can be traced back to the JSON without a translation table that can
 * drift from the data.
 */
data class DoseGrade(val field: String, val basis: String, val note: String? = null)

/**
 * The words for a dose basis, in the app.
 *
 * There is one other copy of this map, in `protocols/build.py`, because the sheet is generated
 * in Python and the screen is Kotlin. Nothing in either language can hold the pair together, so
 * `protocols/tests/dose-labels.py` reads both and fails when they disagree about a key or a
 * word (#218). A basis that is not here is a load error rather than a raw token on a screen:
 * `his_heuristic` is the schema's word, not a person's.
 */
object DoseBasis {
    val labels: Map<String, String> = mapOf(
        "his_heuristic" to "his judgement",
        "app_default" to "ours, not his",
        "pooled_range" to "a pooled range nothing tested against another",
        "within_tested_range" to "inside the range the trials tested",
        "tested" to "a tested dose"
    )

    fun label(basis: String): String? = labels[basis]
}

/** The short form the day screen shows, in the library's own words. */
data class AppCard(val title: String, val line: String, val why: String, val done: String)

/**
 * What a boundary of a window is allowed to do.
 *
 * A window has two boundaries and they are not the same kind of thing. [Required] is a deadline:
 * it may move earlier and never later, because a cut-off that slides later lies about the only
 * thing it exists to say. [Preferred] is a preference or a state, and may move either way. The
 * classification lives in the library rather than in the planner, so it can be checked against
 * the entry it describes.
 */
enum class BoundaryKind { Preferred, Required }

data class Practice(
    /** wake, sleep, meal, clock or free. Null for a reference-only entry. */
    val anchor: String?,
    val windowMin: IntRange?,
    val durationMin: IntRange?,
    /** What the start of the window may do when something covers it. */
    val windowStartKind: BoundaryKind = BoundaryKind.Preferred,
    /** What the end of the window may do. Required means earlier only. */
    val windowEndKind: BoundaryKind = BoundaryKind.Preferred,
    /**
     * What the window as a whole is: a rule or a preference.
     *
     * The boundary kinds above say what a boundary may do when something covers it. This says
     * whether the window is a rule at all. `train.timing` is the case that produced it: its own
     * text calls the 0-to-660 window "the app's construction, not a tested dose" and lists
     * preferred windows inside it, so an evening session outside it violates nothing the source
     * claims. Absent reads as [BoundaryKind.Required], because a window nobody classified should
     * not become advisory by omission: an entry opts out in writing or not at all.
     */
    val windowKind: BoundaryKind = BoundaryKind.Required,
    val durationByCondition: List<Pair<String, Int>>,
    val frequency: String?,
    val details: List<String>,
    /**
     * Every graded number in this entry, condition rows included, in the library's own field
     * keys. Empty when the entry grades nothing, which is not the same as grading it untested.
     */
    val doseGrades: List<DoseGrade> = emptyList()
) {
    /** True when the scheduler can place this one on a clock at all. */
    val schedulable: Boolean get() = anchor != null && windowMin != null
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
    val ifMissed: IfMissed?,
    /** False for reference-only entries, which are never scheduled and never prompted. */
    val scheduled: Boolean,
    val card: AppCard? = null
) {
    val isReferenceOnly: Boolean get() = optionality == "reference_only" || !scheduled
}

data class ProtocolLibrary(
    val version: String,
    val schemaVersion: String,
    val protocols: List<Protocol>,
    val evidenceScale: List<String>,
    /**
     * The library's own count of how its graded numbers were arrived at, as build.py writes it:
     * "Of 26 numbers, 19 are Huberman's judgement...". Null when the data does not carry it,
     * which the screen shows by saying nothing rather than by inventing a count.
     */
    val doseSummary: String? = null,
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
    // Internal rather than private so ProtocolSchemaContractTest can compare the schema's
    // keys against the sets the app actually enforces. The alternative - the test keeping its
    // own copy, or parsing them out of this file - tests the copy rather than the check, which
    // is the defect the contract test exists to catch. Nothing outside this module can see them.
    internal val ROOT_KEYS = setOf(
        "schema_version", "library_version", "generated", "title", "subject", "counts", "read_me",
        "evidence_scale", "anchors", "notes", "protocols", "day", "adaptation_rules", "excluded",
        "app_rules", "dose_summary",
        // The schema declares a condition vocabulary the app does not use yet. Accepting it is
        // not the same as reading it: the app's closed key sets exist so a library that carries
        // an unknown key fails to load rather than loading with something dropped, and this key
        // is known and deliberately ignored. Found by ProtocolSchemaContractTest, which is the
        // check that compares these sets against the schema instead of against memory.
        "condition_vocabulary"
    )
    internal val PROTOCOL_KEYS = setOf(
        "id", "name", "category", "optionality", "one_liner", "what_it_is", "his_claim", "mechanism",
        "practice", "variants", "evidence", "sources", "safety", "if_missed", "app", "tags", "conflicts",
        "conflict_note", "deviation_from_source",
        // Declared by the schema and carried by entries the app places without reading them:
        // the contraindication text is shown as part of the entry, and the app has no rule of
        // its own over the field. Accepting a key is not reading it; refusing it would make a
        // library that carries one fail to load.
        "contraindications"
    )
    internal val APP_KEYS = setOf("title", "line", "why", "done")
    internal val PRACTICE_KEYS = setOf(
        "anchor", "window_min", "duration_min", "duration_by_condition", "frequency",
        "per_week_minutes", "details",
        "scheduled", "sunset_clamped", "window_note", "window_is_dose", "dose_basis",
        "window_start_kind", "window_end_kind", "window_kind"
    )
    // 2.4.0 grades the dose instead of asserting it. The grade is closed like everything
    // else, so a basis the schema does not name is a load error rather than a field to skip.
    internal val DOSE_BASIS_KEYS = setOf("duration_min", "window_min", "per_week_minutes")
    internal val DOSE_KEYS = setOf(
        "basis", "note", "effect_size_note", "source_key", "verified", "verified_note"
    )
    internal val EVIDENCE_KEYS = setOf("tier", "summary", "papers", "disclosures", "claim_tiers")
    // 2.3.0 filed a paper by `id` and a disclosure by `paper_id`; 2.4.0 files both by `key`.
    // Both names are legal because the phone may hold either file, and neither is optional
    // to the parser: a disclosure that names no paper is still a load error.
    internal val PAPER_KEYS = setOf("id", "key", "citation", "note", "url", "doi", "requires_disclosure")
    internal val DISCLOSURE_KEYS = setOf("paper_id", "key", "covers", "text")
    internal val SOURCE_KEYS = setOf("kind", "key", "title", "date", "url", "timestamps")
    internal val IF_MISSED_KEYS = setOf("action", "message", "source_note")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): ProtocolLibrary {
        val errors = mutableListOf<String>()
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return ProtocolLibrary(
                "", "", emptyList(), emptyList(), errors = listOf("the library is not a JSON object")
            )
        checkKeys(root, ROOT_KEYS, "library", errors)
        val protocols = (root["protocols"] as? JsonArray)
            ?.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val id = string(obj, "id") ?: "?"
                checkKeys(obj, PROTOCOL_KEYS, id, errors)
                (obj["app"] as? JsonObject)?.let { checkKeys(it, APP_KEYS, "$id.app", errors) }
                (obj["practice"] as? JsonObject)?.let { practice ->
                    checkKeys(practice, PRACTICE_KEYS, "$id.practice", errors)
                    val stated = string(practice, "window_kind")
                    if (stated != null && stated != "required" && stated != "preferred") {
                        errors += "$id.practice.window_kind: \"$stated\" is neither required nor preferred"
                    }
                    if (stated == "preferred" && string(practice, "window_note").isNullOrBlank()) {
                        errors += "$id.practice.window_kind is preferred and the entry does not say why " +
                            "in window_note: a window cannot become advisory by omission"
                    }
                    (practice["dose_basis"] as? JsonObject)?.let { basis ->
                        checkKeys(basis, DOSE_BASIS_KEYS, "$id.practice.dose_basis", errors)
                        basis.forEach { (name, value) ->
                            (value as? JsonObject)?.let {
                                checkKeys(it, DOSE_KEYS, "$id.practice.dose_basis.$name", errors)
                                val grade = string(it, "basis")
                                if (grade != null && DoseBasis.label(grade) == null) {
                                    errors += "$id.practice.dose_basis.$name: \"$grade\" has no label " +
                                        "in DoseBasis.labels, so the screen could only print the schema's " +
                                        "token at a person"
                                }
                            }
                        }
                    }
                    // A condition row carries its own grade, and the same rule applies to it.
                    (practice["duration_by_condition"] as? JsonArray)?.forEach { row ->
                        val grade = (row as? JsonObject)?.get("dose_basis") as? JsonObject ?: return@forEach
                        val name = string(grade, "basis") ?: return@forEach
                        if (DoseBasis.label(name) == null) {
                            errors += "$id.practice.duration_by_condition: \"$name\" has no label in " +
                                "DoseBasis.labels, so the screen could only print the schema's token at a person"
                        }
                    }
                }
                (obj["if_missed"] as? JsonObject)?.let { checkKeys(it, IF_MISSED_KEYS, "$id.if_missed", errors) }
                (obj["evidence"] as? JsonObject)?.let { evidence ->
                    checkKeys(evidence, EVIDENCE_KEYS, "$id.evidence", errors)
                    (evidence["papers"] as? JsonArray)?.forEach { paper ->
                        (paper as? JsonObject)?.let { checkKeys(it, PAPER_KEYS, "$id.paper", errors) }
                    }
                    (evidence["disclosures"] as? JsonArray)?.forEach { disclosure ->
                        (disclosure as? JsonObject)?.let { checkKeys(it, DISCLOSURE_KEYS, "$id.disclosure", errors) }
                    }
                }
                (obj["sources"] as? JsonArray)?.forEach { source ->
                    (source as? JsonObject)?.let { checkKeys(it, SOURCE_KEYS, "$id.source", errors) }
                }
                record(obj)
            }
            ?: emptyList()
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
            schemaVersion = string(root, "schema_version") ?: "",
            protocols = protocols,
            evidenceScale = scale,
            doseSummary = ((root["dose_summary"] as? JsonObject)?.let { string(it, "sentence") }),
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
            val id = string(obj, "key") ?: string(obj, "id") ?: return@mapNotNull null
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

    private fun disclosures(evidence: JsonObject): List<Disclosure> =
        (evidence["disclosures"] as? JsonArray)?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val paperId = string(obj, "key") ?: string(obj, "paper_id") ?: return@mapNotNull null
            Disclosure(
                paperId = paperId,
                covers = (obj["covers"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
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
            ClaimTier(claim, string(obj, "tier") ?: "opinion", string(obj, "note"))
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

    private fun boundaryKind(value: String?): BoundaryKind = when (value) {
        "required" -> BoundaryKind.Required
        else -> BoundaryKind.Preferred
    }

    /** The window as a whole: a rule unless the entry says in writing that it is a preference. */
    private fun windowKind(value: String?): BoundaryKind =
        if (value == "preferred") BoundaryKind.Preferred else BoundaryKind.Required

    private fun practice(o: JsonObject): Practice {
        val anchor = string(o, "anchor")
        val window = range(o, "window_min")
        val duration = range(o, "duration_min")
        // Absent reads as preferred, which is the safe direction: a boundary nobody classified
        // may move rather than being frozen into a deadline by omission.
        val startKind = boundaryKind(string(o, "window_start_kind"))
        val endKind = boundaryKind(string(o, "window_end_kind"))
        val kind = windowKind(string(o, "window_kind"))
        val conditions = (o["duration_by_condition"] as? JsonArray)?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val condition = string(obj, "condition") ?: return@mapNotNull null
            val minutes = (obj["minutes"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            condition to minutes
        } ?: emptyList()
        val details = (o["details"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        // The graded numbers, through the same two shapes the data uses: a field-keyed map and
        // a condition row that carries its own grade. A grade with no basis is not a grade the
        // screen can say anything about, so it is dropped rather than shown blank.
        val grades = buildList {
            (o["dose_basis"] as? JsonObject)?.forEach { (field, value) ->
                (value as? JsonObject)?.let { grade ->
                    val basis = string(grade, "basis") ?: return@let
                    add(DoseGrade(field, basis, string(grade, "note")))
                }
            }
            (o["duration_by_condition"] as? JsonArray)?.forEach { element ->
                val row = element as? JsonObject ?: return@forEach
                val condition = string(row, "condition") ?: return@forEach
                val grade = row["dose_basis"] as? JsonObject ?: return@forEach
                val basis = string(grade, "basis") ?: return@forEach
                add(DoseGrade("duration_by_condition[$condition]", basis, string(grade, "note")))
            }
        }
        return Practice(
            anchor = anchor,
            windowMin = window,
            durationMin = duration,
            durationByCondition = conditions,
            frequency = string(o, "frequency"),
            details = details,
            windowStartKind = startKind,
            windowEndKind = endKind,
            windowKind = kind,
            doseGrades = grades
        )
    }

    private fun range(o: JsonObject, key: String): IntRange? {
        val array = o[key] as? JsonArray ?: return null
        val values = array.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
        if (values.size != 2) return null
        return values[0]..values[1]
    }

    private fun string(o: JsonObject, key: String): String? =
        (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    /** The library the app ships, read from its asset. */
    fun bundled(text: String): ProtocolLibrary = parse(text)
}
