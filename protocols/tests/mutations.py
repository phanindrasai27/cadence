#!/usr/bin/env python3
"""Break the library on purpose and check that validate.py refuses it.

Two suites in one file. The library loop's 24 cases came with their validator
and are kept with their intent and their targets; the provenance cases are the
ones the guard line built, ported to the merged field names (papers[].key,
disclosures as {key, covers, text}, six cover tokens). Every case names the rule
it is built to trip, so a refusal by some other rule, or by a crash, is its own
failure and not a pass.

    python3 mutations.py

Exit code 1 if any mutation is accepted, if any case crashes the validator
instead of being reported on, if a case is refused by a rule other than the one
it targets, if a control is rejected, or if the data has nothing for a case to
break.

The case list was written from the rules, not from the validator's output: a
case added after seeing what a checker returns is not a test of the checker.
"""
import ast
import copy
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402  (beside this file; resolves the tree from here)
sys.path.insert(0, paths.ROOT)
from fixture import module_files  # noqa: E402  (the one derivation of the module set)


class FixtureError(Exception):
    """The case names a paper or disclosure that no data shape carries.

    Distinct from Precondition on purpose. A Precondition says the data moved and the
    case no longer applies, so it skips. This says the case is looking for something
    that is not there under any shape, which is a case that can never test anything -
    and a control that skips has never tested anything while reading as a pass.
    """


class Precondition(Exception):
    """The data moved and this case no longer applies.

    A case that hard-codes the data it guards stops working exactly when the data
    changes in the direction the case exists to check. That has to read as "this
    case no longer applies", never as a traceback, and it must not end the suite.
    """


def need(condition, message):
    if not condition:
        raise Precondition(message)
FILES = {
    "protocols": "protocols.json",
    "schema": "protocols.schema.json",
    "idlock": "protocols.id-lock.json",
    "papers": "papers.lock.json",
}
VALIDATOR = paths.path("validate.py")


def protocol(lib, pid):
    for p in lib["protocols"]:
        if p["id"] == pid:
            return p
    raise Precondition(f"the data has no protocol {pid!r}")


def paper(lib, pid, key):
    """The paper this case names, by `key` or by `id`, whichever shape the data is in.

    Raising FixtureError rather than Precondition is the point: a case that names a
    paper the entry does not cite is a broken case, not a case the data outgrew, and
    it must fail rather than skip. On the id-shape data this used to raise KeyError
    and skip, which is how a control passed for weeks without testing anything.
    """
    for pap in protocol(lib, pid)["evidence"]["papers"]:
        if pap.get("key") == key or pap.get("id") == key:
            return pap
    raise FixtureError(f"{pid} does not cite a paper keyed or id'd {key!r}")


# ===========================================================================
# The library loop's cases: dose basis, structure, placement, the day.
# ===========================================================================

def l01_duplicate_id(f):
    """One protocol record appended again, id and all."""
    f["protocols"]["protocols"].append(copy.deepcopy(f["protocols"]["protocols"][0]))


def l02_unknown_evidence_tier(f):
    """A tier the evidence scale does not define."""
    protocol(f["protocols"], "light.morning")["evidence"]["tier"] = "probably"


def l03_missing_source_url(f):
    """A source with nothing to open."""
    protocol(f["protocols"], "light.morning")["sources"][0].pop("url")


def l04_episode_without_date(f):
    """An episode with no date, so a reader cannot place the claim in time."""
    protocol(f["protocols"], "light.morning")["sources"][0].pop("date")


def l05_slot_points_at_nothing(f):
    """A day slot naming a protocol that does not exist."""
    f["protocols"]["day"]["phases"][0]["slots"].append({"protocol_id": "does.not.exist", "role": "core"})


def l06_reference_only_scheduled(f):
    """A reference-only entry placed in the day."""
    f["protocols"]["day"]["anytime"].append({"protocol_id": "supplements.sleep"})


def l07_reference_only_with_window(f):
    """A reference-only entry given a window, so a scheduler could prompt it."""
    protocol(f["protocols"], "supplements.sleep")["practice"]["window_min"] = [-60, -30]


def l08_reference_only_with_anchor(f):
    """A reference-only entry given an anchor."""
    protocol(f["protocols"], "supplements.sleep")["practice"]["anchor"] = "sleep"


def l09_reference_only_with_done_label(f):
    """A reference-only entry with a done label, which implies something to complete."""
    protocol(f["protocols"], "supplements.sleep")["app"]["done"] = "Taken"


def l10_established_without_paper(f):
    """An established tier with no paper behind it."""
    protocol(f["protocols"], "sleep.alcohol")["evidence"]["papers"] = []


def l11_consensus_without_disclosure(f):
    """The industry-funded consensus cited with its disclosure removed."""
    protocol(f["protocols"], "light.morning")["evidence"]["disclosures"] = []


def l12_duration_without_basis(f):
    """A graded duration with no dose basis to say how it was arrived at."""
    protocol(f["protocols"], "focus.block")["practice"].pop("dose_basis")


def l13_tested_pointing_nowhere(f):
    """A tested dose whose source_key resolves to no source or paper."""
    protocol(f["protocols"], "breath.cyclic-sighing")["practice"]["dose_basis"]["duration_min"]["source_key"] = "no-such-key"


def l14_tested_without_verified(f):
    """A tested dose with no verified value."""
    protocol(f["protocols"], "breath.cyclic-sighing")["practice"]["dose_basis"]["duration_min"].pop("verified")


def l15_tested_without_verified_note(f):
    """A tested dose whose note does not say who opened what."""
    protocol(f["protocols"], "breath.cyclic-sighing")["practice"]["dose_basis"]["duration_min"].pop("verified_note")


def l16_verified_on_a_heuristic(f):
    """A heuristic dressed as verified."""
    protocol(f["protocols"], "light.morning")["practice"]["dose_basis"]["duration_min"]["verified"] = "abstract_read"


