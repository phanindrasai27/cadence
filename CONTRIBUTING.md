# Contributing to Cadence

Cadence is a small Android app. Open it and today's session is already there: which exercises, how
many sets, how long it takes. A second screen shows the week's volume against the band each muscle
should sit in, and a runner walks you through the session one set at a time. Everything runs on the
phone: no account, no server, and no network permission.

Bug reports, tests, documentation fixes and small features are welcome. If you are picking your first
issue, look for `good first issue`.

**Where to start.** The open asks across this family, each with the command that decides it is done, are in [contributing.md](https://github.com/phanindrasai27/evidence/blob/main/contributing.md). This repository's own open asks are the issues labelled [`good first issue`](https://github.com/phanindrasai27/cadence/labels/good%20first%20issue), and `kind:` and `size:` on each one say what it is and how long it should take.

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

If `java -version` says 11 and you have a 17 installed somewhere, Gradle stops with `Android Gradle
plugin requires Java 17 to run` and does not say which JDK it found. Name it in the command instead of
fighting the shell:

```bash
JAVA_HOME=/path/to/jdk17 ./gradlew :core:test
```

## Run the tests

```bash
JAVA_HOME=/path/to/jdk17 ./gradlew :core:test          # the logic suite, plain JVM, no device
JAVA_HOME=/path/to/jdk17 ./gradlew :app:testDebugUnitTest # the app unit tests CI runs, plain JVM, no device
JAVA_HOME=/path/to/jdk17 ./gradlew :app:assembleDebug  # the debug APK
```

On Windows the wrapper is `gradlew.bat` and the environment variable is set differently:

```bat
set JAVA_HOME=C:\path\to\jdk17
gradlew.bat :core:test
```

Always the wrapper, never a `gradle` you installed yourself: the wrapper is what pins the version the
build was written against, and a global Gradle is how a contributor ends up debugging a version
mismatch instead of their change.

The screenshot tests render the real composables on the JVM and write PNGs to `/tmp/shots`:

```bash
./gradlew :app:testDebugUnitTest --tests "dev.cadence.app.ScreenshotTest"
```

That filtered run is a subset of `:app:testDebugUnitTest`, not a substitute for it: run the whole app suite before pushing, because that is what CI judges the change on.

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

**The protocol record and its referee.** `protocols/challenge_gate.py` guards two files, listed in
`DATA_FILES`: `protocols/protocols.json` and `protocols/protocols.schema.json`. A pull request that
touches either is judged by the Challenge workflow (`.github/workflows/challenge.yml`, job "Judge the
challenge"), which asks for four things - the claim, the rule, the evidence, the change - and fails the
pull request when one is missing. If you think a protocol is wrong, open the challenge rather than
editing the data.

The validators and locks around the data - `validate.py`, `mutations.py`, `build.py`, the two lock
files - are not guarded that way, and a change to one of them is welcome as an ordinary pull request
with a test. They are held to the same standard the data is, just not by that gate.

`protocols/AT-A-GLANCE.md` is generated from the data. CI checks it with `build.py --check` in the
"The sheet matches the data" step, so a stale sheet is fixed by regenerating it, not by editing it.

## Claiming an issue

Comment on the issue with what you plan to do before you start, so two people do not write the same
patch. If your plan changes once you are in the code, say so on the issue.

## Licence

The code is MIT. The exercise data in `library/` is CC BY 4.0 from MoveKit, and the attribution in the
README has to stay.
