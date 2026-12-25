#!/usr/bin/env python3
"""Validate the setlist protocol library.

Checks structure, the evidence scale, provenance (paper keys, the papers lock,
disclosures), dose grading, if_missed, claim tiers, the day template's references,
the data against the schema, and the id lock. Exit code 1 on any failure. Run from
the directory holding protocols.json:

    python3 validate.py

Nothing here talks to the network; it reads the JSON files beside it.

Provenance is the point of this file. A citation is prose and can be reworded
without anyone noticing what was dropped, so nothing is checked by matching
citation text. Instead:

  * papers carry stable keys;
  * papers.lock.json holds the independent record of which topics each paper
    must disclose, so the requirement cannot be deleted along with the record
    it governs;
  * a disclosure names its paper key, lists the topics it covers, and has to say
    something that names each topic in words.

Rewording a citation, moving a disclosure to another paper, emptying a paper's
requires_disclosure, or dropping a disclosure therefore fails here instead of
passing quietly.

Dose grading is the other half. Every number the app states about how much, how
long or how often carries a basis, and a basis of tested, within_tested_range or pooled_range
has to resolve to a source or a paper and to say who opened what. A window that
is the app's construction rather than a tested dose says so. dose_summary is a
copy of those counts written by build.py, and the numbers in its sentence are
checked against the data rather than trusted.

Two layers keep the schema honest. schema_check.py checks the schema document
itself, then the data against every keyword in it, so a field the app does not
know about cannot ride along at any level. The vocabularies this file relies on
are then compared against the schema's own enums, so the two cannot drift:
optionality, evidence tier, claim tier, anchor, day slot role, source kind,
disclosure topics, contraindication action and the if_missed keys.

What this cannot do: it proves the library is well formed, and nothing more. It
cannot tell whether a tier is right for its summary, whether a line of advice is
good, or whether a paper supports the claim attached to it. Those stay human. A
green run means the data obeys its own declarations, not that the declarations
are right.
"""
import hashlib
import json
import os
import re
import sys

try:
    import schema_check
except ImportError:  # fail closed rather than skipping the schema half of the contract
    schema_check = None

HERE = os.path.dirname(os.path.abspath(__file__))
LIB = os.path.join(HERE, "protocols.json")
LOCK = os.path.join(HERE, "protocols.id-lock.json")
PAPERS_LOCK = os.path.join(HERE, "papers.lock.json")
SCHEMA = os.path.join(HERE, "protocols.schema.json")
# A schema's identity is its digest, not the $id inside it: two documents in
# circulation both call themselves 2.4.0. Changing the schema means changing this
# line in the same commit.
SCHEMA_SHA = "11683db3f0777955aa1a5a1282555e3c56b8977eb2db628560e2f7a553290837"

REQUIRED = [
    "id", "name", "category", "optionality", "one_liner", "what_it_is",
    "his_claim", "practice", "evidence", "sources", "safety", "if_missed",
    "app", "tags",
]
PRACTICE_KEYS = [
    "anchor", "window_min", "duration_min", "details",
    "window_start_kind", "window_end_kind",
]
# frequency is not in that list because it is optional: an entry may say how often with a
# graded per_week_minutes instead. The either/or between the two is enforced below, because
# the schema checker implements a subset of keywords and cannot express a conditional.
# A window has two boundaries and they are not the same kind of thing. "required" is a
# deadline: it may move earlier and never later. "preferred" is a preference or a state: it may
# move either way. The planner reads the boundary it is moving, not the entry.
BOUNDARY_KINDS = {"preferred", "required"}
ROLES = {"anchor", "core", "optional"}
OPTIONALITY = {"anchor", "core", "optional", "reference_only"}
KINDS = {"episode", "newsletter", "page", "paper", "book"}

# if_missed is a closed object, not just a closed action. It offers a substitute
# today or offers nothing; nothing in it may place, prompt or reschedule a
# protocol. Unknown keys are rejected, so a new field cannot smuggle a scheduler
# in beside a legal action.
ALLOWED_IF_MISSED_KEYS = {"action", "message", "source_note"}
SCHEDULING_KEYS = {
    "protocol_id", "protocol", "target_protocol", "substitute", "schedule",
    "scheduled", "reschedule", "prompt_today", "prompt", "at_min",
    "window_min", "anchor", "when", "repeats", "queue", "place_in_day",
}
# The action vocabulary is descriptive and grows with the library, so it is not an
# enum: an enum here would have to be edited every time a protocol gains a
# sentence, and the schema carries no such list. What has to hold is narrower and
# does not rot: no action may name a scheduling verb.
SCHEDULING_PREFIXES = (
    "schedule", "reschedule", "prompt", "place_", "notify", "queue", "add_to_day",
)

# Dose grading. A basis says how a number was arrived at; the two that point at
# evidence have to point at something a reader can open.
BASIS_ALLOWED = {"tested", "within_tested_range", "pooled_range", "his_heuristic", "app_default"}
EVIDENCE_BASES = {"tested", "within_tested_range", "pooled_range"}
VERIFIED_VALUES = {"abstract_read", "methods_read", "as_described"}
# The keys a practice.dose_basis may carry: the fields that hold a number. A condition row is
# graded inside the row (duration_by_condition[i].dose_basis), not by a key of its own here, so a
# list-level grade has no field to describe and the app has no key to read it with.
DOSE_FIELDS = {"duration_min", "window_min", "per_week_minutes"}

ALLOWED_DISCLOSURE_KEYS = {"key", "covers", "text"}
# A disclosure has to name the topic it claims to discharge, in words. The
# tokens are keys, not prose, so each one carries the words that count as
# naming it. A topic with no wording rule is an error, which keeps this
# vocabulary closed.
DISCLOSURE_WORDS = {
    "authorship": ("author", "lab ran it", "same lab", "wrote it"),
    "funding": ("industry", "funding", "funded by", "competing interest"),
    "sample": ("sample", "participants", "recruited", "n="),
    "design": ("design", "method", "challeng", "disput", "criticis", "criticiz"),
    "registration": ("regist",),
    "peer_review": (
        "peer review", "peer-review", "reply", "repl", "respond", "answer", "correspondence",
    ),
}
MIN_DISCLOSURE_CHARS = 40

