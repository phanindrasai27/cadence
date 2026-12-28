#!/usr/bin/env python3
"""Hand-written conformance cases for schema_check.py.

Every verdict here was worked out from the draft-07 specification and written
down next to the case, not produced by running the checker. A suite generated
from the checker agrees with the checker by construction and cannot catch the
one thing that matters: a checker that is confidently wrong.

    python3 schema_conformance.py

Each case is (name, schema, data, verdict) where verdict is "valid", "invalid"
or "schema". "schema" means the schema itself is broken and must be reported
before any data is judged. Exit code 1 on any disagreement.

The floor is the other half of that. #122 was closed as already fixed because
these cases now agree with the specification, and the close rests on the set, not
on any one case: a later edit that deletes a case it finds inconvenient leaves a
green run and less coverage than the close was about. So the count has a floor.
Raising it is free - add the case and raise the number - and lowering it is a
deliberate edit with a reason, which is the whole difference between a decision
and an erosion.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import paths  # noqa: E402  (beside this file; resolves the tree from here)
sys.path.insert(0, paths.ROOT)

import schema_check

VALID, INVALID, SCHEMA = "valid", "invalid", "schema"

# The number of cases the close of #122 rests on. A case may be replaced by a better
# one, and the floor is what makes that a swap rather than a deletion.
FLOOR = 43

CASES = [
    # types
    ("string accepts a string", {"type": "string"}, "a", VALID),
    ("string rejects a number", {"type": "string"}, 1, INVALID),
    ("integer accepts 1.0 (draft-07: 1.0 is an integer)", {"type": "integer"}, 1.0, VALID),
    ("integer rejects 1.5", {"type": "integer"}, 1.5, INVALID),
    ("integer rejects true", {"type": "integer"}, True, INVALID),
    ("boolean accepts true", {"type": "boolean"}, True, VALID),
    ("boolean rejects 1", {"type": "boolean"}, 1, INVALID),
    ("union accepts null", {"type": ["string", "null"]}, None, VALID),
    ("union rejects a number", {"type": ["string", "null"]}, 3, INVALID),
    # const and enum keep booleans and numbers apart
    ("const 1 rejects true", {"const": 1}, True, INVALID),
    ("const 1 accepts 1", {"const": 1}, 1, VALID),
    ("enum [0] rejects false", {"enum": [0]}, False, INVALID),
    ("enum [0, 1] accepts 0", {"enum": [0, 1]}, 0, VALID),
    # patterns
    ("anchored pattern rejects a trailing newline", {"pattern": "^a$"}, "a\n", INVALID),
    ("anchored pattern accepts a", {"pattern": "^a$"}, "a", VALID),
    ("unanchored pattern matches inside a string", {"pattern": "b"}, "abc", VALID),
    ("broken pattern is a schema error", {"pattern": "["}, "a", SCHEMA),
    # lengths and numbers
    ("minLength rejects a short string", {"minLength": 2}, "a", INVALID),
    ("maxLength rejects a long string", {"maxLength": 2}, "abc", INVALID),
    ("minimum rejects a smaller number", {"minimum": 1}, 0, INVALID),
    ("minimum accepts its bound", {"minimum": 1}, 1, VALID),
    # arrays
    ("maxItems rejects a longer array", {"maxItems": 1}, [1, 2], INVALID),
    ("uniqueItems rejects a repeat", {"uniqueItems": True}, [1, 1], INVALID),
    ("uniqueItems keeps 1 and true apart", {"uniqueItems": True}, [1, True], VALID),
    ("items schema applies to every item", {"items": {"type": "string"}}, [1], INVALID),
    ("tuple items leave later items free", {"items": [{"type": "string"}]}, ["a", 2], VALID),
    ("tuple items apply positionally", {"items": [{"type": "string"}]}, [2], INVALID),
    # objects
    ("patternProperties validates a matching key",
     {"patternProperties": {"^x": {"type": "integer"}}, "additionalProperties": False}, {"x1": 1}, VALID),
    ("patternProperties rejects a wrong type",
     {"patternProperties": {"^x": {"type": "integer"}}, "additionalProperties": False}, {"x1": "a"}, INVALID),
    ("patternProperties leaves a non-matching key to additionalProperties",
     {"patternProperties": {"^x": {"type": "integer"}}, "additionalProperties": False}, {"y": 1}, INVALID),
    ("closed object accepts a declared key",
     {"properties": {"a": {"type": "string"}}, "additionalProperties": False}, {"a": "x"}, VALID),
    ("closed object rejects an undeclared key",
     {"properties": {"a": {"type": "string"}}, "additionalProperties": False}, {"a": "x", "b": 1}, INVALID),
    ("required rejects a missing key", {"required": ["a"]}, {}, INVALID),
    # $ref
    ("local ref applies the definition",
     {"$ref": "#/definitions/x", "definitions": {"x": {"type": "string"}}}, 1, INVALID),
    ("local ref nested in properties applies",
     {"properties": {"a": {"$ref": "#/definitions/x"}}, "definitions": {"x": {"type": "string"}}}, {"a": 1}, INVALID),
    ("ref to nothing is a schema error, not a pass",
     {"$ref": "#/definitions/missing"}, 1, SCHEMA),
    ("ref to nothing nested in properties is a schema error",
     {"properties": {"a": {"$ref": "#/definitions/missing"}}}, {"a": 1}, SCHEMA),
    # combinators
    ("anyOf accepts a matching branch", {"anyOf": [{"type": "string"}, {"type": "integer"}]}, 1.0, VALID),
    ("anyOf rejects when no branch matches", {"anyOf": [{"type": "string"}, {"type": "integer"}]}, [], INVALID),
    ("allOf applies every branch", {"allOf": [{"type": "integer"}, {"minimum": 2}]}, 1, INVALID),
    ("if/then applies when the condition holds",
     {"if": {"type": "string"}, "then": {"minLength": 2}}, "a", INVALID),
    ("if/then is skipped when the condition fails",
     {"if": {"type": "string"}, "then": {"minLength": 2}}, 1, VALID),
    # fail closed on anything unimplemented
    # oneOf was the example here until this checker implemented it, which is the
    # point of the case: it names a keyword the checker does not implement, and the
    # list moves as keywords are added.
    ("an unimplemented keyword is a schema error", {"not": {"type": "string"}}, "a", SCHEMA),
]


def verdict(schema, data):
    problems = schema_check.schema_problems(schema)
    if problems:
        return SCHEMA, problems[0][1]
    errors = schema_check.check(schema, data)
    return (INVALID, errors[0][1]) if errors else (VALID, "")


def main():
    bad = 0
    for name, schema, data, expected in CASES:
        got, detail = verdict(schema, data)
        ok = got == expected
        bad += 0 if ok else 1
        print(f"{'ok  ' if ok else 'WRONG'} {name}: expected {expected}, got {got}" + (f" ({detail})" if not ok else ""))
    print()
    if bad:
        print(f"{bad} of {len(CASES)} cases disagree with the specification")
        return 1
    if len(CASES) < FLOOR:
        print(
            f"FAIL: {len(CASES)} cases, and the floor is {FLOOR}. A case may be replaced by a "
            "better one; deleting one lowers the coverage this suite is the record of. If a case "
            "is genuinely wrong, replace it and say so in the same commit."
        )
        return 1
    print(f"ok: {len(CASES)} hand-written cases agree with the specification (floor {FLOOR})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
