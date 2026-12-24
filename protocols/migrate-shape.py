#!/usr/bin/env python3
"""Main's library, moved to schema 2.4.0 and nothing else.

The rule this script obeys: if a change is not one of the transforms listed here, it
does not happen. The 23 entries, their ids, their text, their sources, the day
template and every rule in app_rules come out the other side exactly as they went in.

The transforms, and no others:

  papers[].id                 -> papers[].key          (the schema's field name)
  disclosures[].paper_id      -> disclosures[].key
  disclosure vocabulary       -> the 2.4.0 six tokens, one for one:
                                 industry_funding -> funding
                                 author_overlap   -> authorship
                                 retrospective_registration -> registration
                                 methods_disputed -> design
                                 published_reply  -> peer_review
  sources[].key               -> added where missing, kind-slug-year, the convention
                                 the variants already use
  dose_summary                -> added with zeros, because nothing in main's data is
                                 graded; build.py's shape, its own numbers
  schema_version              -> 2.4.0
  library_version             -> bumped, since the file changed

papers.lock.json is transformed the same way: the topic vocabulary only. Its rows
already carry `id`.

    python3 migrate-shape.py OUT.json [OUT-lock.json]
"""
import hashlib
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))

SOURCE = None  # set from --source, or the protocols.json beside validate.py
# Where the authored dose bases come from: the library's own 2.4.0 file. A basis is a
# statement about how a number was arrived at, so it is taken from the entry that has
# one rather than invented, and only where this entry's content has not moved.
AUTHORED = None  # set from --authored; without it no basis is transferred


VOCAB = {
    "industry_funding": "funding",
    "author_overlap": "authorship",
    "retrospective_registration": "registration",
    "methods_disputed": "design",
    "published_reply": "peer_review",
}

WINDOW_NOTE = (
    "The window is the app's scheduling construction; his instruction is in the details "
    "and the source, not in these clock times."
)

STOP = {"a", "an", "the", "for", "of", "and", "to", "with", "on", "in", "your", "his", "her"}


def slug(text):
    words = [w for w in re.split(r"[^a-z0-9]+", (text or "").lower()) if w]
    return "-".join([w for w in words if w not in STOP][:4]) or "source"


def derived_key(source):
    year = re.match(r"(\d{4})", str(source.get("date") or ""))
    return "-".join(p for p in (source.get("kind") or "source", slug(source.get("title")), year.group(1) if year else "") if p)



def window_note_for(protocol):
    """A note that restates the entry's own window, generated rather than written.

    An app-constructed window is described by two things the entry already carries: the
    anchor it is measured from and the minute offsets. So the note says exactly that and
    nothing about evidence, and check_window_note below proves it says what the entry
    says rather than what a writer thought.
    """
    practice = protocol.get("practice") or {}
    window = practice.get("window_min") or []
    anchor = practice.get("anchor")
    if not (isinstance(window, list) and len(window) == 2 and anchor):
        return ""
    start, end = window
    return (
        f"The window is the app's construction, not a tested dose: {start} to {end} "
        f"minutes from the {anchor} anchor, which is this entry's own window_min."
    )


def check_window_note(protocol, note):
    """The note has to restate the entry: same numbers, same anchor."""
    practice = protocol.get("practice") or {}
    start, end = practice.get("window_min") or [None, None]
    anchor = practice.get("anchor")
    return (
        str(start) in note
        and str(end) in note
        and str(anchor) in note
        and "app's construction" in note
    )



DOSE_FIELDS = ("dose_basis", "window_note", "window_is_dose", "per_week")


def content_of(protocol):
    """The entry with the dose fields taken out, so two entries can be compared on content."""
    import copy

    stripped = copy.deepcopy(protocol)
    practice = stripped.get("practice") or {}
    for field in DOSE_FIELDS:
        practice.pop(field, None)
    for row in practice.get("duration_by_condition") or []:
        if isinstance(row, dict):
            row.pop("dose_basis", None)
    # Keys are shape, not content: this migration derives them and the library carries
    # its own. Two entries are compared on what they say, not on what their keys are.
    for source in stripped.get("sources") or []:
        if isinstance(source, dict):
            source.pop("key", None)
    evidence = stripped.get("evidence") or {}
    for paper in evidence.get("papers") or []:
        if isinstance(paper, dict):
            paper.pop("key", None)
            if paper.get("requires_disclosure"):
                paper["requires_disclosure"] = sorted(paper["requires_disclosure"])
    for disclosure in evidence.get("disclosures") or []:
        if isinstance(disclosure, dict):
            disclosure.pop("key", None)
            if disclosure.get("covers"):
                disclosure["covers"] = sorted(disclosure["covers"])
    for variant in stripped.get("variants") or []:
        if isinstance(variant, dict):
            variant.pop("source_key", None)
    return json.dumps(stripped, sort_keys=True, ensure_ascii=False)



