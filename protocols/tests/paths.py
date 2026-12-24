"""Where the files live, whether this runs from the tree or from a checkout.

These scripts sit in protocols/tests/ and the files they check sit in protocols/, one
directory up. Every path is resolved from this file's own location rather than from
the working directory, so `python3 tests/mutations.py`, `cd tests && python3
mutations.py`, and a call from the repository root all reach the same files.
"""
import os

TESTS = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(TESTS) if os.path.basename(TESTS) == "tests" else TESTS


def path(name):
    """A file beside the validator, whatever directory this is run from."""
    return os.path.join(ROOT, name)
