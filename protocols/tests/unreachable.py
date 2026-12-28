#!/usr/bin/env python3
"""Which validator rules can never be reached, and which are merely redundant.

A rule the schema also enforces cannot fire while the schema layer is doing its job.
That is not the same as a rule that cannot fail: the rule still has work to do if the
schema is absent or narrowed, and several of these exist to stop a semantic rule
crashing on input the schema would have refused. So each case is run twice, once with
schema_check.py present and once without it, and the verdict is one of:

    reachable            fires with the schema layer on: not a candidate at all
    redundant in practice fires only with the schema layer off: the schema catches it
                          first, and the rule still guards the semantic pass
    unreachable in fact   does not fire in either configuration: the rule is dead

    python3 unreachable.py            # report

Exit codes: 0 every unreachable rule is named in protocols/DEAD-RULES.md, 1 one is not.
That is #161: the verdict lived in this script's stdout, which nothing reads, so a green
line in run_all.py could sit over fourteen dead rules. `rule-deletion-gate.py` already
settles the same question for deleted rules - a rule may be gone if DEAD-RULES.md names it
with a reason - and this follows that precedent rather than teaching run_all.py to parse
one check's wording.
"""
import copy
import json
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402  (beside this file; resolves the tree from here)

sys.path.insert(0, paths.ROOT)
import fixture  # noqa: E402  (the one derivation of the validator's module set)
import importlib  # noqa: E402

# The record-reading rule is the deletion gate's, not a second copy of it: one place decides
# what "recorded as dead" means, so a rule cannot be recorded one way for deletion and another
# way for unreachability.
deletion_gate = importlib.import_module("rule-deletion-gate")

VALIDATOR = paths.path("validate.py")
FILES = {
    "protocols": "protocols.json",
    "papers": "papers.lock.json",
    "idlock": "protocols.id-lock.json",
    "schema": "protocols.schema.json",
}


def protocol(lib, pid):
    return next(p for p in lib["protocols"] if p["id"] == pid)


# (name, the message fragment the rule prints, the mutation that should fire it)
def cases():
    out = []

    def add(name, fragment, mutate):
        out.append((name, fragment, mutate))

    add("paper entry is not an object", "expected an object",
        lambda f: protocol(f["protocols"], "light.morning")["evidence"].__setitem__(
            "papers", ["a string where an object belongs"]))
    add("requires_disclosure is not a list", "requires_disclosure must be a list of topics",
        lambda f: protocol(f["protocols"], "light.morning")["evidence"]["papers"][0].__setitem__(
            "requires_disclosure", "funding"))
    add("disclosures is not a list", "disclosures must be a list",
        lambda f: protocol(f["protocols"], "light.morning")["evidence"].__setitem__("disclosures", {"a": 1}))
    add("claim_tiers is not a list", "claim_tiers must be a list",
        lambda f: protocol(f["protocols"], "light.morning")["evidence"].__setitem__("claim_tiers", "x"))
    add("claim_tiers entry is not an object", "expected an object",
        lambda f: protocol(f["protocols"], "light.morning")["evidence"].__setitem__("claim_tiers", ["x"]))
    add("if_missed.message is not a string", "if_missed.message must be a string",
        lambda f: protocol(f["protocols"], "light.morning")["if_missed"].__setitem__("message", 5))
    add("paper disclosure topic is not a token", "disclosure topic",
        lambda f: protocol(f["protocols"], "light.morning")["evidence"]["papers"][0].__setitem__(
            "requires_disclosure", ["Not A Token"]))
    add("disclosure entry is not an object", "expected an object",
        lambda f: protocol(f["protocols"], "light.morning")["evidence"].__setitem__("disclosures", [5]))
    add("disclosure covers topic is not a token", "disclosure topic",
        lambda f: protocol(f["protocols"], "light.morning")["evidence"]["disclosures"][0].__setitem__(
            "covers", ["Not A Token"]))
    add("lock topic is not a token", "must be a lower-case token",
        lambda f: f["papers"]["papers"][0].__setitem__("requires", ["Not A Token"]))
    add("evidence.papers is not a list", "evidence.papers must be a list",
        lambda f: protocol(f["protocols"], "light.morning")["evidence"].__setitem__("papers", "x"))
    add("dose_basis field is not an object", "expected an object",
        lambda f: protocol(f["protocols"], "light.morning")["practice"]["dose_basis"].__setitem__(
            "duration_min", "x"))
    add("timestamps is not a list", "timestamps must be a list",
        lambda f: protocol(f["protocols"], "light.morning")["sources"][0].__setitem__(
            "timestamps", "12:00:00"))
    add("contraindication entry is not an object", "expected an object",
        lambda f: protocol(f["protocols"], "caffeine.cutoff").__setitem__("contraindications", ["x"]))
    return out


