#!/usr/bin/env python3
"""Prove schema_check.check refuses an undeclared key at every level walk_closed walks.

walk_closed was main's closed-object walker. It is replaced by schema_check.check,
which reads the same schema and enforces additionalProperties: false as one keyword
among the rest. Before a mechanism replaces another, the replacement has to catch
what the old one caught, at every level, on input rather than on argument.

The traversal below is main's walk_closed verbatim, with one line added: it records
every object node it reaches. The script then puts an undeclared key into each of
those objects, one at a time, and asks schema_check whether it refuses it by name.

    python3 levels.py
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402  (beside this file; resolves the tree from here)
sys.path.insert(0, paths.ROOT)

import schema_check  # noqa: E402  (beside the validator, one directory up)

SCHEMA = paths.path("protocols.schema.json")
LIB = paths.path("protocols.json")

# The file this proof is about, by content and not by path: main's validate.py at
# d51637d. It is a one-off proof that a deleted function was replaced by something
# stronger, so it takes the file as an argument rather than carrying a path from the
# machine it was written on.
MAIN_SHA = "e37bc637ba7afe82b183011357ae51779ddf583f36e0c2cda4973a964d52f63f"

PROBE = "__probe_undeclared__"


def main_file():
    """The path to main's validate.py, checked by sha so the proof is about that file."""
    import hashlib

    if len(sys.argv) < 2:
        print("usage: python3 levels.py PATH/TO/main-validate.py")
        print()
        print("This is a one-off proof, not part of the routine suite: it shows that")
        print("schema_check refuses an undeclared key at every closed level main's")
        print("walk_closed reached, which is why walk_closed is deleted. The numbers it")
        print("produced are recorded in DEAD-RULES.md. It needs main's file because the")
        print("whole point is to run that function rather than a copy of it.")
        return None
    path = sys.argv[1]
    with open(path, "rb") as f:
        digest = hashlib.sha256(f.read()).hexdigest()
    if digest != MAIN_SHA:
        print(f"this is not the file the proof is about: {path} has sha256 {digest},")
        print(f"expected {MAIN_SHA} (main's validate.py at d51637d)")
        return None
    return path


def load_main(path):
    """main's file, executed as a module so its walk_closed and resolve_ref can be used."""
    ns = {"__file__": path, "__name__": "main_validate"}
    with open(path, encoding="utf-8") as f:
        exec(compile(f.read(), path, "exec"), ns)
    return ns


