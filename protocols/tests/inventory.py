#!/usr/bin/env python3
"""The rule inventory: every rule each validate.py declares, and the case that proves it.

A rule is a place the validator reports: one err() or warn() call site. Its id is a
slug of the literal text it prints, with the interpolated parts removed, so the same
rule in two files gets the same id and a rule that only one file has stands out.

The merged column carries the mutation case whose expected message matches that rule,
and the message the validator actually printed when the case ran. A rule with no case
is printed as unproven rather than left out: a tail that is named is reviewable, a
table that is clean because the hard rows were dropped is not.

    python3 inventory.py            # summary
    python3 inventory.py --table    # the markdown table
"""
import ast
import difflib
import importlib.util
import io
import json
import os
import re
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402
# main's validate.py at d51637d, by content rather than by path: the inventory is
# about a specific file, so it takes that file as an argument and refuses another.
MAIN_SHA = "e37bc637ba7afe82b183011357ae51779ddf583f36e0c2cda4973a964d52f63f"
MERGED = paths.path("validate.py")
CHECKER = paths.path("schema_check.py")


def slug(text):
    text = text.lower()
    text = re.sub(r"\{\}", " ", text)
    text = re.sub(r"[^a-z0-9]+", "-", text).strip("-")
    return text[:70]


def literal(node):
    """The printable text of a report call, with interpolations blanked."""
    if isinstance(node, ast.JoinedStr):
        parts = []
        for value in node.values:
            if isinstance(value, ast.Constant) and isinstance(value.value, str):
                parts.append(value.value)
            else:
                parts.append("{}")
        return "".join(parts)
    if isinstance(node, ast.Constant) and isinstance(node.value, str):
        return node.value
    if isinstance(node, ast.BinOp):
        parts = []
        for part in ast.walk(node):
            if isinstance(part, ast.Constant) and isinstance(part.value, str):
                parts.append(part.value)
            elif isinstance(part, ast.JoinedStr):
                parts.append(literal(part))
        return "".join(parts)
    return ""


def rules(path):
    """Every place this file reports: err()/warn() in validate.py, and the tuple
    appends the checker uses to hand messages back."""
    tree = ast.parse(open(path, encoding="utf-8").read())
    found = []
    for node in ast.walk(tree):
        if not isinstance(node, ast.Call):
            continue
        name = node.func.id if isinstance(node.func, ast.Name) else getattr(node.func, "attr", "")
        text = ""
        if name in {"err", "warn"}:
            text = literal(node.args[0]) if node.args else ""
        elif name == "append" and len(node.args) == 1 and isinstance(node.args[0], ast.Tuple):
            elts = node.args[0].elts
            text = literal(elts[1]) if len(elts) == 2 else ""
        if not text:
            continue
        found.append({"kind": name, "text": text, "id": slug(text), "line": node.lineno})
    return found