def run(files, with_checker):
    """Run the validator once, with the schema layer present or withheld.

    The module set comes from fixture.module_files rather than from a copy of validate.py
    alone. It used to be validate.py plus, conditionally, schema_check.py, and that left
    dose.py behind, which validate.py imports at module level: the validator died on import
    in both configurations, nothing fired, and every candidate read as unreachable in fact.
    The report was inverted and the harness printed ok. Only schema_check.py is withheld on
    purpose, because the second configuration is the one without the schema layer.
    """
    with tempfile.TemporaryDirectory() as tmp:
        for name in ["validate.py"] + fixture.module_files(VALIDATOR):
            if name == "schema_check.py" and not with_checker:
                continue
            shutil.copy(paths.path(name), os.path.join(tmp, name))
        for key, filename in FILES.items():
            with open(os.path.join(tmp, filename), "w", encoding="utf-8") as f:
                # Each file is written in the convention the validator checks it
                # against, or the fixture fails a rule the data never reached.
                json.dump(files[key], f, indent=1 if filename.endswith(".schema.json") else 2, ensure_ascii=False)
                f.write("\n")
        proc = subprocess.run([sys.executable, "validate.py"], cwd=tmp, capture_output=True, text=True)
        return proc.stdout + proc.stderr


def unnamed_unreachable(rows, dead_text):
    """The unreachable rules the dead-rules document does not account for.

    A case whose mutation could not be applied is a broken fixture, not a dead rule, and it
    is returned here too: it is a failure of this check either way, and the alternative is a
    row that reads as a dead rule nobody can find in the validator.
    """
    return [name for name, _detail in rows if not deletion_gate.recorded_as_dead(name, dead_text)]


def main():
    base = {}
    for key, filename in FILES.items():
        with open(paths.path(filename), encoding="utf-8") as f:
            base[key] = json.load(f)

    verdicts = {"reachable": [], "redundant in practice": [], "unreachable in fact": []}
    for name, fragment, mutate in cases():
        files = copy.deepcopy(base)
        try:
            mutate(files)
        except Exception as exc:
            verdicts["unreachable in fact"].append((name, f"the mutation cannot be applied: {exc}"))
            continue
        with_layer = [l[6:].strip() for l in run(files, True).splitlines() if l.startswith("FAIL:")]
        without = [l[6:].strip() for l in run(files, False).splitlines() if l.startswith("FAIL:")]
        fired_with = [l for l in with_layer if fragment in l]
        fired_without = [l for l in without if fragment in l]
        if fired_with:
            verdicts["reachable"].append((name, fired_with[0]))
        elif fired_without:
            first = with_layer[0] if with_layer else "(nothing else fired)"
            verdicts["redundant in practice"].append((name, f"schema fires first: {first[:70]}"))
        else:
            verdicts["unreachable in fact"].append((name, "neither run produced it"))

    for verdict in ("reachable", "redundant in practice", "unreachable in fact"):
        rows = verdicts[verdict]
        print(f"\n{verdict}: {len(rows)}")
        for name, detail in rows:
            print(f"  - {name}\n      {detail}")
    print()
    print(
        f"{len(verdicts['reachable'])} reachable, {len(verdicts['redundant in practice'])} redundant in practice, "
        f"{len(verdicts['unreachable in fact'])} unreachable in fact, of {sum(len(v) for v in verdicts.values())} candidates"
    )

    dead = ""
    dead_path = paths.path(os.path.join("tests", os.pardir, "DEAD-RULES.md"))
    if os.path.exists(dead_path):
        with open(dead_path, encoding="utf-8") as f:
            dead = f.read()
    unnamed = unnamed_unreachable(verdicts["unreachable in fact"], dead)
    if unnamed:
        print()
        print(f"{len(unnamed)} unreachable rule(s) that protocols/DEAD-RULES.md does not name:")
        for name in unnamed:
            print(f"  - {name}")
        print(
            "A rule may stop firing; what it may not do is disappear while the file still reads as "
            "protection. Restore the rule, or record it in DEAD-RULES.md as a table row whose first "
            "cell is the rule's whole message and whose second cell says why it is gone."
        )
        return 1
    if verdicts["unreachable in fact"]:
        print(f"all {len(verdicts['unreachable in fact'])} unreachable rule(s) are recorded in DEAD-RULES.md")
    return 0


if __name__ == "__main__":
    sys.exit(main())
