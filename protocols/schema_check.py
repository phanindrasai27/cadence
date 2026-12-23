#!/usr/bin/env python3
"""A small JSON Schema checker, standard library only.

The library ships with protocols.schema.json, and a schema that only the app
enforces is half a contract: validate.py would keep hand-coding `required` and
`maxLength` one at a time, and every constraint nobody hand-coded would pass.
This module checks the data against the schema itself, using the subset of
draft-07 the schema is written in:

    type, required, properties, additionalProperties, patternProperties, items
    (single and tuple form), enum, const, pattern, minLength, maxLength,
    minItems, maxItems, uniqueItems, minimum, maximum, anyOf, oneOf, allOf,
    if/then, $ref (local), format (ignored, as draft-07 leaves it)

Anything the schema does not use is ignored rather than half-implemented, so the
checker cannot quietly disagree with the schema about a keyword it does not know.
`validate.py` runs it first and then applies the rules JSON Schema cannot
express: locks, cross-references, tier ordering and disclosure wording.

It checks shape, not meaning: a document can satisfy every keyword here and
still say something false.
"""
import re

TYPES = {
    "object": dict,
    "array": list,
    "string": str,
    "integer": int,
    "number": (int, float),
    "boolean": bool,
    "null": type(None),
}

IGNORED = {"$schema", "$id", "title", "description", "definitions", "format"}

# Everything this checker understands. A keyword outside this set is a schema
# error rather than something to ignore: silently ignoring a constraint is how a
# schema and a checker drift apart without anyone noticing.
KNOWN = IGNORED | {
    "type", "required", "properties", "additionalProperties", "patternProperties",
    "items", "enum", "const", "pattern", "minLength", "maxLength", "minItems",
    "maxItems", "uniqueItems", "minimum", "maximum", "anyOf", "oneOf", "allOf",
    "if", "then", "else", "$ref",
}
SUBMAP = ("properties", "patternProperties", "definitions")
SUBLIST = ("anyOf", "oneOf", "allOf")
SUBSINGLE = ("items", "additionalProperties", "if", "then", "else")


def schema_problems(schema, path="schema", problems=None, root=None):
    """Problems with the schema document itself, reported before any data is judged.

    A broken pattern, a ref to nothing, or a keyword this checker does not
    implement all mean the same thing: the schema would appear to constrain the
    data and would not.
    """
    if problems is None:
        problems = []
    if root is None:
        root = schema
    if isinstance(schema, bool):
        return problems
    if not isinstance(schema, dict):
        problems.append((path, "a schema must be an object or a boolean"))
        return problems
    for key in schema:
        if key not in KNOWN:
            problems.append((path, f"keyword {key!r} is not implemented by this checker, so a document could break it silently"))
    if "$ref" in schema:
        ref = schema["$ref"]
        # resolve against the document root, not the node the ref sits in
        parts = ref[2:].split("/") if isinstance(ref, str) and ref.startswith("#/") else None
        if parts is None:
            problems.append((path, f"ref {ref!r} is not a local reference this checker can follow"))
        else:
            target = root
            for part in parts:
                target = target.get(part) if isinstance(target, dict) else None
            if target is None:
                problems.append((path, f"ref {ref!r} points at nothing"))
    if "pattern" in schema:
        try:
            re.compile(schema["pattern"])
        except re.error as exc:
            problems.append((path, f"pattern {schema['pattern']!r} does not compile: {exc}"))
    for key in SUBMAP:
        for name, subschema in (schema.get(key) or {}).items():
            schema_problems(subschema, f"{path}.{key}.{name}", problems, root)
    for key in SUBLIST:
        for index, subschema in enumerate(schema.get(key) or []):
            schema_problems(subschema, f"{path}.{key}[{index}]", problems, root)
    for key in SUBSINGLE:
        node = schema.get(key)
        if isinstance(node, dict):
            schema_problems(node, f"{path}.{key}", problems, root)
    items = schema.get("items")
    if isinstance(items, list):
        for index, subschema in enumerate(items):
            schema_problems(subschema, f"{path}.items[{index}]", problems, root)
    return problems



def resolve(schema, node):
    """Follow a local $ref."""
    for _ in range(5):
        if not (isinstance(node, dict) and isinstance(node.get("$ref"), str)):
            return node
        ref = node["$ref"]
        if not ref.startswith("#/"):
            return node
        target = schema
        for part in ref[2:].split("/"):
            target = target.get(part) if isinstance(target, dict) else None
        if target is None:
            return node
        node = target
    return node


def type_ok(value, expected):
    if expected == "integer":
        if isinstance(value, bool):
            return False
        if isinstance(value, int):
            return True
        return isinstance(value, float) and value.is_integer()
    if expected == "boolean":
        return isinstance(value, bool)
    if expected == "number":
        return isinstance(value, (int, float)) and not isinstance(value, bool)
    py = TYPES.get(expected)
    if py is None:
        return True
    if expected == "object":
        return isinstance(value, dict)
    if expected == "array":
        return isinstance(value, list)
    if expected == "string":
        return isinstance(value, str)
    if expected == "null":
        return value is None
    return isinstance(value, py)


def same(a, b):
    """JSON equality: true and 1 are different values, as they are in JSON."""
    if isinstance(a, bool) != isinstance(b, bool):
        return False
    return a == b