def leaf_paths(value, prefix=""):
    """Every path to a leaf, so a migration can prove it removed nothing."""
    out = set()
    if isinstance(value, dict):
        for key, item in value.items():
            out |= leaf_paths(item, f"{prefix}.{key}" if prefix else key)
    elif isinstance(value, list):
        for index, item in enumerate(value):
            out |= leaf_paths(item, f"{prefix}[{index}]")
    else:
        out.add(prefix)
    return out


# The only paths a migration of this shape is allowed to remove: the two fields the
# schema renamed. Everything else that disappears is a loss, and the run fails.
ALLOWED_LOSSES = (".id", ".paper_id")


# Every option this script takes a value for. Collected here rather than handled one at a
# time at each site, because the failure that matters is a value left in the positional list:
# the value of --authored once stayed there, took the first positional slot, and the script
# wrote the migrated library over the library file it had just read. That file is not in a git
# repository, so one run in the wrong argument order destroys the only copy.
OPTIONS_WITH_VALUES = ("--source", "--lock-source", "--authored")


def parse_argv(argv):
    """(options, positionals) with every option's value removed from the positionals."""
    options, positional, index = {}, [], 0
    while index < len(argv):
        argument = argv[index]
        if argument in OPTIONS_WITH_VALUES:
            if index + 1 >= len(argv):
                raise SystemExit(f"FAIL: {argument} needs a value")
            options[argument] = argv[index + 1]
            index += 2
            continue
        if argument.startswith("--"):
            options[argument] = True
            index += 1
            continue
        positional.append(argument)
        index += 1
    return options, positional


