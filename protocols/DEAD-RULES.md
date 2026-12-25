# Dead rules

The merged validator has one rule per thing. This file records every rule that
was removed or that remains in the file but can no longer fire, with the reason,
so that nobody later reads an unreachable branch as protection.

Two facts drive all of it:

1. `validate.py` now checks the data against `protocols.schema.json` first
   (`schema_check.check`) and **stops there if the data does not conform**. The
   semantic pass assumes a schema-valid library, because it reads fields the
   schema requires.
2. The schema was closed in this merge: `additionalProperties: false` on every
   object, enums for every vocabulary, `required` on every field the code reads,
   and patterns on keys, DOIs and timestamps.

So any semantic rule that restated a schema constraint became unreachable the
moment the schema started enforcing it.

## 1. Deleted from the guard line's validator (26 rules)

Each line below is gone from `validate.py`. The constraint still holds; the
schema states it.

### `check_paper` (7)

| Deleted rule | Now owned by |
| --- | --- |
| paper entry is not an object | `papers[].type: object` |
| paper has an empty citation | `papers[].citation.minLength: 1`, restored from main's 2.3.0 in this revision |
| paper has no key | `papers[].required: [key, citation]` |
| key must be lower-case letters, digits and hyphens | `papers[].key.pattern` |
| requires_disclosure must be a list | `requires_disclosure.type: array` |
| disclosure topic must be a lower-case token | `requires_disclosure.items.enum` (six tokens) |
| malformed DOI | `papers[].doi.pattern` |

Kept: empty citation, non-http url, established needs a url or a DOI. The schema
cannot say "empty" for a citation it does not constrain by length, and `format:
uri` is ignored by the checker, so the http(s) rule is the only thing that
actually holds a url to a shape.

### `check_disclosures` (8)

| Deleted rule | Now owned by |
| --- | --- |
| disclosures must be a list | `disclosures.type: array` |
| disclosure is a bare string | `disclosures.items.type: object` |
| disclosure entry is not an object | same |
| disclosure has an unknown key | `disclosures.items.additionalProperties: false` |
| disclosure has no key | `disclosures.items.required: [key, covers, text]` |
| covers must be a list | `covers.type: array`, `minItems: 1` |
| covers topic must be a lower-case token | `covers.items.enum` |
| disclosure text is N characters, needs at least 40 | `text.minLength: 40` |

Kept: names a cited paper; covers a topic that paper declares; the text names
the topic it covers; every declared topic is covered. These are the rules no
schema can state, and they are the reason the layer exists.

### `check_claim_tiers` (3)

| Deleted rule | Now owned by |
| --- | --- |
| claim_tiers must be a list | `claim_tiers.type: array` |
| claim_tiers entry is not an object | `claim_tiers.items.type: object` |
| claim tier is not in evidence_scale | `claim_tiers.items.tier.enum` |

Kept: a sub-claim never outranks its parent, and the headline takes the tier of
its strongest part. Ordering is not expressible in JSON Schema.

### `check_if_missed` (5)

| Deleted rule | Now owned by |
| --- | --- |
| if_missed must be an object | `if_missed.type: object` |
| if_missed carries an unknown key | `if_missed.additionalProperties: false` |
| if_missed may not carry `<scheduling key>` | same |
| if_missed.action is not in the closed set | no longer an enum: the action is a string in the schema and the constraint is the scheduling-verb rule below |
| if_missed.action `<x>` schedules a protocol | dead by construction: the allowed action enum and the scheduling verbs are disjoint, so the intersection was always empty |

The lost message is a real loss: the old rule said *why* a key was refused
("nothing in if_missed may place a protocol in the day"), and the schema says
only "unknown key". The guarantee is unchanged, because no scheduling verb is in
the action enum.

Kept: `none` cannot carry a message; any other action must carry one;
`reference_only` must be `none` with an empty message.

### `check_sources` (1)

