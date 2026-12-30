#!/usr/bin/env python3
"""The rules that decide whether an Everkinetic plate is this movement.

    python3 library/tools/test_art_map.py

These are cases rather than a sweep: each one is a pair the data actually contains, or contained,
and the answer a reader looking at the drawing would give. They run against `build_library.py`
itself, which is the only place the answer is visible - the shipped record only carries the
result, and a record that has no plate at all carries nothing to check.
"""
import importlib.util, os, sys

spec = importlib.util.spec_from_file_location(
    "build_library", os.path.join(os.path.dirname(os.path.abspath(__file__)), "build_library.py"))
bl = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bl)

CASES = [
    # (record name, plate title, record category, same movement?, why)
    ("Pushups", "Push Ups", "strength", True, "the same movement, spelled with a space"),
    ("Pushups (Close and Wide Hand Positions)", "Push Ups", "strength", True,
     "the same movement; the parenthetical is a hand position, not another movement"),
    ("Incline Cable Chest Press", "Decline Chest Press", "strength", False,
     "incline is not decline"),
    ("Sit Squats", "Side Squats with Barbell", "stretching", False,
     "one letter apart and two different movements"),
    # A stretching record is never the same movement as a plate whose title names no stretch,
    # unless the two names are the same words. Without this, the plate rule has one claimant for
    # the Iron Cross plate and nothing to disagree with.
    ("Iron Crosses (stretch)", "Iron Cross", "stretching", False,
     "a stretch is not the dumbbell lift of the same name"),
    ("Ankle Circles", "Ankle Circles", "stretching", True,
     "a circle drill drawn as a circle drill, whatever the category"),
    ("Knee Circles", "Knee Circles", "stretching", True, "the same, and it must not be lost"),
]

def main():
    failures = 0
    for record, plate, category, expected, why in CASES:
        got = bl.same_movement(record, plate, category)
        ok = got == expected
        failures += 0 if ok else 1
        print(("PASS " if ok else "FAIL ") + f"{record!r} vs {plate!r} ({category}): "
              f"expected {expected}, got {got} - {why}")
    print(f"{len(CASES) - failures} of {len(CASES)} cases pass")
    return 1 if failures else 0

if __name__ == "__main__":
    sys.exit(main())
