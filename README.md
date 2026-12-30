# Cadence

Open it and the day is already planned: the light, the last coffee, the session, the walk, the
wind-down, each in its own window. The session is the part that moves: which exercises, how many
sets and reps, how long it will take, roughly what it costs in kcal, and a runner that walks you
through it one set at a time.

Everything runs on the phone. No account, no sync, no server, and no network permission in the
manifest. Every screen is rendered in CI on each change, so a screen that stops drawing fails the
build rather than a review.

Cadence is one of eight repositories here. Most of the others are tools for checking whether a change made a system worse; [Where to start](https://github.com/phanindrasai27/evidence) says what each one answers and which to open first.

## Install

Cadence is not on the Play Store. The APK is attached to the [latest release](https://github.com/phanindrasai27/cadence/releases/latest): download it on the phone, open it, and allow installing from that app when Android asks. It needs Android 8.0 or newer and about 15 MB, and nothing else: no account, no network permission, no Play Services. The release notes say what the build does and what it does not do yet.

A tag cuts a release. `.github/workflows/release.yml` builds the signed APK on a tag push, refuses a debug certificate and a tag that is not on `main`, and attaches the APK and its sha256 to that tag's release:

```
git tag v1.0.0 && git push origin v1.0.0
```

## The day

The day is built from the hour you wake and the hour you go to bed, not from the clock. Ten past
midnight on a 23:00 bedtime is later than 23:00, and every ordering bug this screen has had came
from comparing clock times instead of minutes since waking. `docs/DAY-MODEL.md` is the written
model; `core/Day.kt` is the implementation.

- **Slots** are things with a window that can be ticked: the morning light, the movement, the
  session, the walk. They take room and they can collide.
- **Markers** are labels on the timeline: the caffeine cut-off, the eating window, lights down.
  Nobody does a cut-off, so a marker never counts as missed.
- **Placement.** The session he chose goes first, then the anchors in minute order, then
  everything else. A slot that clashes or does not fit moves to the nearest free window of its own
  length; whatever still does not fit is listed as unplaced rather than dropped silently.
- **The open card** is the prompted slot whose window contains the clock, else the next one ahead.
  A window that has closed is never shown as open.
- **Collapse.** Three slots the app showed him and he did not tick collapse the day to light, the
  caffeine cut-off and lights down. A day he never opened never collapses, because nothing was
  asked of him.

Today's sunset, when he allows a coarse location fix, moves the light and wind-down windows. The
latitude and longitude are used once to compute a time and never written to the device.

## The protocol library

The windows come from `protocols/protocols.json`: 23 protocols, each with a claim, a dose, a
window, the studies behind it and an evidence tier. The tiers are not decoration. The library
ships 4 well established, 10 plausible, 8 thin and 1 that is his own practice and not evidence at
all, and the app says which is which on the sheet it shows for every protocol.

A protocol sheet shows what it is, what the person it comes from says in his own words, the claim
broken into the parts that were actually measured, how strong the evidence is, where it came from,
where this app differs from him, and what happens if it does not happen today.

`protocols/AT-A-GLANCE.md` is generated from the data and is the readable version of all 23.
`protocols/README.md`, `SCHEMA-LOCK.md`, `DEAD-RULES.md` and `DEFECTS.md` cover the schema, the
locks, the rules that were withdrawn and the known disagreements. `protocols/build.py` writes the
glance file; `validate.py` and `tests/run_all.py` check the library, and CI runs both.

## The session

Three sources, in this order, and the first one that produces work wins (`core/Schedule.kt`):

1. **A program he is running.** Weeks advance from the start date, sessions advance through the
   program's days, and the weekday schedule is the program's own default unless he changes it.
2. **A plan he built.** Days of his own, each with the exercises he picked and the sets, reps,
   seconds and rest he set, attached to the weekdays he chose.
3. **The generator.** With no program and no plan, the session is built from the week's gaps: the
   muscles furthest below their weekly band lead the day, muscles trained in the last two days go
   to the back of the queue, and the same day always plans the same session.

Conditioning is the fourth thing and it is not a muscle. When the week has under 30 minutes of
cardio and the session is long enough to hold it, the generator adds one conditioning block last,
inside the session's own time budget rather than on top of it. The block is a session rather than a
movement and a duration: a warm-up, the work, and a cool-down, in the shape the movement's mode
asks for. A walk is one continuous effort; a run is efforts with walking recoveries; a rower is
short hard efforts; a pool is repeats; a rope is many short bursts. The mode is a field on the
record in the library, not a guess at its name, and the rounds scale with the room while the shape
does not.

A run credits no strength volume: 27 of the 35 cardio records have quadriceps as their primary
muscle, and counting minutes as quadriceps sets read a cardio day as a leg day.

## Running a session

One exercise at a time, one set at a time, with the two movement frames above the count so you can
see the movement instead of reading it. The rest countdown keeps running with the screen off, as a
notification, so the phone can be put down between sets. An exercise can be swapped for another
that fits the same slot, or skipped, and a skipped exercise earns no volume. What is logged is what
happened: sets finished, sets skipped, the movement actually used.

## The exercise library

`library/library.json` ships 897 exercises: 639 strength, 121 mobility, 102 calisthenics and 35
cardio. Each has a name, primary and secondary muscles, equipment, movement patterns, difficulty, a
MET, instructions and two frames of art, the start and the end of the movement. The app mounts the
folder as assets, so nothing is copied and nothing is downloaded. The app shows 901 rather than 897:
`Library.load` merges `Builtin`'s four movements on top of the file at startup (a run, a jog, a walk
and a jump rope), so the screens count the merged catalogue and the number here is what
`library.json` holds.

The Library screen is search and three filters: what you have, what you want to train, and the
movement pattern. Search is written for a person rather than a query language, so "abs", "pushup",
"rdl" and "delts" find what you meant. Every row carries the start frame, and the exercise screen
shows both frames, the instructions and where its MET came from.

Art is 392 files for those 897 exercises: 136 exercises have Everkinetic's drawing of that
movement, 30 are drawn from a plate that names a different movement, kit or position, or that is
claimed by several variants of which only one could be shown (the plate titled "Decline Chest
Press" is what Incline Cable Chest Press shows), and the other 731 share a
pictogram for their movement pattern. The app says which of the three it is on the exercise screen, because a pictogram of a
run is not a drawing of that run and a decline press is not an incline one.

If `assets/library.json` is missing or empty the app falls back to `core/src/main/resources/catalog.json`,
351 bodyweight and portable-kit records, so a broken asset degrades the library instead of emptying it.

To rebuild the library from its sources:

```
python3 library/tools/fetch_sources.py
python3 library/tools/build_library.py --out library
```

`library/INTEGRATION.md` has the field-by-field contract, the id lock that keeps saved plans valid
across a rebuild, and the honest account of what the library covers and does not. `library/NOTICE.md`
has the licences and what was deliberately left out.

## Plans and programs

Five programs ship, each a week-by-week prescription rather than a list of exercises:

| Program | Length | Focus |
| --- | --- | --- |
| First Pull-Up | 8 weeks, 3 days | calisthenics |
| Push / Pull / Legs | 8 weeks, 6 days | strength |
| Full Body, Three Days | 8 weeks, 3 days | strength |
| Couch to 5K | 9 weeks, 3 days | running |
| Mobility, Ten Minutes | 4 weeks, 5 days | mobility |

Weeks get harder by a stated rule, with a real deload week rather than a week off. Every slot names
its preferred exercises and falls back to criteria, so a library rebuild that renames or drops an
exercise leaves the plan standing, and a slot that cannot be filled is reported on screen instead of
quietly disappearing.

A plan of his own is days of exercises he picked, with the sets, reps, seconds and rest he set,
attached to weekdays. The plan editor adds and removes days and exercises, changes the weekday a
day lands on, and toggles the plan on Today; the plan he marks as used is the one that reaches it.

## Progress

Sessions this week and all time, minutes trained, how much of the running program he has done
against what it planned, the last eight weeks as a strip, and the weekly volume per muscle against
the band it should sit in. Energy figures appear only after he has set a weight: until then the app
shows the work and not a number it would be inventing.

## Setup

Weight for the energy maths, session length, difficulty ceiling, the kit he has, wake and bed
times, and when he trains. Plus two one-tap facts the day uses: whether last night was short, and
whether today is hot enough to move the outdoor slots.

## Where the numbers come from

- **Energy.** `kcal = MET × 3.5 × body weight (kg) ÷ 200` per minute, using each exercise's own MET
  for the working time and a resting MET of 1.5 for the rest between sets. Standing between sets is
  not free, and billing it at zero made the session figure about a third too low. The session total
  is what the session costs, not what the hour in the room costs.
- **Time.** Work time is reps × tempo, at a controlled three seconds per rep, two for plyometric
  work.
- **Volume.** A muscle gets a full set of credit when it drives an exercise and half a set when it
  assists. Conditioning gets none. The weekly bands are ordinary training-volume guidance, not
  numbers from the dataset.
- **Reps and sets.** Prescribed from the movement pattern: three sets of ten by default, fewer reps
  for pulls and jumps, more for core, two sets at advanced level, four when the session is set to 40
  minutes or more.
- **Conditioning.** Thirty minutes a week is the share the daily session is asked for. The block's
  shape per mode, its warm-up and cool-down and the ratios between work and recovery are coaching
  defaults, like the rep and rest defaults above.

The sets, the reps, the tempo, the bands and the conditioning dose are coaching defaults: the
dataset carries none of them, and the working time that comes out is a prescription rather than a
measurement.

## What it does not do

- **It does not watch you move.** The library is metadata: names, muscles, equipment, patterns,
  difficulty, MET. Rep counting and form checking would need labelled repetitions with motion
  capture or on-device pose estimation, and neither is in this build. The two frames are what the
  app has to show a movement, and it says so where it shows them.
- **Cardio is thin.** 35 records, and the pictograms are one figure per mode, so two different
  cardio machines can look the same. The running program is the deep part of cardio here, not the
  library.
- **The instructions are not coaching.** They come from the exercise dataset and are written for
  someone standing in a gym.
- **It has no accounts, no sync and no network permission.** That is the design, and it is also the
  limit: two phones do not share a log.

## Build

Requires JDK 17 and the Android SDK (compileSdk 34). Nothing else: the Gradle wrapper pins Gradle
8.7 and fetches it on first use, so a fresh clone needs no Gradle install.

```
JAVA_HOME=/path/to/jdk17 ./gradlew :core:test              # the logic suite, plain JVM, no device
JAVA_HOME=/path/to/jdk17 ./gradlew :app:testDebugUnitTest   # the app tests and every screen render
JAVA_HOME=/path/to/jdk17 ./gradlew :app:assembleDebug       # local only: no job in CI builds a debug APK
```

`JAVA_HOME` is not optional decoration. If a machine has more than one JDK and `java` on `PATH`
resolves to 11, the Android plugin stops with `Android Gradle plugin requires Java 17 to run` before
it compiles anything, and the message does not say which JDK it found.

The screenshot tests render the real composables on the JVM and write PNGs to `/tmp/shots`:

```
./gradlew :app:testDebugUnitTest --tests "dev.cadence.app.ScreenshotTest"
```

## Tests and CI

`core` is 210 tests over the day model, the planner, the programs, the resolver, the volume maths,
the runner and the storage, including a property sweep that asserts the day's invariants over 2000
pseudo-random days. `app` renders every screen and runs the interaction tests against the real
composables.

On every push to `main` and every pull request, `.github/workflows/ci.yml` runs five jobs:

- **Unit tests** (`./gradlew :core:test --stacktrace`, uploads `core-test-results`)
- **App tests and renders** (`./gradlew :app:testDebugUnitTest --stacktrace`, which renders every
  screen, uploads `cadence-renders` and `app-test-results`)
- **Protocol data** (validates `protocols/protocols.json`, checks `AT-A-GLANCE.md` with
  `build.py --check`, runs `protocols/tests/run_all.py`, regenerates `INVENTORY.md` and refuses a
  diff, and verifies that a missing `protocols.id-lock.json` fails)
- **Release size** (`./gradlew :app:assembleRelease -PallowUnsigned=true --stacktrace`, fails if the
  APK exceeds 20 MB)
- **Signed release** (builds a signed release APK from repository secrets, verifies the certificate
  is `CN=Cadence` rather than the debug key, and uploads `cadence-release-apk`; skipped on a pull
  request from a fork, which cannot read the repository's secrets)

A tag push runs `.github/workflows/release.yml` instead of the five jobs above: the same signed build,
the same certificate check, and the APK plus its sha256 attached to that tag's release so anyone can
download it without a GitHub login.

### Verifying a merge

A merge commit is a tree that neither branch head tested, so the checks that matter run against the
merge commit itself, in a clean checkout, with `git status --porcelain` empty before and after:

```
JAVA_HOME=/path/to/jdk17 ./gradlew :core:test --rerun-tasks
python3 protocols/tests/run_all.py
python3 protocols/validate.py
(cd protocols && python3 canonical.py && python3 tests/grade-lock-check.py)
python3 protocols/build.py --check
```

`canonical.py` takes its root from the current directory and must be run from `protocols/`. From the
repository root it finds none of the five files it names and prints `0 of 5 named file(s) checked,
5 finding(s)`, which is the check working as intended, and reads as a failure. `--rerun-tasks` is
deliberate: without it Gradle reports the previous run's result for unchanged inputs, which is
exactly what a merge commit is not.

## Layout

```
core/       pure Kotlin: catalogue, day model, planner, programs, plans, energy, volume, runner, storage
app/        Compose UI, dark only, one Activity (mounts library/ and protocols/ as assets), rest service
library/    the exercise library (library.json, 897 records), the art, the licences, the build tools
protocols/  the protocol library, its schema, validator, locks, generated glance file and tests
docs/       the written models: DAY-MODEL.md, and the library and pull-request notes
```

## Licence

MIT for the code. The exercise data is CC BY 4.0, MoveKit; the drawings are CC BY-SA 4.0,
Everkinetic; the exercise records are Free Exercise DB's, under the Unlicense. `library/NOTICE.md`
has the details and the credit lines the app shows next to the art.
