#!/usr/bin/env python3
"""Is every committed file byte-identical to what its own convention produces?

A file that differs from its canonical form only by serialization looks like a
legitimate state and nothing says otherwise. That is how a copy became a tree
overnight: a script loaded main at one revision and dumped it back without the
trailing newline, and the result was a plausible file whose sha matched no commit.

So each file is re-serialized from its parsed content under the convention recorded
here and compared byte for byte. Any difference is a finding, including whitespace and
the trailing newline, and the report names the file and the first byte that differs.

    python3 canonical.py [DIR]        # DIR defaults to the current directory, and must be the
                                      # directory that holds the four files: a named file that is
                                      # not there is a finding, not a file to skip
"""
import json
import os
import sys

# The convention each file is committed in. These are facts about the repository, not
# preferences: the schema is hand-maintained at one-space indent, everything else at two.
CONVENTIONS = {
    "protocols.json": (2, False),
    "papers.lock.json": (2, False),
    "protocols.id-lock.json": (2, False),
    "protocols.schema.json": (1, False),
    "grades.lock.json": (2, False),
}


def first_difference(left, right):
    limit = min(len(left), len(right))
    for index in range(limit):
        if left[index] != right[index]:
            return index
    return limit


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else os.getcwd()
    problems = 0
    checked = 0
    for name, (indent, ensure_ascii) in CONVENTIONS.items():
        path = os.path.join(root, name)
        if not os.path.exists(path):
            # A file the convention names and the directory does not hold is a finding, not a
            # reason to skip it. Skipping made this tool answer green when it had examined
            # nothing: run from the repository root it printed "absent" four times and then
            # "0 file(s) differ from their own convention", exit 0, which is exactly the
            # plausible green result it exists to catch.
            problems += 1
            print(f"MISSING {name}  (the convention names it and {root} does not hold it)")
            continue
        checked += 1
        raw = open(path, "rb").read()
        parsed = json.loads(raw.decode("utf-8"))
        canonical = (json.dumps(parsed, indent=indent, ensure_ascii=ensure_ascii) + "\n").encode("utf-8")
        if raw == canonical:
            print(f"ok      {name}  ({len(raw)} bytes, indent {indent}, trailing newline)")
            continue
        problems += 1
        at = first_difference(raw, canonical)
        print(f"DIFFERS {name}  first difference at byte {at} of {len(raw)} (canonical {len(canonical)})")
        print(f"        committed: {raw[max(0, at - 30):at + 40]!r}")
        print(f"        canonical: {canonical[max(0, at - 30):at + 40]!r}")
        if not raw.endswith(b"\n"):
            print("        the committed file has no trailing newline, which is what a script writes")
    print()
    print(f"{checked} of {len(CONVENTIONS)} named file(s) checked, {problems} finding(s)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
