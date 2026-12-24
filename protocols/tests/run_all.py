#!/usr/bin/env python3
"""Run every check in this directory, and refuse to pass if one is missing from the table.

Two scripts landed this week with no CI job to run them, and both were new in the
commit that added them: a check that exists and never fires reads exactly like a check
that passes. A workflow step cannot fix that class, because a workflow does not look at
the directory. This does: every `.py` file here is either run, or listed with a reason
it is not a check, and a file that is in neither fails the run by name.

The convention a check has to meet is one line long: it exits non-zero when the thing it
checks is wrong, and it takes no argument. Seven of them already do. `levels.py` and
`inventory.py` need main's validator as a fixture, and they meet the convention in the
strictest form available: run without it they exit 2 with a usage line rather than
passing, so a table entry that forgets their fixture fails instead of going green.

The tree is checked clean before and after. A check must not change the thing it is
checking: `delete-dead-rules.py` writes `validate.nodead.py` into `protocols/`, which in
an ephemeral container would be invisible, and the next entry in the table would then be
running against a tree the previous one changed. A harness that leaves the fixture dirty
proves its own result for the wrong reason.

    python3 protocols/tests/run_all.py            # run everything
    python3 protocols/tests/run_all.py --list     # what it would run
"""
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
PROTOCOLS = os.path.dirname(HERE)
REPO = os.path.dirname(PROTOCOLS)
sys.path.insert(0, HERE)
import paths  # noqa: E402

# The commit main's validator is taken from for the two scripts that need one. Pinned so a
# green run means the same comparison every time, and named here rather than in ci.yml so
# the fixture lives beside the scripts that use it.
MAIN_COMMIT = "d51637d"

# (filename, invocation, why) — invocation is "bare", "fixture", or "not a check".
# "fixture" means the script takes the path to main's validate.py as its only argument.
TABLE = {
    "mutations.py": ("bare", "every mutation case must be rejected on its own rule"),
    "mutation_reasons.py": ("bare", "each case must fail for the reason it names, not a later one"),
    "coverage.py": ("bare", "the proven-rule count must hold at its committed baseline"),
    "fuzz.py": ("bare", "generated cases must not find a hole the hand-written cases miss"),
    "schema_conformance.py": ("bare", "hand-written cases must agree with the specification"),
    "contraindication-rule.py": ("bare", "the contraindication rule must hold in both directions"),
    "conformance_review.py": ("bare", "the reviewed entries must still differ where the review said"),
    "levels.py": ("fixture", "every schema refusal must still be refused by name"),
    "inventory.py": ("fixture", "every rule must be accounted for against main's validator"),
    "paths.py": ("not a check", "a module the other scripts import, not a script"),
    "delete-dead-rules.py": ("not a check",
                             "a generator: it writes validate.nodead.py into the tree and its "
                             "green means it produced a file, not that the tree is correct"),
    "run_all.py": ("not a check", "this file: it runs the table"),
}


def tree_state():
    out = subprocess.run(["git", "status", "--porcelain"], cwd=REPO,
                         capture_output=True, text=True)
    if out.returncode != 0:
        return None
    return {line[3:].strip() for line in out.stdout.splitlines() if line.strip()}


def main_fixture():
    """Main's validator at the pinned commit, written to a temporary directory."""
    out = subprocess.run(["git", "show", "%s:protocols/validate.py" % MAIN_COMMIT],
                         cwd=REPO, capture_output=True, text=True)
    if out.returncode != 0:
        raise SystemExit("cannot read main's validator at %s: %s" % (MAIN_COMMIT, out.stderr.strip()))
    directory = tempfile.mkdtemp(prefix="cadence-main-validator-")
    path = os.path.join(directory, "validate.main.py")
    with open(path, "w", encoding="utf-8") as f:
        f.write(out.stdout)
    return path


def main():
    present = {name for name in os.listdir(HERE) if name.endswith(".py")}
    missing = sorted(present - set(TABLE))
    if missing:
        print("these scripts are in %s and in no table entry, so nothing runs them:"
              % os.path.relpath(HERE, REPO))
        for name in missing:
            print("  %s" % name)
        print("\nAdd each to TABLE in run_all.py: (invocation, why it is or is not a check).")
        print("A check exits non-zero when it fails and takes no argument; anything else is "
              "listed as not a check with its reason.")
        return 1

    if "--list" in sys.argv:
        for name, (invocation, why) in sorted(TABLE.items()):
            print("%-26s %-12s %s" % (name, invocation, why))
        return 0

    before = tree_state()
    if before is None:
        print("FAIL: cannot read the tree state; this run would not be able to prove it left it clean")
        return 1
    if before:
        print("FAIL: the tree is not clean before the run, so a change made by a check could not "
              "be told apart from one that was already there:")
        for path in sorted(before):
            print("  %s" % path)
        return 1

    fixture = None
    failures = []
    ran = 0
    skipped = 0
    for name in sorted(TABLE):
        invocation, why = TABLE[name]
        if invocation == "not a check":
            skipped += 1
            print("skip  %-26s %s" % (name, why))
            continue
        if invocation == "fixture":
            if fixture is None:
                fixture = main_fixture()
            command = [sys.executable, os.path.join(HERE, name), fixture]
        else:
            command = [sys.executable, os.path.join(HERE, name)]
        out = subprocess.run(command, cwd=REPO, capture_output=True, text=True, timeout=900)
        ran += 1
        if out.returncode != 0:
            failures.append(name)
            print("FAIL  %-26s exit %d" % (name, out.returncode))
            tail = (out.stdout + out.stderr).strip().splitlines()[-12:]
            for line in tail:
                print("      %s" % line)
        else:
            print("ok    %-26s %s" % (name, why))

    after = tree_state()
    if after:
        print("\nFAIL: a check changed the tree it is checking:")
        for path in sorted(after):
            print("  %s" % path)
        failures.append("the tree is dirty after the run")

    print("\n%d checks run, %d failed, %d not checks, tree %s"
          % (ran, len(failures), skipped, "clean" if not after else "changed"))
    if failures:
        print("failed: %s" % ", ".join(failures))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
