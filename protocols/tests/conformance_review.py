"""The app review lane's 16-case suite, run with the schema-error branch its contract requires.

Cases and verdicts are theirs, decided from draft-07 before any checker ran. The only
change is the verdict function: their runner classified a schema error as "invalid",
which is why it reported 3 of 16 differences against a checker that agrees with all 16.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import paths  # noqa: E402  (beside this file; resolves the tree from here)
sys.path.insert(0, paths.ROOT)

import schema_check as sc
CASES = [
 ("broken $ref", {"$ref": "#/definitions/does-not-exist"}, {"a": 1}, "schema error", "a $ref that resolves to nothing is a broken schema, not a free pass"),
 ("$ref missing one level down", {"properties": {"x": {"$ref": "#/definitions/nope"}}}, {"x": 1}, "schema error", "same, nested"),
 ("const 1 against true", {"const": 1}, True, "invalid", "JSON Schema distinguishes true from 1"),
 ("enum [0] against false", {"enum": [0]}, False, "invalid", "same conflation via enum"),
 ("integer against 1.0", {"type": "integer"}, 1.0, "valid", "draft-07: 1.0 is an integer"),
 ("pattern ^a$ against a-newline", {"type": "string", "pattern": "^a$"}, "a\n", "invalid", "ECMA $ does not match before a trailing newline"),
 ("pattern with a bad regex", {"type": "string", "pattern": "([a-z"}, "x", "schema error", "an unparsable pattern is a broken schema, not a crash"),
 ("tuple items", {"type": "array", "items": [{"type": "string"}, {"type": "integer"}]}, [1, "x"], "invalid", "draft-07 tuple form"),
 ("patternProperties", {"type": "object", "patternProperties": {"^a": {"type": "string"}}, "additionalProperties": False}, {"abc": 1}, "invalid", "patternProperties applies to abc"),
 ("anyOf two branches match", {"anyOf": [{"type": "string"}, {"minLength": 0}]}, "x", "valid", "anyOf needs one or more"),
 ("if no antecedent, then applies", {"if": {"properties": {"k": {"const": "a"}}}, "then": {"required": ["s"]}}, {}, "invalid", "properties passes vacuously so then applies"),
 ("then without if", {"then": {"required": ["s"]}}, {}, "valid", "then with no if has no effect"),
 ("uniqueItems with objects", {"type": "array", "uniqueItems": True}, [{"a": 1}, {"a": 1}], "invalid", "duplicate objects"),
 ("additionalProperties false", {"type": "object", "properties": {"a": {}}, "additionalProperties": False}, {"b": 1}, "invalid", "b is not allowed"),
 ("type list with null", {"type": ["string", "null"]}, None, "valid", "null is allowed"),
 ("nested anyOf inside allOf", {"allOf": [{"anyOf": [{"type": "string"}, {"type": "integer"}]}, {"minLength": 2}]}, "ab", "valid", "both branches hold"),
]
def verdict(schema, inst):
    """Three values, as the suite's own contract says: a broken schema is judged first."""
    try:
        problems = sc.schema_problems(schema)
        if problems:
            return "schema error", problems[:1]
        errs = sc.check(schema, inst, root=schema)
        return ("valid" if not errs else "invalid"), errs[:1]
    except Exception as e:
        return "crash: " + type(e).__name__, str(e)[:70]
bad=0
for name, schema, inst, correct, why in CASES:
    got, detail = verdict(schema, inst)
    if got != correct: bad += 1
    mark = "OK  " if got == correct else "MISS"
    print(f"{mark} {name:42s} correct={correct:12s} got={got}")
    if got != correct:
        print(f"      {why}")
        if detail: print(f"      checker: {detail}")
print(f"\n{bad} of {len(CASES)} differ")
raise SystemExit(1 if bad else 0)
