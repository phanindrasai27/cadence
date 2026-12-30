# Third-party material in `library/`

Cadence's own code is MIT (see the repository `LICENSE`). The files in this
directory are not all ours, and this file says exactly which are whose.

## Exercise records: Free Exercise DB — Unlicense

`library.json` is built from [Free Exercise DB](https://github.com/yuhonas/free-exercise-db)
(`dist/exercises.json`, 897 exercises), released into the public domain under
[The Unlicense](https://unlicense.org). Names, categories, levels, equipment,
muscles, forces, mechanics and instructions come from it.

Its README adds a warning about the *images* in that repository: "Do not assume
they are public domain; review copyright ownership before using them in
commercial or public-facing projects." That warning is the reason none of those
images are here. See "What we did not ship" below.

## MET values and movement patterns: MoveKit — CC BY 4.0

Where MoveKit's index has the same movement, the MET and the movement pattern
come from it. Attribution: **Exercise data by MoveKit, movekit.com**, licensed
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

300 of the 897 exercises carry a MoveKit MET (`"metSource": "movekit"`). The
other 597 carry a documented default (`"metSource": "default"`) from the table in
`tools/build_library.py`: strength compound 5.0, isolation 3.5, stretching 2.3,
plyometrics 7.0, olympic lifting 6.0, strongman 6.0, powerlifting 5.0, and cardio
by mode (run 8.3, cycle 7.0, row 7.0, jump rope 10.0, swim 6.0, walk 3.8). Those
defaults are coaching values, not measurements.

## Start and end drawings: Everkinetic — CC BY-SA 4.0

`exercises/ek-*.webp` are derived from [Everkinetic](http://everkinetic.com) by
Greg Priday, published at [github.com/everkinetic/data](https://github.com/everkinetic/data)
under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).

What we changed: the source PNGs are black-on-white; we converted each drawing to
white-on-transparent, cropped both frames of a pair to a shared bounding box so
the figure does not jump between them, scaled to 512x512 and re-encoded as WebP.
The result stays CC BY-SA 4.0. Credit: **Exercise illustrations by Everkinetic,
CC BY-SA 4.0.** The app shows this line next to any drawing with
`"artSource": "everkinetic"` or `"artSource": "everkinetic-similar"`; the second is Everkinetic's
nearest drawing, found by a close name match rather than an exact title, and the screen says so
beside the credit.

148 Everkinetic drawings cover 166 of the 897 exercises. Nothing else from that
project is redistributed here.

## Pictograms: ours — MIT

`exercises/pg-*.webp` are drawn by the pipeline in `tools/rig.py` and
`tools/poses.py`, from joint angles we authored. No third-party material is
involved; they carry the same MIT licence as the rest of the code. They are the
fallback for the 731 exercises Everkinetic does not cover, so that every exercise
in the library still shows a start and an end.

## What we did not ship, and why

- **Free Exercise DB's photographs.** Unlicensed; see above. Their maintainers
  say so themselves (issue #13, open since 2024, and an issue titled "Replace the
  exercise pictures, whose rights are not known").
- **MoveKit's preview clips.** Watermarked evaluation previews, licensed for
  development only. No MoveKit media is bundled or linked.
