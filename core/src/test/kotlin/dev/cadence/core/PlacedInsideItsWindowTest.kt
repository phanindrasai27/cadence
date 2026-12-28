package dev.cadence.core

import java.io.File
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every slot the day places sits inside the window its own library entry declares.
 *
 * The planner and the library state the same fact twice: the entry says when a practice belongs
 * (`window_min`, relative to its anchor) and the planner decides where it actually goes. Nothing
 * compared the two until a marker was found anchored on a literal ten hours before bed while the
 * entry stated the same number. That is the shape of every drift here: the data moves, the code
 * does not, and the screen keeps working.
 *
 * This is a property over the clock, the flags, the meal and three schedules rather than a test per
 * protocol, so a protocol added to the library is checked the first time the day places it.
 *
 * The three pinned ids are real, known violations, listed rather than tolerated so the debt is
 * finite and visible. The list may only shrink: when one is fixed this test fails until its line is
 * deleted, and that diff is the record of the fix.
 *
 * What this sweep is holding, said precisely enough to survive being checked against the data:
 *
 *  - The required-versus-preferred distinction. Two entries in the library carry a required end -
 *    caffeine.cutoff at both ends and food.window at its end. No placement rule reads either field,
 *    and the sweep that notices a slot outside a window does not consult it, so required has no
 *    consequence in the planner today. The values are pinned by ProtocolTest; what has no
 *    enforcement is what they mean. Relaxing the assertion or deleting a pin still changes what the
 *    data means rather than tidying a test, because the pins are the record of the violations the
 *    sweep would otherwise tolerate.
 *  - For the pinned entries whose own window_note says the window is "the app's construction, not a
 *    tested dose" - train.timing and cold.exposure - what it catches is the planner disagreeing
 *    with a number the app itself wrote. That is a real defect and it is not a source claim being
 *    broken: five windows in the library are dose-graded and the rest are the app's construction.
 *
 * It does not check that an entry's number is what its source says, and nothing here should be read
 * as saying so. That is what window_is_dose and the evidence tiers are for.
 */
class PlacedInsideItsWindowTest {

    private val library = Protocols.parse(File("../protocols/protocols.json").readText())
    private val training = TrainingWindow(LocalTime.of(18, 0), LocalTime.of(18, 45))

    /** Early riser, the default, and someone who goes to bed after midnight. */
    private val schedules = listOf(
        LocalTime.of(5, 0) to LocalTime.of(21, 30),
        LocalTime.of(7, 0) to LocalTime.of(23, 0),
        LocalTime.of(9, 30) to LocalTime.of(1, 30)
    )

    private val flagStates = listOf(
        Triple(false, false, false),
        Triple(true, false, false),
        Triple(false, true, false),
        Triple(false, false, true)
    )

    /**
     * Known violations, by protocol id.
     *
     *  - `food.post-meal-walk`: the walk's window is fifteen to forty-five minutes after the meal,
     *    and the midday dip starts at the same minute as the default meal. Collision placement
     *    prefers the fixed slot and the earlier start, so the dip wins and the walk moves about
     *    ninety minutes out, where its own text says the effect shrinks. The window was the first
     *    thirty minutes until the entry's own note was read against it: the trials started bouts
     *    fifteen to twenty minutes after dinner and one started at forty-five.
     *  - `train.timing` used to be pinned here for a missing field rather than a bad placement: its
     *    details call the 0-to-660 window "preferred windows", so an evening session was outside a
     *    window the data does not mean as a rule, and the app had no way to say so. The entry now
     *    carries `window_kind: "preferred"` and the pin is gone: a preferred window is skipped by
     *    the sweep rather than excused in a list.
     *
     * Each pin names the condition that removes it, so a pin cannot outlive its reason. A pin
     * without a removal condition is a waiver, and a waiver is how a list like this rots.
     */
    private val pinned = setOf(
        "food.post-meal-walk",
        // Found by the honest sweep, on the first run after the clock loop came out: with an
        // evening session the cold exposure is placed next to the session, which is fourteen hours
        // after waking against a window of thirty minutes to five hours. The placement rule reads
        // the session and the entry reads the wake, so one of them is wrong. Remove this line when
        // the rule and the entry agree.
        // cold.exposure is gone: the placement now refuses a day where the wait and the window
        // cannot both be met, so the case that used to be pinned here is a case the day reports as
        // unplaced. Remove a line only when its own removal condition is met, and say so here.
    )

    /** Meal times the planner reads: none, a normal lunch, and a late one. */
    private val meals = listOf(null, LocalTime.of(12, 30), LocalTime.of(15, 0))

    /** Sessions the planner reads: none, first thing, the default evening, and a late one. */
    private val sessions = listOf(
        null,
        TrainingWindow(LocalTime.of(7, 0), LocalTime.of(7, 45)),
        TrainingWindow(LocalTime.of(18, 0), LocalTime.of(18, 45)),
        TrainingWindow(LocalTime.of(21, 0), LocalTime.of(21, 45))
    )

