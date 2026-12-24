# Known defects and open questions

A defect is something the library says that is wrong, and the fix is an edit. A question is
something the library cannot say yet, or says in a way the schema has no room for. Both live
here rather than in a note field, because a note survives only until the next edit to the
entry it sits on, and a defect that disappears in an edit was never recorded.

One entry per defect: what it affects, what the evidence is, and how it was found. Symptoms
alone are not entries, because the next person needs to know where to look.

## Known defects

### light.evening-dim draws a shorter span than the entry claims

**Affects:** the day timeline, evening. `light.evening-dim` is drawn as a block spanning two hours
to one hour before bed. Its own entry says "as little artificial light as you can safely use,
from sunset to bed" - sunset to bed, not a two-hour window ending an hour before it.

**Evidence:** the `light.evening-dim` one-liner in `protocols/protocols.json`, against the
placement that builds its block in `core/src/main/kotlin/dev/cadence/core/Day.kt`.

**Found:** 24 Dec, while checking the marker/deadline classification by reading each entry's
one-liner. Making the entry a marker sidesteps the discrepancy rather than settling it, which was
the right order given the containment work, but the span itself is still wrong, and it is a data
problem rather than a display one.

### Three viewport-only screens are not checked for a bottom bar pushed off by a large font scale

**Affects:** `06-library`, `03-run` and `19-run-summary-no-weight` - the three renders that use
viewport mode in the screenshot harness. Each has its action outside its scrolling area, so at the
default font scale the bar is structurally inside the frame. At a large accessibility font scale
the content grows and the viewport does not, and the bar can be pushed off the bottom of a screen
that cannot scroll to reach it.

**Evidence:** `app/src/test/kotlin/dev/cadence/app/ScreenshotTest.kt`, `renderViewport`: it prints
"frame 2340px, bottom not measured, no fit claim" and asserts only that the PNG is the right size
and decodes. There is no content-height assertion, and the two routes to one are closed: a second
composition with an unbounded height is refused by Compose ("Vertically scrollable component was
measured with an infinity maximum height constraints"), and a bounded one returns the frame for a
root that fills it, so the assertion would compare 2340 with 2340 and pass on every screen.

**Found:** 24 Dec, building the viewport mode. This is a deliberate limit of the harness rather than
an oversight: the declaration is in the render output so nobody reads those three pictures as a
checked screen. Closing it needs either a real-device render at a large font scale or a hook inside
the composition, and neither is worth adding to production code for a test.

## Open questions

### The tier scale has no place for a claim its own source contradicts

`food.window` carries "Eating late worsens sleep" at tier `thin`. The study the entry cites recorded
actigraphic sleep as a control and reported that meal timing did not alter it, so the claim runs
against its own source rather than merely lacking one.

`thin` is the tier for a claim that is not yet evidenced. A claim the evidence goes against now sits
at the same tier as a claim with no evidence either way, and a reader cannot tell them apart from the
tier alone.

This is a question about the scale rather than about the sentence. The note was corrected in #61 and
the tier was deliberately left alone there.

Opened 2026-12-24 from #43. **Decided 2026-12-24: a tier below `thin`, named `contradicted`.** The
scale is ordinal and a claim with evidence against it has less standing than one with none, so it
belongs at the bottom of the same axis; a direction field was considered and not chosen, because it
would make the scale two-dimensional for a case with one instance in the library today. The
migration is a value added to `claim_tiers[].tier` and one entry moving.
