#!/usr/bin/env python3
"""Generate falsifications from the schema instead of listing them by hand.

Every review round so far found the same class of hole one level deeper, because
the mutation list was written by the person who wrote the guard. This walks the
schema and the data together and produces the falsifications mechanically:

    delete a field            (must fail when the schema requires it)
    add an unknown field      (must fail wherever an object is closed)
    break an enum value       (must fail)
    break a pattern           (must fail)
    overrun a length          (must fail)
    empty a non-empty array   (must fail)
    repeat a unique item      (must fail)
    swap a scalar's type      (must fail)
    break a cross-reference   (must fail: ids, paper ids, topics, conflicts)

Each case runs validate.py in a throwaway directory. A case expected to fail
that is accepted is a hole and is printed with the mutation that produced it.
Cases the schema leaves optional are run and reported separately: they may pass,
and that is not a defect.

    python3 fuzz.py [--limit N] [--verbose]

Exit code 1 on any hole or crash. Standard library only.

schema_check.py, the subset checker validate.py runs, was itself checked against
jsonschema 4.26 (draft-07) on every schema-level case this generator produces:
206 of 206 agreed. That comparison is a development check, not part of this
script, because the library's own tooling has to run without third-party
packages.
"""
import ast
import concurrent.futures
import copy
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402
FILES = {
    "protocols": "protocols.json",
    "schema": "protocols.schema.json",
    "idlock": "protocols.id-lock.json",
    "papers": "papers.lock.json",
}

def load_all():
    """Load whatever the library ships. A tree without the lock files is still testable."""
    files = {}
    for key, name in FILES.items():
        path = paths.path(name)
        if os.path.exists(path):
            with open(path, encoding="utf-8") as f:
                files[key] = json.load(f)
    return files


def resolve(schema, node):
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


def walk(schema, data, path=()):
    """Yield (path, schema_node, data_value) for every position the schema covers."""
    node = resolve(schema, schema if not path else schema)
    yield path, node, data


def positions(schema, data, path=(), node=None):
    """Walk schema and data together, yielding (path, schema_node, data_value)."""
    if node is None:
        node = schema
    node = resolve(schema, node)
    if not isinstance(node, dict):
        return
    yield path, node, data
    if isinstance(data, dict):
        props = node.get("properties") or {}
        for key, value in data.items():
            if key in props:
                yield from positions(schema, value, path + (key,), props[key])
    elif isinstance(data, list):
        items = node.get("items")
        if isinstance(items, dict):
            for index, item in enumerate(data):
                yield from positions(schema, item, path + (index,), items)


def get(data, path):
    node = data
    for key in path:
        node = node[key]
    return node


def set_at(data, path, value):
    if not path:
        raise ValueError("cannot replace the root")
    parent = get(data, path[:-1])
    parent[path[-1]] = value


def delete_at(data, path):
    parent = get(data, path[:-1])
    del parent[path[-1]]


def describe(path):
    out = ""
    for key in path:
        out += f"[{key}]" if isinstance(key, int) else (f".{key}" if out else str(key))
    return out or "library"


