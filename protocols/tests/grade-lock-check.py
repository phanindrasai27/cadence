#!/usr/bin/env python3
"""Do the grades in the data match the grades this library is meant to carry?

The window invariant in validate.py ("a window is either a declared dose with a
grade, or a construction with a note") is satisfied by deleting a grade and writing
a note, so it cannot see a grade the generator dropped. This compares the data
against grades.lock.json instead, in both directions: a locked grade the data lacks
fails, and a grade the lock has never heard of fails too, because a grade that
appears without a line in the lock has not been argued for.

The lock is the record. Changing it is a deliberate line in the same commit.

    python3 grade-lock-check.py grades.lock.json protocols.json
    python3 grade-lock-check.py          # the two files in protocols/, the way run_all.py calls it
"""
import hashlib
import json
import os
import sys

# The graded numbers come from the one enumeration in dose.py, the same one validate.py and
# build.py use. A second copy here is how the lock and the summary come to disagree about
# which numbers a library has, and condition rows are exactly where a copy drifts: they are
# graded in the data and were invisible to this check until #193's walk row exposed it.
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import dose  # noqa: E402


def main(lock_path, data_path):
    lock = json.load(open(lock_path, encoding="utf-8"))
    data = json.load(open(data_path, encoding="utf-8"))
    grades = lock.get("grades") or {}
    pending = lock.get("pending") or {}
    not_in_tree = lock.get("not_in_tree") or {}
    ids = {p["id"] for p in data["protocols"]}
    problems = []

    # Denominators before any loop. A lock that locks nothing, or one that shares no
    # entry with the data, passes every check below without checking anything.
    if not grades:
        problems.append("lock has no grades; it would pass on any data")
    if not ids & set(grades):
        problems.append("the lock and the data share no protocol id")
    for pid in not_in_tree:
        if pid in ids:
            problems.append(
                f"{pid}: the lock says this entry is not in the tree, and it is; "
                f"remove the not_in_tree entry in the same commit"
            )

    for protocol in data["protocols"]:
        pid = protocol["id"]
        graded = {
            field: grade
            for field, grade in dose.dose_entries(protocol.get("practice") or {})
            if isinstance(grade, dict)
        }
        for field, basis in (grades.get(pid) or {}).items():
            if field not in graded:
                problems.append(
                    f"{pid}.{field}: no grade, but the lock says {basis}. A number does not "
                    f"stop being his because the entry was rewritten: restore the grade, or "
                    f"move the lock entry to pending with the reason it is not here yet."
                )
            elif graded[field].get("basis") != basis:
                problems.append(
                    f"{pid}.{field}: graded {graded[field].get('basis')!r}, lock says {basis!r}"
                )
        for field, entry in (pending.get(pid) or {}).items():
            if field in graded:
                problems.append(
                    f"{pid}.{field}: the lock calls this pending ({entry.get('why')}), and the "
                    f"data grades it as {graded[field].get('basis')!r}; move it into grades in "
                    f"the same commit"
                )
        for field in graded:
            if field not in (grades.get(pid) or {}) and field not in (pending.get(pid) or {}):
                problems.append(
                    f"{pid}.{field}: graded, but the lock has never heard of it; add it deliberately"
                )

    # The provenance block is checked, not trusted (#213). Every field of it is recomputed:
    # a digest over the pinned grades, so a grade edited in this file without the generator
    # running fails here; and a path that has to name a file inside the repo, so a lock that
    # points at a file on somebody's disk cannot pass as if it had been derived.
    provenance = (lock.get("generated_from") or {}).get("tree") or {}
    recorded = provenance.get("grades_sha256")
    if not recorded:
        problems.append(
            "generated_from.tree.grades_sha256: the lock has no provenance digest, so nothing "
            "can tell whether its grades were generated or edited by hand; regenerate it"
        )
    else:
        canonical = json.dumps(grades, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
        recomputed = hashlib.sha256(canonical.encode("utf-8")).hexdigest()
        if recomputed != recorded:
            problems.append(
                f"generated_from.tree.grades_sha256: the grades hash to {recomputed[:12]} and the "
                f"provenance says {recorded[:12]}; the lock was edited without being regenerated"
            )
    path = provenance.get("path")
    if not path:
        problems.append("generated_from.tree.path: the lock does not say which tree it came from")
    elif os.path.isabs(path) or not os.path.exists(
        os.path.join(
            os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))), path
        )
    ):
        problems.append(
            f"generated_from.tree.path: {path!r} is not a repo-relative path that exists; a lock "
            f"whose provenance cannot be found is a snapshot of nothing"
        )

    for line in problems:
        print("FAIL:", line)
    if problems:
        print(f"\n{len(problems)} error(s)")
        return 1
    locked = sum(len(v) for v in grades.values())
    print(f"ok: {len(ids)} entries, {locked} locked grades, "
          f"{sum(len(v) for v in pending.values())} pending")
    return 0


def default_paths():
    """The two files beside this script's parent, so the runner can call it with no argument."""
    here = os.path.dirname(os.path.abspath(__file__))
    protocols = os.path.dirname(here)
    return os.path.join(protocols, "grades.lock.json"), os.path.join(protocols, "protocols.json")


if __name__ == "__main__":
    if len(sys.argv) > 1:
        sys.exit(main(sys.argv[1], sys.argv[2]))
    lock, data = default_paths()
    sys.exit(main(lock, data))
