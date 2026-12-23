#!/usr/bin/env python3
"""Break the library on purpose and check that validate.py refuses it.

Each case is a falsification a reviewer could make: a citation reworded until
its disclosure is gone, a disclosure moved to the wrong paper, a paper's
requires_disclosure emptied, a scheduler smuggled into if_missed, an enum
quietly narrowed in the schema, a sub-claim promoted above its parent. Every
case must fail, and must fail on the rule it targets, not by accident. The last
case is a control: it changes data that must remain legal, and it has to pass.

    python3 mutations.py

Exit code 1 if any mutation is accepted or any control is rejected. Each case
runs validate.py in a temporary directory, so the real files are never touched.
"""
import copy
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
FILES = {
    "protocols": "protocols.json",
    "schema": "protocols.schema.json",
    "idlock": "protocols.id-lock.json",
    "papers": "papers.lock.json",
}
VALIDATOR = os.path.join(HERE, "validate.py")
LOCK = os.path.join(HERE, "mutations.lock.json")
RULES_DOC = os.path.join(HERE, "CHALLENGES.md")


def protocol(lib, pid):
    for p in lib["protocols"]:
        if p["id"] == pid:
            return p
    raise KeyError(pid)


def paper(lib, pid, paper_id):
    for pap in protocol(lib, pid)["evidence"]["papers"]:
        if pap["id"] == paper_id:
            return pap
    raise KeyError(paper_id)


# --- provenance -------------------------------------------------------------

def m01_brown_reworded_no_disclosure(f):
    """Brown cited as 'Brown, T. M., et al. (2022)' with its disclosure gone."""
    p = protocol(f["protocols"], "light.morning")
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology")["citation"] = "Brown, T. M., et al. (2022)"
    p["evidence"]["disclosures"] = []


def m46_disclosure_dropped_from_the_entry_that_needs_it(f):
    """The industry-funding disclosure is deleted from the entry whose paper requires it."""
    protocol(f["protocols"], "light.morning")["evidence"]["disclosures"] = []


def m47_disclosure_on_a_paper_that_does_not_require_it(f):
    """A disclosure is filed against a paper whose requires_disclosure never asked for that topic."""
    protocol(f["protocols"], "light.evening-dim")["evidence"]["disclosures"] = [
        {
            "paper_id": "mason-2022-pnas-light-sleep",
            "covers": ["industry_funding"],
            "text": "Industry funding is disclosed here, against a paper that does not declare it.",
        }
    ]


def m03_balban_no_disclosure(f):
    """Balban cited with no disclosure at all."""
    protocol(f["protocols"], "rest.nsdr")["evidence"]["disclosures"] = []


def m04_empty_paper_object(f):
    """papers: [{}] on an established entry."""
    protocol(f["protocols"], "light.morning")["evidence"]["papers"] = [{}]


def m05_empty_citation(f):
    """papers: [{id, citation: ''}]."""
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology")["citation"] = ""


def m06_blog_post(f):
    """A citation of 'some blog post', with nothing to check it against."""
    protocol(f["protocols"], "light.morning")["evidence"]["papers"] = [
        {"id": "some-blog-post", "citation": "some blog post"}
    ]


def m10_orphan_paper_id(f):
    """A disclosure naming a paper this entry does not cite."""
    # Appended, not substituted: the entry keeps the disclosure it owes, so the only thing wrong
    # is the stray one, and the case fails on that rule alone.
    protocol(f["protocols"], "light.morning")["evidence"]["disclosures"].append(
        {
            "paper_id": "balban-2023-cell-rep-med",
            "covers": ["industry_funding"],
            "text": "Industry funding is disclosed here, against a paper this entry never cites.",
        }
    )


def m14_requirement_edited_away(f):
    """Empty the paper's requires_disclosure and delete its disclosure together."""
    p = protocol(f["protocols"], "light.morning")
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology").pop("requires_disclosure")
    p["evidence"]["disclosures"] = []


def m15_one_character_disclosure(f):
    """A disclosure whose text is one character."""
    protocol(f["protocols"], "light.morning")["evidence"]["disclosures"][0]["text"] = "x"


def m17_paper_id_renamed(f):
    """A paper id renamed everywhere in the entry, leaving the lock pointing at the old one."""
    p = protocol(f["protocols"], "light.morning")
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology")["id"] = "brown-2022"
    for d in p["evidence"]["disclosures"]:
        if d.get("paper_id") == "brown-2022-plos-biology":
            d["paper_id"] = "brown-2022"


# --- if_missed --------------------------------------------------------------

