#!/usr/bin/env python3
"""The contraindication provenance rule, proved on inputs rather than on the data.

A row says where it comes from in exactly one place: a source_key, or
app_authored true with a reason. Both is refused, because a caution cannot be his
and ours at the same time, and neither is refused for the same reason.

The data that lands has the three fields; the .34 copy this lane has does not, so
a rule proved only by running the whole library would be proved against the wrong
file. These six rows are the rule's own cases, run through the shipped schema:

    python3 contraindication-rule.py

Exit code 1 if any row is accepted or refused wrongly.
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import paths  # noqa: E402  (beside this file; resolves the tree from here)
sys.path.insert(0, paths.ROOT)

import schema_check  # noqa: E402  (beside the validator, one directory up)

SCHEMA = paths.path("protocols.schema.json")

ROW = {"condition": "pregnancy", "action": "ask_a_clinician", "note": "Caffeine limits in pregnancy are a clinical question."}

CASES = [
    ("sourced", {**ROW, "source_key": "episode-caffeine-2022"}, True),
    ("ours, with a reason", {**ROW, "app_authored": True, "app_reason": "He does not cover pregnancy; we added the caution."}, True),
    ("sourced and ours", {**ROW, "source_key": "episode-caffeine-2022", "app_authored": True, "app_reason": "Sourced, and we extended it."}, False),
    ("neither sourced nor declared", dict(ROW), False),
    ("ours without a reason", {**ROW, "app_authored": True}, False),
    ("app_authored false and no source", {**ROW, "app_authored": False, "app_reason": "a reason that declares nothing"}, False),
]


def main():
    with open(SCHEMA, encoding="utf-8") as f:
        schema = json.load(f)
    item = schema["definitions"]["protocol"]["properties"]["contraindications"]["items"]
    bad = 0
    for name, row, should_pass in CASES:
        problems, errors = schema_check.check_strict(item, row, "contraindication")
        if problems:
            print(f"FAIL: the contraindication schema itself is at fault: {problems[0]}")
            return 1
        passed = not errors
        ok = passed == should_pass
        bad += 0 if ok else 1
        verdict = "accepted" if passed else "refused"
        print(f"{'ok  ' if ok else 'WRONG'} {name:32s} {verdict}" + ("" if ok else f"   {errors[:1]}"))
    print()
    if bad:
        print(f"{bad} of {len(CASES)} rows behaved wrongly")
        return 1
    print(f"ok: {len(CASES)} rows, the rule holds both ways")
    return 0


if __name__ == "__main__":
    sys.exit(main())