def main():
    path = main_file()
    if path is None:
        return 2
    ns = load_main(path)
    resolve_ref = ns["resolve_ref"]
    walk_closed = ns["walk_closed"]

    schema = json.load(open(SCHEMA, encoding="utf-8"))
    lib = json.load(open(LIB, encoding="utf-8"))

    visited = []

    def walk(schema, node, data, where):
        """main's walk_closed, verbatim, plus a record of the node it reached."""
        node = resolve_ref(schema, node)
        if isinstance(data, dict) and isinstance(node, dict):
            props = node.get("properties") or {}
            visited.append((where, node, data))
            if node.get("additionalProperties") is False:
                for key in sorted(set(data) - set(props)):
                    ns["err"](f"{where}: unknown key {key!r}; this object is closed to {sorted(props)}")
            for key, value in data.items():
                if key in props:
                    walk(schema, props[key], value, f"{where}.{key}")
        elif isinstance(data, list) and isinstance(node, dict):
            items = node.get("items")
            if isinstance(items, dict):
                for index, item in enumerate(data):
                    walk(schema, items, item, f"{where}[{index}]")

    # 1. The traversal is main's: same errors, in the same order, on the same data.
    ns["errors"].clear()
    walk_closed(schema, schema, lib, "library")
    theirs = list(ns["errors"])
    ns["errors"].clear()
    walk(schema, schema, lib, "library")
    ours = list(ns["errors"])
    print(f"traversal equivalence: main walk_closed {len(theirs)} message(s), this traversal {len(ours)}")
    if theirs != ours:
        print("FAIL: the traversal is not main's; the level list below is not evidence")
        return 1
    # A clean data file produces no messages from either, which proves nothing. Probe
    # the root so both have something to say, and compare that too.
    lib[PROBE] = 1
    ns["errors"].clear()
    walk_closed(schema, schema, lib, "library")
    theirs_probe = list(ns["errors"])
    ns["errors"].clear()
    walk(schema, schema, lib, "library")
    ours_probe = list(ns["errors"])
    del lib[PROBE]
    print(f"with an undeclared root key: main {len(theirs_probe)} message(s), this traversal {len(ours_probe)}")
    if not theirs_probe or theirs_probe != ours_probe:
        print("FAIL: the traversal is not main's on a dirty file")
        return 1

    # Count the levels from one clean traversal, not from the three above.
    visited.clear()
    ns["errors"].clear()
    walk(schema, schema, lib, "library")
    ns["errors"].clear()

    print(f"closed levels reached by the walker: {sum(1 for w, n, d in visited if n.get('additionalProperties') is False)}")
    print(f"object nodes reached in all: {len(visited)}")

    # 2. Every closed level refuses an undeclared key, by name, through schema_check.
    caught, missed, by_ref = 0, [], 0
    for where, node, data in visited:
        if node.get("additionalProperties") is not False:
            continue
        if "$ref" in json.dumps(node)[:0]:  # placeholder, never true
            by_ref += 1
        had = PROBE in data
        data[PROBE] = 1
        problems = schema_check.check(schema, lib)
        data.pop(PROBE, None)
        if had:
            continue
        hit = [m for w, m in problems if PROBE in m and where.split("library", 1)[-1].lstrip(".") in w]
        if hit:
            caught += 1
        else:
            missed.append((where, sorted(node.get("properties") or {})))

    # 3. The levels the schema reaches only through a $ref, named explicitly.
    ref_levels = []
    for where, node, data in visited:
        if where.endswith("dose_basis") or ".dose_basis." in where or where.endswith("duration_by_condition") :
            ref_levels.append(where)

    # 4. A level behind a $ref, tested directly: dose_basis_entry is reached by $ref
    #    from practice.dose_basis.* and from duration_by_condition[].dose_basis.
    probe_lib = json.loads(json.dumps(lib))
    for p in probe_lib["protocols"]:
        basis = (p.get("practice") or {}).get("dose_basis") or {}
        for field, grade in basis.items():
            if isinstance(grade, dict):
                grade[PROBE] = 1
                break
        else:
            continue
        break
    has_dose_basis = any(
        isinstance(grade, dict)
        for p in probe_lib.get("protocols", [])
        for grade in ((p.get("practice") or {}).get("dose_basis") or {}).values()
    )
    not_applicable = []
    if not has_dose_basis:
        # The level is not reached by this data at all. Not reached is not missed: a
        # file with no dose grading cannot show whether the $ref level is refused, and
        # calling that a miss would be a red result for a non-defect.
        not_applicable.append("definitions.dose_basis_entry via $ref: this data carries no dose_basis")
        print("$ref level (definitions.dose_basis_entry via practice.dose_basis.*): not applicable")
        print("  this data carries no dose_basis, so the level is not reached")
    else:
        ref_problems = schema_check.check(schema, probe_lib)
        ref_hit = [m for w, m in ref_problems if PROBE in m and "dose_basis" in w]
        print(f"$ref level (definitions.dose_basis_entry via practice.dose_basis.*): {len(ref_hit)} message(s)")
        if ref_hit:
            print(f"  {ref_hit[0][:140]}")
        else:
            missed.append(("dose_basis_entry via $ref", ["basis", "note", "..."]))
            print("  MISSED")

    print(f"closed levels tested: {caught + len(missed)}")
    print(f"refused by schema_check by name: {caught}")
    print(f"missed: {len(missed)}")
    print(f"not applicable on this data: {len(not_applicable)}")
    for line in not_applicable:
        print(f"  - {line}")
    for where, props in missed:
        print(f"  MISSED {where}: schema_check said nothing about {PROBE} (properties: {props})")

    return 0 if not missed else 1


if __name__ == "__main__":
    sys.exit(main())