def m48_established_paper_with_no_address(f):
    """An established paper keeps its citation and loses both the DOI and the URL a reader would open."""
    pap = paper(f["protocols"], "light.morning", "brown-2022-plos-biology")
    pap.pop("doi", None)
    pap.pop("url", None)
    # The lock is the independent record, so it has to agree that the paper never had an address.
    # Leaving the pins in place would fire the lock comparison as well, and the case would be
    # rejected twice for one edit.
    for entry in f["papers"]["papers"]:
        if entry.get("id") == "brown-2022-plos-biology":
            entry.pop("doi", None)
            entry.pop("url", None)


def m07_reference_only_prompt_today(f):
    """A reference-only entry scheduled through if_missed.action = prompt_today."""
    protocol(f["protocols"], "supplements.sleep")["if_missed"]["action"] = "prompt_today"


def m08_reference_only_schedule(f):
    """A reference-only entry scheduled through if_missed.action = schedule."""
    protocol(f["protocols"], "supplements.sleep")["if_missed"]["action"] = "schedule"


def m11_if_missed_substitute_key(f):
    """A scheduler smuggled in beside a legal action: {'action': 'none', 'substitute': ...}."""
    protocol(f["protocols"], "supplements.sleep")["if_missed"]["substitute"] = "supplements.sleep"


def m12_if_missed_target_protocol(f):
    """if_missed gains a target_protocol key."""
    protocol(f["protocols"], "light.morning")["if_missed"]["target_protocol"] = "light.afternoon"


def m21_protocol_unknown_key(f):
    """A protocol record grows a substitute key one level above if_missed."""
    f["protocols"]["protocols"][0]["substitute"] = "supplements.sleep"


def m22_app_unknown_key(f):
    """An anchor-shaped field inside the app block, where nothing validates it."""
    f["protocols"]["protocols"][0]["app"]["anchor"] = "whenever"


def m23_none_with_message(f):
    """action 'none' carrying a line, so the app cannot tell a substitute from dead text."""
    protocol(f["protocols"], "focus.noise")["if_missed"]["message"] = "take a walk"


# --- timestamps, the lock's citation, conflicts, duplicates, the id lock ----

def m24_garbage_timestamps(f):
    """An episode offset that is not a time."""
    protocol(f["protocols"], "light.morning")["sources"][0]["timestamps"] = ["99:99", "not-a-time"]


def m25_citation_rewritten_under_stable_id(f):
    """The citation replaced while the id, and therefore the lock, stay the same."""
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology")["citation"] = "A completely different paper"


def m26_one_way_conflict(f):
    """One side of a conflict pair names the other; the other does not answer."""
    protocol(f["protocols"], "light.afternoon")["conflicts"] = ["caffeine.cutoff"]


def m27_same_protocol_twice_in_a_phase(f):
    """One protocol placed twice in the same phase."""
    phase = f["protocols"]["day"]["phases"][0]
    phase["slots"].append({"protocol_id": "light.morning", "role": "core", "order": 9})


def m28_duplicate_minimal_day(f):
    """The minimal day listing a protocol twice."""
    f["protocols"]["day"]["minimal_day"]["protocols"].append("light.morning")


def m29_duplicate_phase_id(f):
    """Two phases sharing an id."""
    f["protocols"]["day"]["phases"][1]["id"] = "phase.wake"


def m30_self_conflict(f):
    """A protocol listing itself as a conflict."""
    protocol(f["protocols"], "focus.block")["conflicts"] = ["focus.block"]


def m31_missing_id_lock(f):
    """The id lock file simply absent, which used to downgrade to a warning."""
    del f["idlock"]


# --- claim tiers ------------------------------------------------------------

def m09_thin_parent_established_subclaim(f):
    """A thin parent carrying an established sub-claim."""
    protocol(f["protocols"], "focus.noise")["evidence"]["claim_tiers"] = [
        {"claim": "40Hz binaural beats improve memory", "tier": "established"}
    ]


def m16_thin_subclaim_promoted(f):
    """A thin sub-claim promoted above its plausible parent, inside a two-strength claim."""
    tiers = protocol(f["protocols"], "food.window")["evidence"]["claim_tiers"]
    for ct in tiers:
        if ct["tier"] == "thin":
            ct["tier"] = "established"


def m20_headline_stronger_than_every_part(f):
    """The headline stays plausible while both parts are demoted to thin."""
    tiers = protocol(f["protocols"], "food.window")["evidence"]["claim_tiers"]
    for ct in tiers:
        ct["tier"] = "thin"


def m32_subclaim_repeats_the_headline(f):
    """A split that does not split: the sub-claim is the entry's own headline, at a lower tier.

    food.window is the only entry the split survives the library migration in. Until that migration
    lands five entries carry one - light.morning, sleep.environment, caffeine.cutoff, food.window and
    move.morning - and afterwards only food.window does, so this is the one target that keeps a
    subject at both heads. A case pointed at an entry with no split mutates nothing and passes for
    the wrong reason.
    """
    p = protocol(f["protocols"], "food.window")
    p["evidence"]["claim_tiers"][0]["claim"] = p["his_claim"]