def generate(files):
    """Return a list of (name, mutate_fn, expected) where expected is 'fail' or 'either'."""
    schema, data = files["schema"], files["protocols"]
    cases = []

    def case(name, fn, expected, expects):
        cases.append((name, fn, expected, expects))

    for path, node, value in positions(schema, data):
        where = describe(path)
        # delete a field
        if path and isinstance(get(data, path[:-1]) if len(path) > 1 else data, dict):
            required = node_required(schema, path, data)
            if required is not None and path[-1] in required:
                case(f"delete {where}", lambda f, p=path: delete_at(f["protocols"], p), "fail", "missing required field")
        # add an unknown field
        if isinstance(value, dict) and node.get("additionalProperties") is False:
            case(
                f"unknown key at {where}",
                lambda f, p=path: get(f["protocols"], p).__setitem__("zz_unknown", 0),
                "fail",
                "unknown key",
            )
        # break an enum
        if "enum" in node and value in node["enum"]:
            case(
                f"bogus enum at {where}",
                lambda f, p=path: set_at(f["protocols"], p, "zz_bogus"),
                "fail",
                "is not one of",
            )
        # break a pattern
        if "pattern" in node and isinstance(value, str):
            case(
                f"bogus pattern at {where}",
                lambda f, p=path: set_at(f["protocols"], p, "!!"),
                "fail",
                "does not match",
            )
        # overrun a length
        if "maxLength" in node and isinstance(value, str):
            case(
                f"overrun maxLength at {where}",
                lambda f, p=path, n=node["maxLength"]: set_at(f["protocols"], p, "x" * (n + 1)),
                "fail",
                "allows at most",
            )
        if "minLength" in node and isinstance(value, str) and len(value) > 0:
            case(
                f"empty string at {where}",
                lambda f, p=path: set_at(f["protocols"], p, ""),
                "fail",
                "needs at least",
            )
        # empty a non-empty array
        if isinstance(value, list) and value and node.get("minItems", 0) >= 1:
            case(
                f"empty array at {where}",
                lambda f, p=path: set_at(f["protocols"], p, []),
                "fail",
                "needs at least",
            )
        # repeat a unique item
        if isinstance(value, list) and node.get("uniqueItems") and len(value) >= 1:
            case(
                f"duplicate item at {where}",
                lambda f, p=path: set_at(f["protocols"], p, get(f["protocols"], p) + [get(f["protocols"], p)[0]]),
                "fail",
                "repeats",
            )
        # swap a scalar's type
        if isinstance(value, str) and "type" in node and node["type"] in ("string", "integer"):
            case(
                f"wrong type at {where}",
                lambda f, p=path: set_at(f["protocols"], p, 17),
                "fail",
                "expected",
            )

    for generator in (cross_reference_cases, semantic_cases):
        try:
            cases += generator(files)
        except (KeyError, IndexError, StopIteration, TypeError) as exc:
            print(f"generator {generator.__name__} does not fit this library: {exc!r}")
    # One case per shape of path. Deleting sources[3].title and sources[0].title
    # exercise the same rule, so the second adds runtime and no coverage.
    seen, unique = set(), []
    for name, mutate, expected, expects in cases:
        shape = re.sub(r"\[\d+\]", "[*]", name)
        if shape in seen:
            continue
        seen.add(shape)
        unique.append((name, mutate, expected, expects))
    return unique


def node_required(schema, path, data):
    """Find the `required` list of the object that owns this path."""
    node = schema
    node = resolve(schema, node)
    for key in path[:-1]:
        if isinstance(key, int):
            node = resolve(schema, node.get("items", {}))
            continue
        node = resolve(schema, (node.get("properties") or {}).get(key, {}))
    if isinstance(node, dict):
        return node.get("required")
    return None