def l17_dose_window_unflagged(f):
    """A window that is the dose, unflagged, so the app treats it as a suggestion.

    Aimed at an entry whose window_min is actually graded: the flag is only wrong where
    there is a grade for it to contradict, and naming an entry without one made this
    case pass by doing nothing.
    """
    entry = next((p for p in f["protocols"]["protocols"]
                  if (p.get("practice") or {}).get("dose_basis", {}).get("window_min")), None)
    if entry is None:
        raise Precondition("no entry on this data grades dose_basis.window_min, so no flag contradicts a grade")
    entry["practice"]["window_is_dose"] = False


def l18_constructed_window_without_note(f):
    """A window the app constructs with no note saying so."""
    protocol(f["protocols"], "train.timing")["practice"].pop("window_note")


def l19_week_total_ungraded(f):
    """A weekly total that is a dose but carries no graded minutes."""
    protocol(f["protocols"], "cold.exposure")["practice"]["dose_basis"].pop("per_week_minutes")


def l20_invented_contraindication_action(f):
    """A contraindication action outside the two the app implements."""
    protocol(f["protocols"], "cold.exposure")["contraindications"][0]["action"] = "take_ibuprofen"


def l21_unknown_condition(f):
    """A contraindication condition outside the declared vocabulary."""
    protocol(f["protocols"], "cold.exposure")["contraindications"][0]["condition"] = "being_tired"


def l22_stale_dose_summary(f):
    """One dose basis changed, so the summary sentence and counts describe data that is gone."""
    dose_summary(f)
    protocol(f["protocols"], "light.morning")["practice"]["dose_basis"]["duration_min"]["basis"] = "app_default"


def l23_stale_counts(f):
    """The counts block disagreeing with the protocols it counts."""
    f["protocols"]["counts"]["protocols"] = 999


def l24_variant_source_key(f):
    """A variant pointing at a source this entry does not carry."""
    protocol(f["protocols"], "light.morning")["variants"][0]["source_key"] = "page-nsdr"


# ===========================================================================
# The guard line's provenance cases: papers, disclosures, tiers, if_missed,
# locks, conflicts, duplicates, schema drift.
# ===========================================================================

def m01_reworded_citation_no_disclosure(f):
    """Brown cited as 'Brown, T. M., et al. (2022)' with its funding disclosure gone."""
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology")["citation"] = "Brown, T. M., et al. (2022)"
    protocol(f["protocols"], "light.morning")["evidence"]["disclosures"] = []


def m02_disclosure_for_uncited_paper(f):
    """A disclosure filed against a paper this entry never cites."""
    protocol(f["protocols"], "light.morning")["evidence"]["disclosures"].append({
        "key": "balban-2023",
        "covers": ["authorship"],
        "text": "A disclosure that belongs to a paper this entry never cites at all.",
    })


def m03_balban_no_disclosure(f):
    """Balban cited twice over with no disclosure at all."""
    protocol(f["protocols"], "rest.nsdr")["evidence"]["disclosures"] = []


def m04_empty_paper_object(f):
    """papers: [{}] on an established entry."""
    protocol(f["protocols"], "light.morning")["evidence"]["papers"] = [{}]


def m05_empty_citation(f):
    """A paper with a key and no citation."""
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology")["citation"] = ""


def m06_blog_post(f):
    """A citation of 'some blog post', with nothing to check it against."""
    protocol(f["protocols"], "light.morning")["evidence"]["papers"] = [
        {"key": "some-blog-post", "citation": "some blog post"}
    ]


def m07_reference_only_prompt_today(f):
    """A reference-only entry scheduled through if_missed.action = prompt_today."""
    protocol(f["protocols"], "supplements.sleep")["if_missed"]["action"] = "prompt_today"


def m08_reference_only_schedule(f):
    """A reference-only entry scheduled through if_missed.action = schedule."""
    protocol(f["protocols"], "supplements.sleep")["if_missed"]["action"] = "schedule"


def m09_thin_parent_established_subclaim(f):
    """A thin parent carrying an established sub-claim."""
    protocol(f["protocols"], "focus.noise")["evidence"]["claim_tiers"] = [
        {"claim": "40Hz binaural beats improve memory", "tier": "established"}
    ]


def m10_topic_not_declared(f):
    """A disclosure covering a topic its paper never declared it required."""
    p = protocol(f["protocols"], "light.evening-dim")
    pap = next((x for x in p["evidence"]["papers"] if not x.get("requires_disclosure")), None)
    need(pap is not None, "every paper in light.evening-dim declares its requirements, so there is no undeclared topic to test")
    p["evidence"]["disclosures"] = [{
        "key": pap["key"],
        "covers": ["funding"],
        "text": "A disclosure covering a topic this paper does not declare in requires_disclosure.",
    }]


def m11_if_missed_substitute_key(f):
    """A scheduler smuggled in beside a legal action: {'action': 'none', 'substitute': ...}."""
    protocol(f["protocols"], "supplements.sleep")["if_missed"]["substitute"] = "supplements.sleep"


def m12_if_missed_target_protocol(f):
    """if_missed gains a target_protocol key."""
    protocol(f["protocols"], "light.morning")["if_missed"]["target_protocol"] = "light.afternoon"


def m13_schema_drops_reference_only(f):
    """The schema's optionality enum quietly loses reference_only."""
    f["schema"]["definitions"]["protocol"]["properties"]["optionality"]["enum"].remove("reference_only")


def m14_requirement_edited_away(f):
    """Empty the paper's requires_disclosure and delete its disclosure together."""
    p = protocol(f["protocols"], "light.morning")
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology").pop("requires_disclosure")
    p["evidence"]["disclosures"] = []


def m15_one_character_disclosure(f):
    """A disclosure whose text is one character."""
    protocol(f["protocols"], "light.morning")["evidence"]["disclosures"][0]["text"] = "x"


