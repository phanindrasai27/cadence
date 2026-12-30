#!/usr/bin/env python3
"""Do the tier counts the prose states match the tiers the data carries?

`protocols.json` holds the tiers and `AT-A-GLANCE.md` is generated from them, but two hand-written
files also state the counts in words: the root `README.md` ("4 well established, 11 plausible, 7 thin
and 1 ...") and the table in `protocols/README.md`. Nothing read either sentence, so when
`breath.sigh` was regraded from plausible to thin the data moved and both kept the old numbers: a
reader was told the library holds eleven plausible entries and seven thin ones when it holds ten and
eight. That is the same shape as the two label drifts this library has already shipped - the sheet
against `DoseBasis`, and a hand-edited generated file - a copy of a number that no check compares to
the thing it copies.

Three things are checked, and each one can fail:

1. Every document still states a count for at least three of the scale's tiers, so a rewrite that
   drops the sentence cannot turn this into a check that compares nothing.
2. Every count a document states is the count in the data, by tier.
3. The data's own total is the number of protocols it holds, which is the denominator the prose
   counts against.

`AT-A-GLANCE.md` is deliberately not read here: it is generated, and `python3 build.py --check`
already refuses a copy of the data that has drifted from it.

    python3 protocols/tests/tier-counts.py
"""
import json
import os
import re
import sys
from collections import Counter

HERE = os.path.dirname(os.path.abspath(__file__))
PROTOCOLS = os.path.dirname(HERE)
REPO = os.path.dirname(PROTOCOLS)

# The files that state the counts in words, and how many tiers each has to state before its parse
# counts as a parse rather than a silent miss.
DOCS = [
    (os.path.join(REPO, "README.md"), 3),
    (os.path.join(PROTOCOLS, "README.md"), 3),
]


def load():
    with open(os.path.join(PROTOCOLS, "protocols.json"), encoding="utf-8") as f:
        return json.load(f)


def counts(library):
    """The tiers the data carries, keyed by the scale's own label, and the total."""
    labels = {t["id"]: t["label"] for t in library["evidence_scale"]}
    by_tier = Counter(p["evidence"]["tier"] for p in library["protocols"])
    stated = {}
    for tier, n in by_tier.items():
        if tier not in labels:
            raise SystemExit(
                "the data carries the tier %r, which the evidence scale does not name, so there is "
                "no label to look for in the prose" % tier
            )
        stated[labels[tier]] = n
    return stated, len(library["protocols"])


def read_counts(path, labels):
    """Every `<n> <label>` and `<label> | <n>` a document states, by label.

    Two shapes because the two documents use two: a sentence puts the number first, a markdown
    table puts the label in a cell of its own. Both are read and a document that says both has to
    agree with itself.
    """
    with open(path, encoding="utf-8") as f:
        text = f.read()
    found = {}
    for label in labels:
        pattern = re.escape(label)
        hits = [int(n) for n in re.findall(r"(\d+)\s+" + pattern, text, re.IGNORECASE)]
        hits += [int(n) for n in re.findall(pattern + r"\s*\|\s*(\d+)", text, re.IGNORECASE)]
        if hits:
            found[label] = sorted(set(hits))
    return found


def main():
    library = load()
    data, total = counts(library)
    problems = []

    if total != len(library["protocols"]):
        problems.append("the data's protocol count and its own list disagree")
    if sum(data.values()) != total:
        problems.append(
            "the tiers sum to %d and the library holds %d protocols, so a count below is missing an "
            "entry rather than disagreeing about one" % (sum(data.values()), total)
        )
    if len(data) < 2:
        problems.append("the data carries fewer than two tiers, so nothing can be compared")

    for path, floor in DOCS:
        name = os.path.relpath(path, REPO)
        if not os.path.exists(path):
            problems.append("%s: the file this check reads is not here" % name)
            continue
        found = read_counts(path, data.keys())
        if len(found) < floor:
            problems.append(
                "%s: states a count for %d of the %d tiers (%s), so the sentence this check is "
                "about has moved and the parse below compared almost nothing"
                % (name, len(found), len(data), ", ".join(sorted(found)) or "none")
            )
            continue
        for label, numbers in sorted(found.items()):
            for n in numbers:
                if n != data[label]:
                    problems.append(
                        "%s: says %d %s, and the data holds %d - the sentence is a copy of the "
                        "tiers, and it is not the copy the data would write"
                        % (name, n, label.lower(), data[label])
                    )

    for line in problems:
        print("FAIL:", line)
    if problems:
        print("\n%d error(s)" % len(problems))
        return 1
    stated = ", ".join("%d %s" % (n, label.lower()) for label, n in sorted(data.items()))
    print(
        "ok: %s, and every count the prose states for them matches"
        % stated
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
