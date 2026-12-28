# Challenging a claim

This library is an argument, not a set of instructions. Every claim in it can be challenged by anyone, and the test suite is the referee. This file says what a claim is, what a challenge has to contain, and which rule it is testing.

## What a claim is

A claim is a sentence the app will repeat to someone as true. A protocol is not one claim; it is a bundle:

- the **direction**: morning light entrains the clock;
- the **dose**: ten minutes in a clear sky;
- the **window**: within the first hour of waking;
- the **mechanism**: through the suprachiasmatic nucleus.

A tier belongs to a claim, not to an entry. When an entry carries a number the evidence does not cover, the entry is doing two jobs with one grade, and the weaker half inherits the stronger half's tier. That is the mistake this library is most likely to make, because it is the easiest one to make: the number is the part people act on.

## What every claim must carry

1. **A source.** An episode or newsletter with a date, and a timestamp when the source is an episode; or a paper.
2. **A tier** from the four-point scale in `protocols.json`, with a summary of what the human evidence actually supports and what would change it.
3. **A paper with a DOI or a URL** a reader can open, whenever the tier is `established`.
4. **The paper's conflicts of interest**, disclosed in the entry. The requirement lives in `papers.lock.json`, not in the prose it governs, so it cannot be deleted along with the disclosure.
5. **The departure, where there is one.** If the app does something he does not say, the entry says so in `deviation_from_source`.

## What a challenge is

A challenge says one of those is wrong:

- the tier is too high, or too low;
- the source does not say what the entry attributes to it;
- the number was never measured;
- a conflict of interest is missing;
- the app departs from him and the entry does not say so.

A challenge is not a preference. "I don't like the ten minutes" is not a challenge. "The ten minutes was never a measured dose" is.

## What a challenge has to contain

- the claim, named by protocol id (`light.morning`) and quoted;
- the rule it tests, by id from the list below (`R7`);
- the evidence: a source with a DOI or URL, and the tier you would give the claim;
- the smallest change that would settle it: which field, from what to what;
- what you ran.

## How a challenge is judged

1. File an issue with the challenge template. An argument on its own gets an answer, not a merge.
2. A challenge that carries a change becomes a pull request against `protocols/protocols.json`, or against the validator when the rule itself is the thing that is wrong.
3. CI runs the referee, which is `validate.py`, the mutation suite in `protocols/tests/mutations.py` and `build.py --check` in `ci.yml`. A pull request that changes the data must also name the rule it tests, and the gate in `challenge.yml` fails it otherwise. That is the line between an argument and a change.
4. It merges when the data validates, the mutation suite still rejects every case it is meant to reject, the sheet is rebuilt, and a person has read the tier you propose. CI checks the arithmetic of a tier. Only a reader can check whether the tier is honest, and that is the part worth arguing about.

## Fixing the body after the gate has read it

The gate reads `github.event.pull_request.body`: the description as it stood when that
run started. Editing the description afterwards does not change what the run judged, and
pressing "Re-run failed jobs" does not help, because a re-run re-uses the stored event and
therefore the old text. The failure repeats word for word and it looks as though the gate
is ignoring the section you just added.

Two things produce a fresh read: a new commit on the branch (a `synchronize` event carries
the body as it is now), or closing and reopening the pull request. Push a commit and let
the whole run start again.

Before you push at all, run the gate yourself. It is a pure function of the body and the
list of changed files, so it answers locally in a second:

    python3 protocols/challenge_gate.py --body-file /tmp/body.md --changed-files /tmp/changed.txt

That also catches the section that is present but not yet usable: the evidence section has
to carry a DOI or a URL, not only a named source, and the change section has to name the
field and its new value. #192 was refused twice for exactly these two reasons, and both were
visible locally before the first push.

## Opening the pull request when you cannot push

A challenge that carries a change needs a branch, and the route in `CONTRIBUTING.md` assumes you can clone and push. If you cannot, a fork and an ordinary fork pull request work the same way.

The route that is not a git client is GitHub's upload page, `/<owner>/<repo>/upload/<branch>/<path>`, and it has one behaviour worth knowing before you use it. Files staged in an earlier visit stay staged after a reload, and a later batch with the same names is silently renamed `protocols (2).json`, `AT-GLANCE (2).md`. A commit made at that point adds the renamed files beside the real ones instead of replacing them, and the page says nothing about it. The file list is the only place the names are shown, so the list is what you read before pressing the button, not the button's own label. Afterwards, check the branch rather than the confirmation page: `git diff --name-only <base>...<branch>` names every file the pull request will carry.