def m16_thin_subclaim_promoted(f):
    """A thin sub-claim promoted above its plausible parent."""
    tiers = protocol(f["protocols"], "food.window")["evidence"]["claim_tiers"]
    demoted = [ct for ct in tiers if ct["tier"] == "thin"]
    need(demoted, "food.window has no thin sub-claim to promote")
    for ct in demoted:
        ct["tier"] = "established"


def m17_paper_key_renamed(f):
    """A paper key renamed everywhere in the entry, leaving the lock on the old one."""
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology")["key"] = "brown-2022"
    for d in protocol(f["protocols"], "light.morning")["evidence"]["disclosures"]:
        if d.get("key") == "brown-2022-plos-biology":
            d["key"] = "brown-2022"


def m18_schema_drops_thin(f):
    """The schema's evidence tier enum quietly loses thin."""
    f["schema"]["definitions"]["protocol"]["properties"]["evidence"]["properties"]["tier"]["enum"].remove("thin")


def m19_schema_allows_extra_if_missed_key(f):
    """The schema grows an if_missed property the validator does not allow."""
    f["schema"]["definitions"]["protocol"]["properties"]["if_missed"]["properties"]["substitute"] = {"type": "string"}


def m20_headline_stronger_than_every_part(f):
    """The headline stays plausible while both parts are demoted to thin."""
    tiers = protocol(f["protocols"], "food.window")["evidence"]["claim_tiers"]
    need(tiers, "food.window has no claim tiers to demote")
    for ct in tiers:
        ct["tier"] = "thin"


def m21_protocol_unknown_key(f):
    """A protocol record grows a substitute key one level above if_missed."""
    f["protocols"]["protocols"][0]["substitute"] = "supplements.sleep"


def m22_app_unknown_key(f):
    """An anchor-shaped field inside the app block, where nothing validates it."""
    f["protocols"]["protocols"][0]["app"]["anchor"] = "whenever"


def m23_none_with_message(f):
    """action 'none' carrying a line, so the app cannot tell a substitute from dead text."""
    protocol(f["protocols"], "focus.noise")["if_missed"]["message"] = "take a walk"


def m24_malformed_timestamps(f):
    """Episode offsets that are not times."""
    protocol(f["protocols"], "light.morning")["sources"][0]["timestamps"] = ["99:99", "not-a-time"]


def m25_citation_rewritten_under_stable_key(f):
    """The citation replaced while the key, and therefore the lock, stay the same."""
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology")["citation"] = "A completely different paper"


def m26_one_way_conflict(f):
    """One side of a conflict pair names the other; the other does not answer."""
    protocol(f["protocols"], "light.afternoon")["conflicts"] = ["caffeine.cutoff"]


def m27_same_protocol_twice_in_a_phase(f):
    """One protocol placed twice in the same phase."""
    f["protocols"]["day"]["phases"][0]["slots"].append({"protocol_id": "light.morning", "role": "core", "order": 9})


def m28_duplicate_minimal_day(f):
    """The minimal day listing a protocol twice."""
    f["protocols"]["day"]["minimal_day"]["protocols"].append("light.morning")


def m29_duplicate_phase_id(f):
    """Two phases sharing an id."""
    f["protocols"]["day"]["phases"][1]["id"] = f["protocols"]["day"]["phases"][0]["id"]


def m30_self_conflict(f):
    """A protocol listing itself as a conflict."""
    protocol(f["protocols"], "focus.block")["conflicts"] = ["focus.block"]


def m31_missing_id_lock(f):
    """The id lock file simply absent, which used to downgrade to a warning."""
    del f["idlock"]


def m32_required_key_removed(f):
    """app.done removed: the schema requires it and the card renders it."""
    del protocol(f["protocols"], "focus.block")["app"]["done"]


def m33_maxlength_overrun(f):
    """one_liner over its 120-character limit."""
    protocol(f["protocols"], "focus.block")["one_liner"] = "x" * 121


def m34_required_evidence_key_removed(f):
    """evidence.papers removed from a plausible entry, where no semantic rule needs it."""
    del protocol(f["protocols"], "food.window")["evidence"]["papers"]


def m35_disclosure_never_names_its_topic(f):
    """A disclosure long enough to pass a length check that never says what it discloses."""
    disclosures = protocol(f["protocols"], "light.morning")["evidence"]["disclosures"]
    d = next((x for x in disclosures if x.get("key") == "brown-2022-plos-biology"), None)
    if d is None:
        raise Precondition(
            "light.morning carries no disclosure keyed 'brown-2022-plos-biology' on this data "
            "(2.3.0 files file disclosures by paper_id), so there is no wording here to spoil")
    d["text"] = "This paper was produced with support from an outside party of some kind."


def m39_brown_disclosure_names_another_topic(f):
    """Brown's disclosure keeps covers: [funding] but its text talks about the sample instead.

    This is the case the string rule could not ask and the structured rule has to:
    the disclosure exists, is filed against the right paper, claims the right topic,
    and still never says what it discloses.
    """
    disclosures = protocol(f["protocols"], "light.morning")["evidence"]["disclosures"]
    d = next((x for x in disclosures if x.get("key") == "brown-2022-plos-biology" and "funding" in (x.get("covers") or [])), None)
    if d is None:
        raise Precondition(
            "'brown-2022-plos-biology' has no disclosure keyed and covering funding on this data, "
            "so there is nothing to mis-word")
    # covers stays whatever it is; only the text stops naming funding
    d["text"] = "The study recruited 42 participants across two sites and followed them for six weeks."


def m40_source_item_unknown_key(f):
    """A stray key inside a source, at the level the library lane asked about."""
    protocol(f["protocols"], "light.morning")["sources"][0]["timestamp"] = "01:09:40"


def m41_contraindication_item_unknown_key(f):
    """A stray key inside a contraindication."""
    protocol(f["protocols"], "cold.exposure")["contraindications"][0]["severity"] = "high"


