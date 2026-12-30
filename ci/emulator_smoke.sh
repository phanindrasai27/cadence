#!/usr/bin/env bash
#
# The smoke test the emulator workflow runs inside the booted AVD: install the debug APK,
# start the app, prove it is the activity on the screen rather than a process that died, read
# the first screen out of the platform's own hierarchy dump, and keep a picture of it.
#
# This is a file rather than lines inline in the workflow because android-emulator-runner runs
# its `script:` input one line at a time: a variable set on one line is gone on the next, and
# a loop or a line continuation arrives as separate shells. One file is also something a person
# can run against their own emulator: bash ci/emulator_smoke.sh
set -euo pipefail

app_id="dev.cadence.app"
main_activity="$app_id/.MainActivity"
out="emulator"
mkdir -p "$out"

apk="$(ls app/build/outputs/apk/debug/*.apk | head -1)"
echo "installing $apk ($(stat -c%s "$apk") bytes)"

adb wait-for-device
echo "booted: API $(adb shell getprop ro.build.version.sdk | tr -d '\r')," \
     "$(adb shell wm size | tr -d '\r')"

adb install -r "$apk"

# Nothing to sign into: the app has no account and no network permission. It asks for
# notifications once, at launch, so the rest timer can count down with the phone in a pocket;
# granting it here keeps that dialog off the first screen. Coarse location is asked for only
# when a person taps the sunset button, so this job neither grants it nor answers it.
adb shell pm grant "$app_id" android.permission.POST_NOTIFICATIONS || true

adb logcat -c
adb shell am start -W -n "$main_activity" | tee "$out/am-start.txt"

# Resumed, not merely started: a process can start and die before anyone sees a frame, so the
# proof is that the activity is the resumed one and its process is still there a moment later.
resumed=""
for _ in $(seq 1 60); do
  resumed="$(adb shell dumpsys activity activities | grep -E 'ResumedActivity' | head -2 || true)"
  case "$resumed" in *"$main_activity"*) break ;; esac
  sleep 1
done
printf '%s\n' "$resumed"
if ! printf '%s' "$resumed" | grep -q "$main_activity"; then
  echo "the app never became the resumed activity" >&2
  adb exec-out screencap -p > "$out/screenshot.png" || true
  adb logcat -d > "$out/logcat.txt" || true
  exit 1
fi

pid="$(adb shell pidof "$app_id" | tr -d '\r' || true)"
echo "pid: ${pid:-none}"
if [ -z "$pid" ]; then
  echo "the process is not running after its activity was resumed" >&2
  adb logcat -d > "$out/logcat.txt" || true
  exit 1
fi

sleep 5
adb logcat -d > "$out/logcat.txt"
adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' > "$out/focus.txt" || true
cat "$out/focus.txt"
if grep -q 'FATAL EXCEPTION' "$out/logcat.txt" && grep -q "Process: $app_id" "$out/logcat.txt"; then
  echo "the app crashed; the logcat in the evidence artifact names it" >&2
  grep -n -A 20 'FATAL EXCEPTION' "$out/logcat.txt" >&2 || true
  adb exec-out screencap -p > "$out/screenshot.png" || true
  exit 1
fi
if grep -q "ANR in $app_id" "$out/logcat.txt"; then
  echo "the app hung; the logcat in the evidence artifact names it" >&2
  grep -n -A 20 "ANR in $app_id" "$out/logcat.txt" >&2 || true
  adb exec-out screencap -p > "$out/screenshot.png" || true
  exit 1
fi

# The composed screen, read the way a screen reader reads it: Compose exposes its text to
# accessibility, so the platform's own hierarchy dump is a look at what is actually on the
# screen, not at a process that merely happens to be alive. The app opens on the day it
# planned and draws that day's title and date, so those are the assertion: a blank, a crash
# placeholder, or an app that never composed has neither. The weekday is read from the
# emulator's own clock, which is the clock the app formatted with.
weekday="$(adb shell date +%A | tr -d '\r')"
screen_seen=0
# Whether the dump was readable at all. The two failures this separates are not the same thing:
# a dump that shows a screen without the day's title is the app drawing the wrong screen, and a
# dump that never arrives is this check not running. Both are red (#228); they are red for
# different reasons and the message has to say which.
dump_readable=0
for _ in $(seq 1 20); do
  adb shell uiautomator dump /sdcard/window.xml > "$out/uiautomator.txt" 2>&1 || true
  adb pull /sdcard/window.xml "$out/window.xml" > /dev/null 2>&1 || true
  if [ -s "$out/window.xml" ]; then
    dump_readable=1
    if grep -q 'text="Today"' "$out/window.xml" \
       && grep -q "$weekday [0-9]" "$out/window.xml"; then
      screen_seen=1
      break
    fi
  fi
  sleep 2
done
if [ "$screen_seen" = "1" ]; then
  echo "the first screen composed: the title and $weekday's date are in the hierarchy dump"
  echo "on screen: $(grep -o 'text="[^"]*"' "$out/window.xml" | head -14 | tr '\n' ' ')"
elif [ "$dump_readable" = "1" ]; then
  echo "the app did not draw its first screen: the hierarchy dump was readable and it never" >&2
  echo "showed the day's title and today's date ($weekday) in 20 attempts over 40 seconds." >&2
  echo "on screen instead: $(grep -o 'text="[^"]*"' "$out/window.xml" | head -14 | tr '\n' ' ')" >&2
  echo "the launch is still proven by the resumed activity, and that is exactly the case this" >&2
  echo "assertion exists for: an activity that resumes and draws nothing is not a pass (#228)." >&2
else
  echo "the composed-screen check could not run: uiautomator never produced a readable dump in" >&2
  echo "20 attempts over 40 seconds (see uiautomator.txt in the evidence artifact), so this run" >&2
  echo "does not prove the app drew its first screen. A check that cannot run is not a pass (#228)." >&2
fi

adb exec-out screencap -p > "$out/screenshot.png"
magic="$(head -c 8 "$out/screenshot.png" | od -An -tx1 | tr -d ' \n')"
echo "screenshot: $(stat -c%s "$out/screenshot.png") bytes, magic $magic"
if [ "$magic" != "89504e470d0a1a0a" ]; then
  echo "the screenshot is not a PNG" >&2
  exit 1
fi

if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo "### Cadence on an Android 34 emulator"
    echo
    echo "- resumed activity: \`$main_activity\`, pid $pid"
    if [ "$screen_seen" = "1" ]; then
      echo "- first screen: composed (the day's title and $weekday's date in the hierarchy dump)"
    elif [ "$dump_readable" = "1" ]; then
      echo "- first screen: **NOT composed** - the dump was readable and the day's title and date"
      echo "  were not in it. This run is red for that reason."
    else
      echo "- first screen: **UNVERIFIED** - the hierarchy dump was never readable, so this run"
      echo "  does not prove the app drew its first screen. This run is red for that reason."
    fi
    echo "- the picture is the \`emulator-screenshot\` artifact on this run"
  } >> "$GITHUB_STEP_SUMMARY"
fi

# The evidence is captured and the summary written before this: a red run is the one whose
# artifacts someone needs to look at, so nothing above may exit before they exist.
if [ "$screen_seen" != "1" ]; then
  exit 1
fi