If the list is wrong, this is the way back. Remove the staged entries with the remove control on each row before adding anything else, or leave the page and come back; adding more files on top does not clear them. If the renamed files already reached the branch, they did not replace the real ones, so delete them there (`git rm 'protocols (2).json' 'AT-GLANCE (2).md'`, commit, push), then add the real files under their own names and run the check above again.


## The rules

| Id | Rule | What enforces it |
| --- | --- | --- |
| R1 | A claim names its source, with a date, and a timestamp when the source is an episode. | `validate.py`: source kind, date and timestamp checks |
| R2 | An `established` entry cites at least one paper, and that paper has a DOI or a URL a reader can open. | `validate.py`: `established` requires a paper with an address; mutation m06 |
| R3 | A paper's conflicts are disclosed, and the requirement lives in `papers.lock.json` rather than in the entry it governs. | `validate.py`: disclosures and the papers lock; mutations m01-m05, m10, m14, m15, m17, m25 |
| R4 | A part may not outrank its whole: no sub-claim is tiered above its entry. | `validate.py`: claim tiers; mutations m09, m16 |
| R5 | A claim split into parts takes the tier of its strongest part, no more. | `validate.py`: claim tiers; mutation m20 |
| R6 | A split has to actually split: a sub-claim may not repeat the headline. | `validate.py`: claim tiers; mutation m32 |
| R7 | Every part of a claim carries its own tier. A dose, a window, a temperature, a cut-off or a superlative may not inherit the entry's tier by sitting inside it. | `validate.py` enforces the arithmetic (R4 to R6); the honesty of each tier is enforced by review |
| R8 | Where the app departs from the person it quotes, the entry says so. | review, and `build.py` prints every departure on the sheet |
| R9 | An id is permanent. Renaming one is a migration, not an edit. | `validate.py`: the id lock; mutation m31 |
| R10 | Nothing in `if_missed` schedules anything, and a missed day is not a debt. | `validate.py`: the closed `if_missed` object; mutations m07, m08, m11, m12, m23 |
| R11 | A reference-only entry is never scheduled. | `validate.py`; mutations m07, m08 |
| R12 | The sheet is generated, never edited. | `build.py --check` |
| R13 | The library's shape is closed and its references resolve: an unknown key, a protocol placed twice, a one-way conflict, a self-conflict or a dangling id fails the validator. | `validate.py`: the closed objects, the day template and the conflicts; mutations m21, m22, m26 to m30 |

`mutations.lock.json` records every case in the suite and the rule each one targets, and `lock_drift()` in `protocols/tests/mutations.py` fails the run when the two disagree, in either direction, naming the case and the rule it targets. Deleting a case is therefore a deliberate edit to a file the suite does not own, the same arrangement as `papers.lock.json`: the requirement cannot be deleted along with the thing it governs.

R7 and R8 have no mechanical referee, and saying so is part of the point. A suite can check that a split exists and that its arithmetic holds. It cannot check that the tier you gave a number is the right one.

## Which files need a challenge

A pull request that changes either of these has to name its rule:

`protocols/protocols.json`, `protocols/protocols.schema.json`

That is the whole list, and it is exactly the list the gate enforces: `DATA_FILES` in `protocols/challenge_gate.py`, which `challenge.yml` runs. Everything else in `protocols/`, this file included, changes by ordinary pull request. That is deliberate. A challenge is a challenge against a claim in the data, and requiring a challenge to change the rulebook would mean nobody could correct the process without first winning a claim dispute. The tools are guarded by checks that run instead: `protocols/tests/rule-deletion-gate.py` refuses a rule that stops firing without an entry in `protocols/DEAD-RULES.md`, and `lock_drift()` in `mutations.py` fails the run when the suite and `mutations.lock.json` disagree, naming the case and the rule it targets.

A change to one of those files still has to be argued in the pull request. It just does not have to be a challenge.

## When the rule itself is wrong

A rule can be challenged like a claim. That is a pull request against `validate.py`, `protocols/tests/mutations.py` and this file together, and the mutation suite has to gain the case that proves the new rule rejects something. A rule with no failing case is a sentence, not a check.