def load_cases():
    spec = importlib.util.spec_from_file_location("mut", os.path.join(HERE, "mutations.py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def case_messages(mod):
    """The full message each case's refusal came from, untruncated.

    The suite prints its message column cut to 58 characters, which is enough for a
    reader and not enough to match a rule. Running each case through the suite's own
    runner gives the whole line.
    """
    import copy

    base = {}
    for key, filename in mod.FILES.items():
        with open(paths.path(filename), encoding="utf-8") as f:
            base[key] = json.load(f)
    out = {}
    for name, mutate, expected in mod.CASES:
        cid = name.split(" ", 1)[0]
        files = copy.deepcopy(base)
        try:
            if callable(expected):
                expected = expected(files)
            mutate(files)
        except Exception:
            continue
        if expected is None:
            out[cid] = ""
            continue
        _code, output = mod.run(files)
        fired = [line[6:].strip() for line in output.splitlines() if line.startswith("FAIL:")]
        out[cid] = next((f for f in fired if expected in f), fired[0] if fired else "")
    return out



# Every rule main's file has that the merged file does not, with what happened to it.
# The prose groups in DEAD-RULES say why; these rows say which rule went where, because
# a list of ten rules with a paragraph under it is not an account of ten rules.
MAIN_ONLY = [
    (
        "paper-has-no-id-so-no-disclosure-can-name-it",
        "renamed",
        "paper-has-no-key-so-no-disclosure-can-name-it",
        "papers carry `key` in the schema and the data; main read `id`",
    ),
    (
        "paper-id-must-be-lower-case-letters-digits-and-hyphens",
        "renamed",
        "paper-key-must-be-lower-case-letters-digits-and-hyphens",
        "same pattern, same rule, the field's own name",
    ),
    (
        "duplicate-paper-id",
        "renamed",
        "duplicate-paper-key",
        "same check on the same list",
    ),
    (
        "disclosure-has-no-paper-id",
        "renamed",
        "disclosure-has-no-key",
        "a disclosure names the paper's `key`",
    ),
    (
        "disclosure-is-a-bare-string-it-must-be-an-object-with-a-paper-id-or-no",
        "renamed",
        "disclosure-is-a-bare-string-it-must-be-an-object-with-a-key-or-nothing",
        "same rule, same message shape",
    ),
    (
        "if-missed-action-is-not-in-the-closed-set",
        "replaced",
        "if-missed-action-names-a-scheduling-verb-if-missed-may-offer-a-substit",
        "the schema carries no enum for if_missed.action, and main's enum rejected two "
        "actions the library's data uses; the narrower rule cannot rot",
    ),
    (
        "if-missed-action-schedules-a-protocol-if-missed-may-only-offer-a-subst",
        "kept, reworded",
        "if-missed-action-names-a-scheduling-verb-if-missed-may-offer-a-substit",
        "same rule, said in terms of what it refuses rather than the closed set it came from",
    ),
    (
        "unknown-key-this-object-is-closed-to",
        "replaced",
        "schema_check.py: unknown key <k>; allowed keys are [...]",
        "walk_closed is deleted; schema_check refuses an undeclared key at 281 of 281 "
        "closed levels main's walker reached, plus the level behind a $ref (levels.py)",
    ),
    (
        "validator-config-allowed-if-missed-keys-include-scheduling-fields",
        "dropped by ruling",
        "DEAD-RULES.md section 7",
        "a startup assertion about two constants; the constants are still applied to the "
        "data, so the data outcome is unchanged",
    ),
    (
        "validator-config-if-missed-actions-also-listed-as-scheduling",
        "dropped by ruling",
        "DEAD-RULES.md section 7",
        "same shape as the one above",
    ),
]


def main_file():
    import hashlib

    if len(sys.argv) < 2:
        print("usage: python3 inventory.py PATH/TO/main-validate.py")
        print()
        print("The inventory compares the merged validator against main's at d51637d.")
        print("It takes that file as an argument and checks its sha256, so it cannot")
        print("quietly measure a different file on a different machine.")
        return None
    path = sys.argv[1]
    with open(path, "rb") as f:
        digest = hashlib.sha256(f.read()).hexdigest()
    if digest != MAIN_SHA:
        print(f"this is not the file the inventory is about: {path} has sha256 {digest},")
        print(f"expected {MAIN_SHA} (main's validate.py at d51637d)")
        return None
    return path


def main():
    main_path = main_file()
    if main_path is None:
        return 2
    main_rules = rules(main_path)
    merged_rules = rules(MERGED)
    # The branch has two files that report: validate.py and the checker it imports.
    # A case that fires a checker message is not evidence about a validate.py rule, so
    # the pool is both files and every row says which file the rule lives in.
    checker_rules = rules(CHECKER) if os.path.exists(CHECKER) else []
    pool = {r["id"]: dict(r, file="validate.py") for r in merged_rules}
    for r in checker_rules:
        pool.setdefault(r["id"], dict(r, file="schema_check.py"))
    mod = load_cases()
    cases = mod.CASES

    main_ids = {r["id"]: r for r in main_rules}
    merged_ids = {r["id"]: r for r in merged_rules}

    # The message a case actually printed is better evidence than the fragment it
    # expected: it is what the validator said, and it cannot be stale wording. Run the
    # suite once and read it back.
    printed = case_messages(mod)

    # A case's expectation is a literal message fragment. Match it to the rule whose
    # literal text contains it, and fall back to a similarity score for wording that
    # changed in the port.
    by_case = {}
    for case in cases:
        name, fn, expected = case[0], case[1], case[2]
        cid = name.split(" ", 1)[0]
        if not isinstance(expected, str):
            by_case[cid] = (name, None, None)
            continue
        best, score = None, 0.0
        said = (printed.get(cid) or expected).lower()
        for rid, rule in pool.items():
            # The template carries placeholders; the printed message carries values. The
            # rule is identified by its longest literal run appearing in what was said.
            segments = [seg.strip().lower() for seg in rule["text"].split("{}")]
            segments = [seg for seg in segments if len(seg) >= 10]
            # The suite prints its messages in a column, so what was said is often a
            # prefix of the rule's text rather than the whole of it.
            if any(said in seg or seg in said or seg.startswith(said[:40]) for seg in segments):
                best, score = rid, 1.0
                break
            if segments:
                ratio = max(
                    difflib.SequenceMatcher(None, said, seg).ratio() for seg in segments
                )
                if ratio > score:
                    best, score = rid, ratio
        by_case[cid] = (name, best if score >= 0.6 else None, score)

    proven = {}
    for cid, (name, rid, score) in by_case.items():
        if rid:
            proven.setdefault(rid, []).append(cid)

    kept = sorted(set(main_ids) & set(merged_ids))
    main_only = sorted(set(main_ids) - set(merged_ids))
    merged_only = sorted(set(merged_ids) - set(main_ids))

    print(f"main at d51637d: {len(main_rules)} report sites, {len(main_ids)} distinct rules")
    print(f"merged file:     {len(merged_rules)} report sites, {len(merged_ids)} distinct rules")
    print(f"in both: {len(kept)}   main only: {len(main_only)}   merged only: {len(merged_only)}")
    print(f"cases: {len(cases)}   cases matched to a rule: {sum(1 for c in by_case.values() if c[1])}")
    print(f"schema_check.py: {len(checker_rules)} rules")
    print(f"merged rules with a case: {len(proven)}   without: {len(merged_ids) - len([r for r in proven if r in merged_ids])}")
    print()
    print("main-only rules, each with what happened to it:")
    explained = {row[0] for row in MAIN_ONLY}
    unexplained = []
    for rid in main_only:
        row = next((r for r in MAIN_ONLY if r[0] == rid), None)
        if row is None:
            print(f"  - {rid}  ::  UNEXPLAINED, and a rule with no account is a finding")
            unexplained.append(rid)
            continue
        print(f"  - {rid}")
        print(f"      {row[1]} -> {row[2]}")
    missing = sorted(explained - set(main_only))
    # Printed whether or not it is zero: a line that only appears when something is
    # wrong makes a clean run look like a run that forgot to say.
    print(f"  (the table names {len(missing)} rule(s) main no longer has: {missing})")
    if unexplained:
        print(f"  UNEXPLAINED: {len(unexplained)} rule(s) in main have no account in the table")
    print()
    print("unproven merged rules (no case fires them):")
    for rid in sorted(merged_ids):
        if rid not in proven:
            print(f"  - {rid}  ::  {merged_ids[rid]['text'][:100]}")

    # coverage.py is the stricter standard: a rule counts only when a case that NAMES
    # it fires it. Its credit is the column the table reports, keyed by line number,
    # so the two files give one number rather than two.
    import coverage

    _rules, covered, uncovered = coverage.audit()
    by_line = {rule["line"]: rule for rule in merged_rules}
    credited = {line: names for line, _frag, names in covered}
    unproven_lines = {line for line, _frag, _ in uncovered}

    rows = []
    for rid in sorted(merged_ids):
        rule = merged_ids[rid]
        rows.append(
            {
                "rule": rid,
                "kind": rule["kind"],
                "line": rule["line"],
                "in_main": rid in main_ids,
                "cases": credited.get(rule["line"], []),
                "proven": rule["line"] in credited,
            }
        )
    warn_rows = [r for r in rows if r["kind"] == "warn"]
    print(f"\nstrict standard (coverage.py): {len(covered)} of {len(covered) + len(uncovered)} err rules fired by a case that names them")
    print(f"warn rules: {len(warn_rows)}, none has a case")
    json.dump(rows, open("/tmp/inventory.json", "w"), indent=1)

    if "--table" in sys.argv:
        lines = []
        lines.append("# Rule inventory")
        lines.append("")
        lines.append("How to read this. A rule is a place validate.py reports: one `err()` or")
        lines.append("`warn()` call site. Its id is a slug of the literal text it prints with the")
        lines.append("interpolated parts removed, so the same rule in two files gets the same id and a")
        lines.append("rule only one file has stands out.")
        lines.append("")
        lines.append("`proven by` is the case that fired it, under the strict rule: a rule counts only")
        lines.append("when a case that names it fires it. That is why the counts are one number rather")
        total_err = len(covered) + len(uncovered)
        lines.append(f"than two: {total_err} `err` rules, {len(covered)} proven, {len(uncovered)} unproven;")
        lines.append(f"{len(warn_rows)} `warn` rules, none proven; {len(rows)} report sites in all.")
        lines.append("")
        lines.append("The unproven tail is a named gap, not a claim that those rules do not work:")
        lines.append("main had 104 rules against 73 cases before the merge, so the property predates")
        lines.append("this change. It is the follow-up, not a reason to hold.")
        lines.append("")
        lines.append("## Rules in main's file with no counterpart here")
        lines.append("")
        lines.append("| rule in main | what happened | counterpart | why |")
        lines.append("| --- | --- | --- | --- |")
        for rid, kind, counterpart, why in MAIN_ONLY:
            lines.append(f"| `{rid}` | {kind} | `{counterpart}` | {why} |")
        lines.append("")
        lines.append("## Every rule in the merged file")
        lines.append("")
        lines.append("| rule | file | line | in main | proven by |")
        lines.append("| --- | --- | --- | --- | --- |")
        for row in sorted(rows, key=lambda r: (not r["proven"], r["rule"])):
            proof = row["cases"][0] if row["cases"] else "unproven"
            lines.append(
                f"| `{row['rule']}` | validate.py | {row['line']} | "
                f"{'yes' if row['in_main'] else 'no'} | {proof} |"
            )
        open(paths.path("INVENTORY.md"), "w").write("\n".join(lines) + "\n")
        print(f"wrote INVENTORY.md with {len(rows)} rows")
    # A finding nobody gates on is the same failure one level down: the job goes green
    # with the finding in its log. A main-only rule with no row fails the run.
    return 1 if unexplained else 0


if __name__ == "__main__":
    sys.exit(main())
