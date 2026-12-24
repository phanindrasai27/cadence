# The 1.0.0 library reading: a spec for work that was dropped

Status: draft, written to survive a rebase that dropped the code. The implementation was
`0134aa4` on the branch in `cadence-sweep-r20.bundle`; it is not in this branch and not on
main. This document is what a lane needs to re-apply it against main's parser and the
sheet that displays it, and why it is worth doing at all.

## The principle it was built on

The library is the source of truth for what the app says. The app's parser has one job
that matters: carry what the library carries, and refuse to guess. Every object in the
schema is closed (`additionalProperties: false`), so an unknown key is a load error
rather than something to ignore. That is the detector that caught the 1.0.0 migration in
the first place: the tree moved, the parser's key sets had not, and the app would have
shipped with no protocols at all.

Dropping a field is the quiet version of the same failure. A field the parser does not
read is a field the screen cannot show, and a number whose basis was dropped is a number
shown as if it had none.

## Field by field

What the 1.0.0 reading did, what main's parser does now, and what is still missing.
"Main" here is `272fa27`.

| Field | Where | Meaning | Main now | Still missing |
| --- | --- | --- | --- | --- |
| `dose_summary` | root | The library's generated line about the whole library, shown as written and never recomputed | Read | Nothing |
| `condition_vocabulary.conditions` | root | The only conditions the library may route, in its own words | Not read, and not in the root key set | The field, its key, and a closed check that a protocol's contraindication names a condition from this list |
| `evidence_scale[].label` / `definition` / `what_it_means` | root | What the library itself says each tier means | Only the id is kept; the rest is thrown away | The meanings, so the sheet can explain a tier in the library's words instead of hardcoding labels |
| `contraindications[]` | protocol | `{condition, action, note}`: ask a clinician or skip, as the library words it | Not read, and not in the protocol key set | The list, the key, and the closed check above |
| `dose_basis` | practice | Per graded number: `{basis, verified, verified_note, source_key, effect_size_note}` | Read, and closed more strictly than mine: `DOSE_BASIS_KEYS` and `DOSE_KEYS` | Nothing, except that main's `note` and my `verified_note` rule should be reconciled (see the rules below) |
| `window_is_dose`, `window_note` | practice | Whether the window is a time he states or a placement the app chose | Read | Nothing |
| `effect_size_note` | practice and per dose | Set where the open question is how much, not whether | Read on the dose, not on the practice | The practice-level one, if the library carries it there |
| `per_week` | practice | Frequency as a number when the library gives one | Not read, and not in the practice key set | The key and the field; the scheduler can then use a number rather than parsing `frequency` prose |
| `paper.key` | evidence.papers | 2.4.0 files a paper by `key` where 2.3.0 used `id` | Read, both names | Nothing |
| `disclosure.key` | evidence.disclosures | Same rename for the paper a disclosure points at | Read, both names | Nothing |
| `source.key` | sources | Same rename for a source | Read | Nothing |
| `covers[]` tokens | evidence.disclosures | What a disclosure is allowed to say it covers | Accepted as free strings | The closed token set (see below) |

## The five rules, not just the field names

1. **Closed key sets are the contract.** Each object's key set lives next to the parser
   and is the thing that turns a schema change into a load error. Keep them in one place,
   make them `internal` so a test can assert against them, and never widen one without a
   line saying which schema version needed it.
2. **`covers` is a closed vocabulary.** Six current tokens (`authorship`, `funding`,
   `sample`, `design`, `registration`, `peer_review`) plus five legacy ones the shipped
   2.x data still uses (`industry_funding`, `author_overlap`, `retrospective_registration`,
   `methods_disputed`, `published_reply`). A token outside the set is a load error. The
   legacy five carry a comment to delete them when the tree's data moves, so they do not
   become permanent.
3. **`methods_read` must say what the methods said.** A basis verified at
   `methods_read` with no `verified_note` is a claim of diligence with nothing behind it,
   so it is a load error. `verified` is closed to `abstract_read`, `methods_read`,
   `unverified`.
4. **A disclosure with no paper is a load error.** The library's own ruling is that an
   unattributed disclosure is the thing this file exists to prevent. Main keeps this.
5. **Tier meanings come from the library, not from the app.** The sheet shows the
   library's label for a tier and, when asked, its own sentence about what that tier
   means. Hardcoded labels drift the moment the library renames a tier.

## The contract test, and why deleting it was a mistake

`ProtocolSchemaContractTest` read the schema's declared property names and asserted that
the app's closed key sets accept every one of them, so a library carrying a declared field
could not fail to load. It was falsified once by adding `definitely_not_a_key` to a key
set, watching it go red, and restoring it.

I deleted it in the rebase on the reasoning that main's parser no longer reads
`condition_vocabulary` and `contraindications`, so a test about those keys was testing
nothing. That reasoning is right about the parser and wrong about the consequence: a key
set that rejects what the schema declares is a load failure whether or not anything reads
the field. The sweep lane kept the test and it immediately found that the app's key sets
rejected both fields. Two branches would have shipped different apps, and the test was the
difference. Re-apply it first, before the fields, so it fails and then passes.

## How to re-apply it

1. Re-instate `ProtocolSchemaContractTest` against main's parser and let it go red. It
   should name `condition_vocabulary`, `contraindications` and `per_week`.
2. Widen the key sets for exactly those three, with the schema version in the comment.
3. Add the data classes and the parse: `ConditionVocabulary` (a list), `Contraindication`,
   `EvidenceMeaning`, `perWeek: Int?`. Carry them on `ProtocolLibrary` and `Protocol`.
4. Add the two closed checks: a contraindication's `condition` must appear in the
   vocabulary; `covers` must be in the token set. Both are load errors, not warnings.
5. Make the key sets `internal` so the contract test can read them, and keep the test's
   falsification note in the file: a contract test nobody has broken is a test nobody knows
   the shape of.
6. Display, in the sheet: safety above the claim, never behind a tap; the tier's library
   label once for the entry and once per claim in parts, which is deliberate because a
   sub-claim can be graded differently; the dose basis as a label plus one second line;
   contraindications in the library's own words with the action beside the condition.

Steps 1 to 5 are core and belong to whoever owns `core/`. Step 6 is the sheet, which is
the UI lane's file; it needs the fields before it can show them, so it follows.

## What I would change from the original

- `per_week` was read but not used by the scheduler. Reading a number nothing uses is the
  same species of mistake as dropping one: it looks like support.
- `contraindications` should be required, not optional, once the tree's data carries it on
  every protocol that needs one. Optional fields are how a library quietly loses them.
- The five legacy `covers` tokens should be deleted in the same change that moves the data,
  not left as a comment for later.

## Provenance

- Implementation: commit `0134aa4` on branch `sweep2` in `cadence-sweep-r20.bundle`.
- Original tests: `ProtocolSchemaContractTest`, and the sheet assertions in
  `ProtocolSheetTest` (deleted in the rebase for the same reason the contract test was).
- Main's parser at the time of writing: `272fa27`, `core/src/main/kotlin/dev/cadence/core/Protocol.kt`.