TIER_ORDER = {"opinion": 0, "thin": 1, "plausible": 2, "established": 3}

PAPER_ID = re.compile(r"^[a-z0-9][a-z0-9-]*$")
TOPIC = re.compile(r"^[a-z][a-z0-9_]*$")
DOI = re.compile(r"^10\.[0-9]{4,9}/\S+$")
TIMESTAMP = re.compile(r"^(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9]$")
# The lock row's identifier is `id`; the paper in the library carries `key`. They
# hold the same value and are named differently on purpose: the lock is a record
# of what a key means, so the record's own field is its identity.
LOCK_KEYS = {"id", "citation", "url", "doi", "requires", "used_by"}

errors = []
warnings = []


def err(msg):
    errors.append(msg)


def warn(msg):
    warnings.append(msg)


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def text(value):
    return value.strip() if isinstance(value, str) else ""


def check_paper(pid, pap, established):
    """One paper: an id, a citation, and a reachable address when it carries an established tier."""
    if not isinstance(pap, dict):
        err(f"{pid}: paper entry is {type(pap).__name__}, expected an object")
        return None
    paper_key = pap.get("key")
    if not paper_key:
        err(f"{pid}: paper has no key, so no disclosure can name it: {text(pap.get('citation'))[:60]!r}")
    elif not PAPER_ID.match(paper_key):
        err(f"{pid}: paper key {paper_key!r} must be lower-case letters, digits and hyphens")
    if not text(pap.get("citation")):
        err(f"{pid}: paper {paper_key or '<no key>'} has an empty citation")
    url, doi = text(pap.get("url")), text(pap.get("doi"))
    if url and not url.startswith(("http://", "https://")):
        err(f"{pid}: paper {paper_key or '<no key>'} has a url that is not http(s): {url!r}")
    if doi and not DOI.match(doi):
        err(f"{pid}: paper {paper_key or '<no key>'} has a malformed DOI: {doi!r}")
    if established and not (url or doi):
        err(
            f"{pid}: established paper {paper_key or '<no key>'} needs a url or a DOI; "
            "a citation alone cannot be checked by a reader"
        )
    topics = pap.get("requires_disclosure") or []
    if not isinstance(topics, list):
        err(f"{pid}: paper {paper_key or '<no key>'} requires_disclosure must be a list of topics")
        topics = []
    for topic in topics:
        if not isinstance(topic, str) or not TOPIC.match(topic):
            err(f"{pid}: paper {paper_key or '<no key>'} disclosure topic {topic!r} must be a lower-case token")
    return paper_key


def check_disclosures(pid, ev, paper_keys, declared):
    """Every disclosure names a cited paper, covers a declared topic, and says something that names it."""
    disc = ev.get("disclosures") or []
    if not isinstance(disc, list):
        err(f"{pid}: disclosures must be a list")
        return
    covered = set()
    for d in disc:
        if isinstance(d, str):
            err(
                f"{pid}: disclosure is a bare string ({d[:50]!r}); it must be an object with a "
                "key, or nothing ties it to a source and it can drift to any entry"
            )
            continue
        if not isinstance(d, dict):
            err(f"{pid}: disclosure entry is {type(d).__name__}, expected an object")
            continue
        for key in sorted(set(d) - ALLOWED_DISCLOSURE_KEYS):
            err(f"{pid}: disclosure has unknown key {key!r}; allowed keys are {sorted(ALLOWED_DISCLOSURE_KEYS)}")
        did = d.get("key")
        if not did:
            err(f"{pid}: disclosure has no key: {text(d.get('text'))[:50]!r}")
        elif did not in paper_keys:
            err(f"{pid}: disclosure names paper {did!r}, which this entry does not cite")
        covers = d.get("covers")
        if not isinstance(covers, list) or not covers:
            err(f"{pid}: disclosure for {did or '<no paper>'} must list the topics it covers")
            covers = []
        topics = []
        for topic in covers:
            if not isinstance(topic, str) or not TOPIC.match(topic):
                err(f"{pid}: disclosure topic {topic!r} must be a lower-case token")
                continue
            topics.append(topic)
            if did in paper_keys and topic not in declared.get(did, set()):
                err(
                    f"{pid}: disclosure for {did!r} covers {topic!r}, which that paper does not "
                    "declare in requires_disclosure; the paper record and papers.lock.json are the "
                    "places a disclosure requirement lives"
                )
            covered.add((did, topic))
        body = text(d.get("text"))
        if len(body) < MIN_DISCLOSURE_CHARS:
            err(
                f"{pid}: disclosure for {did or '<no paper>'} is {len(body)} characters; "
                "a disclosure is a sentence, not a checkbox"
            )
        low = body.lower()
        for topic in topics:
            words = DISCLOSURE_WORDS.get(topic)
            if words is None:
                continue  # reported against papers.lock.json
            if not any(w in low for w in words):
                err(
                    f"{pid}: disclosure for {did!r} covers {topic!r} but never names it; "
                    f"expected one of {list(words)} in the text"
                )
    # Every declared topic must be covered by a disclosure naming that paper.
    for paper_key, topics in declared.items():
        for topic in sorted(topics):
            if (paper_key, topic) not in covered:
                err(
                    f"{pid}: paper {paper_key!r} requires a disclosure covering {topic!r}, and no "
                    "disclosure naming it covers that topic"
                )


