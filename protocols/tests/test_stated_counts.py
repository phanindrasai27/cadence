#!/usr/bin/env python3
"""Cases for the stated-counts check's own refusals.

`run_all.py` runs the check against the tree, which exercises the pass path only: the READMEs
agree with the data and with the suite, so every branch that reports a disagreement stays unread.
A later refactor could loosen the sentence shape back to "a number anywhere near a tier word" and
the tree would stay green until a sentence like "the 4 thin entries" appeared in a document and
failed the build for no reason.

Two kinds of case here, on purpose:

  - the reading and the comparison are driven directly with fixtures, because they are the rule
    and a case that only runs the whole script cannot say which half broke;
  - the suite-size parser is shown refusing a file with no case list, because that refusal is the
    difference between a check that compares the prose to nothing and one that says so.

Standard library only. Exits 1 on a failure.
"""
import importlib
import os
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

counts = importlib.import_module("stated-counts")

DATA = {"Well established": 4, "Plausible": 10, "Thin": 8, "His practice, not evidence": 1}
TOTAL = 23

RIGHT_SENTENCE = (
    "The library ships 4 well established, 10 plausible, 8 thin and 1 his practice, not evidence.\n"
)
RIGHT_TABLE = (
    "| Tier | Count |\n"
    "| --- | --- |\n"
    "| Well established | 4 |\n"
    "| Plausible | 10 |\n"
    "| Thin | 8 |\n"
    "| His practice, not evidence | 1 |\n"
)
WRONG_SENTENCE = (
    "The library ships 4 well established, 11 plausible, 7 thin and 1 his practice, not evidence.\n"
)
TOO_FEW = "The library ships 4 well established and 10 plausible.\n"
A_NUMBER_NEAR_A_TIER_WORD = (
    "The 4 thin entries and the 2 plausible ones are new, and 1 established entry changed.\n"
)
SUITE_RIGHT = (
    "| `mutations.py` | The falsification suite: 72 ways to break the library, each refused on the "
    "rule it names, plus 3 controls that must pass |\n"
)
SUITE_WRONG = (
    "| `mutations.py` | The falsification suite: 32 ways to break the library, every one of which "
    "must be refused, plus a control that must pass |\n"
)
SUITE_NO_CONTROLS = "| `mutations.py` | The falsification suite: 72 ways to break the library |\n"
SUITE_NO_ROW = "| `mutations.py` | A suite that breaks the library on purpose |\n"


class TheSentenceShape(unittest.TestCase):

    def test_a_sentence_that_states_every_tier_is_read(self):
        self.assertEqual(
            {"Well established": [4], "Plausible": [10], "Thin": [8], "His practice, not evidence": [1]},
            counts.read_counts(RIGHT_SENTENCE, DATA.keys()),
        )

    def test_a_table_that_states_every_tier_is_read(self):
        self.assertEqual(
            {"Well established": [4], "Plausible": [10], "Thin": [8], "His practice, not evidence": [1]},
            counts.read_counts(RIGHT_TABLE, DATA.keys()),
        )

    def test_a_number_beside_a_tier_word_is_not_a_count_statement(self):
        # The shape this check must not read as a claim about the library: "the 4 thin entries" is
        # four entries, not four thin ones. Reading it would fail the build for a sentence that
        # says nothing wrong.
        found = counts.read_counts(A_NUMBER_NEAR_A_TIER_WORD, DATA.keys())
        self.assertNotIn("Thin", found, found)
        self.assertNotIn("Plausible", found, found)
        self.assertNotIn("Well established", found, found)


class TheTierComparison(unittest.TestCase):

    def test_a_document_that_agrees_raises_nothing(self):
        self.assertEqual(
            [], counts.tier_problems(DATA, TOTAL, [("README.md", RIGHT_SENTENCE, 3)])
        )

    def test_a_wrong_count_is_named_with_both_numbers(self):
        problems = counts.tier_problems(DATA, TOTAL, [("README.md", WRONG_SENTENCE, 3)])
        self.assertEqual(2, len(problems), problems)
        self.assertIn("says 11 plausible", problems[0])
        self.assertIn("holds 10", problems[0])
        self.assertIn("says 7 thin", problems[1])
        self.assertIn("holds 8", problems[1])

    def test_a_document_that_states_too_few_tiers_is_refused_rather_than_passed(self):
        problems = counts.tier_problems(DATA, TOTAL, [("README.md", TOO_FEW, 3)])
        self.assertEqual(1, len(problems), problems)
        self.assertIn("states a count for 2 of the 4 tiers", problems[0])

    def test_a_sentence_that_only_names_tier_words_fails_the_floor_not_a_count(self):
        # The consequence of the shape above, and the reason it matters: this document states no
        # counts at all, so the check has to say its parse found nothing rather than report four
        # wrong numbers.
        problems = counts.tier_problems(DATA, TOTAL, [("README.md", A_NUMBER_NEAR_A_TIER_WORD, 3)])
        self.assertEqual(1, len(problems), problems)
        self.assertIn("states a count for 0 of the 4 tiers", problems[0])

    def test_a_total_that_does_not_match_the_tiers_is_reported_first(self):
        problems = counts.tier_problems(DATA, TOTAL + 1, [])
        self.assertEqual(1, len(problems), problems)
        self.assertIn("the tiers sum to 23", problems[0])


class TheSuiteSize(unittest.TestCase):

    def test_a_row_that_agrees_raises_nothing(self):
        self.assertEqual([], counts.suite_problems(72, 3, "protocols/README.md", SUITE_RIGHT))

    def test_both_numbers_in_a_stale_row_are_reported(self):
        problems = counts.suite_problems(72, 3, "protocols/README.md", SUITE_WRONG)
        self.assertEqual(2, len(problems), problems)
        self.assertIn("says 32 ways to break the library", problems[0])
        self.assertIn("holds 72 mutations", problems[0])
        self.assertIn("no longer states how many controls", problems[1])

    def test_a_row_with_no_controls_is_reported(self):
        problems = counts.suite_problems(72, 3, "protocols/README.md", SUITE_NO_CONTROLS)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("no longer states how many controls", problems[0])

    def test_a_file_with_no_row_is_reported(self):
        problems = counts.suite_problems(72, 3, "protocols/README.md", SUITE_NO_ROW)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("stated nowhere", problems[0])

    def test_the_real_suite_is_parsed_rather_than_guessed(self):
        mutations, controls = counts.suite_counts()
        self.assertGreater(mutations, 0, "the case list was read as empty")
        self.assertEqual(3, controls, "the three controls the suite runs end to end moved or stopped being controls")

    def test_a_file_with_no_case_list_is_refused_by_name(self):
        # The parser's own refusal: a rename of CASES would otherwise leave the check comparing
        # the prose against nothing and reporting a green run.
        with tempfile.NamedTemporaryFile("w", suffix=".py", delete=False) as f:
            f.write("SUITE = []\n")
            path = f.name
        try:
            with self.assertRaises(SystemExit) as raised:
                counts.suite_counts(path)
        finally:
            os.unlink(path)
        self.assertIn("no CASES list found", str(raised.exception))


if __name__ == "__main__":
    unittest.main(verbosity=2)
