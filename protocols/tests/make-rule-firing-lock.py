#!/usr/bin/env python3
"""Write the set of rules that fire, so a later commit can be compared against it.

A generator, not a check: it is in run_all.py's table as "not a check" because
running it on every pull request would rewrite the file it is compared against.
`rule-deletion-gate.py` is the check that reads what this writes.

    python3 make-rule-firing-lock.py

The rule identity is the rule's own message fragment - the longest literal run in
its err() call - not its line number, because line numbers move with every edit
above them and a rule that moves is not a rule that left. A reworded rule does
read as one rule gone and one rule added, and that is on purpose: the gate then
asks for the old text to be recorded as dead, which is the smallest thing that
makes a rewrite deliberate.

Standard library only.
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import coverage  # noqa: E402

LOCK = os.path.join(HERE, "rule-firing.lock.json")


def main():
    _rules, covered, _uncovered = coverage.audit()
    # The lock's identity is the fragment, so a fragment two rules share is one entry
    # and a deletion of either is invisible. Asserted here as well as in the gate: the
    # generator is where a new rule is first seen, and a generator that writes an
    # ambiguous lock is worse than one that refuses to.
    lines_by_fragment = {}
    for line, fragment, _proving in covered:
        lines_by_fragment.setdefault(fragment, []).append(line)
    collided = {f: lines for f, lines in lines_by_fragment.items() if len(lines) > 1}
    if collided:
        for fragment, lines in sorted(collided.items()):
            print("FAIL: %r is the message of rules at lines %s" % (fragment[:70], sorted(lines)))
        print("%d fragment(s) are shared by more than one rule, so the lock cannot tell their "
              "deletions apart; nothing was written" % len(collided))
        return 1
    entries = [
        {"fragment": fragment, "proven_by": sorted(proving)}
        for _line, fragment, proving in covered
    ]
    entries.sort(key=lambda entry: entry["fragment"])
    with open(LOCK, "w", encoding="utf-8") as f:
        json.dump({"rules": entries}, f, indent=2, ensure_ascii=False)
        f.write("\n")
    print("wrote %s: %d rules that a named case fires" % (LOCK, len(entries)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