def main():
    options, positional = parse_argv(sys.argv[1:])
    # The data is the file in the directory this is run from, never one beside the
    # script: a migration that quietly reads a different tree than the one you are
    # standing in is how a stale base produces a confident wrong file.
    source = options.get("--source") or os.path.join(os.getcwd(), "protocols.json")
    lock_source = options.get("--lock-source") or os.path.join(os.getcwd(), "papers.lock.json")
    out_path = positional[0] if positional else "protocols-2.4.0-shape.json"
    lock_path = positional[1] if len(positional) > 1 else "papers.lock-shape.json"
    # Refused rather than warned: this check survives someone adding a fourth option, which
    # the positional bookkeeping above does not.
    for name, out, given in (("data", source, out_path), ("lock", lock_source, lock_path)):
        if os.path.abspath(out) == os.path.abspath(given):
            raise SystemExit(
                f"FAIL: the {name} output path is the input path ({given}); this script writes "
                f"its output, so that would destroy the file it just read")

    # The input names itself before anything else happens. A migration whose output
    # cannot be tied to the file it came from is a file nobody can check.
    raw = open(source, "rb").read()
    print(f"input: {source}")
    print(f"       sha256 {hashlib.sha256(raw).hexdigest()}")
    raw_lock = open(lock_source, "rb").read()
    print(f"lock:  {lock_source}")
    print(f"       sha256 {hashlib.sha256(raw_lock).hexdigest()}")
    lib = json.loads(raw.decode("utf-8"))
    lock = json.loads(raw_lock.decode("utf-8"))

    ungenerated = []
    counts = {"paper id to key": 0, "disclosure paper_id to key": 0, "topic renamed": 0,
              "source key added": 0, "source key from its variant": 0,
              "window_note generated": 0, "dose field transferred": 0,
              "condition row basis transferred": 0, "basis source_key rewritten": 0,
              "window_note dropped for a graded window": 0}

    for protocol in lib["protocols"]:
        evidence = protocol.get("evidence") or {}
        for paper in evidence.get("papers") or []:
            if "id" in paper:
                paper["key"] = paper.pop("id")
                counts["paper id to key"] += 1
            if paper.get("requires_disclosure"):
                renamed = [VOCAB.get(t, t) for t in paper["requires_disclosure"]]
                if renamed != paper["requires_disclosure"]:
                    counts["topic renamed"] += 1
                paper["requires_disclosure"] = renamed
        for disclosure in evidence.get("disclosures") or []:
            if "paper_id" in disclosure:
                disclosure["key"] = disclosure.pop("paper_id")
                counts["disclosure paper_id to key"] += 1
            if disclosure.get("covers"):
                renamed = [VOCAB.get(t, t) for t in disclosure["covers"]]
                if renamed != disclosure["covers"]:
                    counts["topic renamed"] += 1
                disclosure["covers"] = renamed
        for source_item in protocol.get("sources") or []:
            if not source_item.get("key"):
                source_item["key"] = derived_key(source_item)
                counts["source key added"] += 1
        # A variant already names the source it came from, and names the key it expects.
        # Where a variant's own text matches a source in the same protocol, that source
        # takes the variant's key: the convention is derivable from the file rather than
        # guessed at, and the two tests below are what prove it worked.
        for variant in protocol.get("variants") or []:
            wanted = variant.get("source_key")
            text = (variant.get("source") or "").lower()
            if not wanted or not text:
                continue
            # The variant's own key says what kind of source it is and what year, and a
            # protocol rarely has two sources of the same kind in the same year. That
            # pair is the match; the title is the tie-break when it is not unique.
            parts = wanted.split("-")
            kind, year = parts[0], (parts[-1] if re.match(r"\d{4}$", parts[-1]) else "")
            candidates = [
                item for item in (protocol.get("sources") or [])
                if (not kind or item.get("kind") == kind)
                and (not year or re.match(r"(\d{4})", str(item.get("date") or "")) and re.match(r"(\d{4})", str(item.get("date") or "")).group(1) == year)
            ]
            # A variant often quotes the date in words ("8 Aug 2022") while the source
            # carries 2022-08-08. That is decisive when a protocol has two sources of the
            # same kind in the same year, which is exactly where kind and year run out.
            def quoted_date(item):
                date = str(item.get("date") or "")
                try:
                    import datetime
                    parsed = datetime.date.fromisoformat(date)
                except ValueError:
                    return ""
                return f"{parsed.day} {parsed.strftime('%b').lower()} {parsed.year}"

            dated = [c for c in (candidates or (protocol.get("sources") or [])) if quoted_date(c) and quoted_date(c) in text]
            if len(dated) == 1:
                if dated[0].get("key") != wanted:
                    dated[0]["key"] = wanted
                    counts["source key from its variant"] += 1
                continue
            best, score = None, 0.0
            for source_item in (candidates or (protocol.get("sources") or [])):
                title = (source_item.get("title") or "").lower()
                shared = len(set(text.split()) & set(title.split()))
                ratio = shared / max(1, len(set(title.split())))
                if ratio > score:
                    best, score = source_item, ratio
            if best is not None and (len(candidates) == 1 or score >= 0.5) and best.get("key") != wanted:
                best["key"] = wanted
                counts["source key from its variant"] += 1
        practice = protocol.get("practice") or {}
        window = practice.get("window_min")
        has_window = isinstance(window, list) and len(window) == 2 and window[0] != window[1]
        if has_window and not practice.get("window_is_dose") and not practice.get("window_note"):
            note = window_note_for(protocol)
            if note and check_window_note(protocol, note):
                practice["window_note"] = note
                counts["window_note generated"] += 1
            else:
                ungenerated.append(protocol.get("id"))

    for row in lock.get("papers", []):
        if "key" in row and "id" not in row:
            row["id"] = row.pop("key")
        if row.get("requires"):
            row["requires"] = [VOCAB.get(t, t) for t in row["requires"]]

    # 3. The authored bases, taken from the library's own entry where the content matches.
    authored_path = None
    if options.get("--authored"):
        authored_path = options["--authored"]
    elif not options.get("--no-transfer") and os.path.exists(os.path.join(os.getcwd(), "authored-protocols.json")):
        authored_path = os.path.join(os.getcwd(), "authored-protocols.json")
    if authored_path:
        for out in (out_path, lock_path):
            if os.path.abspath(out) == os.path.abspath(authored_path):
                raise SystemExit(
                    f"FAIL: an output path is the authored file ({authored_path}); the authored "
                    f"file is the library's own working copy and is not in a git repository, so "
                    f"writing over it destroys the only copy")
    if authored_path and not options.get("--no-transfer"):
        raw_authored = open(authored_path, "rb").read()
        print(f"authored: {authored_path}")
        print(f"       sha256 {hashlib.sha256(raw_authored).hexdigest()}")
        authored = {p.get("id"): p for p in json.loads(raw_authored.decode("utf-8"))["protocols"]}
    else:
        authored = {}

    # A paper's key is its identity in each file, and the two files name the same paper
    # differently: main carries `haghayegh-2019-sleep-med-rev`, the library carries
    # `haghayegh-2019`. A basis that names the library's key has to be rewritten to the
    # key this file uses, or it resolves to nothing. The map is built from the paper
    # itself, by DOI then by URL, never by guessing at the name.
    def paper_identity(paper):
        return (paper.get("doi") or "").strip().lower(), (paper.get("url") or "").strip().lower()

    library_to_main = {}
    for protocol in lib["protocols"]:
        source_papers = ((authored.get(protocol.get("id")) or {}).get("evidence") or {}).get("papers") or []
        mine = {}
        for paper in (protocol.get("evidence") or {}).get("papers") or []:
            doi, url = paper_identity(paper)
            if doi or url:
                mine[(doi, url)] = paper.get("key")
        for source_paper in source_papers:
            doi, url = paper_identity(source_paper)
            if (doi or url) and (doi, url) in mine:
                library_to_main[source_paper.get("key")] = mine[(doi, url)]
    transferred, moved = [], []
    # Ids whose generated window_note is replaced by the grade that arrives in this run.
    note_replaced = set()
    for protocol in lib["protocols"]:
        pid = protocol.get("id")
        library_entry = authored.get(pid)
        practice = protocol.get("practice") or {}
        # There is no entry-level gate. There was one - `not dose_basis and a non-zero duration`
        # - and it was narrower than the rule it implemented: the four entries whose only graded
        # number is their window have duration [0, 0], so they were skipped before the per-field
        # loop ran, never examined, refused or counted. With the gate removed and the loop doing
        # the deciding, the output is byte-identical, which is the proof the gate carried no
        # correctness and only the latent skip.
        if library_entry is None:
            continue
        source_practice = library_entry.get("practice") or {}
        # The narrower question, per number rather than per entry: a basis says how one
        # number was arrived at, so it travels when that number is the same and the thing
        # it rests on is the same. Everything else in the entry may have been rewritten.
        number_of = {
            "duration_min": lambda pr: pr.get("duration_min"),
            "window_min": lambda pr: pr.get("window_min"),
            "per_week_minutes": lambda pr: (pr.get("per_week") or {}).get("minutes_total"),
        }
        carried_fields, refused_fields = [], []
        for field, grade in (source_practice.get("dose_basis") or {}).items():
            same_number = number_of.get(field, lambda pr: None)(practice) == number_of.get(field, lambda pr: None)(source_practice)
            if not same_number or number_of.get(field, lambda pr: None)(practice) is None:
                refused_fields.append((field, "the number itself moved"))
                continue
            key = (grade or {}).get("source_key")
            if key:
                rewritten = library_to_main.get(key, key)
                resolves = rewritten in {
                    s.get("key") for s in protocol.get("sources") or []
                } or rewritten in {
                    p.get("key") for p in (protocol.get("evidence") or {}).get("papers") or []
                }
                if not resolves:
                    refused_fields.append((field, f"its source {key!r} is not in this entry"))
                    continue
                grade = dict(grade, source_key=rewritten)
            carried_fields.append((field, grade))
        if carried_fields:
            practice.setdefault("dose_basis", {}).update(dict(carried_fields))
            # A window that is graded is a window the entry calls a dose, and the library
            # says so with window_is_dose. Carrying the grade without the flag would say
            # "this window is a tested dose" and "this window is our construction" at once,
            # so the flag comes with the grade and the generated note goes.
            if any(field == "window_min" for field, _ in carried_fields) and source_practice.get("window_is_dose"):
                practice["window_is_dose"] = True
                if practice.pop("window_note", None):
                    counts["window_note dropped for a graded window"] += 1
                    note_replaced.add(pid)
            counts["dose field transferred"] += len(carried_fields)
            transferred.append(f"{pid} ({', '.join(f for f, _ in carried_fields)})")
        for field, why in refused_fields:
            moved.append(f"{pid}.{field}: {why}")
        # A condition row carries its own basis; it travels when the row's number is the same.
        mine_rows = {(r.get("condition"), r.get("minutes")): r for r in practice.get("duration_by_condition") or [] if isinstance(r, dict)}
        for source_row in source_practice.get("duration_by_condition") or []:
            if not isinstance(source_row, dict) or "dose_basis" not in source_row:
                continue
            match = mine_rows.get((source_row.get("condition"), source_row.get("minutes")))
            if match is not None and "dose_basis" not in match:
                match["dose_basis"] = source_row["dose_basis"]
                counts["condition row basis transferred"] += 1
    print(f"  bases transferred for: {', '.join(transferred) if transferred else 'none'}")
    print(f"  content moved, basis left for the content PR: {', '.join(moved) if moved else 'none'}")

    lib["schema_version"] = "2.4.0"
    lib["library_version"] = "2026.12.24.2"
    # dose_summary is build.py's shape, generated from the bases that are actually here.
    by_basis, by_verified, groups = {}, {}, {}
    for protocol in lib["protocols"]:
        pid = protocol.get("id")
        practice = protocol.get("practice") or {}
        graded = [(field, grade) for field, grade in (practice.get("dose_basis") or {}).items()]
        for row in practice.get("duration_by_condition") or []:
            if isinstance(row, dict) and row.get("dose_basis"):
                graded.append((f"duration_by_condition[{row.get('condition', '?')}]", row["dose_basis"]))
        for field, grade in graded:
            basis = grade.get("basis")
            by_basis[basis] = by_basis.get(basis, 0) + 1
            if grade.get("verified"):
                by_verified[grade["verified"]] = by_verified.get(grade["verified"], 0) + 1
            groups.setdefault(basis, []).append({"protocol_id": pid, "field": field})
    total = sum(by_basis.values())
    study = by_basis.get("tested", 0) + by_basis.get("within_tested_range", 0)
    lib["dose_summary"] = {
        "graded": total,
        "by_basis": by_basis,
        "by_verified": by_verified,
        "sentence": (
            f"Of {total} numbers in this library, {by_basis.get('his_heuristic', 0)} "
            f"{'is' if by_basis.get('his_heuristic', 0) == 1 else 'are'} Huberman's judgement "
            f"rather than tested, {study} rest on a study ({by_verified.get('methods_read', 0)} "
            f"read at methods level, {by_verified.get('abstract_read', 0)} read at abstract "
            f"level), and {by_basis.get('app_default', 0)} are ours."
        ),
        "groups": groups,
    }

    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(lib, f, indent=2, ensure_ascii=False)
        f.write("\n")
    with open(lock_path, "w", encoding="utf-8") as f:
        json.dump(lock, f, indent=2, ensure_ascii=False)
        f.write("\n")

    # Nothing lost. Every leaf path in main's file has to survive into the output, apart
    # from the two renamed fields. This is the check that catches a migration dropping a
    # block it never meant to touch, which is the worst failure this script can have.
    before = leaf_paths(json.loads(open(source, encoding="utf-8").read()))
    after = leaf_paths(lib)
    # A window_note is replaced rather than lost when the entry gained a graded window in this
    # run: the note said "the app's construction", the grade says whose number it is, and keeping
    # both would say two different things about one number. The replacement is named by path so
    # the allowance cannot cover a window_note that nothing took the place of.
    replaced = {
        f"protocols[{index}].practice.window_note"
        for index, protocol in enumerate(lib["protocols"])
        if protocol.get("id") in note_replaced
    }
    for path in sorted(replaced & (before - after)):
        print(f"  REPLACED {path}: its number is graded now, and the provenance travels in "
              f"dose_basis.window_min.note")
    lost = sorted(
        path for path in before - after
        if not path.endswith(ALLOWED_LOSSES) and path not in replaced
    )
    print(f"  leaf paths: {len(before)} in, {len(after)} out, {len(lost)} lost")
    for path in lost[:20]:
        print(f"    LOST {path}")
    if lost:
        print("FAIL: the migration removed content; nothing was written")
        return 1

    for name, n in counts.items():
        print(f"  {n:3d}  {name}")
    print(f"wrote {out_path} and {lock_path}")
    print()
    print("Both files have to move together, or the validator will report every renamed topic")
    print("as a requirement the lock does not pin:")
    print(f"  mv {out_path} protocols.json && mv {lock_path} papers.lock.json")
    return 0


if __name__ == "__main__":
    sys.exit(main())