    @Test
    fun `every placed slot sits inside the window its entry declares`() {
        val outside = mutableMapOf<String, String>()
        val distinct = mutableSetOf<String>()
        var checked = 0
        var skipped = 0
        var advisory = 0
        var days = 0

        // The clock is deliberately not a dimension. `now` decides which slot is current and
        // nothing about placement, so sweeping it produced 24 copies of one day and inflated the
        // count by that factor. What the planner reads for placement is the schedule, the flags,
        // the meal and the session, and those are what this varies.
        for ((wake, bed) in schedules) for ((heat, short, late) in flagStates) {
            for (meal in meals) for (training in sessions) {
                val inputs = DayInputs(
                    wake = wake,
                    bed = bed,
                    sunset = LocalTime.of(17, 45),
                    lastMeal = meal,
                    heat = heat,
                    shortNight = short,
                    lateTraining = late,
                    training = training,
                    now = wake.plusHours(2)
                )
                val day = DayPlanner.assemble(library, inputs)
                days++
                distinct += day.toString()
                val bedAbs = day.absolute(bed)
                // The planner's own default when no meal is recorded: six hours after waking.
                val mealAbs = day.absolute(meal ?: wake.plusHours(6))

                for (slot in day.slots) {
                    val practice = library.byId(slot.protocolId)?.practice ?: continue
                    val window = practice.windowMin ?: continue
                    // A window the entry calls a preference is not a rule, so a slot outside it is
                    // not a violation. Skipped and counted, not excused: if no preferred window
                    // appears in the sweep the skip is untested, which the assertion below says.
                    if (practice.windowKind == BoundaryKind.Preferred) {
                        advisory++
                        continue
                    }
                    val anchor = when (practice.anchor) {
                        "wake" -> day.wakeMinute
                        "sleep" -> bedAbs
                        "meal" -> mealAbs
                        else -> {
                            skipped++
                            continue
                        }
                    }
                    checked++
                    val low = anchor + window.first
                    val high = anchor + window.last
                    val start = day.absolute(slot.start)
                    val end = day.absolute(slot.end)
                    if (start < low || end > high) {
                        outside.putIfAbsent(
                            slot.protocolId,
                            "wake=$wake bed=$bed heat=$heat short=$short late=$late meal=$meal: " +
                                "placed $start..$end, but the entry's window is $low..$high " +
                                "(${window.first}..${window.last} from ${practice.anchor})"
                        )
                    }
                }
            }
        }

        // The four dimensions this test varies, and the days they make together. A dimension cut
        // from three meals to one takes a third of the coverage with it and leaves the same five
        // protocols outside, so the test would still pass while checking less than it claims: the
        // count that would reveal it appears only in a message nobody sees while it is green.
        val expectedDays = schedules.size * flagStates.size * meals.size * sessions.size
        assertEquals(
            expectedDays, days,
            "the sweep assembled $days days, not the $expectedDays its four dimensions make: a " +
                "dimension was cut, and a green tick on a smaller sweep is not the same evidence"
        )
        // The floor below is the only assertion here that watches the size of a list. The day-count
        // assertion cannot: it compares the product of these four lists against a counter the loops
        // increment, so shortening a list moves both sides together and it stays green. It fires
        // only when a loop stops iterating. So this floor is what catches a shortened list, and a
        // later tidy-up that lowers it for tidiness removes the only thing watching that dimension.
        assertTrue(
            distinct.size >= 117,
            "only ${distinct.size} of $days days are distinct, below the 117 this sweep is known to " +
                "produce: a dimension that no longer changes the day is coverage that looks present " +
                "and is not. Raise this floor when a dimension is added, never lower it"
        )

        // Said on a green run, not only in a message nobody sees until something else fails: the
        // sweep's size is the thing that can shrink while the verdict stays the same, so the numbers
        // that hold it are printed as well as asserted.
        println(
            "sweep: $days days from ${schedules.size} schedules x ${flagStates.size} flags x " +
                "${meals.size} meals x ${sessions.size} sessions, ${distinct.size} distinct, " +
                "$checked placements checked ($skipped skipped, $advisory advisory), " +
                "${outside.size} protocols outside " +
                "the window their entry declares"
        )

        assertTrue(
            advisory > 0,
            "no preferred window appeared in the sweep, so skipping them proves nothing"
        )
        assertEquals(
            pinned, outside.keys,
            buildString {
                append("${outside.size} protocols are placed outside the window their entry declares, ")
                append("and $checked placements were checked ($skipped skipped for a free or clock anchor).\n")
                append("$days days assembled, ${distinct.size} of them distinct. ")
                append("A count of placements is worth only the distinct days behind it.\n")
                append("Fixed since this list was written, so delete its line: ")
                append((pinned - outside.keys).joinToString(", ").ifEmpty { "none" })
                append("\nNew violations, which need a fix or a pinned line with a reason:\n")
                outside.filterKeys { it !in pinned }.forEach { (id, where) -> append("  $id: $where\n") }
            }
        )
    }
}
