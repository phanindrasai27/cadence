#!/usr/bin/env python3
"""Check the gate itself: it has to pass a challenge and refuse everything else.

    python3 test_challenge_gate.py

Each case is a pull request body a person could plausibly write. The gate is the
line between an argument and a change, so the line is tested rather than
trusted.
"""
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import challenge_gate as gate  # noqa: E402

PROTOCOLS = {"light.morning", "caffeine.cutoff", "food.window"}
RULES = {"R%d" % n for n in range(1, 13)}
DATA = ["protocols/protocols.json"]
CODE = ["app/src/main/kotlin/dev/cadence/app/DayScreen.kt"]

GOOD = """### Claim challenged
`light.morning`: ten minutes of morning light is the dose.

### Rule under test
R7

### Evidence
Brown TM et al., PLOS Biology 2022, doi:10.1371/journal.pbio.3001571. The entry's own
summary says the minute count was never a measured dose-response. I would grade the dose thin.

### The change
Add a claim_tier for the dose in evidence.claim_tiers, graded thin, and leave the direction established.
"""


def body(**overrides):
    """The good body with sections replaced, emptied or removed."""
    blocks, order = {}, []
    for line in GOOD.splitlines():
        if line.startswith("### "):
            key = line[4:].strip().lower()
            order.append(key)
            blocks[key] = []
        elif order:
            blocks[order[-1]].append(line)
    for name, replacement in overrides.items():
        key = name.replace("_", " ")
        if replacement is None:
            blocks.pop(key, None)
            if key in order:
                order.remove(key)
        else:
            if key not in blocks:
                order.append(key)
            blocks[key] = replacement.splitlines()
    out = []
    for key in order:
        out.append("### " + key)
        out.extend(blocks[key])
        out.append("")
    return "\n".join(out)


class Gate(unittest.TestCase):
    def check(self, text, changed=DATA):
        return gate.judge(text, changed, PROTOCOLS, RULES)

    def test_a_complete_challenge_passes(self):
        ok, lines = self.check(GOOD)
        self.assertTrue(ok, lines)

    def test_a_pull_request_that_does_not_touch_the_data_is_exempt(self):
        ok, lines = self.check("", CODE)
        self.assertTrue(ok, lines)

    def test_the_data_files_need_a_challenge(self):
        # The data and the schema that judges it: a change to either is a change to what
        # the library claims, so it needs an argument.
        for path in ("protocols/protocols.json", "protocols/protocols.schema.json"):
            self.assertEqual([path], gate.guarded_changes([path, "README.md"]), path)
            ok, lines = self.check("", [path])
            self.assertFalse(ok, path)

    def test_a_tooling_change_is_exempt_and_says_so(self):
        # A change to a rule is judged by whether the rules still hold - the mutation suite
        # and the coverage number - not by a challenge, and not by this gate. The wider list
        # this replaced refused a pull request that only added a digest check to validate.py,
        # and the four sections it demanded would have recorded a challenge that does not
        # exist. Each path below is one the old list guarded.
        for path in (
            "protocols/validate.py",
            "protocols/tests/mutations.py",
            "protocols/tests/mutations.lock.json",
            "protocols/challenge_gate.py",
            "protocols/test_challenge_gate.py",
            "protocols/papers.lock.json",
            "protocols/protocols.id-lock.json",
            "protocols/CHALLENGES.md",
            "protocols/build.py",
        ):
            self.assertEqual([], gate.guarded_changes([path]), path)
            ok, lines = self.check("", [path])
            self.assertTrue(ok, (path, lines))
            self.assertIn("nothing to judge", " ".join(lines), path)

    def test_a_docs_or_workflow_change_is_exempt(self):
        ok, lines = self.check("", ["README.md", "protocols/AT-A-GLANCE.md", ".github/workflows/challenge.yml"])
        self.assertTrue(ok, lines)

    def test_no_rule_fails(self):
        ok, lines = self.check(body(rule_under_test=None))
        self.assertFalse(ok)
        self.assertTrue(any("rule under test" in line for line in lines), lines)

    def test_a_rule_that_does_not_exist_fails(self):
        ok, lines = self.check(body(rule_under_test="R99"))
        self.assertFalse(ok)
        self.assertTrue(any("R99" in line for line in lines), lines)

    def test_a_lowercase_rule_id_passes(self):
        ok, lines = self.check(body(rule_under_test="r5"))
        self.assertTrue(ok, lines)

    def test_a_claim_that_is_not_in_the_library_fails(self):
        ok, lines = self.check(body(claim_challenged="`light.evening`: dim light."))
        self.assertFalse(ok)
        self.assertTrue(any("light.evening" in line for line in lines), lines)

    def test_a_library_wide_claim_passes(self):
        ok, lines = self.check(body(claim_challenged="library: the schema's claim_tiers"))
        self.assertTrue(ok, lines)

    def test_evidence_without_a_source_fails(self):
        ok, lines = self.check(body(evidence="I have read a lot about light and I am confident."))
        self.assertFalse(ok)
        self.assertTrue(any("no DOI and no URL" in line for line in lines), lines)

    def test_evidence_with_a_doi_passes(self):
        ok, lines = self.check(body(evidence="See doi:10.1371/journal.pbio.3001571."))
        self.assertTrue(ok, lines)

    def test_an_empty_change_fails(self):
        ok, lines = self.check(body(the_change="none"))
        self.assertFalse(ok)
        self.assertTrue(any("only argues" in line for line in lines), lines)

    def test_the_untouched_template_fails(self):
        template = """### Claim challenged
<!-- The protocol id, for example light.morning, or "library". -->

### Rule under test
<!-- One id from the rules table. -->

### Evidence
<!-- The source, with a DOI or a URL. -->

### The change
<!-- Which field, from what to what. -->
"""
        ok, lines = self.check(template)
        self.assertFalse(ok)
        self.assertEqual(4, sum(1 for line in lines if line.startswith("FAIL")), lines)

    def test_a_missing_section_fails(self):
        ok, lines = self.check(body(evidence=None))
        self.assertFalse(ok)
        self.assertTrue(any("no 'evidence' section" in line for line in lines), lines)


class CommandLine(unittest.TestCase):
    """The script as CI runs it: the failure path has to reach the exit code, not just judge()."""

    def run_gate(self, body, changed):
        import subprocess
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            body_path = os.path.join(tmp, "body.md")
            changed_path = os.path.join(tmp, "changed.txt")
            with open(body_path, "w", encoding="utf-8") as f:
                f.write(body)
            with open(changed_path, "w", encoding="utf-8") as f:
                f.write("\n".join(changed) + "\n")
            return subprocess.run(
                [
                    sys.executable,
                    os.path.join(HERE, "challenge_gate.py"),
                    "--body-file", body_path,
                    "--changed-files", changed_path,
                ],
                capture_output=True,
                text=True,
            )

    def test_a_data_change_with_no_body_is_refused(self):
        proc = self.run_gate("", ["protocols/validate.py", "protocols/protocols.json"])
        self.assertEqual(1, proc.returncode, proc.stdout + proc.stderr)
        self.assertIn("protocols/protocols.json", proc.stdout)
        self.assertNotIn("protocols/validate.py", proc.stdout)

    def test_a_complete_challenge_passes(self):
        proc = self.run_gate(GOOD, ["protocols/protocols.json"])
        self.assertEqual(0, proc.returncode, proc.stdout + proc.stderr)
        self.assertIn("names what it tests", proc.stdout)


if __name__ == "__main__":
    unittest.main(verbosity=2)
