package dev.cadence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.time.LocalTime

/**
 * The deep-rest dip is a duration inside a window, and the walk it sits beside keeps its own.
 *
 * `rest.nsdr` declares a window of 360 to 540 minutes after waking and a duration of 10 to 30
 * minutes. The day used to block the whole window as one appointment, which made a ninety-minute
 * rest, started it on the same minute as the meal, and pushed the post-meal walk about ninety
 * minutes after eating: outside the 0-to-30-minute window its own entry declares, against its own
 * text that "sooner is better".
 */
class DayDipTest {

    private val protocolsText = java.io.File("../protocols/protocols.json").readText()
    private val library = Protocols.parse(protocolsText)
    private val officeDay = DayInputs(
        wake = LocalTime.of(7, 0),
        bed = LocalTime.of(23, 0),
        sunset = LocalTime.of(17, 45),
        now = LocalTime.of(9, 0)
    )

    private fun slot(id: String) =
        DayPlanner.assemble(library, officeDay).slots.firstOrNull { it.protocolId == id }

    @Test
    fun theDipIsTheEntrysDurationAndNotItsWholeWindow() {
        val entry = library.byId("rest.nsdr")!!
        val range = entry.practice!!.durationMin!!
        val dip = slot("rest.nsdr")
        assertTrue(dip != null, "the dip is missing: unplaced ${DayPlanner.assemble(library, officeDay).unplaced}")
        val length = dip!!.endMinute - dip.startMinute
        assertTrue(
            length in range,
            "the dip lasts $length minutes, and its entry declares $range: " +
                "a window is not a duration"
        )
    }

    @Test
    fun theDipSitsInsideItsWindow() {
        val entry = library.byId("rest.nsdr")!!
        val window = entry.practice!!.windowMin!!
        val wake = officeDay.wake.hour * 60 + officeDay.wake.minute
        val dip = slot("rest.nsdr")!!
        assertTrue(
            dip.startMinute >= wake + window.first && dip.endMinute <= wake + window.last,
            "the dip runs ${dip.startMinute} to ${dip.endMinute}, outside its own window " +
                "${wake + window.first} to ${wake + window.last}"
        )
    }

    @Test
    fun theWalkLastsWhatItsEntryDeclares() {
        val entry = library.byId("food.post-meal-walk")!!
        val declared = entry.practice!!.durationByCondition.first().second
        val walk = slot("food.post-meal-walk")!!
        assertEquals(
            declared, walk.minutes,
            "the walk lasts ${walk.minutes} minutes and its entry declares $declared"
        )

        // Move the declared number and the slot follows it. A literal in the planner would
        // keep saying ten whatever the entry said, which is the defect this test is for: the
        // entry's range is 5 to 30, so the number the app places has to come from the data.
        val moved = protocolsText.replace(
            Regex("(\"condition\": \"after a meal\",\\s*\"minutes\": )10")
        ) { it.groupValues[1] + "25" }
        assertTrue(moved != protocolsText, "the walk's condition row could not be found to move")
        val movedWalk = DayPlanner.assemble(Protocols.parse(moved), officeDay).slots
            .firstOrNull { it.protocolId == "food.post-meal-walk" }
        assertTrue(movedWalk != null, "the walk was not placed when the entry said 25 minutes")
        assertEquals(
            25, movedWalk!!.minutes,
            "the entry said 25 minutes and the walk lasted ${movedWalk.minutes}: " +
                "the length is not coming from the data"
        )
    }

    @Test
    fun aNumberPerConditionIsNotADefaultLength() {
        // Two rows is a number per condition, and this app has no sky input, so the length
        // must not become whichever row happened to be written first. The entry's shortest
        // declared duration is the rule everywhere else in the planner.
        val twoRows = protocolsText.replace(
            Regex("(\\\"condition\\\": \\\"after a meal\\\",\\s*\\\"minutes\\\": )10")
        ) { it.groupValues[1] + "25" }
        assertTrue(twoRows != protocolsText, "the walk's condition row could not be found to duplicate")
        val second = twoRows.replace(
            Regex("(\\\"condition\\\": \\\"after a meal\\\",\\s*\\\"minutes\\\": 25)"),
            """$1 },
          {
            "condition": "in heat",
            "minutes": 5"""
        )
        val library2 = Protocols.parse(second)
        val entry = library2.byId("food.post-meal-walk")!!
        assertEquals(
            2, entry.practice!!.durationByCondition.size,
            "the fixture did not produce two condition rows, so this test proves nothing"
        )
        val walk = DayPlanner.assemble(library2, officeDay).slots
            .firstOrNull { it.protocolId == "food.post-meal-walk" }
        assertTrue(walk != null, "the walk was not placed with two condition rows")
        assertEquals(
            entry.practice!!.durationMin!!.first, walk!!.minutes,
            "the walk took a per-condition row as its length: ${walk.minutes} minutes"
        )
    }

    @Test
    fun theWalkKeepsItsOwnWindowBesideTheDip() {
        val walk = slot("food.post-meal-walk")
        assertTrue(walk != null, "the walk is missing")
        // The default meal is six hours after waking, and the walk's own entry asks for 0 to 30
        // minutes after eating: "sooner is better, the effect shrinks as the gap grows".
        val lunch = officeDay.wake.hour * 60 + officeDay.wake.minute + 360
        val gap = walk!!.startMinute - lunch
        assertTrue(
            gap in 0..30,
            "the walk starts $gap minutes after the meal, outside its own 0-to-30-minute window"
        )
        assertEquals(
            emptyList(),
            DayPlanner.assemble(library, officeDay).unplaced,
            "a practice was left unplaced"
        )
    }
}