# --- schema drift -----------------------------------------------------------

def m13_schema_drops_reference_only(f):
    """The schema's optionality enum quietly loses reference_only."""
    f["schema"]["definitions"]["protocol"]["properties"]["optionality"]["enum"].remove("reference_only")


def m18_schema_drops_thin(f):
    """The schema's evidence tier enum quietly loses thin."""
    f["schema"]["definitions"]["protocol"]["properties"]["evidence"]["properties"]["tier"]["enum"].remove("thin")


def m19_schema_allows_extra_if_missed_key(f):
    """The schema grows an if_missed property the validator does not allow."""
    f["schema"]["definitions"]["protocol"]["properties"]["if_missed"]["properties"]["substitute"] = {"type": "string"}


def c01_reworded_citation_everywhere(f):
    """Control: reword the citation in the record and in the lock, keep the disclosure. Must pass."""
    new = "Brown, T. M., et al. (2022)"
    paper(f["protocols"], "light.morning", "brown-2022-plos-biology")["citation"] = new
    for entry in f["papers"]["papers"]:
        if entry["id"] == "brown-2022-plos-biology":
            entry["citation"] = new


CASES = [
    ("m01 Brown reworded, disclosure dropped", m01_brown_reworded_no_disclosure, "requires a disclosure covering 'industry_funding'"),
    ("m46 disclosure dropped from the entry that needs it", m46_disclosure_dropped_from_the_entry_that_needs_it, "requires a disclosure covering 'industry_funding'"),
    ("m47 disclosure on a paper that does not require it", m47_disclosure_on_a_paper_that_does_not_require_it, "does not declare"),
    ("m03 Balban cited, no disclosure", m03_balban_no_disclosure, "requires a disclosure covering 'author_overlap'"),
    ("m04 papers: [{}]", m04_empty_paper_object, "has no id"),
    ("m05 papers: [{citation: ''}]", m05_empty_citation, "has an empty citation"),
    ("m06 citation: 'some blog post'", m06_blog_post, "needs a url or a DOI"),
    ("m48 established paper with no address", m48_established_paper_with_no_address, "needs a url or a DOI"),
    ("m07 reference-only via prompt_today", m07_reference_only_prompt_today, "is not in the closed set"),
    ("m08 reference-only via schedule", m08_reference_only_schedule, "is not in the closed set"),
    ("m09 thin parent, established sub-claim", m09_thin_parent_established_subclaim, "stronger than"),
    ("m10 disclosure naming an uncited paper", m10_orphan_paper_id, "which this entry does not cite"),
    ("m11 if_missed gains a substitute key", m11_if_missed_substitute_key, "may not carry 'substitute'"),
    ("m12 if_missed gains target_protocol", m12_if_missed_target_protocol, "may not carry 'target_protocol'"),
    ("m13 schema drops reference_only", m13_schema_drops_reference_only, "optionality enum and the library disagree"),
    ("m14 requires_disclosure emptied with its disclosure", m14_requirement_edited_away, "papers.lock.json pins"),
    ("m15 disclosure text of one character", m15_one_character_disclosure, "never names it"),
    ("m16 thin sub-claim promoted above its parent", m16_thin_subclaim_promoted, "stronger than its parent"),
    ("m17 paper id renamed away from the lock", m17_paper_id_renamed, "is cited but not in papers.lock.json"),
    ("m18 schema drops thin", m18_schema_drops_thin, "evidence.tier enum and the library disagree"),
    ("m19 schema allows an extra if_missed key", m19_schema_allows_extra_if_missed_key, "if_missed properties"),
    ("m20 headline stronger than every part", m20_headline_stronger_than_every_part, "strongest sub-claim"),
    ("m21 protocol gains an unknown key", m21_protocol_unknown_key, "unknown key 'substitute'"),
    ("m22 app gains an anchor key", m22_app_unknown_key, "unknown key 'anchor'"),
    ("m23 action none carrying a message", m23_none_with_message, "carries a message"),
    ("m24 malformed timestamps", m24_garbage_timestamps, "malformed timestamp"),
    ("m25 citation rewritten under a stable id", m25_citation_rewritten_under_stable_id, "papers.lock.json pins"),
    ("m26 one-way conflict", m26_one_way_conflict, "does not list"),
    ("m27 same protocol twice in a phase", m27_same_protocol_twice_in_a_phase, "appears twice in one phase"),
    ("m28 duplicate minimal-day entry", m28_duplicate_minimal_day, "repeats a protocol"),
    ("m29 duplicate phase id", m29_duplicate_phase_id, "duplicate phase id"),
    ("m30 protocol lists itself as a conflict", m30_self_conflict, "lists itself as a conflict"),
    ("m31 id lock file absent", m31_missing_id_lock, "no protocols.id-lock.json"),
    ("m32 sub-claim repeats the headline", m32_subclaim_repeats_the_headline, "repeats the entry's headline"),
    ("c01 control: reworded citation in record and lock", c01_reworded_citation_everywhere, None),
]


