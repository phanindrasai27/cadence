#!/usr/bin/env python3
"""The warm step's failure messages, against logs captured from the failures it mislabels.

#170: the step printed "this is a test failure, not a download" for a Kotlin compile error,
and the test step after it had not run at all. The fixtures here are the four shapes the
step actually sees: a compile error, a failing test, a fetch failure and a daemon crash.
Each one asserts the sentence names that cause, and the compile case asserts the sentence
does not contain the word "test failure", which is the exact misattribution.
"""
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "warm_failure.py")
FIXTURES = os.path.join(HERE, "fixtures")

CASES = [
    ("compile", 2, ["could not compile", "compileDebugUnitTestKotlin", "Unresolved reference: assertDoesNotExist"]),
    ("test", 3, ["a test failed", "PlainComposeHostTest"]),
    ("fetch", 0, ["could not be fetched"]),
    ("unknown", 4, ["cannot name", "daemon disappeared"]),
]


def run(name):
    log = os.path.join(FIXTURES, name + ".log")
    done = subprocess.run([sys.executable, SCRIPT, "--log", log], capture_output=True, text=True)
    return done.returncode, done.stdout.strip()


def main() -> int:
    failures = []
    for name, code, phrases in CASES:
        got_code, sentence = run(name)
        print("%-8s exit %d: %s" % (name, got_code, sentence))
        if got_code != code:
            failures.append("%s: exit %d, expected %d" % (name, got_code, code))
        for phrase in phrases:
            if phrase.lower() not in sentence.lower():
                failures.append("%s: the sentence does not mention %r" % (name, phrase))
        if name == "compile" and "test failure" in sentence.lower():
            failures.append("compile: the sentence calls a compile error a test failure, which is #170")
    if failures:
        print("\n%d checks failed:" % len(failures))
        for failure in failures:
            print("  - " + failure)
        return 1
    print("\n%d checks passed" % len(CASES))
    return 0


if __name__ == "__main__":
    sys.exit(main())
