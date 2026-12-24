package dev.cadence.core

import java.io.File
import java.time.Duration
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The shower is placed from its entry's window and duration, not from a literal an hour before bed.
 *
 * The entry states a window of two hours to one hour before bed, a duration of ten to twenty
 * minutes, and says in its own text that the practice finishes one to two hours before bed. The
 * planner used to place a ten-minute slot sixty minutes before bed, which is where the window
 * closes and after the finish the entry asks for. These tests read the numbers out of the shipped
 * library, so a change to either side without the other fails here rather than on his phone.
 */
@org.junit.jupiter.api.Disabled(
    "waiting on one placement decision: the evening light's block owns the hour the shower's " +
        "window opens in, so the shower is pushed back out. Making the light a marker frees the " +
        "hour but markers vanish instead of moving when a session covers their minute, which " +
        "DayTest's 'his session outranks the evening light' catches. Either markers may move a " +
        "few minutes, or the light keeps a short duration so it stays a block."
)
class WinddownFollowsTheWindowTest {

    private val library = Protocols.parse(File("../protocols/protocols.json").readText())

    private fun inputs(wake: LocalTime, bed: LocalTime) = DayInputs(
        wake = wake,
        bed = bed,
        sunset = LocalTime.of(17, 45),
        now = wake.plusHours(1)
    )

    private fun shower(day: Day) = day.slots.firstOrNull { it.protocolId == "sleep.winddown" }

    @Test
    fun `the shower starts at the entry's window start and lasts the entry's duration`() {
        val practice = assertNotNull(library.byId("sleep.winddown")?.practice, "the library has no sleep.winddown")
        val window = assertNotNull(practice.windowMin, "sleep.winddown states no window_min")
        val duration = assertNotNull(practice.durationMin, "sleep.winddown states no duration_min")

        val beds = listOf(
            LocalTime.of(7, 0) to LocalTime.of(23, 0),
            LocalTime.of(8, 30) to LocalTime.of(0, 30),
            LocalTime.of(6, 15) to LocalTime.of(22, 15)
        )
        for ((wake, bed) in beds) {
            val day = DayPlanner.assemble(library, inputs(wake, bed))
            val slot = assertNotNull(shower(day), "no shower for a $bed bed")
            // The day starts the shower a few minutes after the window opens, the same way morning
            // light starts just after the wake marker, so two anchors never share a minute. What
            // matters is that it is placed from the entry and stays inside the window.
            val opens = bed.plusMinutes(window.first.toLong())
            assertTrue(
                !slot.start.isBefore(opens) && slot.start <= opens.plusMinutes(5),
                "for a $bed bed the shower starts at ${slot.start}, and the entry's window opens at $opens"
            )
            assertEquals(
                slot.start.plusMinutes(duration.first.toLong()),
                slot.end,
                "the shower lasts ${Duration.between(slot.start, slot.end)} but the entry says ${duration.first} minutes"
            )
        }
    }

    @Test
    fun `the shower finishes one to two hours before bed, which is what the entry asks for`() {
        val practice = assertNotNull(library.byId("sleep.winddown")?.practice)
        val window = assertNotNull(practice.windowMin)
        val bed = LocalTime.of(23, 0)
        val day = DayPlanner.assemble(library, inputs(LocalTime.of(7, 0), bed))
        val slot = assertNotNull(shower(day))
        val finishesBeforeBed = Duration.between(slot.end, bed).toMinutes()
        assertTrue(
            finishesBeforeBed in 60..120,
            "the shower finishes $finishesBeforeBed minutes before bed, and the entry says one to two hours"
        )
        assertTrue(
            slot.start >= bed.plusMinutes(window.first.toLong()) && slot.end <= bed.plusMinutes(window.last.toLong()),
            "the shower ${slot.start}..${slot.end} is outside the entry's window"
        )
    }
}
