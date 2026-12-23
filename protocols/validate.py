#!/usr/bin/env python3
"""Validate the setlist protocol library.

Checks structure, the evidence scale, provenance (paper ids, the papers lock,
disclosures), if_missed, claim tiers, the day template's references, the schema's
enums and the id lock. Exit code 1 on any failure. Run from the directory holding
protocols.json:

    python3 validate.py

Nothing here talks to the network; it reads the JSON files beside it.

Provenance is the point of this file. A citation is prose and can be reworded
without anyone noticing what was dropped, so nothing is checked by matching
citation text. Instead:

  * papers carry stable ids;
  * papers.lock.json holds the independent record of which topics each paper
    must disclose, so the requirement cannot be deleted along with the record
    it governs;
  * a disclosure names its paper_id, lists the topics it covers, and has to say
    something that names each topic in words.

Rewording a citation, moving a disclosure to another paper, emptying a paper's
requires_disclosure, or dropping a disclosure therefore fails here instead of
passing quietly.

Every closed vocabulary in this file is compared against the schema, so the two
cannot drift: optionality, evidence tier, claim tier, anchor, day slot role,
source kind, and the if_missed action and keys.
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
LIB = os.path.join(HERE, "protocols.json")
LOCK = os.path.join(HERE, "protocols.id-lock.json")
PAPERS_LOCK = os.path.join(HERE, "papers.lock.json")
SCHEMA = os.path.join(HERE, "protocols.schema.json")

REQUIRED = [
    "id", "name", "category", "optionality", "one_liner", "what_it_is",
    "his_claim", "practice", "evidence", "sources", "safety", "if_missed",
    "app", "tags",
]
PRACTICE_KEYS = ["anchor", "window_min", "duration_min", "frequency", "details"]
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
IF_MISSED_ACTIONS = {
    "none",
    "guidance_only",
    "offer_afternoon_light_early",
    "dim_earlier",
    "no_compensatory_sleep_in",
    "offer_shorter",
    "protect_bedtime",
    "nsdr_if_waking",
    "offer_short_version",
    "fold_into_commute",
    "double_up_later_in_week",
    "offer_short_block",
    "offer_two_minutes",
}
SCHEDULING_ACTIONS = {
    "schedule", "reschedule", "prompt_today", "prompt", "place_in_day",
    "add_to_day", "notify_at", "queue",
}

ALLOWED_DISCLOSURE_KEYS = {"paper_id", "covers", "text"}
# A disclosure has to name the topic it claims to discharge, in words. The
# tokens are keys, not prose, so each one carries the words that count as
# naming it. A topic with no wording rule is an error, which keeps this
# vocabulary closed.
DISCLOSURE_WORDS = {
    "industry_funding": ("industry", "competing interest", "funded by", "funding"),
    "author_overlap": ("author", "lab ran it", "same lab"),
    "retrospective_registration": ("regist",),
    "methods_disputed": ("method", "challeng", "disput", "criticis", "criticiz"),
    "published_reply": ("repl", "respond", "answer"),
}
MIN_DISCLOSURE_CHARS = 40

TIER_ORDER = {"opinion": 0, "thin": 1, "plausible": 2, "established": 3}

PAPER_ID = re.compile(r"^[a-z0-9][a-z0-9-]*$")
TOPIC = re.compile(r"^[a-z][a-z0-9_]*$")
DOI = re.compile(r"^10\.[0-9]{4,9}/\S+$")
TIMESTAMP = re.compile(r"^(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9]$")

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
    paper_id = pap.get("id")
    if not paper_id:
        err(f"{pid}: paper has no id, so no disclosure can name it: {text(pap.get('citation'))[:60]!r}")
    elif not PAPER_ID.match(paper_id):
        err(f"{pid}: paper id {paper_id!r} must be lower-case letters, digits and hyphens")
    if not text(pap.get("citation")):
        err(f"{pid}: paper {paper_id or '<no id>'} has an empty citation")
    url, doi = text(pap.get("url")), text(pap.get("doi"))
    if url and not url.startswith(("http://", "https://")):
        err(f"{pid}: paper {paper_id or '<no id>'} has a url that is not http(s): {url!r}")
    if doi and not DOI.match(doi):
        err(f"{pid}: paper {paper_id or '<no id>'} has a malformed DOI: {doi!r}")
    if established and not (url or doi):
        err(
            f"{pid}: established paper {paper_id or '<no id>'} needs a url or a DOI; "
            "a citation alone cannot be checked by a reader"
        )
    topics = pap.get("requires_disclosure") or []
    if not isinstance(topics, list):
        err(f"{pid}: paper {paper_id or '<no id>'} requires_disclosure must be a list of topics")
        topics = []
    for topic in topics:
        if not isinstance(topic, str) or not TOPIC.match(topic):
            err(f"{pid}: paper {paper_id or '<no id>'} disclosure topic {topic!r} must be a lower-case token")
    return paper_id


def check_disclosures(pid, ev, paper_ids, declared):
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
                "paper_id, or nothing ties it to a source and it can drift to any entry"
            )
            continue
        if not isinstance(d, dict):
            err(f"{pid}: disclosure entry is {type(d).__name__}, expected an object")
            continue
        for key in sorted(set(d) - ALLOWED_DISCLOSURE_KEYS):
            err(f"{pid}: disclosure has unknown key {key!r}; allowed keys are {sorted(ALLOWED_DISCLOSURE_KEYS)}")
        did = d.get("paper_id")
        if not did:
            err(f"{pid}: disclosure has no paper_id: {text(d.get('text'))[:50]!r}")
        elif did not in paper_ids:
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
            if did in paper_ids and topic not in declared.get(did, set()):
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
    for paper_id, topics in declared.items():
        for topic in sorted(topics):
            if (paper_id, topic) not in covered:
                err(
                    f"{pid}: paper {paper_id!r} requires a disclosure covering {topic!r}, and no "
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
        paper_id = entry.get("id")
        if not isinstance(paper_id, str) or not PAPER_ID.match(paper_id):
            err(f"papers.lock.json: bad or missing id {paper_id!r}")
            continue
        if paper_id in locked:
            err(f"papers.lock.json: duplicate id {paper_id!r}")
        topics = entry.get("requires")
        if not isinstance(topics, list):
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

    for p in lib["protocols"]:
        for pap in p["evidence"].get("papers", []):
            paper_id = pap.get("id") if isinstance(pap, dict) else None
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


BASIS_KIND = {
    "tested": "tested",
    "within_tested_range": "tested",
    "his_heuristic": "his",
    "app_default": "ours",
}


def graded_numbers(lib):
    """Every number that reaches a reader, the group it came from, and the basis it carries.

    Read from dose_basis directly, because that is the source the sentence is computed from: the
    field-keyed entries (duration_min, window_min, per_week_minutes), the indexed condition rows
    (duration_by_condition[0] and so on), and a basis carried on the row itself when the row has
    one. A number is counted once however many of those places name it, and a [0, 0] pair is not
    a number at all.
    """
    out = []
    for p in lib["protocols"]:
        pid = p.get("id", "<missing id>")
        pr = p.get("practice") or {}
        basis = pr.get("dose_basis") or {}
        if not isinstance(basis, dict):
            err(f"{pid}: practice.dose_basis must be an object keyed by field")
            continue
        rows = pr.get("duration_by_condition") or []
        seen = set()
        for key, entry in basis.items():
            if not isinstance(entry, dict):
                continue
            if key in ("duration_min", "window_min", "per_week_minutes"):
                value = pr.get(key)
                if isinstance(value, list) and len(value) == 2 and not value[0] and not value[1]:
                    continue
                seen.add(key)
                out.append((pid, key, key, entry))
                continue
            m = re.fullmatch(r"duration_by_condition\[(\d+)\]", key)
            if not m:
                err(f"{pid}: dose_basis key {key!r} is not a field this library has; a basis for a "
                    "number that does not exist cannot be counted")
                continue
            index = int(m.group(1))
            row = rows[index] if index < len(rows) else None
            label = f"{key} ({row.get('condition')})" if isinstance(row, dict) else key
            seen.add(key)
            out.append((pid, "duration_by_condition", label, entry))
        for index, row in enumerate(rows):
            if not isinstance(row, dict):
                continue
            entry = row.get("dose_basis")
            key = f"duration_by_condition[{index}]"
            if isinstance(entry, dict) and key not in seen:
                seen.add(key)
                label = f"{key} ({row.get('condition')})"
                out.append((pid, "duration_by_condition", label, entry))
    return out


def check_dose_summary(lib):
    """The sentence that says how many numbers were measured has to state the counts the data has.

    The wording is free; the numbers are not. A summary computed from a different set than the one
    it describes is a coverage number with a hidden denominator.
    """
    numbers = graded_numbers(lib)
    summary = lib.get("dose_summary")
    if not numbers:
        if summary is not None:
            err("dose_summary states counts, but no protocol grades its numbers; a summary of nothing "
                "reads as a summary of something")
        return
    if not isinstance(summary, str) or not summary.strip():
        err(f"dose_summary is missing: the library grades {len(numbers)} numbers, so the sheet and the "
            "app need the sentence that says how many of them were measured")
        return
    if len(summary) > 200:
        err(f"dose_summary is {len(summary)} characters; it is one line at the foot of the sheet, and "
            "the schema, this check and the library's own contract test all say 200")
    counts = {"tested": 0, "his": 0, "ours": 0}
    groups = {}
    for pid, group, label, entry in numbers:
        kind = BASIS_KIND.get(entry.get("basis"))
        if kind is None:
            err(f"{pid}: {label} carries basis {entry.get('basis')!r}, which is not one of "
                f"{sorted(BASIS_KIND)}; a basis nobody can count is not a basis")
            continue
        counts[kind] += 1
        groups[group] = groups.get(group, 0) + 1
    breakdown = ", ".join(f"{g} {n}" for g, n in sorted(groups.items()))
    for kind in ("tested", "his", "ours"):
        if not re.search(rf"\b{counts[kind]}\b[^.;]{{0,18}}{kind}", summary):
            err(f"dose_summary says {summary.strip()!r}, but the data has {counts[kind]} {kind} "
                f"({breakdown}); the sentence has to state the counts the library actually has")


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
    if action not in IF_MISSED_ACTIONS:
        err(f"{pid}: if_missed.action {action!r} is not in the closed set {sorted(IF_MISSED_ACTIONS)}")
    if action in SCHEDULING_ACTIONS:
        err(f"{pid}: if_missed.action {action!r} schedules a protocol; if_missed may only offer a substitute")
    message = im.get("message")
    if not isinstance(message, str):
        err(f"{pid}: if_missed.message must be a string")
        message = ""
    if action == "none" and message.strip():
        err(
            f"{pid}: if_missed.action is 'none' but it carries a message; 'none' means there is "
            "nothing to say, so use 'guidance_only' if the app should show a line"
        )
    if action in IF_MISSED_ACTIONS and action != "none" and not message.strip():
        err(f"{pid}: if_missed.action {action!r} needs a message; every action except 'none' shows a line")
    if p.get("optionality") == "reference_only":
        if action != "none":
            err(
                f"{pid}: reference_only must set if_missed.action to 'none' (found {action!r}); "
                "a reference entry has no practice, so a missed one cannot prompt anything"
            )
        if message.strip():
            err(f"{pid}: reference_only must keep if_missed.message empty; there is nothing to have missed")


def schema_at(schema, path):
    node = schema
    for key in path:
        if not isinstance(node, dict) or key not in node:
            return None
        node = node[key]
    return node


def resolve_ref(schema, node):
    """Follow a local $ref so the walker sees the real object."""
    for _ in range(5):
        if not (isinstance(node, dict) and isinstance(node.get("$ref"), str)):
            return node
        ref = node["$ref"]
        if not ref.startswith("#/"):
            return node
        target = schema
        for part in ref[2:].split("/"):
            target = target.get(part) if isinstance(target, dict) else None
        if target is None:
            return node
        node = target
    return node


def walk_closed(schema, node, data, where):
    """Refuse a key the schema does not declare, wherever the schema closes an object."""
    node = resolve_ref(schema, node)
    if isinstance(data, dict) and isinstance(node, dict):
        props = node.get("properties") or {}
        if node.get("additionalProperties") is False:
            for key in sorted(set(data) - set(props)):
                err(f"{where}: unknown key {key!r}; this object is closed to {sorted(props)}")
        for key, value in data.items():
            if key in props:
                walk_closed(schema, props[key], value, f"{where}.{key}")
    elif isinstance(data, list) and isinstance(node, dict):
        items = node.get("items")
        if isinstance(items, dict):
            for index, item in enumerate(data):
                walk_closed(schema, items, item, f"{where}[{index}]")


# Every object that carries content is closed, and this list is the independent
# record of that: reopening one in the schema fails here. The walker above then
# checks the data against the schema's own property lists, so a field the app
# does not know about cannot ride along unseen at any level.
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
    sid = schema.get("$id", "")
    if f"-{lib.get('schema_version')}.json" not in sid:
        err(f"schema: $id {sid!r} does not match schema_version {lib.get('schema_version')!r}")

    tiers = {t["id"] for t in lib["evidence_scale"]}
    anchors = set(lib["anchors"])
    proto = ("definitions", "protocol", "properties")
    enums = [
        ("optionality", proto + ("optionality", "enum"), OPTIONALITY),
        ("evidence.tier", proto + ("evidence", "properties", "tier", "enum"), tiers),
        ("claim_tiers.tier", proto + ("evidence", "properties", "claim_tiers", "items", "properties", "tier", "enum"), tiers),
        ("practice.anchor", proto + ("practice", "properties", "anchor", "enum"), anchors | {None}),
        ("day phase anchor", ("properties", "day", "properties", "phases", "items", "properties", "anchor", "enum"), anchors),
        ("day slot role", ("properties", "day", "properties", "phases", "items", "properties", "slots", "items", "properties", "role", "enum"), ROLES),
        ("source kind", proto + ("sources", "items", "properties", "kind", "enum"), KINDS),
        ("if_missed.action", proto + ("if_missed", "properties", "action", "enum"), IF_MISSED_ACTIONS),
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
    walk_closed(schema, schema, lib, "library")


def main():
    lib = load(LIB)
    tiers = {t["id"] for t in lib["evidence_scale"]}
    anchors = set(lib["anchors"])
    ids = [p["id"] for p in lib["protocols"]]

    check_schema_agreement(lib)
    check_dose_summary(lib)

    if IF_MISSED_ACTIONS & SCHEDULING_ACTIONS:
        err(f"validator config: if_missed actions also listed as scheduling: {sorted(IF_MISSED_ACTIONS & SCHEDULING_ACTIONS)}")
    if ALLOWED_IF_MISSED_KEYS & SCHEDULING_KEYS:
        err(f"validator config: allowed if_missed keys include scheduling fields: {sorted(ALLOWED_IF_MISSED_KEYS & SCHEDULING_KEYS)}")

    if len(ids) != len(set(ids)):
        seen, dupes = set(), set()
        for i in ids:
            (dupes if i in seen else seen).add(i)
        err(f"duplicate protocol ids: {sorted(dupes)}")

    by_id = {p["id"]: p for p in lib["protocols"]}
    cited = set()

    for p in lib["protocols"]:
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

        paper_ids = []
        declared = {}
        for pap in papers:
            paper_id = check_paper(pid, pap, ev.get("tier") == "established")
            if paper_id:
                if paper_id in paper_ids:
                    err(f"{pid}: duplicate paper id {paper_id!r}")
                paper_ids.append(paper_id)
                cited.add(paper_id)
                topics = pap.get("requires_disclosure") or []
                declared[paper_id] = {t for t in topics if isinstance(t, str)}
        check_disclosures(pid, ev, set(paper_ids), declared)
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
            )
            f.write("\n")
        print(f"wrote {LOCK}")
    sys.exit(main())