def check_lock():
    """The case list and the lock have to agree, or a case can be deleted and the suite still says ok.

    The lock is the record of what the suite must refuse, and it lives in a file the
    suite does not own, the same way papers.lock.json holds the disclosure requirement
    that the entry it governs could otherwise delete.
    """
    problems = []
    if not os.path.exists(LOCK):
        return [
            "no mutations.lock.json: without it the record of what the suite must refuse lives "
            "only in the suite, and deleting a case deletes its requirement"
        ]
    with open(LOCK, encoding="utf-8") as f:
        lock = json.load(f)
    entries = lock.get("cases")
    if not isinstance(entries, list) or not entries:
        return ["mutations.lock.json: cases must be a non-empty list"]
    locked = {}
    for entry in entries:
        case_id = entry.get("id") if isinstance(entry, dict) else None
        if not isinstance(case_id, str):
            problems.append("mutations.lock.json: every entry needs an id")
            continue
        if case_id in locked:
            problems.append(f"mutations.lock.json: duplicate case {case_id!r}")
        locked[case_id] = entry.get("rule")

    present = [name.split()[0] for name, _, _ in CASES]
    for case_id in sorted(set(locked) - set(present)):
        problems.append(
            f"{case_id} is in mutations.lock.json but has no case; a case cannot be removed by deleting it "
            "from the suite, so restore it or remove it from the lock in the same commit"
        )
    for case_id in sorted(set(present) - set(locked)):
        problems.append(
            f"{case_id} is a case but is not in mutations.lock.json; add it there with the rule it tests, "
            "so the requirement is recorded outside the suite"
        )

    rules = set()
    if not os.path.exists(RULES_DOC):
        problems.append(
            "no CHALLENGES.md: the rule each case targets cannot be checked, and a rule list that can go "
            "missing is not a rule list"
        )
    else:
        with open(RULES_DOC, encoding="utf-8") as f:
            for line in f:
                m = re.match(r"^\|\s*(R\d{1,2})\s*\|", line)
                if m:
                    rules.add(m.group(1))
        if not rules:
            problems.append("CHALLENGES.md lists no rules; the table is where a case's target has to exist")
    for case_id, rule in sorted(locked.items()):
        if rule is None or not rules:
            continue
        if rule not in rules:
            problems.append(
                f"{case_id} targets {rule}, which is not a rule in CHALLENGES.md; a case cannot point at a "
                "rule that no longer exists"
            )
    return problems


def run(files, validator=VALIDATOR):
    """Validate one mutated file set in a throwaway directory."""
    with tempfile.TemporaryDirectory() as tmp:
        shutil.copy(validator, os.path.join(tmp, "validate.py"))
        for key, value in files.items():
            with open(os.path.join(tmp, FILES[key]), "w", encoding="utf-8") as f:
                json.dump(value, f, indent=2, ensure_ascii=False)
        proc = subprocess.run(
            [sys.executable, "validate.py"], cwd=tmp, capture_output=True, text=True
        )
        return proc.returncode, proc.stdout + proc.stderr


def main():
    problems = check_lock()
    if problems:
        for problem in problems:
            print("FAIL:", problem)
        print("\nthe case list and mutations.lock.json disagree")
        return 1

    base = {}
    for key, filename in FILES.items():
        with open(os.path.join(HERE, filename), encoding="utf-8") as f:
            base[key] = json.load(f)

    failures = 0
    print(f"{'case':56s} {'result':9s} rule")
    print("-" * 108)
    for name, mutate, expected in CASES:
        files = copy.deepcopy(base)
        mutate(files)
        code, output = run(files)
        rejected = code != 0
        if expected is None:
            ok = not rejected
            note = "must pass"
        else:
            ok = rejected and expected in output
            note = f"must fail on {expected!r}"
        failures += 0 if ok else 1
        verdict = "rejected" if rejected else "accepted"
        print(f"{name:56s} {verdict:9s} {'ok' if ok else 'WRONG'}  ({note})")
        if not ok:
            print("    output:")
            for line in output.strip().splitlines()[:8]:
                print("      " + line)

    print("-" * 108)
    if failures:
        print(f"{failures} case(s) behaved wrongly")
        return 1
    print(f"ok: {len(CASES) - 1} mutations rejected, 1 control accepted")
    return 0


if __name__ == "__main__":
    sys.exit(main())
