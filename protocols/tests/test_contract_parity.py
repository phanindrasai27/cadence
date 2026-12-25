"""The three places that have to agree about what a practice may contain.

The protocol contract is read by three parsers: protocols.schema.json says which keys exist,
validate.py says which are required and checks their values, and core/Protocol.kt decides what
the app understands. Each keeps its own list, and until now nothing compared them, so a key
added to one and forgotten in another failed in whichever language was forgotten, at a moment
nobody chose.

The same question applies to dose_basis: validate.py's DOSE_FIELDS says which fields may carry a
grade and Protocol.kt's DOSE_BASIS_KEYS says which the app will read. Those two drifting apart is
worse than the practice keys drifting, because the data that carries the extra key still validates
and the app then refuses to load the library it was shipped.

The lists are not the same list, which the first version of this test discovered: validate.py's
PRACTICE_KEYS is what every entry must carry, while the schema and Protocol.kt list what an
entry may carry. So the invariant is:

  * the app accepts exactly the keys the schema declares (no key it drops silently, none it
    accepts that the data cannot legally hold), and
  * every key the validator requires is one the schema declares.

Both are checked here, so the drift is impossible rather than unlikely.
"""
import ast
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
PROTOCOLS = os.path.dirname(HERE)
VALIDATE = os.path.join(PROTOCOLS, "validate.py")
SCHEMA = os.path.join(PROTOCOLS, "protocols.schema.json")
PROTOCOL_KT = os.path.join(PROTOCOLS, "..", "core", "src", "main", "kotlin", "dev", "cadence",
                           "core", "Protocol.kt")


def python_required_keys():
    tree = ast.parse(open(VALIDATE, encoding="utf-8").read())
    for node in tree.body:
        if isinstance(node, ast.Assign) and any(
            isinstance(t, ast.Name) and t.id == "PRACTICE_KEYS" for t in node.targets
        ):
            return set(ast.literal_eval(node.value))
    raise AssertionError("PRACTICE_KEYS not found in validate.py")


def schema_practice_keys():
    schema = json.load(open(SCHEMA, encoding="utf-8"))

    def find(node):
        if isinstance(node, dict):
            props = node.get("properties") or {}
            if "duration_min" in props:
                return set(props)
            for value in node.values():
                found = find(value)
                if found is not None:
                    return found
        elif isinstance(node, list):
            for value in node:
                found = find(value)
                if found is not None:
                    return found
        return None

    found = find(schema)
    if found is None:
        raise AssertionError("practice object not found in the schema")
    return found


def python_dose_fields():
    tree = ast.parse(open(VALIDATE, encoding="utf-8").read())
    for node in tree.body:
        if isinstance(node, ast.Assign) and any(
            isinstance(t, ast.Name) and t.id == "DOSE_FIELDS" for t in node.targets
        ):
            return set(ast.literal_eval(node.value))
    raise AssertionError("DOSE_FIELDS not found in validate.py")


def kotlin_dose_keys():
    text = open(PROTOCOL_KT, encoding="utf-8").read()
    m = re.search(r"(?:private|internal) val DOSE_BASIS_KEYS = setOf\((.*?)\)\s*\n", text, re.S)
    if not m:
        raise AssertionError("DOSE_BASIS_KEYS not found in Protocol.kt")
    return set(re.findall(r'"([^"]+)"', m.group(1)))


def kotlin_accepted_keys():
    text = open(PROTOCOL_KT, encoding="utf-8").read()
    m = re.search(r"(?:private|internal) val PRACTICE_KEYS = setOf\((.*?)\)\s*\n", text, re.S)
    if not m:
        raise AssertionError("PRACTICE_KEYS not found in Protocol.kt")
    return set(re.findall(r'"([^"]+)"', m.group(1)))


def main():
    required = python_required_keys()
    schema = schema_practice_keys()
    kotlin = kotlin_accepted_keys()

    assert kotlin == schema, (
        "Protocol.kt and the schema disagree about what a practice may contain: "
        f"only in Protocol.kt {sorted(kotlin - schema)}, only in the schema {sorted(schema - kotlin)}"
    )
    assert required <= schema, (
        "validate.py requires a key the schema does not declare: "
        f"{sorted(required - schema)}"
    )
    dose_py = python_dose_fields()
    dose_kt = kotlin_dose_keys()
    assert dose_py == dose_kt, (
        "validate.py and Protocol.kt disagree about which dose_basis keys exist: "
        f"only in validate.py {sorted(dose_py - dose_kt)}, only in Protocol.kt {sorted(dose_kt - dose_py)}. "
        "A key the validator allows and the app refuses is a library that validates and will not load."
    )
    print(
        f"ok: {len(schema)} practice keys declared, {len(required)} required, "
        "the app accepts exactly the declared set, "
        f"and the validator and the app accept the same {len(dose_py)} dose_basis keys"
    )


if __name__ == "__main__":
    main()
