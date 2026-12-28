#!/usr/bin/env python3
"""Cases for the rule-deletion gate's refusal path.

`run_all.py` runs the gate against the tree, which exercises the pass path only:
66 rules in the lock, 66 fire now, 0 gone, 0 added. So a later refactor could
loosen `recorded_as_dead` back to a prefix match, or drop the row requirement, and
every check would stay green.

Two kinds of case here, on purpose:

  - the helpers are tested directly, because they are the rule and a case that only
    drives the whole script cannot say which half broke;
  - the gate is run once end to end against a lock missing one entry, because the
    exit code is what the suite and the pull request rely on.

Standard library only. Exits 1 on a failure.
"""
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import importlib

gate = importlib.import_module("rule-deletion-gate")

LOCK = os.path.join(HERE, "rule-firing.lock.json")


class TheRecordShape(unittest.TestCase):
    FRAGMENT = ": lists itself as a conflict"

    def test_a_whole_fragment_in_a_row_with_a_reason_is_a_record(self):
        doc = "| Deleted rule | Now owned by |\n| --- | --- |\n| `%s` | removed, and why |\n" % self.FRAGMENT
        self.assertTrue(gate.recorded_as_dead(self.FRAGMENT, doc))

    def test_a_row_without_a_reason_is_not_a_record(self):
        doc = "| Deleted rule | Now owned by |\n| --- | --- |\n| `%s` | |\n" % self.FRAGMENT
        self.assertFalse(gate.recorded_as_dead(self.FRAGMENT, doc))

    def test_a_prefix_of_the_rule_is_not_a_record(self):
        # The defect #103 named: a document quoting a different rule that shares the
        # first sixty characters recorded a rule nobody deleted.
        long_fragment = (
            ": established tier requires at least one paper; 'well documented' in our own voice "
            "is not a source"
        )
        doc = "| Deleted rule | Now owned by |\n| --- | --- |\n| `%s` | a different rule |\n" % long_fragment[:60]
        self.assertFalse(gate.recorded_as_dead(long_fragment, doc))

    def test_prose_is_not_a_record(self):
        doc = "The rule %s was deleted because it moved to the schema.\n" % self.FRAGMENT
        self.assertFalse(gate.recorded_as_dead(self.FRAGMENT, doc))


class TheIdentity(unittest.TestCase):
    def test_two_rules_sharing_a_fragment_are_a_collision(self):
        covered = [(10, "same message", ["a"]), (20, "same message", ["b"]), (30, "other", ["c"])]
        found = gate.collisions(covered)
        self.assertEqual({"same message": [10, 20]}, found)

    def test_distinct_fragments_are_not_a_collision(self):
        covered = [(10, "one", ["a"]), (20, "two", ["b"])]
        self.assertEqual({}, gate.collisions(covered))


class TheGateItself(unittest.TestCase):
    def test_a_lock_missing_an_entry_is_refused(self):
        with open(LOCK, encoding="utf-8") as f:
            locked = json.load(f)
        self.assertGreater(len(locked["rules"]), 1, "the lock is empty, so this case proves nothing")
        dropped = locked["rules"][0]["fragment"]
        locked["rules"] = locked["rules"][1:]
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(locked, f)
            path = f.name
        try:
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "rule-deletion-gate.py"), "--lock", path],
                capture_output=True, text=True,
            )
        finally:
            os.unlink(path)
        self.assertEqual(1, proc.returncode, proc.stdout + proc.stderr)
        self.assertIn("ADDED and not in the lock", proc.stdout)
        self.assertIn(dropped[:40], proc.stdout)

    def test_the_refusal_states_the_record_shape_it_wants(self):
        """#112: the message said "record it" without saying what a record is.

        The gate's refusal is the only documentation a reader sees at the moment they need it,
        and since #105 the shape is specific: the whole normalised fragment in the first cell of
        a markdown table row that has a non-empty second cell. A reader who writes a sentence, or
        a row without a reason, is refused again with the same message.
        """
        with open(LOCK, encoding="utf-8") as f:
            locked = json.load(f)
        locked["rules"].append(
            {"fragment": "a rule that no longer fires anywhere", "file": "validate.py", "case": "L99 nothing"}
        )
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(locked, f)
            path = f.name
        try:
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "rule-deletion-gate.py"), "--lock", path],
                capture_output=True, text=True,
            )
        finally:
            os.unlink(path)
        message = proc.stdout + proc.stderr
        self.assertEqual(1, proc.returncode, message)
        self.assertIn("first cell", message, message)
        self.assertIn("second cell", message, message)
        self.assertIn("| a rule that no longer fires anywhere |", message, message)


if __name__ == "__main__":
    unittest.main(verbosity=2)
