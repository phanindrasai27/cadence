#!/usr/bin/env python3
"""Do the two surfaces say the same words for a dose basis, and does every basis have one?

The sheet is generated in Python (`BASIS_LABELS` in build.py) and the screen is Kotlin
(`DoseBasis.labels` in core/.../Protocol.kt). Neither language can hold the pair together, so
this reads both and compares them. Until it existed the only thing holding them together was a
comment saying they must not drift, and a one-word change in build.py left every check in the
repository green while the sheet said "his estimate" on nineteen rows and the phone said "his
judgement" (#218).

Three things are checked, and each one can fail:

1. The two maps have the same keys.
2. A key that both have carries the same words.
3. Every basis the data actually grades a number with has a label in both maps, so a sixth basis
   cannot arrive unlabelled and print the schema's token at a person.

    python3 protocols/tests/dose-labels.py
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
PROTOCOLS = os.path.dirname(HERE)
REPO = os.path.dirname(PROTOCOLS)
sys.path.insert(0, PROTOCOLS)

import build  # noqa: E402  (its BASIS_LABELS is one of the two maps)
import dose  # noqa: E402  (the one enumeration of the graded numbers)

KOTLIN = os.path.join(REPO, "core", "src", "main", "kotlin", "dev", "cadence", "core", "Protocol.kt")
# One `"key" to "words"` per line inside DoseBasis.labels.
KOTLIN_ENTRY = re.compile(r'"([a-z_]+)"\s+to\s+"([^"]+)"')


def kotlin_labels():
    text = open(KOTLIN, encoding="utf-8").read()
    start = text.index("object DoseBasis {")
    end = text.index("\n}", start)
    block = text[start:end]
    pairs = KOTLIN_ENTRY.findall(block)
    if not pairs:
        raise SystemExit("no labels found in DoseBasis.labels: the parser below has drifted from the file")
    return dict(pairs)


def data_bases():
    library = build.json.load(open(os.path.join(PROTOCOLS, "protocols.json"), encoding="utf-8"))
    bases = set()
    for protocol in library["protocols"]:
        for _, grade in dose.dose_entries(protocol.get("practice") or {}):
            if isinstance(grade, dict) and grade.get("basis"):
                bases.add(grade["basis"])
    return bases, library


def main():
    sheet = build.BASIS_LABELS
    app = kotlin_labels()
    problems = []

    # Denominators first: a map that is empty, or a data set with no graded number, passes
    # every comparison below without comparing anything.
    if len(sheet) < 2 or len(app) < 2:
        problems.append(f"a label map is too small to be a check: sheet {len(sheet)}, app {len(app)}")
    bases, library = data_bases()
    if not bases:
        problems.append("the data grades no number, so nothing can be checked against it")

    for key in sorted(set(sheet) - set(app)):
        problems.append(f"{key}: labelled on the sheet as {sheet[key]!r} and not labelled in the app")
    for key in sorted(set(app) - set(sheet)):
        problems.append(f"{key}: labelled in the app as {app[key]!r} and not labelled on the sheet")
    for key in sorted(set(sheet) & set(app)):
        if sheet[key] != app[key]:
            problems.append(
                f"{key}: the sheet says {sheet[key]!r} and the app says {app[key]!r}; one of the two "
                f"surfaces is telling a person something the other is not"
            )

    for basis in sorted(bases):
        if basis not in sheet:
            problems.append(f"{basis}: the data grades numbers with this basis and the sheet has no label for it")
        if basis not in app:
            problems.append(f"{basis}: the data grades numbers with this basis and the app has no label for it")

    for line in problems:
        print("FAIL:", line)
    if problems:
        print(f"\n{len(problems)} error(s)")
        return 1
    print(
        f"ok: {len(sheet)} labels on both surfaces, the same words for each, and every one of the "
        f"data's {len(bases)} bases ({', '.join(sorted(bases))}) has a label"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
