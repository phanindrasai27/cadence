# The day model

The day is not a list of clock times. This file says what it is, so the next change to
`core/Day.kt` does not have to rediscover it.

## Minutes from wake, not LocalTime

`DaySlot` holds `startMinute` and `endMinute`: whole minutes counted from midnight of the
date he woke up. Ten past midnight on a 23:00 bedtime is minute 1450, which is simply
later than 1320. `LocalTime` has no idea that 00:10 follows 23:00, and every ordering bug
this day has had came from comparing clock times.

`start` and `end` on a `DaySlot` are derived `LocalTime` values and exist only so the
screen can print them. Nothing in the planner may compare them.

`Day.absolute(time)` maps a clock time into the day's minute space: anything before the
wake counts as after midnight. `Day.wakeMinute` and `Day.nowMinute` are in the same space.

## Anchors, markers and slots

- **Slots** are appointments: the morning light, the movement, the focus block, the walk,
  the session. They take room, they can collide, they can be ticked.
- **Markers** are labels on the timeline: the wake time, the caffeine cut-off, the eating
  window, the bedtime rule (`DaySlot.isMarker`). Nobody does a cut-off, so a marker takes
  no room, never collides, may share a minute with anything, and never counts toward
  `Day.wanted`.
- **Anchors** are the slots the day is built around (`SlotRole.Anchor`). A marker is also
  an anchor in the protocol data, but for placement purposes the two are different things.

## Placement order

1. The session he set goes first. It is something he chose; a protocol slot is something
   the app suggests, so a collision moves the suggestion.
2. Then anchors in minute order. A window can move out of a session's way; a marker cannot
   move and is reported instead.
3. Then everything else in minute order. A slot that fits stays where it wanted; one that
   clashes, or that would start before the wake or end after the bed, moves to the nearest
   free window of its own length, searching forward and then backward, bounded only by the
   day itself.
4. Whatever still does not fit goes into `Day.unplaced` with its title. Nothing is dropped
   silently: `Day.wanted` is the number of real slots the day asked for, and a test asserts
   that placed plus unplaced equals it for every input.

## Defaults come from the anchors, never the clock

Wake-relative: the morning light, the movement, holding the coffee, the focus block, the
dip, the afternoon light, the meal (six hours after waking), the session.
Bed-relative: the caffeine cut-off, the eating window, the shower, lights down, the bedroom.
Nothing uses a wall-clock time, because a person who wakes at 18:00 does not have lunch at
one in the afternoon.

## The open card

`Day.current` is the prompted slot whose window contains the clock, else the next prompted
slot ahead, else nothing. A window that has closed is never the open card. When nothing is
ahead, the screen says the day is done if he did something and that the windows have closed
if he did not; it never congratulates a man who did nothing.

## Collapse

Three missed slots collapse the day to light, the caffeine cut-off and lights down. A miss
is a slot the app actually showed him while its window was open, that he did not tick, and
whose window has closed (`DayPlanner.missedShownSlots`). Boundaries and optional slots
never count: nobody can do a cut-off, and an offer is not an obligation. A day he never
opens never collapses, because nothing was asked.

## Tests that guard this

- `DayInvariantsTest`: 2000 pseudo-random days from a fixed seed, asserting every property
  above. It found three real bugs in the degenerate cases no fixed grid reached.
- `DayTest > every combination of anchors, sunset and session stays coherent`: 540
  combinations with the axes asserted against written-out sets.
- `DayTest > every anchor pair produces a coherent day...`: 63 pairs.
- The named regression cases at the end of `DayTest`, one per bug the sweep found.
