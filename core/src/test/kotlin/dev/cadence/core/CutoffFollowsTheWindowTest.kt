package dev.cadence.core

import java.io.File
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The caffeine cut-off marker is the entry's window start, not a wall-clock literal.
 *
 * The library states one number for `caffeine.cutoff` - `window_min`, ten hours before bed - and
 * grades where that number came from. A planner that anchors the marker on a constant is a second
 * statement of the same fact, and the two part company the first time either moves. These tests
 * read the number out of the shipped library and assert the marker follows it, so a change to the
 * data without the planner (or the reverse) fails here rather than on his phone at 13:00.
 */
class CutoffFollowsTheWindowTest {

    private val library = Protocols.parse(File("../protocols/protocols.json").readText())

    private fun inputs(wake: LocalTime, bed: LocalTime) = DayInputs(
        wake = wake,
        bed = bed,
        sunset = LocalTime.of(17, 45),
        now = wake.plusHours(1)
    )

    private fun marker(day: Day) = day.slots.firstOrNull { it.protocolId == "caffeine.cutoff" }

    @Test
    fun `the entry states one cut-off number, and it is a window start`() {
        val entry = assertNotNull(library.byId("caffeine.cutoff"), "the library has no caffeine.cutoff")
        val window = assertNotNull(entry.practice?.windowMin, "caffeine.cutoff states no window_min")
        assertTrue(
            window.first < 0,
            "the cut-off is bed-relative and before bed, but window_min starts at ${window.first}"
        )
    }

    @Test
    fun `the marker sits on the entry's window start for more than one bed time`() {
        val offset = assertNotNull(
            library.byId("caffeine.cutoff")?.practice?.windowMin?.first,
            "caffeine.cutoff states no window_min, so there is nothing to anchor to"
        )
        val beds = listOf(
            LocalTime.of(7, 0) to LocalTime.of(23, 0),
            LocalTime.of(8, 30) to LocalTime.of(0, 30),
            LocalTime.of(6, 15) to LocalTime.of(22, 15)
        )
        for ((wake, bed) in beds) {
            val day = DayPlanner.assemble(library, inputs(wake = wake, bed = bed))
            val slot = assertNotNull(marker(day), "no caffeine.cutoff marker for a $bed bed")
            assertEquals(
                bed.plusMinutes(offset.toLong()),
                slot.start,
                "for a $bed bed the marker is at ${slot.start}, but the entry says $offset minutes from bed"
            )
            assertEquals(slot.start, slot.end, "the cut-off is a marker, not a block")
            assertEquals(SlotRole.Anchor, slot.role, "the cut-off anchors the middle of the day")
        }
    }

    @Test
    fun `a cut-off that would fall before the wake is clamped to the wake, not moved off the number`() {
        // A late wake against an early bed makes the entry's cut-off land before the day starts.
        // The marker then sits on the wake, and this pins that behaviour rather than leaving it to
        // whatever placement happens to do: the number is still the entry's, the day just cannot
        // show it.
        val wake = LocalTime.of(15, 0)
        val bed = LocalTime.of(23, 0)
        val day = DayPlanner.assemble(library, inputs(wake = wake, bed = bed))
        val slot = assertNotNull(marker(day))
        assertEquals(wake, slot.start, "the clamped marker should sit on the wake, not before it")
    }

    @Test
    fun `a marker that placement could move is caught`() {
        val day = DayPlanner.assemble(library, inputs(wake = LocalTime.of(7, 0), bed = LocalTime.of(23, 0)))
        val slot = assertNotNull(marker(day))
        val offset = library.byId("caffeine.cutoff")?.practice?.windowMin?.first
            ?: error("caffeine.cutoff states no window_min")
        assertEquals(
            LocalTime.of(23, 0).plusMinutes(offset.toLong()),
            slot.start,
            "placement moved the cut-off marker off the entry's window start"
        )
    }
}
