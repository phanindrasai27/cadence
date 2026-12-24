#!/usr/bin/env python3
"""Refuse a rule that leaves the validator without a record of it leaving.

`coverage.py` says which rules a case fires; `rule-firing.lock.json` is that set
as of the commit that wrote it. This compares the two and fails when a rule the
lock names no longer fires anywhere, unless `protocols/DEAD-RULES.md` names it.
A rule may be deleted; what it may not do is disappear while the file still reads
as protection.

Why this and not the challenge gate: the challenge gate used to fire on any change
to the validator, the suite or the locks, and a path cannot tell "added a digest
check" from "deleted a rule". This compares the rules themselves.

Both directions fail, and the second one is the point. A deletion with no record
fails, and an addition that the lock does not carry fails too, because a lock that
may lag is a lock whose agreement means nothing: with the lock at 65 and the tree
at 66, a later deletion of that rule would leave both at 65 and they would agree.
The lock is a guard only while it is the tree's own set, so the friction of one
regenerated line in the same commit is what buys it.

What this gate cannot see, stated here because the number is the argument: the
coverage instrument credits a rule only when a case that names it fires it, and it
reports a number of rules that no case proves. A rule that is *weakened* - its
condition narrowed so it fires on fewer inputs, or its guard made unreachable -
still fires on the case that names it and still passes here. Weakening is what the
mutation suite is for: each case is rejected on its own rule, so a rule that stops
refusing its case fails there.

A rule added with no case that fires it never reaches this gate at all: it is not
covered, so it is not in the tree's set either, and it joins the unproven count
instead. That is the same gap as weakening and it is held by the same thing - the
coverage baseline and the cases that name rules - not by this gate.

    python3 rule-deletion-gate.py [--validator PATH] [--dead-rules PATH] [--lock PATH]

Exit codes: 0 every rule the lock names still fires or is recorded as dead,
1 a rule left without a record, 2 the lock is missing.
"""
import argparse
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import coverage  # noqa: E402
import mutations  # noqa: E402

LOCK = os.path.join(HERE, "rule-firing.lock.json")
DEAD = os.path.join(HERE, os.pardir, "DEAD-RULES.md")


def normalise(text):
    """Whitespace and case collapsed: a document quotes a rule, it does not reproduce it."""
    return re.sub(r"\s+", " ", text).strip().lower()


def recorded_as_dead(fragment, dead_text):
    """Whether the dead-rules document names this rule.

    The longest literal run in an err() call is the message, and a document that
    records a deleted rule quotes it. The first sixty characters are the test,
    because a rule with a formatted tail is quoted without the format.
    """
    needle = normalise(fragment)[:60]
    return bool(needle) and needle in dead_text


def main():
    ap = argparse.ArgumentParser(description="Refuse a rule that leaves with no record.")
    ap.add_argument("--validator", default=None, help="the file to read rules from, default protocols/validate.py")
    ap.add_argument("--dead-rules", default=DEAD, help="the document that records deletions")
    ap.add_argument("--lock", default=LOCK, help="the recorded firing set")
    args = ap.parse_args()

    try:
        with open(args.lock, encoding="utf-8") as f:
            locked = json.load(f)["rules"]
    except FileNotFoundError:
        print("error: %s does not exist; write it with make-rule-firing-lock.py" % args.lock)
        return 2
    except (ValueError, KeyError) as exc:
        print("error: %s is not a firing set: %s" % (args.lock, exc))
        return 2

    with open(args.dead_rules, encoding="utf-8") as f:
        dead_text = normalise(f.read())

    if args.validator:
        # A candidate file: the rules are read from it and the mutation cases are run
        # against it, which is how this gate's own refusal is proved without editing the
        # tree. The fuzz cases build their own copy of protocols/validate.py and cannot be
        # pointed elsewhere, so a rule that only a fuzz case credits is not probeable this
        # way - the proof below uses a mutation-only rule for that reason.
        coverage.VALIDATOR = args.validator
        real_run = mutations.run
        mutations.run = lambda files, *a, **k: real_run(files, validator=args.validator)
    _rules, covered, _uncovered = coverage.audit()
    now = {fragment for _line, fragment, _proving in covered}

    locked_fragments = {entry["fragment"] for entry in locked}
    gone = sorted(locked_fragments - now)
    added = sorted(now - locked_fragments)

    unrecorded = [fragment for fragment in gone if not recorded_as_dead(fragment, dead_text)]
    recorded = [fragment for fragment in gone if recorded_as_dead(fragment, dead_text)]

    print(
        "%d rules in the lock, %d fire now, %d gone, %d added"
        % (len(locked_fragments), len(now), len(gone), len(added))
    )
    for fragment in recorded:
        print("  dead, recorded: %s" % fragment[:90])
    for fragment in unrecorded:
        print("  GONE with no record: %s" % fragment[:90])
    for fragment in added:
        print("  ADDED and not in the lock: %s" % fragment[:90])

    if unrecorded:
        print(
            "\n%d rule(s) that a named case used to fire no longer fire anywhere, and "
            "protocols/DEAD-RULES.md does not name them. Deleting a rule is allowed; doing it "
            "without a line here is how a file keeps looking like protection after it stopped "
            "being any. Restore the rule, or record it and why it is gone." % len(unrecorded)
        )
        return 1
    if added:
        print(
            "\n%d rule(s) fire and are not in rule-firing.lock.json. Add them in this commit: "
            "python3 protocols/tests/make-rule-firing-lock.py, and commit the lock with the rule that "
            "earned it. A lock that may lag is a lock whose agreement means nothing - with the lock "
            "behind the tree, a later deletion of an unrecorded rule leaves both counts equal and "
            "nothing fails." % len(added)
        )
        return 1
    print("ok: every rule the lock names still fires, and the lock carries every rule that fires")
    return 0


if __name__ == "__main__":
    sys.exit(main())
