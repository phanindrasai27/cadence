#!/usr/bin/env python3
"""Which rules in validate.py does a test actually fire?

A rule nobody exercises is either dead code or a missing test, and the two look
identical from the outside. This parses every err() call in validate.py, asks
each test case which rule it is aimed at, runs the cases, and reports:

  * rules no case declares, and
  * rules a declaring case was aimed at but did not fire.

A rule counts only when a case that names it fires it. Substring presence alone
is not enough, because a phrase can appear in a FAIL line produced by a
different rule's case, which is how the previous version of this audit reported
99 of 99 when the true figure was lower.

    python3 coverage.py [--show-covered] [--write-baseline]

The proven count ratchets: coverage.baseline beside this file holds the number the
suite proves today, and the run fails if the count falls below it. A rule added
without a case lowers the count and fails; a case that proves a rule raises the
count, and the run says so and asks for `--write-baseline`. The baseline is written
by this script rather than by hand, so the number in CI and the number in a pull
request body are the same number from the same file.

Standard library only. Exit code 1 if the proven count falls below the baseline.
"""
import ast
import os
import sys

import fuzz
import mutations

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402
VALIDATOR = paths.path("validate.py")

# Assertions about validate.py's own constants, not about the data: they can only
# fire if someone edits the file, so no data case can reach them.
SOURCE_INVARIANTS = ("validator config: if_missed actions", "validator config: allowed if_missed keys")


def static_fragments(path):
    """[(line, fragment)] for every err() call, using its longest literal run."""
    with open(path, encoding="utf-8") as f:
        source = f.read()
    tree = ast.parse(source)
    out = []
    for node in ast.walk(tree):
        if not isinstance(node, ast.Call):
            continue
        func = node.func
        name = getattr(func, "id", None) or getattr(func, "attr", None)
        if name != "err" or not node.args:
            continue
        arg = node.args[0]
        pieces = []
        if isinstance(arg, ast.Constant) and isinstance(arg.value, str):
            pieces.append(arg.value)
        elif isinstance(arg, ast.JoinedStr):
            for part in arg.values:
                if isinstance(part, ast.Constant) and isinstance(part.value, str):
                    pieces.append(part.value)
        elif isinstance(arg, ast.BinOp):
            for part in ast.walk(arg):
                if isinstance(part, ast.Constant) and isinstance(part.value, str):
                    pieces.append(part.value)
        chunks = [piece.strip() for piece in pieces if len(piece.strip()) >= 12]
        if not chunks:
            chunks = [piece.strip() for piece in pieces if piece.strip()]
        fragment = max(chunks, key=len) if chunks else ""
        out.append((node.lineno, fragment))
    return out


def all_cases():
    """[(name, declares, run)] for every case in both suites."""
    cases = []
    base = {}
    for key, filename in mutations.FILES.items():
        with open(paths.path(filename), encoding="utf-8") as f:
            base[key] = __import__("json").load(f)
    for name, mutate, expected in mutations.CASES:
        cases.append((f"mutation: {name}", expected, mutate, mutations, base))
    for name, mutate, expected, expects in fuzz.generate(fuzz.load_all()):
        if expects is None:
            continue
        cases.append((f"fuzz: {name}", expects, mutate, fuzz, None))
    return cases


def run_case(case):
    name, declares, mutate, module, base = case
    if module is mutations:
        files = {k: __import__("copy").deepcopy(v) for k, v in base.items()}
    else:
        files = module.load_all()
    try:
        mutate(files)
    except Exception as exc:  # a mutation that cannot apply to this shape is a generator gap
        return name, declares, f"<skipped: {exc!r}>"
    if module is mutations:
        _code, output = module.run(files)
    else:
        _code, output = module.run(files, module.load_all())
    return name, declares, output


def audit():
    """(rules, covered, uncovered): the one place the credit rule lives.

    A rule counts only when a case that names it fires it. Substring presence alone is
    not enough, because a phrase can appear in a FAIL line produced by a different
    rule's case.
    """
    rules = [(line, fragment) for line, fragment in static_fragments(VALIDATOR)
             if fragment and not fragment.startswith(SOURCE_INVARIANTS)]
    cases = all_cases()
    results = [run_case(case) for case in cases]

    uncovered = []
    covered = []
    for line, fragment in rules:
        proving = []
        for name, declares, output in results:
            if not declares or not isinstance(declares, str):
                # a case whose expectation is derived from the data has no fixed
                # text to match against; it is credited only through the cases
                # that name a rule literally
                continue
            if not (declares in fragment or fragment in declares):
                continue
            if fragment in output:
                proving.append(name)
        (covered if proving else uncovered).append((line, fragment, proving))
    return rules, covered, uncovered


BASELINE = os.path.join(HERE, "coverage.baseline")


def read_baseline():
    """The proven count the repository carries, or None when it carries none yet."""
    try:
        with open(BASELINE, encoding="utf-8") as f:
            return int(f.read().strip())
    except FileNotFoundError:
        return None
    except ValueError:
        raise SystemExit(f"{BASELINE} does not hold a number")


def write_baseline(proven):
    with open(BASELINE, "w", encoding="utf-8") as f:
        f.write(f"{proven}\n")
    print(f"wrote {BASELINE}: {proven} proven rules")


def main():
    rules, covered, uncovered = audit()
    proven = len(covered)
    print(f"{len(rules)} rules, {proven} fired by a case that names them, {len(uncovered)} unproven")
    if "--show-covered" in sys.argv:
        for line, fragment, proving in covered:
            print(f"  line {line}: {fragment[:80]}  <- {proving[0]}")
    if uncovered:
        print("\nunproven rules (no case names them, or none that does fires them):")
        for line, fragment, _ in uncovered:
            print(f"  line {line}: {fragment[:110]}")

    baseline = read_baseline()
    if "--write-baseline" in sys.argv:
        write_baseline(proven)
        return 0
    if baseline is None:
        print(f"\nno baseline yet: nothing to compare {proven} against. Write one with --write-baseline")
        return 0
    if proven < baseline:
        print(
            f"\ncoverage fell: {baseline} proven rules is the baseline and {proven} is what this tree proves. "
            f"A rule added without a case that names it and fires it is a sentence, not a check"
        )
        return 1
    if proven > baseline:
        print(
            f"\ncoverage rose: {proven} proven rules against a baseline of {baseline}. "
            f"Raise the baseline with --write-baseline so the ratchet holds the higher number"
        )
        return 0
    print(f"\ncoverage holds at {baseline} proven rules, the committed baseline")
    return 0


if __name__ == "__main__":
    sys.exit(main())