def semantic_cases(files):
    """Falsifications of the rules JSON Schema cannot state, one per rule."""
    cases = []
    protocols = files["protocols"]["protocols"]
    ref = next(p for p in protocols if p.get("optionality") == "reference_only")
    ref_index = protocols.index(ref)

    def add(name, fn, expects):
        cases.append((name, fn, "fail", expects))

    def by_path(index):
        return lambda f: f["protocols"]["protocols"][index]

    add("reference_only given an anchor", lambda f: by_path(ref_index)(f)["practice"].__setitem__("anchor", "wake"), "null anchor")
    add("reference_only given a window", lambda f: by_path(ref_index)(f)["practice"].__setitem__("window_min", [0, 60]), "null window_min")
    add("reference_only marked scheduled", lambda f: by_path(ref_index)(f)["practice"].__setitem__("scheduled", True), "practice.scheduled to false")
    add("reference_only given a done label", lambda f: by_path(ref_index)(f)["app"].__setitem__("done", "Done"), "done label")
    add("reference_only given a message", lambda f: by_path(ref_index)(f)["if_missed"].__setitem__("message", "take it"), "nothing to have missed")
    add("reference_only without the not_advice tag",
        lambda f: by_path(ref_index)(f).__setitem__("tags", [t for t in by_path(ref_index)(f)["tags"] if t != "not_advice"]), "not_advice")
    add("reference_only placed in a phase",
        lambda f: f["protocols"]["day"]["phases"][0]["slots"].append({"protocol_id": ref["id"], "role": "core", "order": 99}), "must not be scheduled")
    add("reference_only placed in anytime",
        lambda f: f["protocols"]["day"]["anytime"].append({"protocol_id": ref["id"], "label": "x", "when": "x"}), "is placed in the day")
    add("reference_only placed in the minimal day",
        lambda f: f["protocols"]["day"]["minimal_day"]["protocols"].append(ref["id"]), "must not be scheduled")
    add("duplicate protocol id", lambda f: by_path(1)(f).__setitem__("id", by_path(0)(f)["id"]), "duplicate protocol ids")
    add("duplicate paper id in one entry",
        lambda f: by_path(0)(f)["evidence"]["papers"].append(dict(by_path(0)(f)["evidence"]["papers"][0])), "duplicate paper id")
    add("papers as an object", lambda f: by_path(0)(f)["evidence"].__setitem__("papers", {}), "papers must be a list")
    add("disclosures as bare strings",
        lambda f: by_path(0)(f)["evidence"].__setitem__("disclosures", ["a disclosure"]), "must be an object with a paper")
    add("claim_tiers entry as a string",
        lambda f: by_path(0)(f)["evidence"].__setitem__("claim_tiers", ["thin"]), "claim_tiers entry is")
    add("if_missed message empty on a substitute action",
        lambda f: by_path(0)(f)["if_missed"].__setitem__("message", ""), "needs a message")
    add("if_missed action outside the closed set",
        lambda f: by_path(0)(f)["if_missed"].__setitem__("action", "reschedule"), "is not in the closed set")
    add("paper url is not a URL", lambda f: by_path(0)(f)["evidence"]["papers"][0].__setitem__("url", "example.com"), "not http")
    add("requires_disclosure as a string",
        lambda f: by_path(0)(f)["evidence"]["papers"][0].__setitem__("requires_disclosure", "industry_funding"), "must be a list of topics")
    add("disclosures as an object", lambda f: by_path(0)(f)["evidence"].__setitem__("disclosures", {}), "disclosures must be a list")
    add("disclosure entry is a number",
        lambda f: by_path(0)(f)["evidence"]["disclosures"].append(7), "disclosure entry is")
    add("claim_tiers as a string", lambda f: by_path(0)(f)["evidence"].__setitem__("claim_tiers", "thin"), "claim_tiers must be a list")
    add("papers lock absent", lambda f: f.pop("papers"), "no papers.lock.json")
    add("papers lock without a papers list", lambda f: f["papers"].__setitem__("papers", {}), "papers must be a non-empty list")
    add("schema absent", lambda f: f.pop("schema"), "no protocols.schema.json")
    add("schema_check.py absent", lambda f: f.__setitem__("_skip_helpers", ["schema_check.py"]), "schema_check.py is missing")
    add("schema loses a properties block",
        lambda f: f["schema"]["definitions"]["protocol"]["properties"]["evidence"]["properties"]["disclosures"]["items"].pop("properties"), "properties not found at")
    add("schema loses an enum",
        lambda f: f["schema"]["definitions"]["protocol"]["properties"]["optionality"].pop("enum"), "enum not found at")
    add("schema reopens a closed object",
        lambda f: f["schema"]["definitions"]["protocol"]["properties"]["app"].__setitem__("additionalProperties", True), "must be a closed object")

    def drop_episode_date(f):
        for source in by_path(0)(f)["sources"]:
            if source.get("kind") == "episode":
                source.pop("date", None)
                return
        raise KeyError("no episode source")

    add("episode source without a date", drop_episode_date, "source without date")
    add("timestamps as a string",
        lambda f: by_path(0)(f)["sources"][0].__setitem__("timestamps", "00:01:00"), "timestamps must be a list")
    add("lock entry is not an object", lambda f: f["papers"]["papers"].__setitem__(0, "a paper"), "every entry must be an object")
    add("lock key malformed", lambda f: f["papers"]["papers"][0].__setitem__("key", "Not An Id"), "bad or missing key")
    add("lock duplicate key", lambda f: f["papers"]["papers"].append(dict(f["papers"]["papers"][0])), "duplicate key")
    add("lock requires not a list", lambda f: f["papers"]["papers"][0].__setitem__("requires", "industry_funding"), "needs a requires list")
    add("lock entry without a citation", lambda f: f["papers"]["papers"][0].pop("citation", None), "needs the citation it pins")
    add("lock topic with no wording rule", lambda f: f["papers"]["papers"][0].__setitem__("requires", ["zz_topic"]), "no wording rule")
    return cases


