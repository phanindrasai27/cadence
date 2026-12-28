#!/usr/bin/env python3
"""Cases for the unreachable check's exit code.

`run_all.py` runs the check against the tree, which exercises the pass path only: no rule is
unreachable on main, so the green line proves nothing about whether the check can fail. That
is #161 exactly - the verdict lived in stdout, which nothing reads, and a green line sat over
fourteen dead rules for as long as the fixture was broken.

Two kinds of case here, on purpose:

  - the helper is tested directly, because it is the rule, and a case that only drives the
    whole script cannot say which half broke;
  - the check is run end to end on a copy of the tree with one rule's `err` neutralised,
    because the exit code is what the suite and the pull request rely on.

Standard library only. Exits 1 on a failure.
"""
import importlib
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

unreachable = importlib.import_module("unreachable")

RECORDED = """# Dead rules

| Deleted rule | Now owned by |
| --- | --- |
| requires_disclosure is not a list | `requires_disclosure.type: array` |
"""


class TheHelper(unittest.TestCase):
    def test_a_rule_with_no_record_is_unnamed(self):
        rows = [("requires_disclosure is not a list", "neither run produced it")]
        self.assertEqual(unreachable.unnamed_unreachable(rows, "# Dead rules\n"), ["requires_disclosure is not a list"])

    def test_a_recorded_rule_is_not(self):
        rows = [("requires_disclosure is not a list", "neither run produced it")]
        self.assertEqual(unreachable.unnamed_unreachable(rows, RECORDED), [])

    def test_a_row_without_a_reason_is_not_a_record(self):
        # The document's purpose is a record, and a record without a why is a waiver. This is
        # the deletion gate's rule, imported rather than copied, and this case is what says the
        # import still points at it.
        rows = [("requires_disclosure is not a list", "neither run produced it")]
        no_reason = "| Deleted rule | Now owned by |\n| --- | --- |\n| requires_disclosure is not a list |  |\n"
        self.assertEqual(unreachable.unnamed_unreachable(rows, no_reason), ["requires_disclosure is not a list"])

    def test_a_prefix_is_not_a_record(self):
        rows = [("requires_disclosure is not a list of topics", "neither run produced it")]
        self.assertEqual(
            unreachable.unnamed_unreachable(rows, RECORDED),
            ["requires_disclosure is not a list of topics"],
        )


class TheExitCode(unittest.TestCase):
    """End to end, on a copy of the tree, because the exit code is the contract."""

    def run_check(self, neutralise):
        with tempfile.TemporaryDirectory() as tmp:
            protocols = os.path.join(tmp, "protocols")
            shutil.copytree(os.path.dirname(HERE), protocols)
            if neutralise:
                validator = os.path.join(protocols, "validate.py")
                with open(validator, encoding="utf-8") as f:
                    text = f.read()
                rule = '        err(f"{pid}: paper {paper_key or \'<no key>\'} requires_disclosure must be a list of topics")'
                self.assertIn(rule, text, "the rule this case neutralises has moved; update the case")
                with open(validator, "w", encoding="utf-8") as f:
                    f.write(text.replace(rule, "        pass  # neutralised by the case", 1))
            return subprocess.run(
                [sys.executable, os.path.join(protocols, "tests", "unreachable.py")],
                capture_output=True,
                text=True,
            )

    def test_the_tree_passes(self):
        done = self.run_check(neutralise=False)
        self.assertEqual(done.returncode, 0, done.stdout[-800:] + done.stderr[-800:])

    def test_a_rule_that_stops_firing_fails_and_is_named(self):
        done = self.run_check(neutralise=True)
        self.assertEqual(done.returncode, 1, done.stdout[-800:])
        self.assertIn("requires_disclosure is not a list", done.stdout)
        self.assertIn("DEAD-RULES.md", done.stdout)


if __name__ == "__main__":
    unittest.main(verbosity=2)
