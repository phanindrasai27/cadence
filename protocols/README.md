# Setlist protocol library

The Huberman protocols, as data with provenance, plus the design for how a day is assembled from them.

This is the reference behind the daily screen, not the daily screen. The app shows today's few things; this library is what it draws them from, and what it answers with when someone asks "says who?".

## Files

| File | What it is |
| --- | --- |
| `protocols.json` | The library: 23 protocols, the evidence scale, the day template, the adaptation rules, the exclusions, and the app rules |
| `protocols.schema.json` | JSON Schema for `protocols.json` (draft-07); validates clean |
| `protocols.id-lock.json` | The permanent ids; renaming one is a migration, not an edit |
| `SOURCES.md` | Every protocol mapped to episode, date and timestamp; the papers and how far each was checked; where his guidance changed |
| `DAY-DESIGN.md` | How a day is assembled, two worked examples, the missed-protocol rules, the training-engine interface, and the screen shape |
| `validate.py` | Structural checks, reference checks and the id lock; exits non-zero on failure |
| `mutations.py` | The falsification suite: 72 ways to break the library, each refused on the rule it names or skipped with a reason the data moved, plus 3 controls that must pass |
| `CHALLENGES.md` | What a claim is, what a challenge has to contain, and the twelve rules with what enforces each one |
| `challenge_gate.py` | Judges a pull request against the data: it has to name the claim, the rule, the evidence and the change |

## What is in it

23 protocols across 11 categories: light (3), sleep (4), rest (1), caffeine (2), food (2), movement (2), temperature (1), focus (3), breathing (3), stress (1), substances (1).

Twenty-two are scheduled or offered. One, `supplements.sleep`, is `reference_only`: it records that Huberman describes his own supplement practice, stores no amounts, is never scheduled and never prompted.

Seven things are deliberately excluded, each with a reason and a source: cyclic hyperventilation and breath-holds, sauna, supplement dosing, red-light panels, sun on skin for testosterone, cold for fat loss, and anything medical (sleep apnoea, prescriptions, long fasts).

## Evidence, and why it is on every entry

Every protocol carries a tier, a plain-language summary of what the human evidence actually supports, and the papers with the ones that were only listed in show notes marked as such.

| Tier | Count |
| --- | --- |
| Well established | 4 |
| Plausible | 10 |
| Thin | 8 |
| His practice, not evidence | 1 |

The spread is the point. Morning light, evening light, the caffeine cut-off, walking after meals and alcohol away from bedtime are the ones that hold up; the 90-minute focus block and the caffeine delay are the ones that do not, and the library says so rather than presenting twenty-three equal habits.

## How the app reads it

- Ship `protocols.json` as an asset, for example `app/src/main/assets/protocols.json`.
- Parse with `ignoreUnknownKeys = true`. Fields will be added; ids will not change.
- Dates are ISO `yyyy-mm-dd`. Timestamps are `hh:mm:ss` offsets into the source video.
- A protocol's `practice.anchor` is `wake`, `sleep`, `meal`, `clock` or `free`; `window_min` is an offset range from that anchor, negative before it. Nothing needs a timezone beyond the device's.
- `optionality` decides behaviour: `anchor` is always shown, `core` is on by default and can be turned off, `optional` is offered sparingly, `reference_only` is never scheduled.
- `day.phases` is the template; `day.minimal_day` is the collapse; `adaptation_rules` are the branches; `excluded` and `app_rules` are the constraints on what the app may say.
- The library is data. Nothing in it needs to be copied into Kotlin, and no protocol may be hard-coded in the UI.

## Decisions worth knowing about

1. **His published numbers changed, so the library keeps the versions.** Morning light has four different sets of minutes across 2021-2023. Caffeine delay went from universal advice in 2022 to conditional in 2024. Each entry carries the variants and names the source, and the app defaults to the most recent, most conservative version.
2. **Claims are his; tiers are ours.** `his_claim` paraphrases what he says. `evidence.tier` and `evidence.summary` are a judgment against the literature, and the entry says what would change it.
3. **No doses, ever.** The one substance entry stores no amounts and is never scheduled. That was the constraint and it is enforced by `optionality: reference_only`.
4. **Nothing medical.** No treatment framing, no diagnosis, no protocol that needs supervision. The exclusions list is the evidence that this was a decision rather than an oversight.
5. **A missed day reduces the day.** Three missed anchors collapse to the minimal day, with one line and no guilt. There is no streak that can break.
6. **The library is never the home screen.** One screen, today only, at most three prompts, none after lights down.
7. **The training engine owns the session; this owns the window.** `train.timing` exposes a time window and two conflict rules (cold after resistance, hard training before bed) and generates nothing.

## Extending it

1. Add the protocol to a part file or directly to `protocols.json`.
2. Give it a source with a URL, a date and a timestamp. An episode without a timestamp does not pass review.
3. Run `python3 validate.py`. New ids show as a warning until they are added to the lock, which is deliberate: `python3 validate.py --write-lock` is a decision, not an automatic step.
4. Validate against the schema if `jsonschema` is available.

## Challenging a claim

The library is an argument, and anyone can challenge it. A challenge names the claim, the rule it is testing, the evidence and the smallest change that would settle it; if it carries a change it becomes a pull request against `protocols.json`, and CI judges it. `CHALLENGES.md` has the rules and the twelve ids, `.github/ISSUE_TEMPLATE/challenge.yml` files one, and `.github/workflows/challenge.yml` runs the gate that makes it one. A challenge that only argues is answered, not merged.

## Open questions

These are for the person, not for the code:

- His actual wake time and bedtime, or permission to learn them from the phone. The template is relative, so nothing breaks without them, but the first day will use stored defaults.
- Whether he wants the supplement entry in the app at all. It is reference-only and can be deleted without touching anything else.
- Whether cold exposure is practical for him (a cold shower counts; a plunge does not exist in most Chennai flats).
- Whether he trains in the morning or the evening, which decides the training window and where the cold slot goes.

## Changelog

- **2026.12.23.8**: the library becomes challengeable. `CHALLENGES.md` states the rules, the challenge issue template, the pull-request gate and the workflow judge a challenge, and the mutation suite gains the case that proves a split has to split. Four entries were split where their own evidence summary already admitted the weaker part: `light.morning` (the ten-minute dose), `caffeine.cutoff` (the eight-hour cut-off), `move.morning` (the 90-minute boundary) and `sleep.environment` (the room temperature). The sheet now prints the parts beside the entry's tier.
- **2026.12.23**: first version. 23 protocols from 9 episodes, 6 newsletters and 3 pages, fetched and read on the day of writing. Validator, schema and id lock added.