def check_papers_lock(lib, cited):
    """papers.lock.json is the independent record of what each paper must disclose."""
    if not os.path.exists(PAPERS_LOCK):
        err(
            "no papers.lock.json: without it the disclosure requirement lives only in the records "
            "it governs, and one careless edit removes both the requirement and its disclosure"
        )
        return
    lock = load(PAPERS_LOCK)
    entries = lock.get("papers")
    if not isinstance(entries, list) or not entries:
        err("papers.lock.json: papers must be a non-empty list")
        return
    locked = {}
    for entry in entries:
        if not isinstance(entry, dict):
            err("papers.lock.json: every entry must be an object")
            continue
        if "key" in entry and "id" not in entry:
            # The lock row's identifier is `id`; `key` is the pre-merge name and is
            # named here rather than accepted, because a reader that takes either
            # shape forever is how a field name never settles. Checked before the
            # closed-set loop so a row reports one thing, not two.
            err(
                f"papers.lock.json: row {entry.get('key')!r} uses `key`; lock rows carry `id`. "
                "Rename it in the same commit that changes the reader"
            )
            continue
        for extra in sorted(set(entry) - LOCK_KEYS):
            err(
                f"papers.lock.json: entry carries unknown key {extra!r}; allowed keys are "
                f"{sorted(LOCK_KEYS)}"
            )
        paper_id = entry.get("id")
        if not isinstance(paper_id, str) or not PAPER_ID.match(paper_id):
            err(f"papers.lock.json: bad or missing id {paper_id!r}")
            continue
        if paper_id in locked:
            err(f"papers.lock.json: duplicate id {paper_id!r}")
        topics = entry.get("requires")
        if topics is None and "requires" in entry:
            # A lock that distinguishes unknown from empty is better than one that
            # collapses them, so null is refused by name rather than read as [].
            err(
                f"papers.lock.json: {paper_id} has requires: null; null is not an empty list, "
                "write [] for a paper that needs no disclosure"
            )
            topics = []
        elif "requires" not in entry:
            err(
                f"papers.lock.json: {paper_id} has no requires field; every paper writes one, "
                "and [] when it needs no disclosure"
            )
            topics = []
        elif not isinstance(topics, list):
            err(f"papers.lock.json: {paper_id} needs a requires list, even an empty one")
            topics = []
        for topic in topics:
            if not isinstance(topic, str) or not TOPIC.match(topic):
                err(f"papers.lock.json: {paper_id} topic {topic!r} must be a lower-case token")
            elif topic not in DISCLOSURE_WORDS:
                err(
                    f"papers.lock.json: {paper_id} topic {topic!r} has no wording rule in validate.py; "
                    "add one so a disclosure can be checked for naming it"
                )
        citation = text(entry.get("citation"))
        if not citation:
            err(f"papers.lock.json: {paper_id} needs the citation it pins")
        locked[paper_id] = {
            "requires": {t for t in topics if isinstance(t, str)},
            "citation": citation,
            "url": text(entry.get("url")),
            "doi": text(entry.get("doi")),
        }

    for paper_id in sorted(set(locked) - cited):
        err(
            f"papers.lock.json lists {paper_id!r}, which no entry cites; dropping a paper is a "
            "deliberate change, so remove its lock entry in the same commit"
        )
    for paper_id in sorted(cited - set(locked)):
        err(
            f"{paper_id!r} is cited but not in papers.lock.json; add it deliberately, with the "
            "topics it must declare"
        )

    for p in lib.get("protocols", []):
        for pap in (p.get("evidence") or {}).get("papers", []):
            paper_id = pap.get("key") if isinstance(pap, dict) else None
            if not paper_id or paper_id not in locked:
                continue
            pinned = locked[paper_id]
            for field, actual in (
                ("citation", text(pap.get("citation"))),
                ("url", text(pap.get("url"))),
                ("doi", text(pap.get("doi"))),
            ):
                if pinned[field] != actual:
                    err(
                        f"{p['id']}: paper {paper_id!r} has {field} {actual!r}, but papers.lock.json pins "
                        f"{pinned[field]!r}; the lock says which paper the id means, so changing it is a "
                        "deliberate edit to the lock in the same commit"
                    )
            record = {t for t in (pap.get("requires_disclosure") or []) if isinstance(t, str)}
            need = pinned["requires"]
            if record == need:
                continue
            missing = sorted(need - record)
            extra = sorted(record - need)
            parts = []
            if missing:
                parts.append(f"drops {missing}, which papers.lock.json pins as required")
            if extra:
                parts.append(f"declares {extra}, which papers.lock.json does not list")
            err(
                f"{p['id']}: paper {paper_id!r} " + "; ".join(parts)
                + "; if the requirement really changed, edit papers.lock.json in the same commit"
            )


def check_claim_tiers(pid, p):
    """A sub-claim may be weaker than its parent, never stronger, and the headline is the strongest part.

    A split also has to split: a sub-claim that repeats the entry's headline is the
    same claim wearing two tiers, which is the conflation the split exists to undo.
    """
    ev = p["evidence"]
    headline = " ".join(text(p.get("his_claim")).split()).lower()
    parent = ev.get("tier")
    tiers = ev.get("claim_tiers") or []
    if not isinstance(tiers, list):
        err(f"{pid}: claim_tiers must be a list")
        return
    seen_tiers = []
    for ct in tiers:
        if not isinstance(ct, dict):
            err(f"{pid}: claim_tiers entry is {type(ct).__name__}, expected an object")
            continue
        claim = text(ct.get("claim"))
        if not claim:
            err(f"{pid}: claim_tiers entry has no claim text")
        elif " ".join(claim.split()).lower() == headline:
            err(
                f"{pid}: sub-claim {claim[:50]!r} repeats the entry's headline claim; a split that "
                "does not split is the same claim wearing two tiers"
            )
        tier = ct.get("tier")
        if not isinstance(tier, str) or tier not in TIER_ORDER:
            err(f"{pid}: claim tier {tier!r} is not in evidence_scale")
            continue
        seen_tiers.append(tier)
        if parent in TIER_ORDER and TIER_ORDER[tier] > TIER_ORDER[parent]:
            err(
                f"{pid}: sub-claim {text(ct.get('claim'))[:50]!r} is tiered {tier!r}, stronger than "
                f"its parent {parent!r}; a part cannot outrank the whole"
            )
    if seen_tiers and parent in TIER_ORDER:
        strongest = max(seen_tiers, key=lambda t: TIER_ORDER[t])
        if TIER_ORDER[strongest] != TIER_ORDER[parent]:
            err(
                f"{pid}: entry tier is {parent!r} but its strongest sub-claim is {strongest!r}; "
                "a claim that is split into parts takes the tier of its strongest part, no more"
            )


