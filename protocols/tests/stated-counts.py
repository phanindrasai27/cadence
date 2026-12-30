#!/usr/bin/env python3
"""Do the counts these documents state match the things they count?

A count in prose is a copy of a number that lives somewhere else, and nothing in either language
holds the pair together. This library has now shipped that defect twice in the same week. Both
hand-written READMEs said "4 well established, 11 plausible, 7 thin" while the data held 10 and 8,
because `breath.sigh` was regraded in cec2aea and neither sentence moved. And `protocols/README.md`
called the falsification suite "32 ways to break the library" when its own case list held 72
mutations and 3 controls: a reader sizing up the suite from the file table was told less than half
the truth.

Two counts are checked, and each one can fail:

1. **The tiers**, in the root `README.md` and in `protocols/README.md`'s table, against the tiers
   the data carries in `protocols.json`. Each document has to state at least three of the tiers, so
   a rewrite that drops the sentence cannot turn this into a check that compares nothing.
2. **The falsification suite's size**, in `protocols/README.md`'s file table, against the case list
   in `mutations.py` itself. The list is read with `ast` rather than by running the suite:
   `run_all.py` already runs it, and a check that runs what it counts pays for it twice.

A number beside a tier word is not a count statement: "the 4 thin entries" is a sentence about
four entries, not a claim that the library holds four thin ones, so the sentence shape only reads
a number whose label ends the list item (a comma, "and", a stop, or the end of the line).

The reading is separate from the file handling so the refusals can be proved without the tree:
`test_stated_counts.py` drives `read_counts`, `tier_problems`, `stated_suite_size` and
`suite_problems` with fixtures, because a check that has only ever been seen to pass is a check
nobody has tested.

`AT-A-GLANCE.md` is deliberately not read here: it is generated, and `python3 build.py --check`
already refuses a copy of the data that has drifted from it.

    python3 protocols/tests/stated-counts.py
"""
import ast
import json
import os
import re
import sys
from collections import Counter

HERE = os.path.dirname(os.path.abspath(__file__))
PROTOCOLS = os.path.dirname(HERE)
REPO = os.path.dirname(PROTOCOLS)

MUTATIONS = os.path.join(HERE, "mutations.py")

# The files that state the tier counts in words, and how many tiers each has to state before its
# parse counts as a parse rather than a silent miss.
TIER_DOCS = [
    (os.path.join(REPO, "README.md"), 3),
    (os.path.join(PROTOCOLS, "README.md"), 3),
]

# The file table that states the suite's size, and the two numbers this check reads out of it.
SUITE_DOC = os.path.join(PROTOCOLS, "README.md")
SUITE_ROW = "ways to break the library"
SUITE_CASES = re.compile(r"(\d+)\s+ways to break the library", re.IGNORECASE)
SUITE_CONTROLS = re.compile(r"plus\s+(\d+)\s+controls?", re.IGNORECASE)

# A count in a sentence ends its list item: a comma, a semicolon, "and", a stop, or the line.
LIST_END = r"(?=\s*(?:,|;|\.|and\b|$))"


def load():
    with open(os.path.join(PROTOCOLS, "protocols.json"), encoding="utf-8") as f:
        return json.load(f)


def tier_counts(library):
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


def read_counts(text, labels):
    """Every `<n> <label>` and `<label> | <n>` a document states, by label.

    Two shapes because the two documents use two: a sentence puts the number first and ends the
    list item after the label, a markdown table puts the label in a cell of its own. Both are read
    and a document that says both has to agree with itself.
    """
    found = {}
    for label in labels:
        pattern = re.escape(label)
        hits = [
            int(n) for n in re.findall(r"(\d+)\s+" + pattern + LIST_END, text, re.IGNORECASE)
        ]
        hits += [int(n) for n in re.findall(pattern + r"\s*\|\s*(\d+)", text, re.IGNORECASE)]
        if hits:
            found[label] = sorted(set(hits))
    return found


