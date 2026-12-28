#!/usr/bin/env python3
"""Every dose_summary error must name the command that fixes it, and that command must work.

#152 recorded five messages telling the reader to run `build.py` for a file that, at the
time, `build.py` did not write: the reader ran it, the sheet was rewritten, the validator
still failed, and the reasonable conclusion was that the validator was broken. The remedy
has since become real - `build.py` writes `dose_summary` - but one message still names no
remedy at all, and nothing in the tree checks that a remedy a message names is a remedy that
works.

So this does both, for each corruption in turn:

  - run the validator on a copy with one dose_summary field corrupted;
  - assert every FAIL line it prints about dose_summary names `build.py`;
  - run `build.py` on the same copy and assert the validator then passes.

The last step is the one that would have caught #152 when it was true: a message naming a
command is not the same as a command that fixes the thing. Standard library only, exits 1
on a failure.
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
PROTOCOLS = os.path.dirname(HERE)


def corrupt_graded(lib):
    lib["dose_summary"]["graded"] = 99


def corrupt_by_basis(lib):
    key = next(iter(lib["dose_summary"]["by_basis"]))
    lib["dose_summary"]["by_basis"][key] = 99


def corrupt_sentence(lib):
    lib["dose_summary"]["sentence"] = "A sentence that states nothing."


def corrupt_groups(lib):
    groups = lib["dose_summary"]["groups"]
    key = next(iter(groups))
    if groups[key]:
        groups[key].pop()


def corrupt_groups_total(lib):
    lib["dose_summary"]["groups"] = {}


CASES = [
    ("graded count", corrupt_graded),
    ("by_basis", corrupt_by_basis),
    ("sentence", corrupt_sentence),
    ("groups", corrupt_groups),
    ("groups total", corrupt_groups_total),
]


def run(directory, script):
    done = subprocess.run(
        [sys.executable, script], cwd=directory, capture_output=True, text=True
    )
    return done.returncode, (done.stdout + done.stderr).strip()


def main() -> int:
    failures = []
    for name, corrupt in CASES:
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "protocols")
            shutil.copytree(PROTOCOLS, tree)
            path = os.path.join(tree, "protocols.json")
            with open(path, encoding="utf-8") as handle:
                lib = json.load(handle)
            corrupt(lib)
            with open(path, "w", encoding="utf-8") as handle:
                json.dump(lib, handle, indent=2, ensure_ascii=False)
                handle.write("\n")

            code, output = run(tree, "validate.py")
            lines = [line for line in output.splitlines() if line.startswith("FAIL:") and "dose_summary" in line]
            print("%-14s validator exit %d, %d dose_summary failure(s)" % (name, code, len(lines)))
            if code == 0:
                failures.append("%s: the corruption validated, so this case proves nothing" % name)
                continue
            if not lines:
                failures.append("%s: the validator failed without naming dose_summary" % name)
            for line in lines:
                if "build.py" not in line:
                    failures.append("%s: the message names no remedy: %s" % (name, line))

            build_code, build_output = run(tree, "build.py")
            if build_code != 0:
                failures.append("%s: build.py failed: %s" % (name, build_output.splitlines()[-1:]))
                continue
            after_code, after_output = run(tree, "validate.py")
            if after_code != 0:
                failures.append(
                    "%s: the remedy the message names did not fix it: %s"
                    % (name, after_output.splitlines()[-1:] or "no output")
                )

    if failures:
        print("\n%d checks failed:" % len(failures))
        for failure in failures:
            print("  - " + failure)
        return 1
    print("\n%d cases passed: every message names build.py, and build.py fixes it" % len(CASES))
    return 0


if __name__ == "__main__":
    sys.exit(main())