def check_if_missed(pid, p):
    """if_missed offers a substitute or nothing. It never schedules, and reference-only entries never fire."""
    im = p.get("if_missed")
    if not isinstance(im, dict):
        err(f"{pid}: if_missed must be an object")
        return
    for key in sorted(set(im) - ALLOWED_IF_MISSED_KEYS):
        if key in SCHEDULING_KEYS:
            err(f"{pid}: if_missed may not carry {key!r}; nothing in if_missed may place a protocol in the day")
        else:
            err(
                f"{pid}: if_missed carries unknown key {key!r}; allowed keys are "
                f"{sorted(ALLOWED_IF_MISSED_KEYS)}"
            )
    action = im.get("action")
    if not isinstance(action, str) or not action.strip():
        err(f"{pid}: if_missed.action is {action!r}; it must name what to offer instead, or 'none'")
        action = ""
    elif action.strip().lower().startswith(SCHEDULING_PREFIXES):
        err(
            f"{pid}: if_missed.action {action!r} names a scheduling verb; if_missed may offer a "
            "substitute or nothing, never place a protocol in the day"
        )
    message = im.get("message")
    if not isinstance(message, str):
        err(f"{pid}: if_missed.message must be a string")
        message = ""
    if action == "none" and message.strip():
        err(
            f"{pid}: if_missed.action is 'none' but it carries a message; 'none' means there is "
            "nothing to say, so use 'guidance_only' if the app should show a line"
        )
    if action and action != "none" and not message.strip():
        err(f"{pid}: if_missed.action {action!r} needs a message; every action except 'none' shows a line")
    if p.get("optionality") == "reference_only":
        if action != "none":
            err(
                f"{pid}: reference_only must set if_missed.action to 'none' (found {action!r}); "
                "a reference entry has no practice, so a missed one cannot prompt anything"
            )
        if message.strip():
            err(f"{pid}: reference_only must keep if_missed.message empty; there is nothing to have missed")


def dose_entries(practice):
    """Every graded number in a practice, in one place.

    Two shapes hold a grade: the field-keyed map under practice.dose_basis, and a
    condition row under practice.duration_by_condition that carries its own
    dose_basis. A condition row whose duration_min is [0, 0] says "no change for
    this condition" and is not a number, which is the same exclusion the library's
    own count makes.
    """
    for field, grade in (practice.get("dose_basis") or {}).items():
        # A [0, 0] duration is not a duration, so a grade filed under it is not a
        # number. This is a guard on the count rather than a rule with its own case:
        # a duration_min grade on a [0, 0] pair already fails the per-protocol rule
        # "grades duration_min but carries no duration", which runs first.
        if field == "duration_min" and practice.get("duration_min") == [0, 0]:
            continue
        yield field, grade
    for row in practice.get("duration_by_condition") or []:
        grade = row.get("dose_basis")
        if not grade:
            continue
        yield f"duration_by_condition[{row.get('condition', '?')}]", grade


def schema_at(schema, path):
    node = schema
    for key in path:
        if not isinstance(node, dict) or key not in node:
            return None
        node = node[key]
    return node


# Every object that carries content is closed, and this list is the independent
# record of that: reopening one in the schema fails here. schema_check.py then
# walks the data against the schema's own property lists, so a field the app does
# not know about cannot ride along unseen at any level. This list is kept because
# it is the record a reviewer reads, not because the checker needs it: the checker
# reads the schema.
CLOSED_OBJECTS = [
    ("the library", ()),
    ("protocol", ("definitions", "protocol")),
    ("practice", ("definitions", "protocol", "properties", "practice")),
    ("app", ("definitions", "protocol", "properties", "app")),
    ("evidence", ("definitions", "protocol", "properties", "evidence")),
    ("papers[]", ("definitions", "protocol", "properties", "evidence", "properties", "papers", "items")),
    ("disclosures[]", ("definitions", "protocol", "properties", "evidence", "properties", "disclosures", "items")),
    ("claim_tiers[]", ("definitions", "protocol", "properties", "evidence", "properties", "claim_tiers", "items")),
    ("sources[]", ("definitions", "protocol", "properties", "sources", "items")),
    ("variants[]", ("definitions", "protocol", "properties", "variants", "items")),
    ("duration_by_condition[]", ("definitions", "protocol", "properties", "practice", "properties", "duration_by_condition", "items")),
    ("day", ("properties", "day")),
    ("phase", ("properties", "day", "properties", "phases", "items")),
    ("slot", ("properties", "day", "properties", "phases", "items", "properties", "slots", "items")),
    ("anytime[]", ("properties", "day", "properties", "anytime", "items")),
    ("minimal_day", ("properties", "day", "properties", "minimal_day")),
    ("adaptation_rules[]", ("properties", "adaptation_rules", "items")),
    ("excluded[]", ("properties", "excluded", "items")),
    ("evidence_scale[]", ("properties", "evidence_scale", "items")),
    ("counts", ("properties", "counts")),
]