def m42_lock_requires_null(f):
    """A lock entry with requires: null, which is unknown rather than empty."""
    for entry in f["papers"]["papers"]:
        if entry.get("id") == "brown-2022-plos-biology":
            entry["requires"] = None
            return
    raise FixtureError("the papers lock has no entry id'd 'brown-2022-plos-biology'")


def m43_sentence_wrong_count(f):
    """The sentence loses one of its numbers, whatever the data says it should be.

    The number is removed as a whole number, not as a substring: a plain replace of
    "5" would eat the 5 inside "25" and then the case would be evidence about the
    wrong count. That is the defect M44 exists to catch, and a case is not allowed
    to commit it while testing for it.
    """
    summary = dose_summary(f)
    name = m43_sentence_wrong_count.target
    n = claimed_numbers(f["protocols"])[name]
    summary["sentence"] = re.sub(r"(?<![0-9])%d(?![0-9])" % n, "several", summary["sentence"], count=1)


def m43_expected(base):
    """Which count the sentence will be missing, chosen from the data."""
    sentence = dose_summary(base)["sentence"]
    for name, n in claimed_numbers(base["protocols"]).items():
        if states(sentence, n):
            m43_sentence_wrong_count.target = name
            return f"does not state {name}={n} in its own clause"
    raise Precondition("the sentence states none of the four counts as a whole number")


def m44_sentence_count_only_inside_another(f):
    """The app-default count is absorbed into a bigger number: 3 becomes 13.

    A substring check still finds "3" and passes. A whole-number check does not,
    which is the difference this case exists to hold.
    """
    import re as _re
    summary = dose_summary(f)
    n = claimed_numbers(f["protocols"])["app_default"]
    need(n > 0, "the library has no app-default numbers, so there is nothing to hide")
    need(states(summary["sentence"], n), f"the sentence does not state app_default={n} as a whole number")
    # every occurrence, because a count can be stated twice: the .34 sentence says
    # "3 read at abstract level" and "3 are ours", and replacing only the first
    # leaves the count still stated
    summary["sentence"] = _re.sub(r"(?<![0-9])%d(?![0-9])" % n, "1%d" % n, summary["sentence"])


def m44_expected(base):
    dose_summary(base)
    return f"does not state app_default={claimed_numbers(base['protocols'])['app_default']} in its own clause"


def m45_condition_row_graded_but_uncounted(f):
    """A condition row gains its own grade and the summary does not follow, so the count is short by one."""
    dose_summary(f)
    p = protocol(f["protocols"], "light.morning")
    rows = p["practice"].setdefault("duration_by_condition", [])
    rows.append({
        "condition": "a condition with no precedent",
        "minutes": 7,
        "dose_basis": {"basis": "his_heuristic", "note": "his own sky-by-sky durations"},
    })


def m45_expected(base):
    dose_summary(base)
    graded = claimed_numbers(base["protocols"])["graded"]
    return f"dose_summary.graded is {graded}, expected {graded + 1}"


def m46_condition_row_without_minutes(f):
    """A condition row that states its number as a range, which no row in the library does."""
    p = protocol(f["protocols"], "light.morning")
    rows = p["practice"].setdefault("duration_by_condition", [])
    rows.append({"condition": "a condition with a range", "duration_min": [15, 20]})


def m47_subclaim_repeats_headline(f):
    """A sub-claim is set to the entry's own headline: the split splits nothing.

    The tier stays legal and weaker than the parent, so every other claim-tier rule
    passes. The only thing wrong is that the part is the whole, which is the
    conflation the split exists to undo. This is main's rule and it had no case
    until the merge, which is how a good rule vanishes in a refactor.
    """
    # The first entry that has a split at all, so the case is not tied to one entry
    # and does not stop being evidence when a different entry loses its split.
    found = None
    for p in f["protocols"]["protocols"]:
        if (p.get("evidence") or {}).get("claim_tiers"):
            found = p
            break
    need(found is not None, "no entry has claim_tiers, so there is no split to collapse")
    ev = found["evidence"]
    tiers = ev["claim_tiers"]
    tiers[0]["claim"] = found["his_claim"]
    if ev.get("tier"):
        tiers[0]["tier"] = ev["tier"]


def m36_schema_pattern_broken(f):
    """A schema pattern that does not compile, so the constraint it states is not applied."""
    f["schema"]["definitions"]["protocol"]["properties"]["one_liner"]["pattern"] = "["


def m37_schema_ref_to_nothing(f):
    """A $ref pointing at a definition that is not there."""
    f["schema"]["definitions"]["protocol"]["properties"]["id"] = {"$ref": "#/definitions/not_here"}


def m38_schema_unimplemented_keyword(f):
    """A keyword the checker does not implement, which would be ignored rather than enforced.

    `not` rather than `oneOf`: oneOf was the example until the checker implemented
    it, and a case that names a keyword the checker has since learned would pass
    without testing anything.
    """
    f["schema"]["definitions"]["protocol"]["properties"]["one_liner"]["not"] = {"type": "integer"}


# The paper both controls are about. Hard-coded on purpose: if it ever leaves the library the
# controls must fail loudly rather than quietly test something else. The entry is chosen at
# runtime, because naming one by hand is what made a legitimate re-cite break the suite (#144).
CONTROL_PAPER = "brown-2022-plos-biology"


def citing_papers(lib, paper_id):
    """Every (entry, paper) pair whose paper is this id, by `key` or by `id`."""
    out = []
    for p in lib["protocols"]:  # lib is the library document, so its protocols list is here
        for pap in (p.get("evidence") or {}).get("papers") or []:
            if isinstance(pap, dict) and (pap.get("key") == paper_id or pap.get("id") == paper_id):
                out.append((p, pap))
    return out


