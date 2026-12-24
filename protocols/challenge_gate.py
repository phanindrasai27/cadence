#!/usr/bin/env python3
"""Judge a pull request against the protocol data.

A change to the data has to say which rule it is testing, which claim it
challenges, what the evidence is, and what it changes. This reads the pull
request body for those four things and fails when one is missing or names
something the library does not have.

The trigger is the data, not the set of paths that changed. The gate exists so
every data change is justified by a challenge, and a change to a rule is judged
by whether the rules still hold - which is what the mutation suite and the
coverage number are for, and both are already required checks. A path-based
trigger cannot tell "changed validate.py to add a digest check" from "changed
validate.py to delete a rule", so it fires on both and gets ignored on the
second. A rule that disappears is the rule-deletion gate's subject, not this
one's.

    python3 challenge_gate.py --body-file /tmp/pr-body.md --changed-files /tmp/changed.txt

The body is read from a file, never from a shell argument, because a pull
request body is text someone else wrote.

Exit codes: 0 acceptable, 1 the pull request is not a challenge, 2 bad usage.
"""
import argparse
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
LIB = os.path.join(HERE, "protocols.json")
RULES = os.path.join(HERE, "CHALLENGES.md")

# The files a challenge is required for: the data, and the schema that judges it.
# Nothing else. This list used to carry the validator, the mutation suite, the locks
# and the rules, on the theory that a deletion would arrive as a clean-looking edit to
# one of them. It arrived as a false refusal instead: a pull request that only added a
# digest check to validate.py was told to name a claim it does not challenge, and the
# four sections it would have had to write would have been a challenge that does not
# exist. Filling them is inventing a record, which is worse than the gap they cover.
#
# So tooling is out of this gate's scope. The two things the wider list was reaching
# for are held elsewhere and more precisely: whether the rules still hold is the
# mutation suite and the coverage number, both required checks, and whether a rule
# left the validator is protocols/tests/rule-deletion-gate.py, which compares the set
# of rules that fire against the set that fired before and refuses a deletion with no
# entry in protocols/DEAD-RULES.md.
DATA_FILES = [
    "protocols/protocols.json",
    "protocols/protocols.schema.json",
]
MIN_CHANGE_CHARS = 40
DOI = re.compile(r"\b10\.[0-9]{4,9}/\S+")
URL = re.compile(r"https?://\S+")
RULE = re.compile(r"\bR(\d{1,2})\b", re.IGNORECASE)
PROTOCOL_ID = re.compile(r"`?([a-z][a-z0-9]*(?:\.[a-z0-9-]+)?)`?")

REQUIRED = [
    ("claim challenged", "name the claim by protocol id, for example light.morning"),
    ("rule under test", "name the rule by id from protocols/CHALLENGES.md, for example R7"),
    ("evidence", "a source with a DOI or a URL, and the tier you would give the claim"),
    ("the change", "the smallest change that would settle it: which field, from what to what"),
]


def headings(body):
    """Split a markdown body into {lowercased heading: text below it}."""
    out, current, lines = {}, None, []
    for line in body.splitlines():
        if re.match(r"^\s{0,3}#{1,6}\s+", line):
            if current is not None:
                out.setdefault(current, "\n".join(lines).strip())
            current = re.sub(r"^\s{0,3}#{1,6}\s+", "", line).strip().strip(":").strip().lower()
            lines = []
        elif current is not None:
            lines.append(line)
    if current is not None:
        out.setdefault(current, "\n".join(lines).strip())
    return out


def rule_ids(path=RULES):
    """The ids in the rules table, so a body cannot name a rule that does not exist."""
    ids = set()
    with open(path, encoding="utf-8") as f:
        for line in f:
            m = re.match(r"^\|\s*(R\d{1,2})\s*\|", line)
            if m:
                ids.add(m.group(1))
    return ids


def protocol_ids(path=LIB):
    with open(path, encoding="utf-8") as f:
        lib = json.load(f)
    return {p["id"] for p in lib["protocols"]}


def guarded_changes(changed_files):
    """The changed paths that need a challenge, in the order they appear."""
    return [line.strip() for line in changed_files if line.strip() in DATA_FILES]


def judge(body, changed, known_protocols, known_rules):
    """Return (ok, lines). Every line says what passed, what failed and what to do about it."""
    lines = []
    body = re.sub(r"<!--.*?-->", "", body, flags=re.S)
    guarded = guarded_changes(changed)
    if not guarded:
        return True, [
            "ok: this pull request changes none of the files a challenge is required for, so there is "
            "nothing to judge"
        ]

    sections = headings(body)
    ok = True
    for name, instruction in REQUIRED:
        if name not in sections or not sections[name].strip():
            ok = False
            lines.append("FAIL: no '%s' section: %s" % (name, instruction))

    claim = sections.get("claim challenged", "").strip()
    if claim:
        first = claim.splitlines()[0].strip().strip("*_` ")
        token = PROTOCOL_ID.match(first)
        token = token.group(1) if token else first.split()[0].strip("`.,;:")
        if token == "library" or token in known_protocols:
            lines.append("ok: claim %s" % token)
        else:
            ok = False
            lines.append(
                "FAIL: claim %r is not a protocol id in the library (or the word 'library'); "
                "a challenge has to name the claim it challenges" % token
            )

    rule = sections.get("rule under test", "").strip()
    if rule:
        m = RULE.search(rule)
        if not m:
            ok = False
            lines.append("FAIL: no rule id in 'rule under test'; expected one of %s" % sorted(known_rules))
        else:
            rid = "R" + m.group(1)
            if rid in known_rules:
                lines.append("ok: rule under test %s" % rid)
            else:
                ok = False
                lines.append(
                    "FAIL: %s is not a rule in protocols/CHALLENGES.md; known rules are %s"
                    % (rid, sorted(known_rules, key=lambda r: int(r[1:])))
                )

    evidence = sections.get("evidence", "").strip()
    if evidence and not (DOI.search(evidence) or URL.search(evidence)):
        ok = False
        lines.append("FAIL: the evidence section carries no DOI and no URL; a claim is checked against a source")

    change = sections.get("the change", "").strip()
    if change:
        plain = re.sub(r"[*_`#>\[\]]", "", change).strip()
        if len(plain) < MIN_CHANGE_CHARS or plain.lower() in {"none", "n/a", "nothing"}:
            ok = False
            lines.append(
                "FAIL: 'the change' is %d characters and has to name the field and the new value; "
                "a challenge that only argues is answered, not merged" % len(plain)
            )

    return ok, lines


def main():
    ap = argparse.ArgumentParser(description="Judge whether a pull request against the data is a challenge.")
    ap.add_argument("--body-file", required=True, help="file holding the pull request body")
    ap.add_argument("--changed-files", required=True, help="file listing the changed paths, one per line")
    ap.add_argument("--protocols", default=LIB)
    ap.add_argument("--rules", default=RULES)
    args = ap.parse_args()

    try:
        with open(args.body_file, encoding="utf-8") as f:
            body = f.read()
        with open(args.changed_files, encoding="utf-8") as f:
            changed = f.read().splitlines()
    except OSError as exc:
        print("error: %s" % exc, file=sys.stderr)
        return 2

    ok, lines = judge(body, changed, protocol_ids(args.protocols), rule_ids(args.rules))
    guarded = guarded_changes(changed)
    for line in lines:
        print(line)
    if not ok:
        print("\nThis pull request changes %s but is not a challenge. See protocols/CHALLENGES.md."
              % ", ".join(guarded))
        return 1
    print("ok: the pull request names what it tests")
    return 0


if __name__ == "__main__":
    sys.exit(main())