def check_schema_agreement(lib):
    """Every closed vocabulary the validator relies on must match the schema."""
    if not os.path.exists(SCHEMA):
        err("no protocols.schema.json; the validator cannot check that the schema agrees with it")
        return
    schema = load(SCHEMA)
    with open(SCHEMA, "rb") as handle:
        schema_sha = hashlib.sha256(handle.read()).hexdigest()
    if schema_sha != SCHEMA_SHA:
        err(
            f"schema: protocols.schema.json is sha256 {schema_sha}, not {SCHEMA_SHA}; the "
            f"schema is hand-maintained, so changing it means changing SCHEMA_SHA in the "
            f"same commit"
        )
    sid = schema.get("$id", "")
    if f"-{lib.get('schema_version')}.json" not in sid:
        err(f"schema: $id {sid!r} does not match schema_version {lib.get('schema_version')!r}")

    if schema_check is None:
        err("schema_check.py is missing, so the data is not checked against its schema")
        return
    # The schema document is checked before the data it judges: a broken pattern, a
    # ref to nothing or a keyword the checker does not implement means the schema
    # would appear to constrain the data and would not.
    broken = schema_check.schema_problems(schema)
    for where, message in broken:
        err(f"schema document: {where}: {message}")
    if broken:
        return
    for where, message in schema_check.check(schema, lib):
        err(f"schema: {where}: {message}")

    tiers = {t["id"] for t in lib.get("evidence_scale", []) if isinstance(t, dict)}
    anchors = set(lib.get("anchors") or {})
    proto = ("definitions", "protocol", "properties")
    enums = [
        ("optionality", proto + ("optionality", "enum"), OPTIONALITY),
        ("evidence.tier", proto + ("evidence", "properties", "tier", "enum"), tiers),
        ("claim_tiers.tier", proto + ("evidence", "properties", "claim_tiers", "items", "properties", "tier", "enum"), tiers),
        ("practice.anchor", proto + ("practice", "properties", "anchor", "enum"), anchors | {None}),
        ("day phase anchor", ("properties", "day", "properties", "phases", "items", "properties", "anchor", "enum"), anchors),
        ("day slot role", ("properties", "day", "properties", "phases", "items", "properties", "slots", "items", "properties", "role", "enum"), ROLES),
        ("source kind", proto + ("sources", "items", "properties", "kind", "enum"), KINDS),
        ("contraindication action", proto + ("contraindications", "items", "properties", "action", "enum"), {"ask_a_clinician", "skip"}),
        ("disclosure topics", proto + ("evidence", "properties", "disclosures", "items", "properties", "covers", "items", "enum"), set(DISCLOSURE_WORDS)),
        ("required disclosure topics", proto + ("evidence", "properties", "papers", "items", "properties", "requires_disclosure", "items", "enum"), set(DISCLOSURE_WORDS)),
        ("dose basis", ("definitions", "dose_basis_entry", "properties", "basis", "enum"), BASIS_ALLOWED),
        ("dose verified", ("definitions", "dose_basis_entry", "properties", "verified", "enum"), VERIFIED_VALUES),
    ]
    for label, path, expected in enums:
        actual = schema_at(schema, path)
        if not isinstance(actual, list):
            err(f"schema: {label} enum not found at {'.'.join(path)}")
            continue
        if set(actual) != set(expected):
            drift = sorted(map(str, set(actual) ^ set(expected)))
            err(f"schema: {label} enum and the library disagree on {drift}")

    key_sets = [
        ("if_missed", proto + ("if_missed", "properties"), ALLOWED_IF_MISSED_KEYS),
        ("disclosures", proto + ("evidence", "properties", "disclosures", "items", "properties"), ALLOWED_DISCLOSURE_KEYS),
    ]
    for label, path, expected in key_sets:
        actual = schema_at(schema, path)
        if not isinstance(actual, dict):
            err(f"schema: {label} properties not found at {'.'.join(path)}")
            continue
        if set(actual) != set(expected):
            err(f"schema: {label} properties {sorted(actual)} and validate.py {sorted(expected)} disagree")

    for label, path in CLOSED_OBJECTS:
        node = schema_at(schema, path) if path else schema
        if not isinstance(node, dict) or node.get("additionalProperties") is not False:
            err(
                f"schema: {label} must be a closed object (additionalProperties: false), or a key "
                "nothing validates can ride along"
            )


# The convention each committed file is written in. These are facts about the
# repository, not preferences: the schema is hand-maintained at one-space indent,
# everything else at two.
CANONICAL = {
    "protocols.json": (2, False),
    "papers.lock.json": (2, False),
    "protocols.id-lock.json": (2, False),
    "protocols.schema.json": (1, False),
}


def check_canonical_form():
    """Every committed file must be byte-identical to its own serialization.

    A file that differs only by whitespace, an escape or a trailing newline looks like a
    legitimate state and nothing says otherwise, which is how a copy becomes a tree. So
    each file is re-serialized from its parsed content and compared byte for byte, and
    the message names the byte where they part.
    """
    for name, (indent, ensure_ascii) in CANONICAL.items():
        path = os.path.join(HERE, name)
        if not os.path.exists(path):
            continue  # a missing file is its own rule's business
        with open(path, "rb") as f:
            raw = f.read()
        try:
            parsed = json.loads(raw.decode("utf-8"))
        except ValueError:
            continue  # not JSON at all is reported elsewhere
        canonical = (json.dumps(parsed, indent=indent, ensure_ascii=ensure_ascii) + "\n").encode("utf-8")
        if raw == canonical:
            continue
        limit = min(len(raw), len(canonical))
        at = next((i for i in range(limit) if raw[i] != canonical[i]), limit)
        note = "" if raw.endswith(b"\n") else "; it has no trailing newline, which is what a script writes"
        err(
            f"{name}: not byte-identical to its canonical form (first difference at byte {at})"
            f"{note}; a writer changed this file, not the generator"
        )