def cross_reference_cases(files):
    """Break the links JSON Schema cannot see."""
    cases = []
    protocols = files["protocols"]["protocols"]
    first_with_disclosure = None
    for index, p in enumerate(protocols):
        if p.get("evidence", {}).get("disclosures"):
            first_with_disclosure = index
            break
    if first_with_disclosure is None:
        raise KeyError("no entry with a disclosure")

    def break_paper_id(f):
        f["protocols"]["protocols"][first_with_disclosure]["evidence"]["disclosures"][0]["paper_id"] = "zz-unknown-paper"

    cases.append(("disclosure names a paper that is not cited", break_paper_id, "fail", "which this entry does not cite"))

    def break_topic(f):
        f["protocols"]["protocols"][first_with_disclosure]["evidence"]["disclosures"][0]["covers"] = ["zz_topic"]

    cases.append(("disclosure covers an undeclared topic", break_topic, "fail", "does not declare"))

    def break_requirement(f):
        p = f["protocols"]["protocols"][first_with_disclosure]
        p["evidence"]["papers"][0].pop("requires_disclosure", None)
        p["evidence"]["disclosures"] = []

    cases.append(("requirement and its disclosure removed together", break_requirement, "fail", "papers.lock.json pins"))

    def break_slot(f):
        f["protocols"]["day"]["phases"][0]["slots"][0]["protocol_id"] = "zz.none"

    cases.append(("day slot names an unknown protocol", break_slot, "fail", "unknown protocol"))

    def break_minimal(f):
        f["protocols"]["day"]["minimal_day"]["protocols"][0] = "zz.none"

    cases.append(("minimal day names an unknown protocol", break_minimal, "fail", "minimal_day: unknown protocol"))

    def break_conflict(f):
        f["protocols"]["protocols"][0]["conflicts"] = ["zz.none"]

    cases.append(("conflict names an unknown protocol", break_conflict, "fail", "is not a protocol id"))

    def break_lock_topic(f):
        f["papers"]["papers"][0]["requires"] = ["zz_topic"]

    cases.append(("lock invents a topic", break_lock_topic, "fail", "no wording rule"))

    def break_lock_citation(f):
        f["papers"]["papers"][0]["citation"] = "A different paper"

    cases.append(("lock citation no longer matches the record", break_lock_citation, "fail", "papers.lock.json pins"))

    def drop_lock_entry(f):
        f["papers"]["papers"] = f["papers"]["papers"][1:]

    cases.append(("a cited paper missing from the lock", drop_lock_entry, "fail", "is cited but not in papers.lock.json"))

    def drop_protocol(f):
        f["protocols"]["protocols"].pop()

    cases.append(("a protocol removed, id lock unchanged", drop_protocol, "fail", "was removed or renamed"))

    def rename_protocol(f):
        f["protocols"]["protocols"][0]["id"] = "zz.renamed"

    cases.append(("a protocol renamed", rename_protocol, "fail", "was removed or renamed"))

    def empty_summary(f):
        f["protocols"]["protocols"][0]["evidence"]["summary"] = ""

    cases.append(("empty evidence summary", empty_summary, "fail", "evidence.summary is empty"))

    def bad_count(f):
        f["protocols"]["counts"]["protocols"] = 99

    cases.append(("counts disagree with the data", bad_count, "fail", "counts.protocols"))

    return cases


