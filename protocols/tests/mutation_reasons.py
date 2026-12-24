#!/usr/bin/env python3
"""For every mutation case: does it fail on the rule it targets, and on nothing else?

The suite's own verdict is "rejected, and the expected text appears". That passes when a
different rule did the rejecting and the expected text happened to appear anyway, and it
passes when six rules fire and one of them is the right one. This asks each case what it
actually produced: the rule it names, every error line, and whether the expected text was
the first line and the only line.

A case that fires extra errors is reported and is not a failure: several cases legitimately
trip two rules at once, and the counts below are what this script prints rather than a
number written down here. A case that is accepted, or rejected without ever naming the rule
it targets, is a failure.

    python3 tests/mutation_reasons.py            # summary
    python3 tests/mutation_reasons.py --all      # every case, with its error lines

Standard library only. Exit code 1 when a case is accepted, rejected without naming its
rule, or crashes instead of being judged.
"""
import copy
import importlib.util
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402  (beside this file; resolves the tree from here)

spec = importlib.util.spec_from_file_location("mut", os.path.join(HERE, "mutations.py"))
mut = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mut)


def main():
    show_all = "--all" in sys.argv
    base = {k: json.load(open(paths.path(f))) for k, f in mut.FILES.items()}
    clean, noisy, wrong, controls, skipped = [], [], [], [], []

    for name, mutate, expected in mut.CASES:
        files = copy.deepcopy(base)
        if callable(expected):
            try:
                expected = expected(files)
            except mut.Precondition as exc:
                skipped.append((name, str(exc)))
                continue
        try:
            mutate(files)
        except (mut.Precondition, KeyError) as exc:
            skipped.append((name, str(exc)))
            continue
        except Exception as exc:  # a case that cannot build its mutation is a finding
            wrong.append((name, f"mutation raised {type(exc).__name__}: {exc}", []))
            continue

        code, out = mut.run(files)
        fired = [line for line in out.splitlines() if line.startswith("FAIL:")]
        if "Traceback" in out:
            wrong.append((name, "the validator crashed instead of refusing", fired))
            continue
        if expected is None:
            controls.append((name, code, fired))
            continue
        hit = [line for line in fired if expected in line]
        if code == 0:
            wrong.append((name, "accepted: validate.py did not reject it", fired))
        elif not hit:
            wrong.append((name, f"rejected but never mentions {expected!r}", fired))
        elif len(fired) == 1:
            clean.append((name, fired[0]))
        else:
            noisy.append((name, len(fired), fired[0] is hit[0], hit[0], fired))

    print(
        f"cases: {len(mut.CASES)}   clean single-rule: {len(clean)}   "
        f"rejected with extra errors: {len(noisy)}   wrong or absent: {len(wrong)}   "
        f"controls: {len(controls)}   skipped: {len(skipped)}"
    )
    print()

    if wrong:
        print("WRONG OR ABSENT")
        for name, why, fired in wrong:
            print(f"  {name}: {why}")
            for line in fired[:3]:
                print(f"      {line[:140]}")
        print()

    bad_controls = [(n, c) for n, c, _ in controls if c != 0]
    if bad_controls:
        print("CONTROLS THAT SHOULD HAVE PASSED AND DID NOT")
        for name, code in bad_controls:
            print(f"  {name}: exit {code}")
        print()

    if noisy:
        print("REJECTED WITH MORE THAN ONE ERROR (the expected rule may not be the first)")
        for name, count, first, hit, fired in noisy:
            marker = "first" if first else "not first"
            print(f"  {name}: {count} errors, the named rule is {marker} -> {hit[:120]}")
            if show_all:
                for line in fired:
                    print(f"      {line[:140]}")
        print()

    if skipped and show_all:
        print("SKIPPED, with the reason the data gave")
        for name, why in skipped:
            print(f"  {name}: {why[:140]}")
        print()

    if show_all:
        print("CLEAN SINGLE-RULE REJECTIONS")
        for name, line in clean:
            print(f"  {name}: {line[:140]}")
        print()

    return 1 if wrong or bad_controls else 0


if __name__ == "__main__":
    sys.exit(main())
