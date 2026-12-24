#!/usr/bin/env python3
"""For every mutation case: does it fail on the rule it targets, and on nothing else?

The suite's own verdict is `rejected and expected in output`. That passes when the case is rejected
by a different rule and the expected text happens to appear, or when it produces six errors and one
of them is the right one. This reports what each case actually produced: the rule it names, every
error line, and whether the expected text was the first line and the only line.

    python3 mutation_reasons.py            # summary
    python3 mutation_reasons.py --all      # every case, with its error lines

Exit code 1 only when a case is accepted, or rejected without ever mentioning the rule it names -
that is the case failing for the wrong reason. Extra error lines are reported and are not a failure:
several cases legitimately trip two rules, and the baseline on 2026-12-24 is 35 cases, 20 clean
single-rule rejections, 14 with more than one error, 0 wrong or absent, 1 control accepted. The
numbers are what this script prints, not a count by hand: `python3 mutation_reasons.py | head -1`.
A reader should know that the noise is the suite as it stands rather than the instrument being new.
"""
import copy
import importlib.util
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("mut", os.path.join(HERE, "mutations.py"))
mut = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mut)


def main():
    show_all = "--all" in sys.argv
    base = {k: json.load(open(os.path.join(HERE, f))) for k, f in mut.FILES.items()}
    clean, noisy, missed, controls = [], [], [], []
    for name, mutate, expected in mut.CASES:
        files = copy.deepcopy(base)
        try:
            mutate(files)
        except Exception as exc:  # a case that cannot even build its mutation is a finding
            missed.append((name, f"mutation raised {type(exc).__name__}: {exc}", []))
            continue
        code, out = mut.run(files)
        lines = [l for l in out.splitlines() if l.startswith("FAIL:")]
        if expected is None:
            controls.append((name, code, lines))
            continue
        hit = [l for l in lines if expected in l]
        if code == 0:
            missed.append((name, "accepted: validate.py did not reject it", lines))
        elif not hit:
            missed.append((name, f"rejected but never mentions {expected!r}", lines))
        elif len(lines) == 1:
            clean.append((name, lines[0]))
        else:
            first = lines[0] is hit[0]
            noisy.append((name, len(lines), first, hit[0], lines))

    print(f"cases: {len(mut.CASES)}   clean single-rule: {len(clean)}   "
          f"rejected with extra errors: {len(noisy)}   wrong or absent: {len(missed)}   controls: {len(controls)}")
    print()
    if missed:
        print("WRONG OR ABSENT")
        for name, why, lines in missed:
            print(f"  {name}: {why}")
            for l in lines[:3]:
                print(f"      {l[:140]}")
        print()
    if noisy:
        print("REJECTED WITH MORE THAN ONE ERROR (the expected rule may not be the first)")
        for name, n, first, hit, lines in noisy:
            print(f"  {name}: {n} errors, expected line is {'first' if first else 'NOT first'}")
            if show_all:
                for l in lines:
                    print(f"      {l[:150]}")
        print()
    print("CONTROLS")
    for name, code, lines in controls:
        print(f"  {name}: {'accepted ok' if code == 0 else 'REJECTED, which is wrong'}"
              + (f" ({len(lines)} error lines)" if lines else ""))
    if show_all:
        print("\nCLEAN")
        for name, line in clean:
            print(f"  {name}: {line[:150]}")
    return 1 if missed else 0


if __name__ == "__main__":
    sys.exit(main())
