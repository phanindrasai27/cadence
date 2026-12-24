# schema.lock.json, the either/or rule, and the lock's blind spot

Written 2026-12-24 before the lane expired. Nothing here is built.

## 1. schema.lock.json

**Why it exists.** A schema's identity is its digest, not the `$id` it calls itself. Two documents
in circulation both said `protocols-2.4.0.json`: `24b34cdd...` in the app's repository, and
`1665a774...`, which is on no branch of that repository and reached the library lane as a build
artefact. The version pin in `validate.py` reads `$id`, which is a string inside the file it is
meant to pin, so it cannot tell those two apart. Measured: removing `minItems`/`maxItems` from
`window_min` while keeping `$id` and the canonical bytes gave `ok: 23 protocols, 0 warning(s)`.

**Shape, one per tree, same name in both:**

```json
{"$id": "https://setlist.app/schemas/protocols-2.5.0.json",
 "schema_version": "2.5.0",
 "sha256": "<digest of protocols.schema.json in this tree>"}
```

**Half local.** `check_schema_agreement` in `validate.py` compares its own schema file's digest
against its own manifest, next to the existing `SCHEMA_SHA` constant, and fails on a mismatch. This
catches an in-place loosening or a swap where it happened. The constant stays as well: it costs
nothing and it is the same check for a tree that has not adopted the manifest yet.

**Half cross-tree.** One CI step diffs the two manifests. That is the only thing that can see across
trees, because each tree validates against its own copy of the contract and no check reads the
other's file. After a bump it reports `2.5.0 / <digest>` on one side and `2.4.0 / 1665a774` on the
other. A bump alone fails nothing: it gives the divergence a different name, which a human diffing
`$id`s will see and no program will.

**Not a constant in `validate.py` alone.** Both trees hold a copy of that file, so a constant pins
one tree's copy and nothing else, and it becomes a second copy of the version string that two trees
can silently disagree about. The manifest is a value a human or a diff step can read from either
side, which is the entire requirement.

**What it was waiting for, and why it now has a date.** It was waiting for a version that is real,
and that was waiting on #93's `per_week` decision. That decision was made on 2026-12-24: `per_week`
stays, because `dose_basis.per_week_minutes` is a grade that exists for `cold.exposure` on main
today and a grade needs a number to be the grade of, and on main that number lives only in the prose
of `practice.frequency`, where nothing can check it. So the version the manifest was waiting for is
the one being made tomorrow. **Do not build the manifest before that commit exists**: a manifest for
a version that never ships is the same defect as a lock naming a tree nobody ships.

## 2. The either/or rule, for tomorrow

`frequency` leaves `practice.required`, so an entry can now say how often it happens in two ways and
the schema cannot express the conditional. The validator can. Three lines, placed in the `practice`
block **after the `per_week` checks**, so `graded` is already in scope:

```python
has_frequency = bool((practice.get("frequency") or "").strip())
if not has_frequency and "per_week_minutes" not in graded:
    err(f"{pid}: carries neither a frequency nor a graded per_week; one of the two has to say how often")
```

Same shape as the duration/window pair already in the file: derive a boolean from the data, then
require the counterpart. It belongs in `validate.py` rather than the schema precisely because the
schema checker implements a subset of keywords and has no conditional.

## 3. Two things that ride along and are not mine

- **The schema bytes change, so `SCHEMA_SHA` moves in the same commit.** This is the rule doing its
  job, not an obstacle. `ac4ef4c` did it correctly when `pooled_range` landed.
- **The app's parser must accept a missing `frequency`.** That is the app lane's, and it is the one
  that will break silently if nobody tells it: a data file that stops carrying a required field is
  fine for the validator and fatal for a parser that assumed it.

## 4. The lock's blind spot

**I would not ship `grades.lock.json`'s `pending` and `not_in_tree` lists without a second pair of
eyes.** A wrong entry in either stops covering a number while the check stays green, and that is the
one failure mode a lock cannot catch in itself: the lock is the record of what to compare, so a
mistake in the record looks exactly like agreement.

## Why this is here

It was written by the validator lane in its last ten minutes and existed only in a message. It is a
design document, not a commitment: the manifest stays unbuilt until the commit that makes the version
real, which is the `per_week` job.

It sits beside `grades.lock.json` on purpose, because section 4 is about that file as much as about
the one it proposes. The sentence worth reading twice: **a lock is the record of what to compare, so
a mistake in the record looks exactly like agreement** - which is why a second pair of eyes on
`pending` and `not_in_tree` is the only control that works there, and why it cannot be a check.