| Deleted rule | Now owned by |
| --- | --- |
| source has a malformed timestamp | `timestamps.items.pattern` |

The pattern in the shipped schema is main's `^(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9]$`,
which bounds the hours as well as the minutes and seconds. My 2.0.0 line had
`^[0-9]{2}:[0-9]{2}:[0-9]{2}$`, and that is not strict: it accepts `99:99:99`.
Relative to main it was a widening, it never showed up in a test because the
data is clean, and it is replaced. The one entry that did not fit any `HH:MM:SS`
pattern, `travel.jetlag`, carried four chapter marks written `23:00` through
`42:50` beside a fifth written `01:02:40`; those four are normalised to
`00:23:00` through `00:42:50` in the data commit.

### `check_provenance` (2)

| Deleted rule | Now owned by |
| --- | --- |
| papers must be a list | `evidence.papers.type: array` |
| disclosures must be a list (second site) | `evidence.disclosures.type: array` |

### Constants deleted with them

`MIN_DISCLOSURE_CHARS` (now `minLength: 40` in the schema), `TIMESTAMP` and
`OFFSET` (now `timestamps.items.pattern`), `SCHEDULING_KEYS` and
`SCHEDULING_ACTIONS` (now the closed `if_missed` object and its action enum).

## 2. Still in the file, unreachable in the merged tree: the library loop's rules

These are the library loop's own semantic rules. They are kept in place because
they are not mine to delete. Every one of them is unreachable **in the merged
tree**, for one reason: the merged schema reports the condition first and the
semantic pass does not run.

That claim is about the schema shipped with this merge. It is not true of the
schema in the .24 tree, and the library lane was right to check: the .24 schema
leaves `protocols[]`, `sources[]` items and `contraindications[]` items open, so
in that file the unknown-key rules are the only thing closing them. The merged
schema closes all three levels, which three mutation cases now prove rather than
assert:

| Case | Input | Refused by |
| --- | --- | --- |
| M21 | a protocol grows `substitute` | `schema: library.protocols[0]: unknown key 'substitute'` |
| M40 | a source grows `timestamp` | `schema: library.protocols[0].sources[0]: unknown key 'timestamp'` |
| M41 | a contraindication grows `severity` | `schema: library.protocols[13].contraindications[0]: unknown key 'severity'` |

The merge does not depend on which file closes them: `check_schema_agreement`
refuses to run at all if `protocols[]`, `sources[]` or `contraindications[]` is
open, so an open schema shipped beside this validator fails closed rather than
silently losing the check.

**Agreed split, 2026-12-23.** The library lane closes those three levels in its
own schema, then deletes nine of the twelve plus `dose_basis names an unknown
field`, and keeps the duplicate-source-key pair, because JSON Schema cannot
express uniqueness on a property value. Deletion is a follow-up commit, not this
one.

**Proof that the deletion is safe, run 2026-12-23 23:27.** `delete-dead-rules.py`
produces `validate.nodead.py` with all twelve removed. On the merged data:

| | merged | twelve removed |
| --- | --- | --- |
| **rules credited as fired by a named case** | **53** | **53** |
| **data outcome: conformance cases agreeing** | **43 of 43** | **43 of 43** |
| rules counted | 103 | 91 |
| mutations rejected on their own rule | 65 | 65 |
| review lane cases differing | 0 of 16 | 0 of 16 |
| fuzz cases | 284, no holes | 284, no holes |

The first three rows are the argument, in order. Proven coverage holds: not one
case that fires a rule stops firing. The data outcome does not move: the
conformance suite still agrees 43 of 43, which it could not if any of the twelve
had been load-bearing for a real entry. And the rule count falls. Rule count
down, coverage held, data unchanged: a tightening. Without the second row it is
a tidy-up, and without the first it is a loosening. A rule count that falls while proven coverage
holds is a tightening; a rule count that falls and takes coverage with it is a
loosening wearing the same clothes. The script refuses to guess: it stops if a
message fragment is not unique, or if a rule is not guarded by an `if`.

