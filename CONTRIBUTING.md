# Contributing to Cadence

Cadence is a small Android app. Open it and today's session is already there: which exercises, how
many sets, how long it takes. A second screen shows the week's volume against the band each muscle
should sit in, and a runner walks you through the session one set at a time. Everything runs on the
phone: no account, no server, and no network permission.

Bug reports, tests, documentation fixes and small features are welcome. If you are picking your first
issue, look for `good first issue`.

## Set up

JDK 17. The `core` module is plain Kotlin and needs nothing else; the `app` module also needs the
Android SDK with `compileSdk 34`. Gradle comes from the wrapper in the tree, so there is nothing else
to install.

```bash
git clone https://github.com/phanindrasai27/cadence.git
cd cadence
```

Check what you have:

```bash
java -version        # 17
echo $ANDROID_HOME   # set for app-module work, e.g. ~/Android/Sdk
```

## Run the tests

```bash
./gradlew :core:test          # the logic suite, plain JVM, no device or emulator
./gradlew :app:assembleDebug  # the debug APK
```

The screenshot tests render the real composables on the JVM and write PNGs to `/tmp/shots`:

```bash
./gradlew :app:testDebugUnitTest --tests "dev.cadence.app.ScreenshotTest"
```

CI runs `:core:test`, the screenshot renders, the protocol checks, an unsigned release size gate and a
signed release. The signed release job needs repository secrets, so it does not run on a pull request
from a fork.

## What is where

```
core/          pure Kotlin: catalogue, planner, energy, weekly volume, plans
app/           Compose UI, dark only, one Activity, the rest timer service, the store
library/       the exercise data the app ships: library.json, the art, the licences
library/tools/ the scripts that build library.json
protocols/     the protocol library, its schema, its validator, its locks, and the challenge gate
```

Most of the behaviour in `core` has a test file beside it. Five files do not have one yet:
`Builtin.kt`, `Catalog.kt`, `Custom.kt`, `Model.kt` and `Programs.kt`. A test for any of them is a
welcome pull request.

## What a good pull request looks like

- One concern per pull request.
- A change to `core` comes with a test that fails before the change and passes after it. Say which
  command proves it in the description.
- A change to a screen comes with a screenshot, from the screenshot tests or from a device.
- The subject line is lowercase, imperative, and says what changed:
  `day: a slot that does not fit is said out loud`, `build: fail before the artifact exists`.
- Keep the comments that explain why. The code already says what it does.

## Two things to know before you touch them

**A network permission.** The app has none on purpose, and `AndroidManifest.xml` backs it. Anything
that phones home changes what the app is.

**The protocol record and its referee.** `protocols/challenge_gate.py` lists eleven files it guards, in
`REFEREE_FILES`: `protocols.json`, `protocols.schema.json`, `validate.py`, `mutations.py`,
`mutations.lock.json`, `challenge_gate.py`, `test_challenge_gate.py`, `papers.lock.json`,
`protocols.id-lock.json`, `build.py` and `CHALLENGES.md`. A pull request that touches one of them is
judged by the Challenge workflow (`.github/workflows/challenge.yml`, job "Judge the challenge"), and a
challenge names a rule and a claim. If you think a protocol is wrong, open the challenge rather than
editing the data.

`protocols/AT-A-GLANCE.md` is generated from the data. CI checks it with `build.py --check` in the
"The sheet matches the data" step, so a stale sheet is fixed by regenerating it, not by editing it.

## Claiming an issue

Comment on the issue with what you plan to do before you start, so two people do not write the same
patch. If your plan changes once you are in the code, say so on the issue.

## Licence

The code is MIT. The exercise data in `library/` is CC BY 4.0 from MoveKit, and the attribution in the
README has to stay.