def json_key(value):
    """A hashable identity for a value that keeps booleans apart from numbers."""
    return (type(value).__name__, repr(value))


def ecma(pattern):
    """Compile a draft-07 pattern with ECMA-262 end anchoring.

    Python's `$` also matches before a trailing newline; ECMA-262's does not. A
    pattern that passes because of that difference is a constraint the schema
    states and the checker does not enforce.
    """
    if pattern.endswith("$") and not pattern.endswith("\\$"):
        pattern = pattern[:-1] + "\\Z"
    return re.compile(pattern)


def check_strict(schema, data, path="library"):
    """schema_problems first, then check: the entry point a caller should use.

    check() alone judges data against whatever keywords it implements, so a schema
    carrying one it does not would be silently weaker than it reads. This returns
    (problems, errors) with problems non-empty when the schema itself is at fault.
    """
    problems = schema_problems(schema)
    if problems:
        return problems, []
    return [], check(schema, data, path)


def check(schema, data, path="library", root=None, errors=None):
    """Return a list of (path, message) for every constraint the data breaks."""
    if root is None:
        root = schema
    if errors is None:
        errors = []
    node = resolve(root, schema)
    if node is True or node == {}:
        return errors
    if node is False:
        errors.append((path, "no value is allowed here"))
        return errors
    if not isinstance(node, dict):
        return errors

    if "type" in node:
        expected = node["type"]
        options = expected if isinstance(expected, list) else [expected]
        if not any(type_ok(data, option) for option in options):
            errors.append((path, f"expected {' or '.join(options)}, got {type(data).__name__}"))
            return errors

    if "const" in node and not same(data, node["const"]):
        errors.append((path, f"must be {node['const']!r}, got {data!r}"))

    if "enum" in node and not any(same(data, option) for option in node["enum"]):
        errors.append((path, f"{data!r} is not one of {node['enum']}"))

    if isinstance(data, (int, float)) and not isinstance(data, bool):
        if "minimum" in node and data < node["minimum"]:
            errors.append((path, f"{data!r} is below the minimum {node['minimum']!r}"))
        if "maximum" in node and data > node["maximum"]:
            errors.append((path, f"{data!r} is above the maximum {node['maximum']!r}"))

    for subschema in node.get("allOf", []) or []:
        check(subschema, data, path, root, errors)

    if "oneOf" in node:
        matches = sum(1 for sub in node["oneOf"] if not check(sub, data, path, root, []))
        if matches != 1:
            detail = f": {node['description']}" if node.get("description") else ""
            errors.append((path, f"matches {matches} of the allowed shapes, needs exactly one{detail}"))

    if "anyOf" in node:
        if not any(not check(sub, data, path, root, []) for sub in node["anyOf"]):
            # Carry the node's description into the message when it has one: "matches
            # none of the allowed shapes" tells a reader nothing about which rule
            # they broke, and the schema already says it in words.
            detail = f": {node['description']}" if node.get("description") else ""
            errors.append((path, f"matches none of the allowed shapes{detail}"))

    if "if" in node:
        if not check(node["if"], data, path, root, []):
            check(node.get("then", {}), data, path, root, errors)
        else:
            check(node.get("else", {}), data, path, root, errors)

    if isinstance(data, dict):
        props = node.get("properties") or {}
        patterns = node.get("patternProperties") or {}
        for key in node.get("required", []) or []:
            if key not in data:
                errors.append((path, f"missing required field {key!r}"))
        for key, value in data.items():
            matched = False
            for pattern, subschema in patterns.items():
                if re.search(pattern, key):
                    matched = True
                    check(subschema, value, f"{path}.{key}", root, errors)
            if key in props:
                check(props[key], value, f"{path}.{key}", root, errors)
                continue
            if matched:
                continue
            extra = node.get("additionalProperties", True)
            if extra is False:
                errors.append((path, f"unknown key {key!r}; allowed keys are {sorted(props)}"))
            elif isinstance(extra, dict):
                check(extra, value, f"{path}.{key}", root, errors)

    if isinstance(data, list):
        if "minItems" in node and len(data) < node["minItems"]:
            errors.append((path, f"needs at least {node['minItems']} item(s), has {len(data)}"))
        if "maxItems" in node and len(data) > node["maxItems"]:
            errors.append((path, f"allows at most {node['maxItems']} item(s), has {len(data)}"))
        if node.get("uniqueItems"):
            seen = set()
            for item in data:
                key = json_key(item)
                if key in seen:
                    errors.append((path, f"repeats {item!r}"))
                seen.add(key)
        items = node.get("items")
        if isinstance(items, dict):
            for index, item in enumerate(data):
                check(items, item, f"{path}[{index}]", root, errors)
        elif isinstance(items, list):
            # draft-07 tuple form: positional schemas, later items unconstrained
            for index, (subschema, item) in enumerate(zip(items, data)):
                check(subschema, item, f"{path}[{index}]", root, errors)

    if isinstance(data, str):
        if "minLength" in node and len(data) < node["minLength"]:
            errors.append((path, f"is {len(data)} characters, needs at least {node['minLength']}"))
        if "maxLength" in node and len(data) > node["maxLength"]:
            errors.append((path, f"is {len(data)} characters, allows at most {node['maxLength']}"))
        if "pattern" in node and not ecma(node["pattern"]).search(data):
            errors.append((path, f"{data!r} does not match {node['pattern']}"))

    return errors
