# Cadence library: what the app reads

897 exercises, each with a name, a category, muscles, patterns, a MET, and two
frames of art. All local, no network.

## Wiring it into the app

One line in `app/build.gradle.kts`:

```kotlin
android {
    sourceSets["main"].assets.srcDir("../library")
}
```

Then `assets/library.json` and `assets/exercises/<artId>-0.webp` resolve exactly
as the app expects. Nothing is copied and nothing is duplicated in git. If you
would rather keep the files inside the app module, copy `library/*` into
`app/src/main/assets/` and drop the line.

## library.json

A JSON array, one record per exercise:

```json
{
  "id": "pushups",
  "sourceId": "Pushups",
  "name": "Pushups",
  "category": "calisthenics",
  "sourceCategory": "strength",
  "level": "beginner",
  "equipment": ["Bodyweight"],
  "primary": ["Chest"],
  "secondary": ["Triceps", "Shoulders"],
  "patterns": ["Push"],
  "met": 8.0,
  "metSource": "movekit",
  "timed": false,
  "mechanic": "compound",
  "force": "push",
  "images": ["exercises/ek-0077-0.webp", "exercises/ek-0077-1.webp"],
  "artSource": "everkinetic",
  "instructions": ["...", "..."]
}
```

`mechanic` and `force` are the only optional fields.

- `sourceId`: Free Exercise DB's own id for the record, which is what its files are named after
  (`exercises/<sourceId>.json`). `id` is the shipped id and the id lock may rename it, so the two
  are not interchangeable: the record's source link is built from `sourceId`, and a record the app
  ships itself (the four built-in movements) has none.

- `category`: `strength` | `calisthenics` | `cardio` | `mobility`. `calisthenics`
  is bodyweight-only strength and plyometrics; `sourceCategory` keeps Free
  Exercise DB's own value (strength, stretching, plyometrics, cardio,
  powerlifting, olympic weightlifting, strongman) for anything that needs it.
- `level`: `beginner` | `intermediate` | `advanced`. Free Exercise DB's `expert`
  is shipped as `advanced`.
- `equipment`: one of Bodyweight, Barbell, Dumbbell, Kettlebell, Cable, Machine,
  Band, Medicine Ball, Exercise Ball, Foam Roll, EZ Bar, Other. The dataset names
  exactly one piece of kit per exercise, so this is a one-element array; it is an
  array so exercises that need two can be added without a schema change.
- `primary` / `secondary`: the app's existing `Muscle` enum, spelled as in the
  enum. Free Exercise DB's vocabulary maps as: abdominals -> Core, lats -> Back,
  middle back -> Back, traps -> Trapezius, abductors -> Glutes, adductors ->
  Adductors, neck -> Neck, lower back -> Lower Back; chest, shoulders, biceps,
  triceps, forearms, quadriceps, hamstrings, glutes and calves pass through
  unchanged. `Tibialis` never appears, because nothing in the dataset names it.
- `patterns`: Push, Pull, Squat, Hinge, Lunge, Core, Isolation, Cardio, Mobility,
  Stretch, Plyometric, Rotation, Hip Abduction, Carry. From MoveKit where it has
  the movement, otherwise inferred by rule from the name, category, force and
  primary muscle (the rules are in `tools/build_library.py`).
- `met`: never absent. `metSource` says whether it is MoveKit's published value
  or a documented default. If the app only wants to show kcal where the number is
  real, gate on `metSource == "movekit"`; 298 of 897 qualify.
- `timed`: true for cardio, stretching, isometric holds, carries and mobility;
  false otherwise. A rule, not a dataset field: those are prescribed in seconds,
  the rest in reps.
- `images`: two asset paths, start then end. The stem is the **art id**, not the
  exercise id, because many exercises share one drawing (897 exercises, 196 art
  ids). Load `assets/<path>` directly.
- A shared pictogram shows the movement pattern, not that specific exercise: 48 pictogram ids
  cover 731 exercises, so two different movements inside one pattern can look the same.
  Everkinetic draws a movement, not a pattern, and 30 of its plates are matched to a record whose
  name says a different movement, kit or position, or are shared by several variants of which only
  one could be shown, which is why `artSource` tells those two apart.
- `artSource`: `everkinetic` (Everkinetic's drawing of this movement, CC BY-SA 4.0, credit line
  required, see NOTICE.md), `everkinetic-similar` (Everkinetic's drawing of a movement like this
  one, where the plate's name and the record's disagree about the movement, the kit or the
  position; same licence and credit line, weaker claim: Incline Cable Chest Press is drawn from the
  plate titled "Decline Chest Press") or `setlist` (ours, no credit
  needed). `setlist` is the app's former name and the identifier
  is unchanged: it is a value in the shipped data, so renaming it means regenerating the library
  and the app's enum together, which is a data change and not a doc one.

## Ids are locked

`id-lock.json` maps Free Exercise DB's id to the shipped id. The build reads it
and never changes an existing mapping; a rebuild that would rename an id fails
instead. Saved programs can reference `id` and expect it to survive a rebuild.

## What the library covers, honestly

- 897 exercises: strength 639, mobility 121, calisthenics 102, cardio 35.
- Art: 136 exercises have Everkinetic's drawing of that movement, 30 are drawn from a plate that
  names a different movement, kit or position or is shared by variants of which only one could be
  shown, and 731 have a pictogram for their movement pattern. Every exercise has two
  frames, and `exercises/` holds exactly the 392 those frames need - no orphaned files, no
  missing references.

These counts are from the build at this head, and `tools/build_library.py` prints them itself
(the record count, then the category and artSource counters), so a reader can check the prose
against a run.
- Cardio is thin: 35 exercises, and the pictograms are one figure per mode, so two different
  cardio machines can look the same. Ten figures cover all 35: run (13 records), swim (5),
  treadmill (4), rower (3), walk (3), cycle (2), stair climb (2), elliptical (1), jumping jacks
  (1) and burpee (1). Do not present cardio as a deep library, and do not read the count of
  records as a count of movements.
- `instructions` come from Free Exercise DB and are written for someone standing
  in a gym ("secure your feet"), not as form coaching. Show them, but do not
  treat them as a substitute for the drawing.
- Equipment is single-valued per exercise because the dataset is.

## Three keys are not drawn

`wall-sit`, `hollow-hold` and `jump-rope` are not in the shipped set: no pictogram, no frame,
no rule that points at one, because no exercise in the 897 names those movements (checked by
name and by instructions; the closest are Fast Skipping and Box Skip, which are jumps without a
rope and stay on the jump figure). If a future dataset adds them, add the pose to
`tools/poses.py` and re-run `render_art.py`.

## Rebuilding

```
python3 library/tools/fetch_sources.py /tmp/setlist-sources   # the three datasets
python3 library/tools/build_library.py --out library --sources /tmp/setlist-sources
python3 library/tools/render_art.py library   # SETLIST_EK points at the Everkinetic clone
```

`build_library.py` reads `fedb/dist/exercises.json`, `mk.json` and
`everkinetic/exercises.json` under `--sources`; `render_art.py` reads the
Everkinetic PNGs at `/workspace/everkinetic/dist/png` (change `EK` at the top if
your checkout is elsewhere).