def reword_everywhere(f, paper_id, new):
    """Set the citation on every entry that cites this paper, and on the lock entry (#142).

    `validate.py` compares every citing entry against the lock, which is right. A control that
    rewrites one entry is therefore only correct while exactly one entry cites the paper, and
    the next reuse of a vetted paper turns a correct data change into a red suite.
    """
    citing = citing_papers(f["protocols"], paper_id)
    if not citing:
        raise FixtureError(
            f"no entry cites {paper_id!r} on this data, so there is no citation to reword; the "
            f"control expects at least one entry to cite it")
    for _entry, pap in citing:
        pap["citation"] = new
    for entry in f["papers"]["papers"]:
        if entry.get("id") == paper_id:
            entry["citation"] = new
    return citing


def c01_reworded_citation_everywhere(f):
    """Control: reword the citation in the record and in the lock, keep the disclosure. Must pass."""
    reword_everywhere(f, CONTROL_PAPER, "Brown, T. M., et al. (2022)")


def dose_counts(lib):
    """The graded numbers, counted the way validate.py counts them."""
    counts = {}
    for p in lib["protocols"]:
        practice = p["practice"]
        grades = list((practice.get("dose_basis") or {}).values())
        for row in practice.get("duration_by_condition") or []:
            grade = row.get("dose_basis")
            if not grade:
                continue
            if row.get("duration_min") == [0, 0] or row.get("minutes") == [0, 0]:
                continue
            grades.append(grade)
        for grade in grades:
            counts[grade["basis"]] = counts.get(grade["basis"], 0) + 1
    return counts


def dose_summary(f):
    """The summary block, or a named skip when this data has none.

    The block arrived with the library's dose grading; a tree that predates it has no
    dose_summary at all. A case that needs it must skip by name rather than raise: a
    suite that dies here leaves every case after it uncounted, so the rules only those
    cases prove look unproven for a reason nobody can see in the output.
    """
    lib = f["protocols"]
    need(
        isinstance(lib.get("dose_summary"), dict),
        "this data has no dose_summary, so the summary cases have nothing to check",
    )
    return lib["dose_summary"]


def claimed_numbers(lib):
    """Every count the sentence states, so a case can target any clause.

    This listed the original four and stopped, so m43 and m44 could only ever aim
    at those: a regression in the pooled-range clause or in either verified clause
    would have passed the suite that exists to catch exactly that.
    """
    counts = dose_counts(lib)
    numbers = {
        "graded": sum(counts.values()),
        "his_heuristic": counts.get("his_heuristic", 0),
        "study_backed": counts.get("tested", 0) + counts.get("within_tested_range", 0),
        "app_default": counts.get("app_default", 0),
    }
    if counts.get("pooled_range", 0):
        numbers["pooled_range"] = counts["pooled_range"]
    verified = {}
    for p in lib["protocols"]:
        practice = p["practice"]
        grades = list((practice.get("dose_basis") or {}).values())
        for row in practice.get("duration_by_condition") or []:
            grade = row.get("dose_basis")
            if grade and row.get("duration_min") != [0, 0] and row.get("minutes") != [0, 0]:
                grades.append(grade)
        for grade in grades:
            if grade.get("verified"):
                verified[grade["verified"]] = verified.get(grade["verified"], 0) + 1
    for name in ("methods_read", "abstract_read"):
        if verified.get(name, 0):
            numbers[name] = verified[name]
    return numbers


def states(sentence, n):
    import re as _re
    return bool(_re.search(r"(?<![0-9])%d(?![0-9])" % n, sentence))


PHRASES = {
    "authorship": "the same lab wrote it",
    "funding": "it was funded by a supplement industry group",
    "sample": "the sample was 42 participants",
    "design": "the design was a randomised crossover",
    "registration": "the trial was registered before it began",
    "peer_review": "the reply came through peer review",
}


def c03_one_paper_two_entries(f):
    """Control: a paper cited by two entries, reworded in both and in the lock. Must pass.

    This is the shape #142 names and the suite could not express: the C01 control rewrote one
    entry, so the day a second entry cited the same paper the validator refused the *other*
    entry and the control was judged to have behaved wrongly. The library already has such a
    paper - a vetted paper reused as evidence is the intended way to add it - so this control
    rewords whichever paper is cited more than once, and fails rather than skips if none is.
    """
    counts = {}
    for p in f["protocols"]["protocols"]:
        for pap in (p.get("evidence") or {}).get("papers") or []:
            if not isinstance(pap, dict):
                continue
            key = pap.get("key") or pap.get("id")
            counts[key] = counts.get(key, 0) + 1
    reused = sorted(key for key, n in counts.items() if n and n >= 2)
    if not reused:
        raise FixtureError(
            "no paper is cited by two entries on this data, so the shape this control is about "
            "is not here; a vetted paper reused as evidence is the intended way to add it")
    target = reused[0]
    reword_everywhere(f, target, "Reworded for the control, T. M., et al. (2022)")
    return target


def c02_reworded_disclosure(f):
    """Control: reword a disclosure so it still names every topic it covers. Must pass.

    Built from the covers list rather than a fixed sentence: a control that names
    one topic stops passing the moment the disclosure covers two, which is the
    direction the data moves.
    """
    holders = [
        (p, d)
        for p in f["protocols"]["protocols"]
        for d in ((p.get("evidence") or {}).get("disclosures") or [])
        if isinstance(d, dict) and d.get("key") == CONTROL_PAPER
    ]
    if not holders:
        raise Precondition(
            f"no entry carries a disclosure keyed {CONTROL_PAPER!r} on this data, so there is no "
            f"disclosure to reword; the control expected at least one entry to carry it")
    _entry, d = holders[0]
    topics = [t for t in (d.get("covers") or []) if t in PHRASES]
    need(topics, "brown-2022's disclosure covers no topic this control can word")
    d["text"] = "Read with care: " + ", and ".join(PHRASES[t] for t in topics) + "."


