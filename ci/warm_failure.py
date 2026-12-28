#!/usr/bin/env python3
"""Say what actually failed in the Robolectric warm step.

The warm step runs `:app:testDebugUnitTest --tests PlainComposeHostTest`, which compiles
every test source in the module before it runs a single test. When it exits non-zero the
step used to print "this is a test failure, not a download" for anything that was not a
fetch, and on #170 that sentence was printed for a Kotlin compile error while the test
step after it ran for zero seconds with an empty log. It named the one step in the job
that had not run, and the reader's next move was to look for a failing test.

So: read the log, name the cause it can support, and say only that. Exit codes are the
classification, so the shell does not have to re-parse the sentence:

    0  a fetch - the caller may retry, which is the only case where a retry is honest
    2  a compile error, with the task and the first error line
    3  a test failure, with the tests that failed
    4  something else, named as unknown rather than attributed

Usage: python3 ci/warm_failure.py --log /tmp/warm.log
"""
import argparse
import re
import sys

FETCH = re.compile(r"Failed to fetch|Could not resolve|Could not download|Connection reset")
COMPILE_TASK = re.compile(r"Execution failed for task '(:[^']*[Cc]ompile[^']*)'")
COMPILE_ERROR = re.compile(r"(?m)^e: (\S+.*)$")
TEST_TASK = re.compile(r"(?m)^> Task :app:testDebugUnitTest FAILED")
TEST_FAILED = re.compile(r"(?m)^(\S[^\n]*?) > (.+?) FAILED$")
TEST_COUNT = re.compile(r"(\d+) tests? completed, (\d+) failed")


def classify(log: str):
    """Return (exit code, sentence) for one Gradle log."""
    compile_error = COMPILE_ERROR.search(log)
    compile_task = COMPILE_TASK.search(log)
    if compile_error or compile_task:
        task = compile_task.group(1) if compile_task else ":app:compileDebugUnitTestKotlin"
        first = compile_error.group(1).strip() if compile_error else "no 'e:' line in the log"
        return 2, (
            "the warm step could not compile the app's test sources (%s), so no test ran: %s"
            % (task, first)
        )

    failures = [m.group(0).strip() for m in TEST_FAILED.finditer(log)]
    if TEST_TASK.search(log) or failures or TEST_COUNT.search(log):
        names = ", ".join(failures[:3]) if failures else "no test name in the log"
        return 3, "a test failed while warming the jars: %s" % names

    if FETCH.search(log):
        return 0, "the jars could not be fetched (the only failure worth retrying)"

    last = next(
        (
            line.strip()
            for line in reversed(log.splitlines())
            if line.strip() and not line.startswith("BUILD FAILED")
        ),
        "an empty log",
    )
    return 4, (
        "the warm step failed for a reason this script cannot name; it is not claiming one. "
        "The last line of the log was: %s" % last
    )


def main() -> int:
    ap = argparse.ArgumentParser(description="Classify a failed Robolectric warm-step log.")
    ap.add_argument("--log", required=True, help="path to the captured Gradle log")
    args = ap.parse_args()
    try:
        with open(args.log, encoding="utf-8", errors="replace") as handle:
            log = handle.read()
    except OSError as exc:
        print("the warm step failed and its log could not be read: %s" % exc, file=sys.stderr)
        return 4
    code, sentence = classify(log)
    print(sentence)
    return code


if __name__ == "__main__":
    sys.exit(main())
