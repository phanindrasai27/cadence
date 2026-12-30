#!/usr/bin/env python3
"""Run every check in this directory, and refuse to pass if one is missing from the table.

Two scripts landed this week with no CI job to run them, and both were new in the
commit that added them: a check that exists and never fires reads exactly like a check
that passes. A workflow step cannot fix that class, because a workflow does not look at
the directory. This does: every `.py` file here is either run, or listed with a reason
it is not a check, and a file that is in neither fails the run by name.

The convention a check has to meet is one line long: it exits non-zero when the thing it
checks is wrong, and it takes no argument or flag. Seven of the nine meet it bare. The other
two, `levels.py` and `inventory.py`, need main's validator as a fixture, and they meet the
convention in the strictest form available: run without it they exit 2 with a usage line
rather than passing, so a table entry that forgets their fixture fails instead of going
green. Taking no flag is part of the convention rather than a preference, because a script
that writes only under a flag the runner never passes is safe today and one flag away from
changing the tree it is checking.

The tree is checked clean before and after. A check must not change the thing it is
checking: `delete-dead-rules.py` writes `validate.nodead.py` into `protocols/`, which in
an ephemeral container would be invisible, and the next entry in the table would then be
running against a tree the previous one changed. A harness that leaves the fixture dirty
proves its own result for the wrong reason. That assertion catches a dirty tree and not a
tidy one: a check that writes and then deletes its own evidence leaves `git status` clean,
so it is a guard against the mistake that has happened, not against every way of hiding.

    python3 protocols/tests/run_all.py            # run everything
    python3 protocols/tests/run_all.py --list     # what it would run
"""
import hashlib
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

# What that commit's validator hashes to. Checked once, here, so a rewritten commit reports
# itself as a rewritten commit: without it the two fixture scripts fail with "this is not the
# file the inventory is about", which reads as a broken fixture rather than a moved history.
FIXTURE_SHA = "e37bc637"

# (filename, invocation, why) — invocation is "bare", "fixture", or "not a check".
# "fixture" means the script takes the path to main's validate.py as its only argument.
TABLE = {
    "mutations.py": ("bare", "every mutation case must be rejected on its own rule"),
    "mutation_reasons.py": ("bare", "each case must fail for the reason it names, not a later one"),
    "coverage.py": ("bare", "the proven-rule count must hold at its committed baseline"),
    "rule-deletion-gate.py": ("bare", "a rule that a named case used to fire must still fire, or be "
                                      "recorded in protocols/DEAD-RULES.md as gone"),
    "test_rule_deletion_gate.py": ("bare", "the gate's refusal path must be witnessed: run_all only "
                                           "exercises the pass path against a clean tree"),
    "test_contract_parity.py": ("bare", "the schema, the validator and the app must agree about what "
                                        "a practice may contain"),
    "test_unreachable_exit.py": ("bare", "the unreachable check's exit code must be witnessed: run_all "
                                         "only exercises the pass path against a clean tree"),
    "test_dose_summary_messages.py": ("bare", "every dose_summary error must name a command that "
                                               "actually fixes it: a message naming a remedy is not the "
                                               "same as a remedy that works"),
    "test_control_skips.py": ("bare", "a control that skips must fail the run and a case that "
                                      "skips must not: the exit code is what CI reads, and a "
                                      "control that proved nothing is not a pass"),
    "cited_shas.py": ("bare", "every commit sha cited in a tracked file must resolve, or be "
                              "allowed with a reason: a squash kills a citation silently (#176)"),
    "make-rule-firing-lock.py": ("not a check",
                                 "a generator, not a check: it rewrites rule-firing.lock.json, which is "
                                 "what rule-deletion-gate.py compares against, and running it on every "
                                 "pull request would make the gate agree with itself. A tool that can "
                                 "satisfy its own check is not a check"),
    "fuzz.py": ("bare", "generated cases must not find a hole the hand-written cases miss"),
    "schema_conformance.py": ("bare", "hand-written cases must agree with the specification"),
    "contraindication-rule.py": ("bare", "the contraindication rule must hold in both directions"),
    "conformance_review.py": ("bare", "the reviewed entries must still differ where the review said"),
    "unreachable.py": ("bare", "every rule the schema also enforces must still fire, or be named dead"),
    "grade-lock-check.py": ("bare", "the grades the data carries must match grades.lock.json in both directions"),
    "dose-labels.py": ("bare", "the sheet and the app must use the same words for a dose basis, and "
                               "every basis the data grades must have a label on both surfaces (#218)"),
    "test_stated_counts.py": ("bare", "the stated-counts check's own refusals must be witnessed: "
                                       "run_all only exercises the pass path against the live tree, so a "
                                       "loosened parse would stay green until a sentence it misreads "
                                       "appeared in a document"),
    "stated-counts.py": ("bare", "the counts the READMEs state must be the counts the data and the "
                                 "suite hold: each sentence is a hand-kept copy of a number that lives "
                                 "elsewhere, and nothing compared the two, so a regrade left the tier "
                                 "counts stale and the suite's own size less than half of what it holds"),
    "make-grades-lock.py": ("not a check",
                            "a generator: it writes grades.lock.json from the data it is given, so its "
                            "green means it produced a file rather than that the tree is right; the "
                            "provenance it writes is what grade-lock-check.py recomputes"),
    "levels.py": ("fixture", "every schema refusal must still be refused by name"),
    "inventory.py": ("fixture", "every rule must be accounted for against main's validator"),
    "materialise.py": ("not a check",
                      "a tool, not a check: it copies a script and the modules it imports "
                      "into the directory it is given, so running it bare would write into "
                      "the tree it is meant to be checking"),
    "paths.py": ("not a check", "a module the other scripts import, not a script; it exits 0 "
                                "when run, so a bare entry here would read as a check that passed"),
    "delete-dead-rules.py": ("not a check",
                             "a generator, NOT APPLIED by design: the library lane's schema-entry "
                             "follow-up applies its output. Nothing runs it, so its rot shows only "
                             "when someone runs it by hand, as it did today when a fragment stopped "
                             "being unique against the merged validator"),
    "run_all.py": ("not a check", "this file: it runs the table, and the table is checked "
                                  "against the directory in both directions"),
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
    digest = hashlib.sha256(out.stdout.encode("utf-8")).hexdigest()
    if not digest.startswith(FIXTURE_SHA):
        raise SystemExit(
            "%s no longer hashes to %s (it is %s): the commit was rewritten, so the fixture is "
            "not the file inventory.py's MAIN_SHA is about" % (MAIN_COMMIT, FIXTURE_SHA, digest[:8]))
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

    stale = sorted(set(TABLE) - present)
    if stale:
        print("these entries name scripts that are not in %s, so the table is describing "
              "something that is not here:" % os.path.relpath(HERE, REPO))
        for name in stale:
            print("  %s" % name)
        print("\nDelete each entry, or restore the script it names. A deleted script otherwise "
              "reports itself as a failing check with a traceback about a missing file.")
        return 1

    # 2. every invocation is one the runner knows. Without this an entry typed "fixtures" runs
    # bare, and a module like paths.py then exits 0 and is counted as a check that passed.
    allowed = {"bare", "fixture", "not a check"}
    unknown = sorted(name for name, (invocation, _) in TABLE.items() if invocation not in allowed)
    if unknown:
        print("these entries name an invocation the runner does not know, so it would run them "
              "as if they were checks:")
        for name in unknown:
            print("  %s (%r)" % (name, TABLE[name][0]))
        print("\nOne of: %s." % ", ".join(sorted(allowed)))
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