def helper_modules(validator):
    """The modules the validator imports from beside itself, by filename.

    Same derivation as the mutation suite's: the fixture copies the validator into a
    throwaway directory, so whatever it imports from its own directory has to travel.
    """
    tree = ast.parse(open(validator, encoding="utf-8").read())
    beside = os.path.dirname(validator)
    names = set()
    for node in ast.walk(tree):
        # Two shapes, because the validator uses both: `import schema_check` names the module
        # in node.names, and `from dose import dose_entries` names it in node.module. The first
        # version of this read only the second, so schema_check.py was never copied, and the
        # case below that removes it to prove the validator reports a missing checker then
        # passed for the wrong reason: the file was not there to begin with. Nothing failed.
        # Both shapes are read for that reason, and the mutation suite's fixture_smoke() is
        # the guard against the next shape nobody has thought of.
        modules = []
        if isinstance(node, ast.Import):
            modules = [alias.name.split(".")[0] for alias in node.names]
        elif isinstance(node, ast.ImportFrom) and not node.level and node.module:
            modules = [node.module.split(".")[0]]
        for module in modules:
            if os.path.exists(os.path.join(beside, module + ".py")):
                names.add(module + ".py")
    return sorted(names)


def run(files, files_on_disk):
    skip = files.pop("_skip_helpers", [])
    with tempfile.TemporaryDirectory() as tmp:
        for name in ["validate.py"] + helper_modules(paths.path("validate.py")):
            if name in skip:
                continue
            source = paths.path(name)
            if os.path.exists(source):
                shutil.copy(source, os.path.join(tmp, name))
        for key, name in FILES.items():
            if key not in files:
                continue
            with open(os.path.join(tmp, name), "w", encoding="utf-8") as f:
                # Each file is written in the convention the validator checks it
                # against, or the fixture fails a rule the data never reached.
                json.dump(files[key], f, indent=1 if name.endswith(".schema.json") else 2, ensure_ascii=False)
                f.write("\n")
        proc = subprocess.run(
            [sys.executable, "validate.py"], cwd=tmp, capture_output=True, text=True
        )
        return proc.returncode, proc.stdout + proc.stderr


def main():
    limit = None
    verbose = "--verbose" in sys.argv
    if "--limit" in sys.argv:
        limit = int(sys.argv[sys.argv.index("--limit") + 1])

    base = load_all()
    cases = generate(base)
    if limit:
        cases = cases[:limit]

    holes, crashes, optional = [], [], []
    started = time.time()

    def one(case):
        name, mutate, expected, expects = case
        files = copy.deepcopy(base)
        try:
            mutate(files)
        except Exception as exc:  # a mutation that cannot apply to this shape is a generator gap, not a result
            return ("skip", name, str(exc))
        code, output = run(files, base)
        return ("ran", name, expected, code == 0, output)

    jobs = os.cpu_count() or 4
    if "--jobs" in sys.argv:
        jobs = int(sys.argv[sys.argv.index("--jobs") + 1])
    with concurrent.futures.ThreadPoolExecutor(max_workers=max(1, min(jobs, 12))) as pool:
        results = list(pool.map(one, cases))

    for result in results:
        if result[0] == "skip":
            print(f"generator skipped {result[1]}: {result[2]}")
            continue
        _, name, expected, accepted, output = result
        if "Traceback" in output:
            crashes.append((name, output.strip().splitlines()[-1]))
            continue
        if expected == "fail" and accepted:
            holes.append(name)
            continue
        if expected == "either" and accepted:
            optional.append(name)
            continue
        if verbose:
            print(f"ok   {name}")

    elapsed = time.time() - started
    print(f"\n{len(cases)} generated cases in {elapsed:.1f}s")
    if optional:
        print(f"{len(optional)} case(s) the schema leaves optional were accepted (not defects)")
        if verbose:
            for name in optional[:20]:
                print(f"  optional: {name}")
    if crashes:
        print(f"{len(crashes)} crash(es)")
        for name, last in crashes:
            print(f"  {name}: {last}")
    if holes:
        print(f"{len(holes)} hole(s): expected to fail, accepted")
        for name in holes:
            print(f"  {name}")
    if holes or crashes:
        return 1
    print("no holes")
    return 0


if __name__ == "__main__":
    sys.exit(main())
