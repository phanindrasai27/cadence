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
    """Whether the dead-rules document records this rule as deleted.

    The whole fragment has to appear, in the first cell of a table row that has a
    second cell. Both halves are load-bearing:

      - the whole fragment, not a prefix. A document quoting a different rule that
        happens to share the first sixty characters used to satisfy this, so a rule
        could be recorded dead that nobody deleted.
      - a row with a reason column, not a passing mention. The document's purpose is
        a record, and a record without a why is a waiver.
    """
    needle = normalise(fragment)
    if not needle:
        return False
    for line in dead_text.splitlines():
        stripped = line.strip()
        if not stripped.startswith("|") or not stripped.endswith("|"):
            continue
        cells = [cell.strip() for cell in stripped.strip("|").split("|")]
        if len(cells) < 2 or not cells[1]:
            continue
        if needle in normalise(cells[0]):
            return True
    return False


def collisions(covered):
    """Rules whose message fragment is not unique, as {fragment: [lines]}.

    The lock is a set of fragments, so two rules sharing one collapse to a single
    entry and deleting either of them changes nothing. Uniqueness over the covered
    set is what makes the set comparison mean what it says.
    """
    lines_by_fragment = {}
    for line, fragment, _proving in covered:
        lines_by_fragment.setdefault(fragment, []).append(line)
    return {fragment: lines for fragment, lines in lines_by_fragment.items() if len(lines) > 1}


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
        dead_text = f.read()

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

    collided = collisions(covered)
    if collided:
        print("\n%d message fragment(s) are shared by more than one rule, so the lock cannot tell "
              "their deletions apart:" % len(collided))
        for fragment, lines in sorted(collided.items()):
            print("  %r at lines %s" % (fragment[:70], sorted(lines)))
        print(
            "The lock's identity is the fragment, so two rules sharing one collapse to a single "
            "entry and deleting either changes nothing. Give the rules distinct messages, or give "
            "the lock a key that is unique."
        )
        return 1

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
            "being any. Restore the rule, or record it in protocols/DEAD-RULES.md: a table row "
            "whose first cell is the rule's whole message, word for word, and whose second cell says "
            "why it is gone. The first cell is what the gate matches, so a paraphrase does not count "
            "and neither does a row with an empty reason:\n"
            "\n"
            "    | %s | now owned by \\`protocols.schema.json\\` \\`papers[].type: object\\` |\n" % (
                len(unrecorded),
                unrecorded[0],
            )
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