def main():
    lib = load(LIB)
    # These reads are tolerant rather than subscripted: a library missing a top-level
    # key must produce a message naming that key, not a traceback before the schema
    # half of the contract has had a chance to name it.
    protocols = [p for p in lib.get("protocols", []) if isinstance(p, dict)]
    tiers = {t.get("id") for t in lib.get("evidence_scale", []) if isinstance(t, dict)}
    anchors = set(lib.get("anchors") or {})
    ids = [p.get("id") for p in protocols]

    check_schema_agreement(lib)
    check_canonical_form()

    if len(ids) != len(set(ids)):
        seen, dupes = set(), set()
        for i in ids:
            (dupes if i in seen else seen).add(i)
        err(f"duplicate protocol ids: {sorted(dupes)}")

    by_id = {p.get("id"): p for p in protocols}
    cited = set()
    paper_keys = {
        pap.get("key")
        for p in protocols
        for pap in (p.get("evidence") or {}).get("papers", [])
        if isinstance(pap, dict) and pap.get("key")
    }

    for p in protocols:
        pid = p.get("id", "<missing id>")
        for key in REQUIRED:
            if key not in p:
                err(f"{pid}: missing field {key}")
        if p.get("optionality") not in OPTIONALITY:
            err(f"{pid}: optionality {p.get('optionality')!r} not in {sorted(OPTIONALITY)}")
        practice = p.get("practice", {})
        for key in PRACTICE_KEYS:
            if key not in practice:
                err(f"{pid}: practice missing {key}")
        for key in ("window_start_kind", "window_end_kind"):
            kind = practice.get(key)
            if kind not in BOUNDARY_KINDS:
                err(f"{pid}: {key} {kind!r} not in {sorted(BOUNDARY_KINDS)}")
        # A boundary that does not exist cannot be classified. An entry with no window has
        # nothing to hold, so both boundaries must read as preferred rather than claiming a
        # deadline the planner could then refuse to move.
        if practice.get("window_min") is None and (
            practice.get("window_start_kind") == "required"
            or practice.get("window_end_kind") == "required"
        ):
            err(f"{pid}: no window_min, so neither boundary can be required")
        if p.get("optionality") == "reference_only":
            if practice.get("anchor") is not None:
                err(f"{pid}: reference_only must have a null anchor so no scheduler can place it")
            if practice.get("window_min") is not None:
                err(f"{pid}: reference_only must have a null window_min so no scheduler can prompt it")
            if practice.get("scheduled") is not False:
                err(f"{pid}: reference_only must set practice.scheduled to false")
            if p.get("app", {}).get("done"):
                err(f"{pid}: reference_only must not carry a done label; there is nothing to complete")
        else:
            if practice.get("anchor") not in anchors:
                err(f"{pid}: anchor {practice.get('anchor')!r} not declared in anchors")
            w = practice.get("window_min", [])
            if not (isinstance(w, list) and len(w) == 2 and w[0] <= w[1]):
                err(f"{pid}: window_min must be [start, end] with start <= end")

        # Dose grading: every number the app states about how much, how long or how
        # often needs a basis, and a basis that points at evidence needs something to
        # point at. The rules here are the library's own; they came with its data.
        graded = practice.get("dose_basis") or {}
        if not isinstance(graded, dict):
            err(f"{pid}: practice.dose_basis must be an object keyed by field")
            graded = {}
        dur = practice.get("duration_min") or [0, 0]
        has_duration = (dur[1] or 0) > 0 or bool(practice.get("duration_by_condition"))
        if has_duration and "duration_min" not in graded:
            err(f"{pid}: carries a duration but no dose_basis for duration_min")
        if not has_duration and "duration_min" in graded:
            err(f"{pid}: grades duration_min but carries no duration")
        week = practice.get("per_week_minutes")
        has_week = isinstance(week, list) and len(week) == 2 and (week[1] or 0) > 0
        if has_week and "per_week_minutes" not in graded:
            err(f"{pid}: per_week_minutes is ungraded; a weekly total that is a dose needs a basis")
        if not has_week and "per_week_minutes" in graded:
            err(f"{pid}: grades per_week_minutes but carries no weekly total")
        window = practice.get("window_min")
        has_window = window is not None and window[0] != window[1]
        if practice.get("window_is_dose"):
            if "window_min" not in graded:
                err(f"{pid}: window_is_dose is set but window_min is ungraded")
        elif "window_min" in graded:
            # Before the note: an entry carrying a grade is claiming to be a dose, so the
            # missing declaration is the cause and the note is not the entry's problem.
            err(f"{pid}: grades window_min but window_is_dose is not set")
        elif has_window:
            if not practice.get("window_note"):
                err(f"{pid}: window is the app's construction but has no window_note")
        for field, g in graded.items():
            if field not in DOSE_FIELDS:
                err(f"{pid}: dose_basis names an unknown field {field!r}")
            if not isinstance(g, dict):
                err(f"{pid}: dose_basis.{field} is {type(g).__name__}, expected an object")
                continue
            if g.get("basis") not in BASIS_ALLOWED:
                err(f"{pid}: dose_basis.{field} basis {g.get('basis')!r} not allowed")
            if not g.get("note"):
                err(f"{pid}: dose_basis.{field} needs a note")
            guard = g.get("verified_guard")
            if guard:
                if g.get("verified") != guard.get("value"):
                    err(
                        f"{pid}: dose_basis.{field} verified is {g.get('verified')!r} but its guard "
                        f"pins {guard.get('value')!r}"
                    )
                if not guard.get("reason"):
                    err(f"{pid}: dose_basis.{field} has a guard without a reason")
            if g.get("basis") in EVIDENCE_BASES:
                source_keys = {s.get("key") for s in p.get("sources", [])}
                if g.get("source_key") not in source_keys and g.get("source_key") not in paper_keys:
                    err(
                        f"{pid}: dose_basis.{field} claims {g['basis']} but its source_key resolves to "
                        "no source or paper"
                    )
                if g.get("verified") not in VERIFIED_VALUES:
                    err(f"{pid}: dose_basis.{field} is {g['basis']} but carries no verified value")
                if not g.get("verified_note"):
                    err(f"{pid}: dose_basis.{field} needs a verified_note saying who opened what")
            elif g.get("verified"):
                err(f"{pid}: dose_basis.{field} carries verified but is not tested")

        # How often has two legal forms and the schema cannot express the choice: a
        # frequency string, or a graded per_week_minutes. One of the two has to say it.
        # The rule lives here by choice rather than by oversight, because schema_check.py
        # implements a subset of keywords and has no conditional.
        has_frequency = bool((practice.get("frequency") or "").strip())
        if not has_frequency and "per_week_minutes" not in graded:
            err(
                f"{pid}: carries neither a frequency nor a graded per_week; one of the two "
                "has to say how often"
            )

        ev = p.get("evidence", {})
        if ev.get("tier") not in tiers:
            err(f"{pid}: evidence tier {ev.get('tier')!r} not in evidence_scale")
        if not ev.get("summary"):
            err(f"{pid}: evidence.summary is empty")

        papers = ev.get("papers")
        if papers is None:
            papers = []
        if not isinstance(papers, list):
            err(f"{pid}: evidence.papers must be a list")
            papers = []
        if ev.get("tier") == "established" and not papers:
            err(f"{pid}: established tier requires at least one paper; 'well documented' in our own voice is not a source")

        entry_keys = []
        declared = {}
        for pap in papers:
            paper_key = check_paper(pid, pap, ev.get("tier") == "established")
            if paper_key:
                if paper_key in entry_keys:
                    err(f"{pid}: duplicate paper key {paper_key!r}")
                entry_keys.append(paper_key)
                cited.add(paper_key)
                topics = pap.get("requires_disclosure") or []
                declared[paper_key] = {t for t in topics if isinstance(t, str)}
        check_disclosures(pid, ev, set(entry_keys), declared)
        check_claim_tiers(pid, p)
        check_if_missed(pid, p)

        if not p.get("sources"):
            err(f"{pid}: no sources")
        for s in p.get("sources", []):
            if s.get("kind") not in KINDS:
                err(f"{pid}: source kind {s.get('kind')!r} not in {sorted(KINDS)}")
            if not s.get("url"):
                err(f"{pid}: source without url: {s.get('title')!r}")
            if s.get("kind") in {"episode", "newsletter"} and not s.get("date"):
                err(f"{pid}: {s['kind']} source without date: {s.get('title')!r}")
            if s.get("kind") == "episode" and not s.get("timestamps"):
                warn(f"{pid}: episode source with no timestamps: {s.get('title')!r}")
            stamps = s.get("timestamps", []) or []
            if not isinstance(stamps, list):
                err(f"{pid}: source {s.get('title')!r} timestamps must be a list")
                stamps = []
            for stamp in stamps:
                if not isinstance(stamp, str) or not TIMESTAMP.match(stamp):
                    err(
                        f"{pid}: source {s.get('title')!r} has a malformed timestamp {stamp!r}; "
                        "expected HH:MM:SS with hours under 24, minutes and seconds under 60"
                    )
        source_keys = [s.get("key") for s in p.get("sources", [])]
        if any(k is None for k in source_keys):
            err(f"{pid}: every source needs a key")
        if len(source_keys) != len(set(source_keys)):
            err(f"{pid}: duplicate source key within the protocol")
        for var in p.get("variants", []) or []:
            if var.get("source_key") not in source_keys:
                err(
                    f"{pid}: variant source_key {var.get('source_key')!r} is not one of this "
                    "protocol's sources"
                )
        vocab = set((lib.get("condition_vocabulary") or {}).get("conditions", []))
        for ci in p.get("contraindications", []) or []:
            if not isinstance(ci, dict):
                err(f"{pid}: contraindication entry is {type(ci).__name__}, expected an object")
                continue
            if ci.get("condition") not in vocab:
                err(
                    f"{pid}: contraindication condition {ci.get('condition')!r} is not in "
                    "condition_vocabulary"
                )
            if ci.get("action") not in {"ask_a_clinician", "skip"}:
                err(f"{pid}: contraindication action {ci.get('action')!r} must be ask_a_clinician or skip")
            if not ci.get("note"):
                err(f"{pid}: contraindication for {ci.get('condition')!r} needs a note")

        for c in p.get("conflicts", []) or []:
            if c == pid:
                err(f"{pid}: lists itself as a conflict")
            elif c not in by_id:
                err(f"{pid}: conflict {c!r} is not a protocol id")
            elif pid not in (by_id[c].get("conflicts") or []):
                err(
                    f"{pid}: conflicts with {c!r}, but {c!r} does not list {pid!r}; a one-way edge "
                    "fires from one side only, so the pair has to agree"
                )
        if p.get("optionality") == "reference_only":
            if p["evidence"]["tier"] != "opinion":
                warn(f"{pid}: reference_only but tier is {p['evidence']['tier']!r}")
            if not any("not advice" in t or "not_advice" in t for t in p.get("tags", [])):
                err(f"{pid}: reference_only must carry the not_advice tag")

    check_papers_lock(lib, cited)

    # Day template
    day = lib["day"]
    phase_ids = [ph.get("id") for ph in day["phases"]]
    if len(phase_ids) != len(set(phase_ids)):
        err(f"day: duplicate phase id in {phase_ids}")
    for phase in day["phases"]:
        if phase.get("anchor") not in anchors:
            err(f"phase {phase.get('id')}: anchor not declared")
        seen_slots = set()
        for slot in phase["slots"]:
            sid = slot["protocol_id"]
            if sid in seen_slots:
                err(f"phase {phase['id']}: {sid!r} appears twice in one phase; the screen would show it twice")
            seen_slots.add(sid)
            if sid not in by_id:
                err(f"phase {phase['id']}: unknown protocol {sid!r}")
                continue
            if slot["role"] not in ROLES:
                err(f"phase {phase['id']}: role {slot['role']!r} not in {sorted(ROLES)}")
            if by_id[sid]["optionality"] == "reference_only":
                err(f"phase {phase['id']}: reference_only protocol {sid!r} must not be scheduled")
    seen_anytime = set()
    for item in day.get("anytime", []):
        if item["protocol_id"] in seen_anytime:
            err(f"anytime: {item['protocol_id']!r} appears twice")
        seen_anytime.add(item["protocol_id"])
        if item["protocol_id"] not in by_id:
            err(f"anytime: unknown protocol {item['protocol_id']!r}")
    placed_any = {s["protocol_id"] for ph in day["phases"] for s in ph["slots"]} | {i["protocol_id"] for i in day.get("anytime", [])}
    for pid in placed_any:
        if pid in by_id and by_id[pid]["optionality"] == "reference_only":
            err(f"{pid}: reference_only protocol is placed in the day")
    minimal = day["minimal_day"]["protocols"]
    if len(minimal) != len(set(minimal)):
        err(f"minimal_day: {minimal} repeats a protocol")
    for pid in minimal:
        if pid not in by_id:
            err(f"minimal_day: unknown protocol {pid!r}")
        elif by_id[pid]["optionality"] == "reference_only":
            err(f"minimal_day: reference_only protocol {pid!r} must not be scheduled")

    # Every scheduled protocol should appear somewhere in the day, or say why not.
    scheduled = {i for i, p in by_id.items() if p["optionality"] != "reference_only"}
    placed = {s["protocol_id"] for ph in day["phases"] for s in ph["slots"]}
    placed |= {i["protocol_id"] for i in day.get("anytime", [])}
    for pid in sorted(scheduled - placed):
        warn(f"{pid}: scheduled protocol is not placed anywhere in the day")

    # Id lock
    if os.path.exists(LOCK):
        lock = load(LOCK)
        locked = set(lock["ids"])
        missing = sorted(locked - set(ids))
        added = sorted(set(ids) - locked)
        for i in missing:
            err(f"id lock: {i} was removed or renamed; that is a migration, not an edit")
        for i in added:
            warn(f"id lock: {i} is new; add it to protocols.id-lock.json deliberately")
    else:
        err(
            "no protocols.id-lock.json; the id lock fails closed. Run "
            "`python3 validate.py --write-lock` once to create it, then commit it"
        )

    # dose_summary is build.py's copy of the dose counts. Checking it here means the
    # copy cannot drift from the data it describes, and the sentence beside the
    # counts cannot state a number the counts do not support.
    counts_b, verified_b = {}, {}
    for p in protocols:
        for field, g in dose_entries(p.get("practice") or {}):
            if not isinstance(g, dict):
                continue
            counts_b[g["basis"]] = counts_b.get(g["basis"], 0) + 1
            if g.get("verified"):
                verified_b[g["verified"]] = verified_b.get(g["verified"], 0) + 1
    summary = lib.get("dose_summary") or {}
    if summary.get("graded") != sum(counts_b.values()):
        err(f"dose_summary.graded is {summary.get('graded')!r}, expected {sum(counts_b.values())}; run build.py")
    if summary.get("by_basis") != counts_b:
        err("dose_summary.by_basis is stale; run build.py")
    if not summary.get("sentence"):
        err("dose_summary.sentence is missing")

    # The sentence is free text, so the numbers in it are checked rather than
    # trusted. build.py writes it; this proves the words still match the counts a
    # reader sees beside them. Three things are deliberate:
    #
    #   - a number only has to appear somewhere in the sentence, not in the right
    #     clause. Matching clauses means parsing English, and a check that pretends
    #     to parse English is the artefact this file exists to remove.
    #   - study_backed is tested plus within_tested_range because the sentence
    #     states them together, with the methods/abstract split in a parenthetical.
    #     If the sentence shape changes, this block changes with it, and build.py
    #     is where that shape lives.
    #   - two equal counts can be satisfied by one mention. Same looseness, other
    #     side.
    #
    # What is not loosened: the match is on a whole number, so a count of 3 is not
    # satisfied by the 3 inside 23. That is the difference between checking a
    # sentence and checking that a character occurs in one.
    # The sentence's shape states four counts always, and states the others only when
    # they are not zero: a basis with no entries is not mentioned at all, so a check
    # that demanded a zero would refuse every library that does not use every word.
    # A count that drops to zero is therefore not caught here; the counts it leaves
    # behind are, because the sentence would still state the old number.
    sentence = summary.get("sentence") or ""
    by_verified = summary.get("by_verified") or {}
    claimed = {
        "graded": (sum(counts_b.values()), "numbers"),
        "his_heuristic": (counts_b.get("his_heuristic", 0), "Huberman's"),
        "study_backed": (counts_b.get("tested", 0) + counts_b.get("within_tested_range", 0), "rest on a study"),
        "app_default": (counts_b.get("app_default", 0), "ours"),
    }
    if counts_b.get("pooled_range", 0):
        claimed["pooled_range"] = (counts_b["pooled_range"], "pooled range")
    for verified, word in (("methods_read", "at methods level"), ("abstract_read", "at abstract level")):
        if by_verified.get(verified, 0):
            claimed[verified] = (by_verified[verified], word)
    # The number has to sit in its own clause, not merely appear somewhere. Presence
    # alone was the earlier rule and it cannot tell "4 rest on a study" from "5 rest on
    # a study" while a 4 appears elsewhere: the review bot changed a clause's number and
    # the check stayed green. A keyword anchor per clause is not parsing English - it is
    # the smallest thing that says the number belongs to the claim it counts.
    for name, (n, anchor) in claimed.items():
        if not re.search(r"(?<![0-9])%d\b[^0-9.;]*?%s" % (n, re.escape(anchor)), sentence):
            err(f"dose_summary.sentence does not state {name}={n} in its own clause; run build.py")
    grouped = {}
    for p in protocols:
        for field, g in (p.get("practice") or {}).get("dose_basis", {}).items():
            if isinstance(g, dict):
                grouped.setdefault(g.get("basis"), []).append((p.get("id"), field))
    seen_groups = {}
    for basis, items in (summary.get("groups") or {}).items():
        for item in items:
            seen_groups[(item.get("protocol_id"), item.get("field"))] = basis
    for basis, items in grouped.items():
        for pid, field in items:
            if seen_groups.get((pid, field)) != basis:
                err(f"dose_summary.groups misses or misplaces {pid}.{field}")
                break
    # A row can be graded and never grouped, which leaves the groups block totalling
    # an older library than the counts. The total catches that without depending on
    # what build.py calls a condition row.
    grouped_total = sum(len(items) for items in (summary.get("groups") or {}).values())
    if grouped_total != sum(counts_b.values()):
        err(
            f"dose_summary.groups totals {grouped_total}, but {sum(counts_b.values())} numbers are "
            "graded; a row graded without a group entry leaves the summary stale. run build.py"
        )

    # Counts
    counts = lib.get("counts", {})
    expect = {
        "protocols": len(ids),
        "categories": len({p["category"] for p in lib["protocols"]}),
        "scheduled": len(scheduled),
        "reference_only": sum(1 for p in lib["protocols"] if p["optionality"] == "reference_only"),
        "excluded": len(lib["excluded"]),
    }
    for k, v in expect.items():
        if counts.get(k) != v:
            err(f"counts.{k} is {counts.get(k)!r}, expected {v}")

    for w in warnings:
        print("warn:", w)
    for e in errors:
        print("FAIL:", e)
    if errors:
        print(f"\n{len(errors)} error(s), {len(warnings)} warning(s)")
        return 1
    print(f"ok: {len(ids)} protocols, {len(warnings)} warning(s)")
    return 0


if __name__ == "__main__":
    if "--write-lock" in sys.argv:
        lib = load(LIB)
        with open(LOCK, "w", encoding="utf-8") as f:
            json.dump(
                {
                    "note": "Protocol ids are permanent keys. Renaming or removing one is a migration, not an edit.",
                    "ids": [p["id"] for p in lib["protocols"]],
                },
                f,
                indent=2,
                # Every other generator in the tree writes with ensure_ascii off. Left at the
                # default, this one writes \u escapes the moment an id carries a non-ASCII
                # character, and the canonical rule would then fire on a file the generator
                # itself produced.
                ensure_ascii=False,
            )
            f.write("\n")
        print(f"wrote {LOCK}")
    try:
        sys.exit(main())
    except Exception as exc:  # a broken file must fail with a message, not a stack trace
        print(f"FAIL: validation could not complete: {type(exc).__name__}: {exc}")
        sys.exit(1)