| Rule in the file | Why it cannot fire |
| --- | --- |
| `missing field <key>` (14 required protocol fields) | `protocol.required` |
| `practice missing <key>` | `practice.required` |
| `optionality <x> not in OPTIONALITY` | `optionality.enum` |
| `evidence tier <x> not in evidence_scale` | `evidence.tier.enum` |
| `source kind <x> not in KINDS` | `sources[].kind.enum` |
| `source without url` | `sources[].required` includes `url` |
| `every source needs a key` | `sources[].required` includes `key` |
| `no sources` | `sources.minItems: 1` |
| `contraindication action <x> must be ask_a_clinician or skip` | `contraindications[].action.enum` |
| `dose_basis.<field> basis <x> not allowed` | `dose_basis.*.basis.enum` |
| `dose_basis names an unknown field <f>` | `dose_basis.additionalProperties: false` |
| `role <x> not in ROLES` | `slots[].role.enum` |

What is not defensible is leaving twelve rules that look like protection and
cannot fire, which is why the deletion is agreed and only its timing is open.

## 3. Reachable rules with no case naming them

`coverage.py` reports **138 rules, 66 credited as fired by a case that names
them, 72 unproven** (`python3 protocols/tests/coverage.py` on `b20f742`,
2026-12-24, the same result twice).

**72 of 138 rules have no case that names them.** That is the largest honest gap
in this suite, and it is stated here, in the file someone reaches when asking what
the validator still holds, rather than only inside a script's docstring: a reader
who assumes the suite covers the validator should meet the number before the
assumption.

The figures this section carried before - 102 rules, 53 credited, 49 unproven -
were from the merged validator of 2026-12-23 and stopped being true when the
window block and the schema digest check landed. A number in a document is a claim
with a date, and this one now carries its date and the command that produced it.

Treat 72 as an upper bound on the gap, not a measurement:
the counter matches a rule's message text against each case's output and
undercounts. Two examples: `requires a disclosure covering …` (line 154) is
fired by case L11 and `if_missed properties and the validator disagree` (line
347) is fired by M19, and neither is credited.

The genuinely untested reachable rules are mostly of two kinds: branches that
need a second malformation to reach (a `reference_only` entry inside a phase
slot, a conflict that is not a protocol id), and message variants of rules whose
other branch is tested (a lock that lists a paper no entry cites, a dose summary
that is missing its sentence).

Nothing reads this document: `validate.py`, `run_all.py` and `build.py --check` all stay green when
it is deleted, which was measured rather than assumed. So a rule that is deleted has to be deleted
here by hand, and nothing will remind anyone. A document whose subject is rules that no longer exist
cannot be tested without testing prose, so this line states its own untestedness rather than implying
a guard it does not have.

## 4. The two one-line edits

`validate.py` line 158 in the .24 tree crashed on the disclosure objects
(`'dict' object has no attribute 'lower'`). The one-line repair is
`d.get("text", "").lower()` inside the existing generator.

I did not do that. I removed the rule and replaced it with a structured rule in
the provenance layer, because with disclosures as objects the string rule can
only ever see the whole object and would have to be rewritten anyway: it asks
"does any disclosure mention industry funding", when the question is now "does
the paper that requires a funding disclosure have one that names funding". That
is `check_disclosures`, and it covers the Brown case by construction. If you
want the minimal diff instead, the one-line version is above and the merge
stands without the deletion.