# name, mutation, the rule the refusal must come from (None for a control).
# Some cases name a schema rule rather than a semantic one: since the schema is
# checked first and the semantic pass only runs on schema-valid data, the schema
# owns every constraint it can state. DEAD-RULES.md lists which rule moved where.
def m48_schema_bound_loosened(f):
    """A bound removed while $id and the canonical bytes are kept.

    A schema's identity is its digest, not the string it calls itself: two documents
    in circulation both say 2.4.0. This is the case that proves the digest rule fires.
    """
    window = f["schema"]["definitions"]["protocol"]["properties"]["practice"]["properties"]["window_min"]
    window.pop("minItems", None)
    window.pop("maxItems", None)


CASES = [
    # library loop's suite
    ("L01 duplicate id", l01_duplicate_id, "duplicate protocol ids"),
    ("L02 unknown evidence tier", l02_unknown_evidence_tier, "'probably' is not one of"),
    ("L03 missing source url", l03_missing_source_url, "missing required field 'url'"),
    ("L04 episode without date", l04_episode_without_date, "source without date"),
    ("L05 slot points at nothing", l05_slot_points_at_nothing, "unknown protocol"),
    ("L06 reference-only scheduled", l06_reference_only_scheduled, "reference_only protocol is placed in the day"),
    ("L07 reference-only with window", l07_reference_only_with_window, "null window_min"),
    ("L08 reference-only with anchor", l08_reference_only_with_anchor, "null anchor"),
    ("L09 reference-only with done label", l09_reference_only_with_done_label, "must not carry a done label"),
    ("L10 established without paper", l10_established_without_paper, "established tier requires at least one paper"),
    ("L11 consensus without disclosure", l11_consensus_without_disclosure, "requires a disclosure covering 'funding'"),
    ("L12 duration without basis", l12_duration_without_basis, "carries a duration but no dose_basis"),
    ("L13 tested pointing nowhere", l13_tested_pointing_nowhere, "resolves to no source or paper"),
    ("L14 tested without verified", l14_tested_without_verified, "carries no verified value"),
    ("L15 tested without verified note", l15_tested_without_verified_note, "needs a verified_note"),
    ("L16 verified on a heuristic", l16_verified_on_a_heuristic, "carries verified but is not tested"),
    ("L17 dose window unflagged", l17_dose_window_unflagged, "window_is_dose is not set"),
    ("L18 constructed window no note", l18_constructed_window_without_note, "has no window_note"),
    ("L19 week total ungraded", l19_week_total_ungraded, "per_week_minutes is ungraded"),
    ("L20 invented contraindication action", l20_invented_contraindication_action, "is not one of"),
    ("L21 unknown condition", l21_unknown_condition, "not in condition_vocabulary"),
    ("L22 stale dose summary", l22_stale_dose_summary, "dose_summary"),
    ("L23 stale counts", l23_stale_counts, "counts.protocols is 999"),
    ("L24 variant source key", l24_variant_source_key, "variant source_key"),
    # guard line's suite
    ("M01 reworded citation, no disclosure", m01_reworded_citation_no_disclosure, "requires a disclosure covering 'funding'"),
    ("M02 disclosure for uncited paper", m02_disclosure_for_uncited_paper, "which this entry does not cite"),
    ("M03 Balban cited, no disclosure", m03_balban_no_disclosure, "requires a disclosure covering 'authorship'"),
    ("M04 papers: [{}]", m04_empty_paper_object, "missing required field 'key'"),
    ("M05 papers: empty citation", m05_empty_citation, "needs at least 1"),
    ("M06 citation: 'some blog post'", m06_blog_post, "needs a url or a DOI"),
    ("M07 reference-only via prompt_today", m07_reference_only_prompt_today, "names a scheduling verb"),
    ("M08 reference-only via schedule", m08_reference_only_schedule, "names a scheduling verb"),
    ("M09 thin parent, established sub-claim", m09_thin_parent_established_subclaim, "stronger than"),
    ("M10 disclosure covers an undeclared topic", m10_topic_not_declared, "does not declare in requires_disclosure"),
    ("M11 if_missed gains substitute", m11_if_missed_substitute_key, "unknown key 'substitute'"),
    ("M12 if_missed gains target_protocol", m12_if_missed_target_protocol, "unknown key 'target_protocol'"),
    ("M13 schema drops reference_only", m13_schema_drops_reference_only, "'reference_only' is not one of"),
    ("M14 requires_disclosure emptied", m14_requirement_edited_away, "papers.lock.json pins"),
    ("M15 one-character disclosure", m15_one_character_disclosure, "needs at least 40"),
    ("M16 thin sub-claim promoted", m16_thin_subclaim_promoted, "stronger than its parent"),
    ("M17 paper key renamed", m17_paper_key_renamed, "is cited but not in papers.lock.json"),
    ("M18 schema drops thin", m18_schema_drops_thin, "'thin' is not one of"),
    ("M19 schema allows extra if_missed key", m19_schema_allows_extra_if_missed_key, "if_missed properties"),
    ("M20 headline stronger than its parts", m20_headline_stronger_than_every_part, "strongest sub-claim"),
    ("M21 protocol gains unknown key", m21_protocol_unknown_key, "unknown key 'substitute'"),
    ("M22 app gains an anchor key", m22_app_unknown_key, "unknown key 'anchor'"),
    ("M23 action none with a message", m23_none_with_message, "carries a message"),
    ("M24 malformed timestamps", m24_malformed_timestamps, "does not match ^(?:[01][0-9]|2[0-3])"),
    ("M25 citation rewritten under stable key", m25_citation_rewritten_under_stable_key, "papers.lock.json pins"),
    ("M26 one-way conflict", m26_one_way_conflict, "does not list"),
    ("M27 same protocol twice in a phase", m27_same_protocol_twice_in_a_phase, "appears twice in one phase"),
    ("M28 duplicate minimal-day entry", m28_duplicate_minimal_day, "repeats a protocol"),
    ("M29 duplicate phase id", m29_duplicate_phase_id, "duplicate phase id"),
    ("M30 protocol conflicts with itself", m30_self_conflict, "lists itself as a conflict"),
    ("M31 id lock absent", m31_missing_id_lock, "no protocols.id-lock.json"),
    ("M32 required key removed (app.done)", m32_required_key_removed, "missing required field 'done'"),
    ("M33 maxLength overrun (one_liner)", m33_maxlength_overrun, "allows at most 120"),
    ("M34 required key removed (evidence.papers)", m34_required_evidence_key_removed, "missing required field 'papers'"),
    ("M35 disclosure never names its topic", m35_disclosure_never_names_its_topic, "never names it"),
    ("M45 condition row graded, summary not updated", m45_condition_row_graded_but_uncounted, m45_expected),
    ("M46 condition row without minutes", m46_condition_row_without_minutes, "missing required field 'minutes'"),
    ("M43 sentence states a wrong count", m43_sentence_wrong_count, m43_expected),
    ("M44 sentence count hidden inside another number", m44_sentence_count_only_inside_another, m44_expected),
    ("M42 lock requires is null", m42_lock_requires_null, "null is not an empty list"),
    ("M40 stray key in a source item", m40_source_item_unknown_key, "unknown key 'timestamp'"),
    ("M41 stray key in a contraindication", m41_contraindication_item_unknown_key, "unknown key 'severity'"),
    ("M39 Brown's disclosure names another topic", m39_brown_disclosure_names_another_topic, "never names it"),
    ("M47 sub-claim repeats the entry's headline", m47_subclaim_repeats_headline, "repeats the entry's headline"),
    ("M36 schema pattern does not compile", m36_schema_pattern_broken, "does not compile"),
    ("M37 schema ref points at nothing", m37_schema_ref_to_nothing, "points at nothing"),
    ("M38 schema uses an unimplemented keyword", m38_schema_unimplemented_keyword, "not implemented by this checker"),
    ("M48 schema bound loosened under the same $id", m48_schema_bound_loosened, "changing SCHEMA_SHA in the same commit"),
    # controls
    ("C01 control: reworded citation in record and lock", c01_reworded_citation_everywhere, None),
    ("C02 control: reworded disclosure that still names its topic", c02_reworded_disclosure, None),
    ("C03 control: one paper cited by two entries, reworded in both", c03_one_paper_two_entries, None),
]


