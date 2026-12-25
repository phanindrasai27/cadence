# Cadence

A one-screen answer to "what am I doing today", built on the open MoveKit exercise index. Every screen is rendered in CI on each change, so a screen that stops drawing fails the build rather than a review.

Open the app and today's session is already there: which exercises, how many sets and reps,
how long it will take, and roughly what it costs in kcal. Start it and the app walks you
through one exercise at a time, one set at a time. The second screen shows the week: how many
working sets each muscle has had against the band it should sit in, and which muscles are
still short. Tomorrow's session is built from those gaps.

Everything runs on the phone. No account, no sync, no server, no network permission.

## The data

The catalogue comes from [MoveKit's open exercise index](https://github.com/movekit-dev/exercise-database),
708 exercises of structured metadata, licensed CC BY 4.0.

At runtime, the app reads `library/library.json` (mounted as `assets/library.json` by
`app/build.gradle.kts`), which ships **897 records** built from Free Exercise DB, MoveKit
metadata (MET, movement pattern, difficulty), and Everkinetic drawings. If `assets/library.json`
is missing or empty, `app/src/main/kotlin/dev/cadence/app/LibraryLoad.kt` falls back to
`core/src/main/resources/catalog.json` (**351 records**), the portable subset of MoveKit's
index (bodyweight, wall, chair, or one piece of portable kit; no benches, barbells, machines,
or cables).

To regenerate `library/library.json`, fetch the source datasets first and then run the library
builder:

```
python3 library/tools/fetch_sources.py
python3 library/tools/build_library.py --out library
```

It keeps the fields the app actually uses:

| Field | Used for |
| --- | --- |
| `slug`, `name` | Naming, and the link back to the source page |
| `primaryMuscles`, `secondaryMuscles` | Choosing work and counting weekly volume |
| `equipment` | Filtering to what you have |
| `movementPattern` | Variety in a session, and rep prescription |
| `difficulty` | Filtering to your level |
| `met` | Energy per exercise |
| `mechanic`, `forceType`, `isUnilateral` | Scoring, and per-side work |

Attribution, as the licence requires: **Exercise data by MoveKit, movekit.com.**

No MoveKit media is bundled or linked. The preview clips on `previews.movekit.com` are
watermarked and licensed for evaluation only, so the app ships none of them.

## Where the numbers come from

- **Energy.** `kcal = MET × 3.5 × body weight (kg) ÷ 200`, per minute, using each exercise's own
  MET from the dataset for the working time and a resting MET of 1.5 for the rest between sets.
  Standing between sets is not free, and billing it at zero made the session figure about a third
  too low; 1.5 is the ordinary resting rate and is a coaching default, not a value from the
  dataset. The session total is what the session itself costs, not what the whole hour in the
  room costs.
- **Time.** Work time is reps × tempo, at a controlled three seconds per rep, two for
  plyometric work. MoveKit also publishes a clip length per exercise, but that is the length of
  the animation, not a rep tempo, so it is not used for timing.
- **Volume.** A muscle gets a full set of credit when it drives an exercise and half a set when
  it assists. The weekly bands in `Balance.targets` are ordinary training-volume guidance, not
  data from the dataset.
- **Reps and sets.** Prescribed from the movement pattern: three sets of ten by default, fewer
  reps for pulls and jumps, more for core, two sets at advanced level, and four sets when the
  session is set to 40 minutes or more. The sets, the reps and the tempo are coaching defaults:
  the dataset carries none of them, and the working time that comes out is a prescription rather
  than a measurement.

## What it does not do

It does not watch you move. MoveKit's open dataset is metadata: names, muscles, equipment,
patterns, difficulty, MET. It has no joint angles, no repetition labels and no time series, so
there is nothing to score a real set against. Rep counting and form checking would need a
different dataset (UI-PRMD and Fit3D both publish labelled repetitions with motion capture) or
on-device pose estimation, and neither is in this build.

## Build

Requires JDK 17 and the Android SDK (compileSdk 34). Nothing else: the Gradle wrapper in
this repo pins Gradle 8.7 and fetches it on first use, so a fresh clone needs no Gradle install.

```
JAVA_HOME=/path/to/jdk17 ./gradlew :core:test   # the logic suite, plain JVM, no device needed
JAVA_HOME=/path/to/jdk17 ./gradlew :app:assembleDebug   # local only: no job in CI builds a debug APK
```

`JAVA_HOME` is not optional decoration. If a machine has more than one JDK and `java` on `PATH`
resolves to 11, the Android plugin stops with `Android Gradle plugin requires Java 17 to run` before
it compiles anything, and the message does not say which JDK it found. Naming the JDK in the command
is the one thing that makes a test run reproducible from the command line rather than from a shell
that happened to be set up.

On every push to `main` and every pull request, `.github/workflows/ci.yml` runs five jobs:
- **Unit tests** (`./gradlew :core:test --stacktrace`, uploads `core-test-results`)
- **App tests and renders** (`./gradlew :app:testDebugUnitTest --stacktrace`, which runs every app test class and renders every screen, and uploads `cadence-renders` and `app-test-results`)
- **Protocol data** (validates `protocols/protocols.json`, checks `AT-A-GLANCE.md` with `build.py --check`, runs `protocols/tests/run_all.py`, which runs every check in `protocols/tests/` and fails by name on a script that is in no table entry there, regenerates `INVENTORY.md` and refuses a diff, and verifies that a missing `protocols.id-lock.json` fails)
- **Release size** (`./gradlew :app:assembleRelease -PallowUnsigned=true --stacktrace`, fails if the APK exceeds 15 MB)
- **Signed release** (builds a signed release APK using repository secrets, verifies the signing certificate is `CN=Cadence` rather than the debug key, and uploads `cadence-release-apk`; skipped on a pull request from a fork, which cannot read the repository's secrets)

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
5 finding(s)`, which is the check working as intended, and reads as a failure. `--rerun-tasks` is deliberate:
without it Gradle reports the previous run's result for unchanged inputs, which is exactly what a
merge commit is not.

CI does not run `:app:assembleDebug` and does not upload a debug APK: that build is local, and the four Gradle jobs above are the only ones that call the wrapper.

## Layout

```
core/       pure Kotlin: fallback catalogue (catalog.json), session planner, energy, weekly volume
app/        Compose UI, dark only, one Activity (mounts library/ and protocols/ as assets)
library/    shipped exercise library (library.json, 897 records) and tools/ (fetch_sources.py, build_library.py)
protocols/  protocol library data, validator, mutation tests, and generated AT-A-GLANCE.md
```

## Licence

MIT for the code. The exercise data is CC BY 4.0, MoveKit.