def tier_problems(data, total, documents):
    """Every disagreement between a document's stated tier counts and the data's.

    `documents` is (name, text, floor): the name to report, the document's text, and how many of
    the tiers it has to state before its parse is trusted.
    """
    problems = []
    if sum(data.values()) != total:
        problems.append(
            "the tiers sum to %d and the library holds %d protocols, so a count below is missing an "
            "entry rather than disagreeing about one" % (sum(data.values()), total)
        )
    if len(data) < 2:
        problems.append("the data carries fewer than two tiers, so nothing can be compared")
        return problems

    for name, text, floor in documents:
        found = read_counts(text, data.keys())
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
    return problems


def suite_counts(path=None):
    """The falsification suite's own size: mutations and controls, from its case list."""
    path = path or MUTATIONS
    with open(path, encoding="utf-8") as f:
        tree = ast.parse(f.read(), path)
    for node in tree.body:
        if not isinstance(node, ast.Assign):
            continue
        if not any(isinstance(t, ast.Name) and t.id == "CASES" for t in node.targets):
            continue
        if not isinstance(node.value, ast.List):
            break
        cases = node.value.elts
        controls = sum(
            1 for case in cases
            if isinstance(case, ast.Tuple) and len(case.elts) == 3
            and isinstance(case.elts[2], ast.Constant) and case.elts[2].value is None
        )
        return len(cases) - controls, controls
    raise SystemExit(
        "no CASES list found in %s: the parser here has drifted from the file, so this check "
        "would compare the prose against nothing" % os.path.relpath(path, REPO)
    )


def stated_suite_size(text):
    """The size the file table claims: (cases, controls, the row), each None when not stated.

    The two numbers are read separately rather than as one pattern, so a row that loses one of
    them still reports the other against the suite instead of failing as a whole.
    """
    for line in text.splitlines():
        if SUITE_ROW not in line:
            continue
        cases = SUITE_CASES.search(line)
        controls = SUITE_CONTROLS.search(line)
        return (
            int(cases.group(1)) if cases else None,
            int(controls.group(1)) if controls else None,
            line.strip(),
        )
    return None, None, None


def suite_problems(mutations, controls, name, text):
    """Every disagreement between the file table's stated suite size and the suite's own."""
    problems = []
    said_mutations, said_controls, row = stated_suite_size(text)
    if row is None:
        problems.append("%s: no row about the falsification suite, so its size is stated nowhere" % name)
        return problems
    if said_mutations is None:
        problems.append(
            "%s: the row about the suite no longer states how many cases it holds, so this check "
            "compared nothing: %s" % (name, row)
        )
    elif said_mutations != mutations:
        problems.append(
            "%s: says %d ways to break the library, and mutations.py holds %d mutations - the row "
            "is a copy of the suite's size, and the suite has grown past it"
            % (name, said_mutations, mutations)
        )
    if said_controls is None:
        problems.append(
            "%s: the row no longer states how many controls the suite holds, so the case that "
            "proves it can pass is unaccounted for: %s" % (name, row)
        )
    elif said_controls != controls:
        problems.append(
            "%s: says %d controls, and mutations.py holds %d - a control is the case that proves "
            "the suite can pass, so its count is the one number in the row that must be right"
            % (name, said_controls, controls)
        )
    return problems


def main():
    library = load()
    data, total = tier_counts(library)

    documents = []
    missing = []
    for path, floor in TIER_DOCS:
        if not os.path.exists(path):
            missing.append("%s: the file this check reads is not here" % os.path.relpath(path, REPO))
            continue
        with open(path, encoding="utf-8") as f:
            documents.append((os.path.relpath(path, REPO), f.read(), floor))

    problems = missing + tier_problems(data, total, documents)

    suite_name = os.path.relpath(SUITE_DOC, REPO)
    if os.path.exists(SUITE_DOC):
        with open(SUITE_DOC, encoding="utf-8") as f:
            problems += suite_problems(*suite_counts(), suite_name, f.read())
    else:
        problems.append("%s: the file this check reads is not here" % suite_name)

    for line in problems:
        print("FAIL:", line)
    if problems:
        print("\n%d error(s)" % len(problems))
        return 1
    mutations, controls = suite_counts()
    stated = ", ".join("%d %s" % (n, label.lower()) for label, n in sorted(data.items()))
    print("ok: %s; %d mutations and %d controls, which is what the prose states"
          % (stated, mutations, controls))
    return 0


if __name__ == "__main__":
    sys.exit(main())