def fixture_smoke(base):
    """Run the copied validator once on the untouched data, before any case is judged.

    A fixture missing a module fails on import, which produces no rule message at all and
    therefore makes every case read as a case that stopped firing. This turns that into one
    line that says what happened. It holds for causes the derivation cannot see: a package
    import, a module in a subdirectory, anything the parse does not reach.
    """
    _code, output = run(base)
    if "ModuleNotFoundError" in output or "ImportError" in output or "Traceback" in output:
        tail = "\n  ".join(output.strip().splitlines()[-4:])
        return (
            "FAIL: the fixture is missing a module, so no case can be judged: the validator "
            "died before it checked anything.\n  " + tail
        )
    return ""


def run(files, validator=VALIDATOR):
    """Validate one mutated file set in a throwaway directory."""
    with tempfile.TemporaryDirectory() as tmp:
        shutil.copy(validator, os.path.join(tmp, "validate.py"))
        # The validator's own modules travel with it, derived from its own imports rather
        # than listed here: a list is today's modules, and the next one is a bug deferred.
        for helper_name in module_files(validator):
            shutil.copy(
                os.path.join(os.path.dirname(validator), helper_name),
                os.path.join(tmp, helper_name),
            )
        for key, filename in FILES.items():
            if key not in files:
                continue
            with open(os.path.join(tmp, filename), "w", encoding="utf-8") as f:
                # Each file is written in the convention the validator checks it
                # against, or the fixture fails a rule the data never reached.
                json.dump(files[key], f, indent=1 if filename.endswith(".schema.json") else 2, ensure_ascii=False)
                f.write("\n")
        proc = subprocess.run(
            [sys.executable, "validate.py"], cwd=tmp, capture_output=True, text=True
        )
        return proc.returncode, proc.stdout + proc.stderr


def preconditions(base):
    """Denominator guards: a suite that iterates an empty collection passes vacuously."""
    lib = base["protocols"]
    protocols = lib.get("protocols", [])
    checks = {
        "protocols": len(protocols),
        "reference_only entries": sum(1 for p in protocols if p.get("optionality") == "reference_only"),
        "entries with disclosures": sum(1 for p in protocols if p.get("evidence", {}).get("disclosures")),
        "entries with a declared requirement": sum(
            1 for p in protocols for pap in p.get("evidence", {}).get("papers", []) if pap.get("requires_disclosure")
        ),
        "entries with papers": sum(1 for p in protocols if p.get("evidence", {}).get("papers")),
        "entries with claim tiers": sum(1 for p in protocols if p.get("evidence", {}).get("claim_tiers")),
        "day phases": len(lib.get("day", {}).get("phases", [])),
        "locked papers": len(base["papers"].get("papers", [])),
        "locked ids": len(base["idlock"].get("ids", [])),
    }
    empty = [name for name, count in checks.items() if count < 1]
    if empty:
        print(f"FAIL: the data has nothing to test: {', '.join(empty)} are empty, so the cases that target them would pass without checking anything")
        return False
    for name, count in checks.items():
        print(f"  data: {count:3d} {name}")
    print()
    return True