The second edit is one line as asked: `verified` may be `methods_read`
(`{"abstract_read", "methods_read", "as_described"}` in the whitelist, and the
same three values in the schema's `verified` and `verified_guard.value` enums).

## 5. The schema in this archive

The archive ships one `protocols.schema.json` at `$id`
`https://setlist.app/schemas/protocols-2.4.0.json`, and the data declares
`schema_version` 2.4.0.

**The two lines are divergent, not a lineage.** Main's 2.3.0 and my 2.0.0 were
built from the same 1.0.0 file and then went different ways. Mine added
contraindications, dose_basis, per_week (removed by #66, which deleted the key and the four
validator checks that policed it, because no protocol carried it and the app never accepted
it; restored on 2026-12-25 as `per_week_minutes`, one number rather than the library's
session-count object, because cold.exposure's eleven minutes is a graded dose with no field to
live in), window_is_dose, condition_vocabulary and dose_summary, closed every object, and
renamed the paper and disclosure fields.
Main's added a range-checked timestamp pattern, a citation length floor and a
`variants` flag, and kept the old names. Reading the version numbers as a
lineage is what made this look like three minor versions of lost work; it was
two files that had never met. 2.4.0 is above both so that neither line is
silently reissued as the other.

**What came back from main, restored in this revision:**

| Path | Main 2.3.0 | What was wrong in 2.0.0 |
| --- | --- | --- |
| `sources[].timestamps.items.pattern` | `^(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9]$` | mine accepted `99:99:99`. Looser, not stricter, and invisible while the data is clean |
| `papers[].citation.minLength` | `1` | mine had none; the semantic rule that covered it is deleted, because the schema now owns it |
| `variants.additionalProperties` | `false` | absent from mine |

The `variants` line is worth a note: on an array the keyword does nothing, and in
2.3.0 it sits on the array while `variants.items` stays open. The shipped file
carries it in both places, so the path exists for anyone diffing the two files,
and the closure that actually bites is the one on `items`.

**What stays mine, because it is the merge's subject:**

| Path | Main 2.3.0 | Shipped | Why |
| --- | --- | --- | --- |
| root `additionalProperties` | `true` | `false` | unknown root keys were the last thing no layer checked. Both .20 and .21 carry exactly the seventeen declared keys |
| `papers[]` | `id` | `key`, required | the data carries `key` on all seventeen papers, and the whole provenance layer resolves through it. This is the `sources[].key` mistake a second time |
| `disclosures[]` | `paper_id` | `key`, required | same rename, same reason |
| `sources[]` | no `key` | `key`, required | the data carried it, `dose_basis.source_key` resolved through it, and the validator checked its uniqueness while the schema did not know it existed |
| `variants[]` | `source_key` optional, items open | required, items closed | the lane's own variant rule reads it |
| `disclosures[].covers` | pattern | enum of the six tokens | a pattern accepts tokens no wording rule exists for |
| `disclosures[].text` | `minLength: 1` | `minLength: 40` | a disclosure is a sentence, not a checkbox. This is the one addition not on the agreed list, and the failure mode is named: a short but legitimate disclosure is refused by name |
| `if_missed.action` | 13-value enum | a string, constrained semantically | the vocabulary is descriptive and grows every time a protocol offers a different fallback, so an enum is a list someone maintains rather than a contract. What is enforced instead: no action may name a scheduling verb, `none` cannot carry a message, any other action must carry one, and a reference-only entry must be `none` with an empty message. The contraindication `action` keeps its two-value enum, because two meaningful values is a vocabulary and not a list |
| every other object | open | closed | see section 2 |

**The lock refuses `null`.** `papers.lock.json` requires a `requires` list on
every entry, and `requires: null` is an error with its own message: null is not
an empty list, and a lock that distinguishes unknown from empty is better than
one that collapses them. A paper with no required disclosures writes `[]`. This
is a deliberate contract rather than a side effect, and the message says so.

**The .34 file, folded in.** The migration lane's schema at 2026.12.23.34 carries
`$id` 2.0.0 and five descriptions the 2.4.0 line did not have; all five are in the
shipped file. Three values still differ and each is a tightening kept on purpose:
the closed root, `papers[].key` required and `variants[].source_key` required. The
one value that differs in the other direction is the timestamp pattern: .34 carries
`^[0-9]{2}:[0-9]{2}:[0-9]{2}$`, the loose one, while main's 2.3.0 has the
range-checked pattern that ships. The .34 data passes the range-checked pattern, so
the stricter one costs nothing and stays.

**The data commit is a conversion, not a version bump.** Main's own data does not
validate against this schema at all: it carries `paper_id`, `id`,
`industry_funding`, no `sources[].key`, and `MM:SS` timestamps. The migration
renames the fields, converts the four string disclosures into objects, adds
`requires_disclosure` to the three papers that need it, gives brown-2022 its DOI
and URL, moves six entries from `none` with a message to `guidance_only`, and
normalises four chapter marks. Reverting it alone would leave data this schema
refuses, which is the point of keeping it in its own commit.

**One finding this produced.** The four non-conforming timestamps and the
undeclared `sources[].key` both sat in a tree whose own check reported ten green
stages, because no pipeline there applied the schema to the data. A green result
measured rules and was read as conformance. `schema_check.py` becomes a step in
that pipeline so the distinction stops being possible.

## 6. Keywords the checker does not implement

`check()` judges data against the keywords it knows. Everything else is either
declared harmless or refused outright, and the two are kept apart on purpose.

**Known and ignored, because they are not constraints:** `$schema`, `$id`,
`title`, `description`, `definitions`, `format`. A schema may carry these and
nothing is weakened, except `format`, which draft-07 leaves to the implementation
and which this one does not check: a `format: uri` is a comment, not a rule. Where
a format matters, the schema states a `pattern` instead.

**Not known at all, so `schema_problems` refuses the schema (17).** These split
into two groups that fail the same way today and would behave differently if they
were ever added to `check()`:

| Annotation-only, harmless but refused today | Constraint keywords, which `check()` alone would silently ignore |
| --- | --- |
| `$comment`, `default`, `examples`, `readOnly`, `writeOnly`, `contentMediaType`, `contentEncoding` | `not`, `contains`, `additionalItems`, `dependencies`, `propertyNames`, `minProperties`, `maxProperties`, `exclusiveMinimum`, `exclusiveMaximum`, `multipleOf` |

The first column is refused only because it is not in the known set. If the library
ever wants `default` or `examples` in its schema, the fix is one line: add them to
`IGNORED`, and nothing about the data changes.

**Why failing closed is safe here.** `validate.py` runs `schema_problems` before it
judges any data, so a schema carrying one of the seventeen is refused with the
keyword named rather than quietly weaker than it reads. The only way to be judged
against a schema without that guard is to call `check()` directly, and the shipped
callers do not: `validate.py` runs the guard itself, `contraindication-rule.py`
uses `check_strict`, and `schema_conformance.py` calls `check()` on purpose,
because testing one keyword at a time is what that suite is for.

The list is a contract between two lanes now, not an implementation detail: the
library's data is the first data file this schema judges that was written by
someone who did not have the schema. Nothing in the list is implemented on
speculation, and adding semantics nothing needs is how a validator grows a second
meaning.

## 7. Two checks the rebase drops, and a rule for writing cases

**Dropped: the validator's configuration self-checks.** Main's `validate.py` carries
two messages that check the validator against itself: "allowed if_missed keys
include scheduling fields" and "if_missed actions also listed as scheduling". They
existed because the if_missed vocabulary used to be two lists in the validator, one
of allowed actions and one of scheduling verbs, and a list can contradict another
list. In the merged file the vocabulary is a string in the schema and the
scheduling rule is a prefix test on that string, so there is no configuration left
to disagree with itself. The two checks are dropped in the rebase, and this is the
reason: they were replaced by a stronger shape, not lost. A reviewer seeing two
checks disappear should read this paragraph before asking where they went.

**A rule for writing cases.** A case should name the property it wants broken, not
the keyword that happens to be unimplemented today. Three cases broke this week
because the thing they named moved underneath them:

| Case | What it named | How it broke |
| --- | --- | --- |
| m39 | `covers == ["funding"]` | the data gained `design`, so the assert fired and the suite ended |
| M44 | the first occurrence of a count | the sentence stated the same count twice, so replacing one left it stated |
| M38 | `oneOf` as an unimplemented keyword | the checker learned `oneOf`, so the case tested nothing and passed |

None of the three was wrong when written and all three stopped being evidence the
moment something they assumed changed. A case that names a property survives the
data moving; a case that names an instance of it does not.

## walk_closed, replaced by schema_check.check (merge, 2026-12-24)

main's `walk_closed` refused a key the schema does not declare, wherever the schema
closes an object, by walking the data against the schema's own property lists. It is
deleted from the merged file. `schema_check.check` enforces the same keyword
(`additionalProperties: false`) as one of the schema's keywords, so keeping both meant
every unknown key was reported twice, by two mechanisms, and duplicate reports are how
a real finding gets lost in noise. One mechanism that reads the schema also beats two
where one reads a hand-kept list of paths, because the hand-kept list is the artifact
that goes stale when someone adds a nested object and forgets the list. `CLOSED_OBJECTS`
stays: it is now the record a reviewer reads rather than an input to a walker.

Deleting a main function needed proof on input, not argument. `levels.py` runs main's
`walk_closed` verbatim (imported from d51637d's file) with one line added to record
every object node it reaches, checks that traversal produces the same messages as
main's on clean and on dirty data, then puts an undeclared key into each closed object
it reached, one at a time, and asks `schema_check` whether it refuses it by name.

    281 closed object levels reached, 281 refused by name, 0 missed
    definitions.dose_basis_entry, reached only through a $ref: refused

If a level had been missed, walk_closed would have stayed for that level. None was.

## What replaced the two validator-config rules

main's file opened `main()` with two assertions about its own constants: that no
if_missed action is also listed as a scheduling action, and that no allowed if_missed
key is also listed as a scheduling key. Both are gone, by ruling, and this is what
stands in their place.

The constants themselves are still here and still applied to the data:
`ALLOWED_IF_MISSED_KEYS`, `SCHEDULING_KEYS` and `SCHEDULING_PREFIXES`. Every if_missed
object is checked against the allowed keys, every key outside that set is refused, a
key in `SCHEDULING_KEYS` is refused with a message that names scheduling rather than
"unknown key", and every action is checked against the prefix list. So the outcome for
the data is identical to main's: an if_missed object that could place a protocol in the
day fails, and it fails on the data rather than at startup.

What is lost is narrower than it looks. The two assertions could only fire if someone
edited validate.py itself, and what they caught was a constant being added to both
lists at once. Nothing fires now if a future edit adds an overlapping name, so the
protection is a rule of review rather than a check: a key goes in `SCHEDULING_KEYS` or
in `ALLOWED_IF_MISSED_KEYS`, never both, and a new action goes in neither, because the
action vocabulary is a string and the prefix list is what refuses it.

The honest statement of the trade: two assertions that can only fire on a source edit
are not worth a startup failure on every run, and the shape they guarded is now guarded
by the prefix rule, which catches a scheduling verb in an action whatever the lists say.
If someone later wants the assertions back, the place for them is a case in
mutations.py, where a source edit that breaks the shape turns a test red instead of
turning the validator red for everyone running it.

## 6. Reworded, and the old id retired

One rule changed its words rather than its job. The id is a slug of the literal text a
rule prints, so rewording it retires the old id and registers a new one; the case that
fires it still fires it, and the gate sees a rule leave unless the departure is written
down here.

| Old id | Replaced by |
| --- | --- |
| `dose_summary.by_basis is stale; run build.py` | `dose_summary.by_basis is ...; run build.py`, which now prints the basis it found and the basis the data supports, the way the `graded` rule beside it prints both counts |

The check is unchanged in what it refuses, and nothing was withdrawn: the same case still
fires it, and after the lock was regenerated the gate reports 67 rules, 0 gone, 0 added.
What changed is what it tells the reader. A stale `by_basis` used to name a command and
nothing else, so a reader could not tell which basis had moved.
