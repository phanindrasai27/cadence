#!/usr/bin/env python3
"""A control that skips must fail the run; a case that skips must not.

#144's second half: `c02_reworded_disclosure` raises `Precondition` when the data no longer
has the shape it is about, the runner counts it, and the run stayed green - so a control could
test nothing and read as accepted in every artefact downstream. The counter that the exit code
reads was incremented in one branch and not the other, so the fix is not only the exit code.

Two cases, and the second is the one that keeps the first honest:

  - on a copy with a control forced to skip, the run exits 1 and says a control skipped;
  - on an untouched copy, the run exits 0 and still reports skips, because a case that skips
    is a case the data outgrew, not a control that proved nothing. If this half were missing,
    the first half could be satisfied by failing on any skip at all.

Standard library only. Exits 1 on a failure.
"""
import os
import re
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
PROTOCOLS = os.path.dirname(HERE)

FORCE = '''    raise Precondition("forced by the test: a control that cannot find its shape")
    holders = [
        (p, d)'''


def run_mutations(tree):
    done = subprocess.run(
        [sys.executable, os.path.join(tree, "tests", "mutations.py")],
        cwd=tree, capture_output=True, text=True,
    )
    return done.returncode, done.stdout + done.stderr


def copy_tree(tmp):
    tree = os.path.join(tmp, "protocols")
    shutil.copytree(PROTOCOLS, tree)
    return tree


def main() -> int:
    failures = []

    with tempfile.TemporaryDirectory() as tmp:
        tree = copy_tree(tmp)
        code, output = run_mutations(tree)
        print("clean tree: exit %d" % code)
        skipped = re.search(r"(\d+) skipped for a named reason", output)
        if code != 0:
            failures.append("the clean tree exited %d, so this test cannot tell the two kinds apart" % code)
        if not skipped or int(skipped.group(1)) == 0:
            failures.append("the clean run reports no skips, so the non-control half proves nothing")

    with tempfile.TemporaryDirectory() as tmp:
        tree = copy_tree(tmp)
        path = os.path.join(tree, "tests", "mutations.py")
        with open(path, encoding="utf-8") as handle:
            text = handle.read()
        anchor = "    holders = [\n        (p, d)"
        if anchor not in text:
            failures.append("the control this test forces has moved; update the test")
        else:
            with open(path, "w", encoding="utf-8") as handle:
                handle.write(text.replace(anchor, FORCE, 1))
            code, output = run_mutations(tree)
            print("control forced to skip: exit %d" % code)
            if code != 1:
                failures.append("a control skipped and the run exited %d, not 1" % code)
            if "FAIL: a control skipped" not in output:
                failures.append("the run did not say that a control skipped")
            if not re.search(r"1 control\(s\) skipped", output):
                failures.append("the summary did not count the control skip separately")

    if failures:
        print("\n%d checks failed:" % len(failures))
        for failure in failures:
            print("  - " + failure)
        return 1
    print("\nok: a control that skips fails the run, a case that skips does not")
    return 0


if __name__ == "__main__":
    sys.exit(main())