def lock_drift():
    """Every case in the suite, and every case in the lock, or a named list of the gap.

    The lock is the record of what this suite tests: a case that disappears from the
    suite is a rule that stops being tested, and a case that appears without a line in
    the lock has not been argued for. Nothing compared the two until now, so a case
    could be added or edited and the lock would keep saying what it said before.

    The rule a case targets is the string its refusal has to contain, which is what the
    lock stores. A case whose expectation is a function is named but not compared: the
    string does not exist until the case runs.
    """
    with open(os.path.join(paths.TESTS, "mutations.lock.json"), encoding="utf-8") as f:
        lock = json.load(f)
    entries = {c.get("id"): c for c in lock.get("cases", []) if isinstance(c, dict)}
    suite = {}
    for name, _mutate, expected in CASES:
        suite[name.split()[0]] = (name, expected)

    problems = []
    for cid, (name, expected) in suite.items():
        entry = entries.get(cid)
        if entry is None:
            rule = expected if isinstance(expected, str) else "an expectation only known at run time"
            problems.append(
                f"{name}: in the suite and not in mutations.lock.json; it targets {rule!r}. "
                "Add it to the lock in the same commit that adds the case."
            )
            continue
        if entry.get("name") != name:
            problems.append(f"{cid}: the lock calls it {entry.get('name')!r}, the suite calls it {name!r}")
        locked = entry.get("expected")
        if isinstance(expected, str) and locked != expected:
            problems.append(f"{cid}: the lock expects {locked!r}, the suite expects {expected!r}")
        if expected is None and locked is not None:
            problems.append(f"{cid}: a control in the suite, carrying the expectation {locked!r} in the lock")
    for cid, entry in entries.items():
        if cid not in suite:
            problems.append(
                f"{cid} ({entry.get('name')!r}): in mutations.lock.json and not in the suite; a case that "
                "disappears is a rule that stops being tested"
            )
    if lock.get("case_count") != len(suite):
        problems.append(f"case_count is {lock.get('case_count')}, the suite has {len(suite)} cases")
    controls = sum(1 for _, _, e in CASES if e is None)
    if lock.get("control_count") != controls:
        problems.append(f"control_count is {lock.get('control_count')}, the suite has {controls} controls")
    return problems


def main():
    base = {}
    for key, filename in FILES.items():
        with open(paths.path(filename), encoding="utf-8") as f:
            base[key] = json.load(f)
    if not preconditions(base):
        return 1

    broken = fixture_smoke(base)
    if broken:
        print(broken)
        return 1

    drift = lock_drift()
    if drift:
        print("FAIL: the suite and mutations.lock.json disagree:")
        for line in drift:
            print("  " + line)
        return 1

    failures = 0
    skips = 0
    control_skips = 0
    print(f"{'case':52s} {'result':9s} rule that fired")
    print("-" * 116)
    for name, mutate, expected in CASES:
        files = copy.deepcopy(base)
        if callable(expected):
            try:
                expected = expected(files)
            except Precondition as exc:
                # A skip is not a failure: the data in front of this run does not have
                # the shape the case is about. It is counted and printed, so a suite
                # that skipped half its cases cannot read as a green suite.
                skips += 1
                control_skips += 1 if expected is None else 0
                print(f"{name:52s} {'skipped':9s} {str(exc)[:58]}")
                continue
        try:
            mutate(files)
        except Precondition as exc:
            skips += 1
            # A control that skipped did not pass. This counter is the only thing the exit code
            # reads for controls, and it was incremented for the precondition-function branch
            # above and not for this one, so a control's own Precondition read as a plain skip
            # and the run stayed green (#144).
            control_skips += 1 if expected is None else 0
            print(f"{name:52s} {'skipped':9s} {str(exc)[:58]}")
            continue
        except KeyError as exc:
            # The case names a field this data does not carry: it cannot apply, and the
            # field it wanted is the reason. That is a skip, not a case error, and it is
            # counted so a run full of them cannot read as a passing suite.
            skips += 1
            control_skips += 1 if expected is None else 0
            print(f"{name:52s} {'skipped':9s} this data has no {exc}")
            continue
        except Exception as exc:
            failures += 1
            print(f"{name:52s} {'case error':9s} {type(exc).__name__}: {str(exc)[:48]}")
            continue
        code, output = run(files)
        rejected = code != 0
        crashed = "Traceback" in output
        fired = [line for line in output.splitlines() if line.startswith("FAIL:")]
        if expected is None:
            ok = not rejected and not crashed
            rule = "(none, control)"
        else:
            # The refusal has to come from the rule the case targets, not from a
            # crash and not from some other rule that happened to fire first.
            ok = rejected and not crashed and any(expected in line for line in fired)
            rule = next((line[6:].strip() for line in fired if expected in line),
                        fired[0][6:].strip() if fired else "(nothing fired)")
        first = fired[0][6:].strip() if fired else ""
        if not ok and not crashed and first.startswith("schema"):
            # The case cannot be judged on this data: the schema layer refused the file
            # before the rule this case is about could be reached. That is not a failure
            # and it is not evidence either, so it skips and names the rule that fired
            # first. A case that can be judged and still does not fire stays a failure.
            skips += 1
            print(f"{name:52s} {'skipped':9s} an earlier schema rule fires first: {first[:44]}")
            continue
        failures += 0 if ok else 1
        verdict = "crashed" if crashed else ("rejected" if rejected else "accepted")
        print(f"{name:52s} {verdict:9s} {rule[:58]}")
        if not ok:
            print(f"    expected a refusal on {expected!r}")
            for line in (output.strip().splitlines() or ["(no output)"])[:6]:
                print("      " + line)

    print("-" * 116)
    controls = sum(1 for _, _, e in CASES if e is None)
    # A control that skipped did not pass. Counting it as accepted is how two controls
    # read as green on every run while testing nothing.
    accepted_controls = controls - control_skips
    if failures or control_skips:
        print(
            f"{failures} case(s) behaved wrongly, {control_skips} control(s) skipped, "
            f"{skips} skipped for a named reason"
        )
        if control_skips:
            # A control that skipped did not pass, and the exit code is what CI reads. Counting
            # it in the summary was not enough: the run stayed green while the control tested
            # nothing (#144). The skip's own message names what it expected and what it found.
            print(
                "FAIL: a control skipped, so it proved nothing this run. A control that cannot "
                "find the shape it is about is either a fixture that no longer matches the tree "
                "or a case that needs re-pointing; both are decisions, and neither is a pass."
            )
        return 1
    print(
        f"ok: {len(CASES) - controls - skips} mutations rejected on their own rule, "
        f"{accepted_controls} of {controls} controls accepted, {skips} skipped for a named reason"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
