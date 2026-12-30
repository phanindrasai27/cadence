package dev.cadence.core

import java.io.File
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The day is the product, so its rules are tested rather than eyeballed: the
 * anchors, the three-prompt cap, the heat branch, the training conflicts and the
 * minimal day.
 */
class DayTest {

    private val library = Protocols.parse(File("../protocols/protocols.json").readText())

    private val officeDay = DayInputs(
        wake = LocalTime.of(7, 0),
        bed = LocalTime.of(23, 0),
        sunset = LocalTime.of(17, 45),
        now = LocalTime.of(9, 0)
    )

    private fun slot(day: Day, id: String) = day.slots.firstOrNull { it.protocolId == id }

    @Test
    fun `the day hangs off the two anchors`() {
        val early = DayPlanner.assemble(library, officeDay)
        val late = DayPlanner.assemble(library, officeDay.copy(wake = LocalTime.of(8, 30), bed = LocalTime.of(0, 30)))

        val earlyLight = slot(early, "light.morning")!!
        val lateLight = slot(late, "light.morning")!!
        assertEquals(LocalTime.of(7, 5), earlyLight.start)
        assertEquals(LocalTime.of(8, 35), lateLight.start)

        // The cut-off is ten hours before bed, whichever bed that is.
        assertEquals(LocalTime.of(13, 0), slot(early, "caffeine.cutoff")!!.start)
        assertEquals(LocalTime.of(14, 30), slot(late, "caffeine.cutoff")!!.start)
    }

    /**
     * The card prints the window beside the entry's own line, and the line states the dose:
     * "Ten minutes of outside light soon after waking". The window was five minutes, because
     * `lightMinutes` took the first of `duration_min`'s range rather than the clear-sky row the
     * entry carries, so the card said "07:05 until 07:10" above a sentence promising ten.
     */
    @Test
    fun `the morning light lasts the minutes its own card promises`() {
        val day = DayPlanner.assemble(library, officeDay)
        val light = slot(day, "light.morning")!!
        val clear = library.byId("light.morning")!!.practice!!.durationByCondition
            .first { it.first.contains("clear", ignoreCase = true) }.second
        assertEquals(10, clear, "the entry's clear-sky row moved, so this test is about a number it no longer carries")
        assertEquals(
            clear,
            light.minutes,
            "the card prints ${light.start} until ${light.end} under a line that says ten minutes"
        )
    }

    @Test
    fun `the evening is built backwards from bed`() {
        val day = DayPlanner.assemble(library, officeDay)
        assertEquals(LocalTime.of(20, 0), slot(day, "food.window")!!.start)
        // One to two hours before bed, which is what the library's entry says. It used to be
        // an hour, and the two-hour light block in front of it is what held it there.
        assertEquals(LocalTime.of(21, 5), slot(day, "sleep.winddown")!!.start)
        assertEquals(LocalTime.of(21, 0), slot(day, "light.evening-dim")!!.start)
        assertEquals(LocalTime.of(22, 30), slot(day, "sleep.environment")!!.start)
    }

    @Test
    fun `the afternoon light stops before sunset`() {
        val day = DayPlanner.assemble(library, officeDay)
        val afternoon = slot(day, "light.afternoon")!!
        assertTrue(
            !afternoon.end.isAfter(LocalTime.of(17, 0)),
            "afternoon light ran to ${afternoon.end} against a 17:45 sunset"
        )
    }

    @Test
    fun `heat drops the afternoon light and keeps the morning`() {
        val day = DayPlanner.assemble(library, officeDay.copy(heat = true))
        assertTrue(slot(day, "light.afternoon") == null, "afternoon light survived a hot day")
        assertTrue(slot(day, "light.morning") != null, "the morning light is the one that stays")
        assertTrue(day.sentence.contains("hot"), "the sentence should say it is hot: ${day.sentence}")
    }

    @Test
    fun `at most three prompts, and none after lights down`() {
        val day = DayPlanner.assemble(library, officeDay)
        assertTrue(day.prompts.size <= 3, "the app may not prompt more than three times: ${day.prompts.map { it.title }}")
        val lightsDown = slot(day, "light.evening-dim")!!.start
        day.prompts.forEach { prompt ->
            assertTrue(
                prompt.start.isBefore(lightsDown) || prompt.protocolId == "light.evening-dim",
                "${prompt.title} at ${prompt.start} is after lights down"
            )
        }
        assertEquals(3, day.prompts.size, "expected the morning, one current slot and the evening")
    }

    @Test
    fun `a morning workout absorbs the movement slot`() {
        val training = TrainingWindow(LocalTime.of(7, 30), LocalTime.of(8, 15))
        val day = DayPlanner.assemble(library, officeDay.copy(training = training))
        assertTrue(slot(day, "move.morning") == null, "movement was scheduled on top of a morning session")
        assertTrue(slot(day, "train.timing") != null)
    }

    @Test
    fun `cold never follows a session within four hours`() {
        val training = TrainingWindow(LocalTime.of(9, 0), LocalTime.of(10, 0))
        val day = DayPlanner.assemble(library, officeDay.copy(training = training))
        val cold = slot(day, "cold.exposure")
        if (cold != null) {
            val gap = cold.start.toSecondOfDay() - training.end.toSecondOfDay()
            assertTrue(gap >= 4 * 3600 || cold.start.isBefore(training.start), "cold sat $gap seconds after training")
        }
    }

    @Test
    fun `a short night keeps the morning and moves the session`() {
        val training = TrainingWindow(LocalTime.of(7, 30), LocalTime.of(8, 15))
        val day = DayPlanner.assemble(library, officeDay.copy(training = training, shortNight = true))
        assertEquals(LocalTime.of(7, 5), slot(day, "light.morning")!!.start, "the morning moved")
        val moved = slot(day, "train.timing")!!
        assertTrue(moved.start.isAfter(LocalTime.of(11, 0)), "the session stayed at ${moved.start}")
    }

    @Test
    fun `late training is not put inside three hours of bed`() {
        val training = TrainingWindow(LocalTime.of(21, 30), LocalTime.of(22, 30))
        val day = DayPlanner.assemble(library, officeDay.copy(training = training, lateTraining = true))
        val placed = slot(day, "train.timing")!!
        assertTrue(
            placed.start.isBefore(LocalTime.of(20, 0)),
            "a hard session landed at ${placed.start} with a 23:00 bed"
        )
    }

    @Test
    fun `three missed anchors collapse the day without mentioning them`() {
        val day = DayPlanner.assemble(library, officeDay.copy(missedShown = 3))
        assertTrue(day.minimal)
        assertEquals(
            listOf("light.morning", "caffeine.cutoff", "light.evening-dim"),
            day.slots.map { it.protocolId }
        )
        assertTrue(!day.sentence.contains("miss"), "the sentence mentions the misses: ${day.sentence}")
    }

    @Test
    fun `at three in the afternoon a missed morning does not hold the card`() {
        val afternoon = officeDay.copy(now = LocalTime.of(15, 0), done = emptySet())
        val day = DayPlanner.assemble(library, afternoon)
        val open = day.current
        assertTrue(open != null, "nothing is open at 15:00")
        assertTrue(
            open!!.protocolId != "light.morning",
            "the open slot at 15:00 is the morning light, which was missed hours ago"
        )
        assertTrue(!open.start.isBefore(LocalTime.of(13, 0)), "the open slot is at ${open.start}")
        assertTrue(day.slots.none { it.protocolId == "light.morning" && it.prompted })
    }

    @Test
    fun `a morning still inside its window is the open slot`() {
        val morning = officeDay.copy(now = LocalTime.of(7, 8), done = emptySet())
        val day = DayPlanner.assemble(library, morning)
        assertEquals("light.morning", day.current?.protocolId)
    }

    @Test
    fun `slots that overlap in time collide, not only slots that share a start`() {
        val day = DayPlanner.assemble(library, officeDay)
        val ordered = real(day).sortedBy { it.startMinute }
        ordered.zipWithNext().forEach { (a, b) ->
            assertTrue(
                !b.start.isBefore(a.end),
                "${a.title} (${a.start}-${a.end}) overlaps ${b.title} (${b.start}-${b.end})"
            )
        }
    }

    @Test
    fun `a done slot is marked done and the day moves on`() {
        val day = DayPlanner.assemble(library, officeDay.copy(done = setOf("light.morning")))
        assertTrue(slot(day, "light.morning")!!.done)
        assertTrue(day.current?.protocolId != "light.morning")
    }

    @Test
    fun `nothing the library calls reference-only ever reaches the day`() {
        val day = DayPlanner.assemble(library, officeDay)
        val referenceOnly = library.protocols.filter { it.isReferenceOnly }.map { it.id }.toSet()
        day.slots.forEach { slot ->
            assertTrue(slot.protocolId !in referenceOnly, "${slot.protocolId} is reference-only and was scheduled")
        }
    }

    @Test
    fun `the day sentence is a sentence in every branch`() {
        // Three sentences on this card shipped assembled rather than written, so the shape is
        // tested rather than eyeballed: a capital, a stop, and no bare "is light," which is an
        // adjective with no noun pretending to be a predicate.
        val branches = listOf(
            officeDay.copy(heat = true),
            officeDay.copy(shortNight = true),
            officeDay.copy(training = TrainingWindow(LocalTime.of(18, 0), LocalTime.of(19, 0), hard = true)),
            officeDay,
            officeDay.copy(yesterdayHard = true)
        )
        branches.forEach { inputs ->
            val s = DayPlanner.assemble(library, inputs).sentence
            assertTrue(s.first().isUpperCase(), "not capitalised: $s")
            assertTrue(s.endsWith("."), "no full stop: $s")
            assertTrue(!s.contains("is light,"), "a list pretending to be a predicate: $s")
        }
    }

    @Test
    fun `the fourteen-morning count is words, never a percentage`() {
        val words = DayPlanner.morningsInWords(11)
        // A sentence, not a fragment: the count word opens it and the sentence ends.
        assertEquals("Eleven of the last 14 mornings had the morning anchor.", words)
        assertTrue(!words.contains("%"))
    }
    @Test
    fun `the day changes when the clock moves`() {
        val morning = DayPlanner.assemble(library, officeDay.copy(now = LocalTime.of(9, 0), done = emptySet()))
        val afternoon = DayPlanner.assemble(library, officeDay.copy(now = LocalTime.of(15, 0), done = emptySet()))
        val morningOpen = morning.current
        val afternoonOpen = afternoon.current
        assertTrue(morningOpen != null && afternoonOpen != null, "nothing is open at one of the two times")
        assertTrue(
            morningOpen!!.protocolId != afternoonOpen!!.protocolId ||
                morningOpen.start != afternoonOpen.start,
            "the open card is the same at 09:00 and 15:00: ${morningOpen.protocolId} at ${morningOpen.start}"
        )
        assertTrue(
            afternoonOpen.start.isAfter(morningOpen.start),
            "the open card at 15:00 starts before the one at 09:00"
        )
        val morningPrompts = morning.prompts.map { it.protocolId }
        val afternoonPrompts = afternoon.prompts.map { it.protocolId }
        assertTrue(
            morningPrompts != afternoonPrompts,
            "the day is identical at 09:00 and 15:00, so nothing moves with the clock: $morningPrompts"
        )
    }

    /** The day's real slots: markers are labels on the timeline, not appointments. */
    private fun real(day: Day) = day.slots.filter { !it.isMarker }

    /** The app's own two passes, so a fixture cannot hand the planner the answer. */
    private fun asTheAppBuildsIt(now: LocalTime, done: Set<String> = emptySet(), shown: Set<String> = emptySet()): Day {
        val inputs = officeDay.copy(now = now, done = done, shown = shown, missedShown = 0)
        val provisional = DayPlanner.assemble(library, inputs)
        return DayPlanner.assemble(
            library,
            inputs.copy(missedShown = DayPlanner.missedShownSlots(provisional, now, shown))
        )
    }

    /** The app open every hour on the hour until [until], doing nothing: what it showed him. */
    private fun openAllDayUntil(until: LocalTime, done: Set<String> = emptySet()): Pair<Day, Set<String>> {
        val shown = mutableSetOf<String>()
        // Every five minutes, the way the app ticks: a ten-minute window cannot be missed
        // by a test that only looks on the hour.
        val steps = (until.toSecondOfDay() / 60 - 300) / 5
        for (step in 0..steps) {
            val at = LocalTime.of(5, 0).plusMinutes(step * 5L)
            val day = asTheAppBuildsIt(at, done, shown.toSet())
            // The app records every prompted slot whose window holds the clock, not just
            // the card in front, so the simulation has to record the same thing.
            day.slots
                .filter { it.prompted && !at.isBefore(it.start) && !at.isAfter(it.end) }
                .forEach { shown += it.protocolId }
        }
        return asTheAppBuildsIt(until, done, shown.toSet()) to shown.toSet()
    }

    @Test
    fun `an afternoon with nothing shown and nothing ticked is not the short version`() {
        for (hour in 6..23) {
            val day = asTheAppBuildsIt(LocalTime.of(hour, 0))
            assertTrue(
                !day.minimal,
                "the day collapsed at ${hour}:00 although the app never showed him a thing, " +
                    "so a day he never opened shrinks behind a sentence saying it was on purpose"
            )
        }
    }

    @Test
    fun `a day the app asked about and he did nothing collapses`() {
        val (day, shown) = openAllDayUntil(LocalTime.of(15, 0))
        // The count on the full day, before it collapses: the short day only holds three
        // slots, so counting there would understate what was missed.
        val atThree = LocalTime.of(15, 0)
        val full = DayPlanner.assemble(
            library,
            officeDay.copy(now = atThree, done = emptySet(), shown = shown, missedShown = 0)
        )
        val missed = DayPlanner.missedShownSlots(full, atThree, shown)
        println("shown by 15:00: $shown -> missed $missed")
        assertTrue(missed >= 3, "only $missed of the shown slots count as missed: $shown")
        assertTrue(day.minimal, "the app showed $missed slots he did not do, and the day stayed full")
        assertEquals(
            listOf("light.morning", "caffeine.cutoff", "light.evening-dim"),
            day.slots.map { it.protocolId }
        )
    }

    @Test
    fun `three shown with two done is not a collapsed day`() {
        val (_, shown) = openAllDayUntil(LocalTime.of(15, 0))
        // Three slots that count: not a boundary label, not an optional offer.
        // The full day, before it collapses: the short day only holds three slots.
        val atThree = DayPlanner.assemble(
            library,
            officeDay.copy(now = LocalTime.of(15, 0), shown = shown, missedShown = 0)
        )
        val counted = atThree.slots
            .filter {
                !it.isMarker && it.role != SlotRole.Optional && it.protocolId in shown &&
                    it.endMinute <= atThree.absolute(LocalTime.of(15, 0))
            }
            .map { it.protocolId }
        assertTrue(counted.size >= 3, "only ${counted.size} shown slots had closed by 15:00: $counted")
        val three = counted.take(3).toSet()
        val day = asTheAppBuildsIt(LocalTime.of(15, 0), done = three.take(2).toSet(), shown = three)
        assertTrue(!day.minimal, "two of the three shown slots were done and the day still collapsed")
        assertEquals(1, DayPlanner.missedShownSlots(day, LocalTime.of(15, 0), three))
    }

    @Test
    fun `the boundaries nobody can tick are not counted as misses`() {
        val (_, shown) = openAllDayUntil(LocalTime.of(23, 0))
        val day = asTheAppBuildsIt(LocalTime.of(23, 0), shown = setOf("sleep.consistency", "caffeine.cutoff", "sleep.environment"))
        assertEquals(
            0,
            DayPlanner.missedShownSlots(day, LocalTime.of(23, 0), setOf("sleep.consistency", "caffeine.cutoff", "sleep.environment")),
            "boundaries counted as misses"
        )
        assertTrue(!day.minimal, "three boundaries collapsed the day")
    }

    @Test
    fun `an optional slot he skipped is not a miss`() {
        val at = LocalTime.of(15, 0)
        // The cold card is the day's optional slot; the post-meal walk is core on a
        // normal day and only optional in heat, so it is not used here.
        val shown = setOf("cold.exposure")
        val day = asTheAppBuildsIt(at, shown = shown)
        assertEquals(
            0,
            DayPlanner.missedShownSlots(day, at, shown),
            "an optional slot was counted as a miss, so the app punishes him for using the option it offered"
        )
        assertTrue(!day.minimal, "skipping only optional slots collapsed the day")
    }

    @Test
    fun `the dip survives the cut-off on a sixteen-hour day`() {
        val pairs = listOf(
            LocalTime.of(7, 0) to LocalTime.of(23, 0),
            LocalTime.of(8, 30) to LocalTime.of(0, 30),
            LocalTime.of(6, 0) to LocalTime.of(22, 0),
            LocalTime.of(7, 0) to LocalTime.of(0, 0)
        )
        for ((wake, bed) in pairs) {
            val day = DayPlanner.assemble(library, officeDay.copy(wake = wake, bed = bed, now = wake.plusHours(6)))
            val dip = day.slots.firstOrNull { it.protocolId == "rest.nsdr" }
            assertTrue(
                dip != null,
                "the deep-rest slot is missing for a $wake wake and a $bed bed: " +
                    day.slots.joinToString { "${it.protocolId}@${it.start}" }
            )
        }
    }

    @Test
    fun `a marker takes no room, so it never knocks a slot out of the day`() {
        // On a 23:00 bed the caffeine cut-off lands on the dip's own minute. The cut-off is
        // a label on the timeline, so both survive and nothing has to move.
        val day = DayPlanner.assemble(library, officeDay.copy(bed = LocalTime.of(23, 0)))
        val dip = day.slots.firstOrNull { it.protocolId == "rest.nsdr" }
        val cutoff = day.slots.firstOrNull { it.protocolId == "caffeine.cutoff" }
        assertTrue(dip != null, "the dip is missing: unplaced ${day.unplaced}")
        assertTrue(cutoff != null, "the cut-off label is missing: unplaced ${day.unplaced}")
        assertTrue(cutoff!!.isMarker, "the cut-off is being treated as an appointment")
        // The cut-off used to land on the dip's own minute because the dip blocked its whole
        // window. The dip is now the entry's short duration rather than the window, so the two no
        // longer share a minute and this test no longer needs them to: what it is about is a label
        // taking no room, so it asserts the label sits inside the dip's own window and that
        // nothing was knocked out of the day.
        val window = library.byId("rest.nsdr")!!.practice!!.windowMin!!
        assertTrue(dip != null, "the dip is missing: unplaced ${day.unplaced}")
        assertEquals(emptyList(), day.unplaced, "the label knocked a slot out: ${day.unplaced}")
        val wake = officeDay.wake.hour * 60 + officeDay.wake.minute
        assertTrue(
            cutoff.startMinute - wake in window,
            "the label is no longer inside the dip's window: ${cutoff.startMinute - wake} against $window"
        )
    }

    @Test
    fun `when every prompt is behind him there is no open card`() {
        val late = DayPlanner.assemble(library, officeDay.copy(now = LocalTime.of(23, 30)))
        assertTrue(
            late.current == null,
            "at 23:30 the open card is ${late.current?.protocolId} at ${late.current?.start}, " +
                "whose window shut hours ago"
        )
        val afternoon = DayPlanner.assemble(library, officeDay.copy(now = LocalTime.of(15, 0)))
        assertTrue(afternoon.current != null, "at 15:00 nothing is open")
    }

    @Test
    fun `every anchor pair produces a coherent day, with nothing dropped silently`() {
        val wakes = listOf(5 to 0, 6 to 0, 7 to 0, 8 to 30, 9 to 0, 10 to 0, 14 to 0, 18 to 0, 20 to 0)
        val beds = listOf(21 to 0, 22 to 0, 22 to 30, 23 to 0, 23 to 30, 0 to 0, 0 to 30)
        var pairs = 0
        for ((wakeHour, wakeMinute) in wakes) {
            for ((bedHour, bedMinute) in beds) {
                val wake = LocalTime.of(wakeHour, wakeMinute)
                val bed = LocalTime.of(bedHour, bedMinute)
                pairs++
                val day = DayPlanner.assemble(
                    library,
                    officeDay.copy(wake = wake, bed = bed, now = wake.plusHours(3))
                )
                val label = "wake $wake bed $bed"
                val starts = real(day).map { it.startMinute }
                assertEquals(starts.distinct().size, starts.size, "$label: two slots share a minute: " +
                    real(day).joinToString { "${it.protocolId}@${it.start}" })
                assertEquals(starts.sorted(), starts, "$label: slots are not in time order")
                assertEquals(
                    day.wanted,
                    real(day).size + day.unplaced.size,
                    "$label: ${day.wanted} slots were wanted, ${real(day).size} placed, " +
                        "unplaced ${day.unplaced}"
                )
                val bedMinute = day.absolute(bed)
                real(day).forEach { slot ->
                    assertTrue(
                        slot.endMinute <= bedMinute,
                        "$label: ${slot.protocolId} ends at ${slot.end}, after the $bed bedtime"
                    )
                }
                // Twelve hours or more of day has room for everything the day asks for.
                if (bedMinute - day.wakeMinute >= 12 * 60) {
                    assertEquals(emptyList(), day.unplaced, "$label: a full day dropped ${day.unplaced}")
                }
            }
        }
        assertEquals(
            setOf("05:00", "06:00", "07:00", "08:30", "09:00", "10:00", "14:00", "18:00", "20:00"),
            wakes.map { "%02d:%02d".format(it.first, it.second) }.toSet(),
            "the wake axis lost a case"
        )
        assertEquals(
            setOf("21:00", "22:00", "22:30", "23:00", "23:30", "00:00", "00:30"),
            beds.map { "%02d:%02d".format(it.first, it.second) }.toSet(),
            "the bed axis lost a case"
        )
        println("anchor pairs: ${wakes.size} wakes x ${beds.size} beds = $pairs pairs")
        assertEquals(wakes.size * beds.size, pairs, "the anchor grid did not cover every pair")
    }

    @Test
    fun `a session before a late bedtime does not run past it`() {
        val day = DayPlanner.assemble(
            library,
            officeDay.copy(
                bed = LocalTime.of(23, 0),
                lateTraining = true,
                now = LocalTime.of(9, 0),
                training = TrainingWindow(LocalTime.of(21, 30), LocalTime.of(22, 30), hard = true)
            )
        )
        val session = day.slots.firstOrNull { it.protocolId == "train.timing" }
        assertTrue(session != null, "the session is missing: ${day.slots.map { it.protocolId }}")
        assertTrue(
            session!!.endMinute <= day.absolute(LocalTime.of(23, 0)),
            "the session runs to ${session.end}, past the 23:00 bedtime"
        )
    }

    @Test
    fun `a bedtime after midnight keeps the afternoon`() {
        val day = DayPlanner.assemble(
            library,
            officeDay.copy(wake = LocalTime.of(7, 0), bed = LocalTime.of(0, 30), now = LocalTime.of(9, 0))
        )
        assertTrue(
            day.slots.any { it.protocolId == "light.afternoon" },
            "the afternoon light was dropped on a day that ends after midnight: " +
                day.slots.joinToString { it.protocolId } + " unplaced ${day.unplaced}"
        )
        assertEquals(emptyList(), day.unplaced)
    }

    @Test
    fun `a ten-hour day does not stack two markers on one minute`() {
        val day = DayPlanner.assemble(
            library,
            officeDay.copy(wake = LocalTime.of(7, 0), bed = LocalTime.of(17, 0), now = LocalTime.of(9, 0))
        )
        val starts = real(day).map { it.startMinute }
        assertEquals(starts.distinct().size, starts.size, "two slots on one minute: " +
            real(day).joinToString { "${it.protocolId}@${it.start}" })
        assertEquals(day.wanted, real(day).size + day.unplaced.size, "a slot vanished without being reported")
    }

    @Test
    fun `every combination of anchors, sunset and session stays coherent`() {
        // Wakes on both sides of midday: a night-shift wake is where the wall-clock
        // assumptions hid, and a grid that stops at 10:00 stops where the bugs start.
        val wakes = listOf(5 to 0, 6 to 0, 7 to 0, 8 to 30, 9 to 0, 10 to 0, 14 to 0, 18 to 0, 20 to 0)
        val beds = listOf(21 to 0, 22 to 0, 22 to 30, 23 to 0, 23 to 30, 0 to 0, 0 to 30, 1 to 0, 1 to 30, 2 to 0)
        val sunsets = listOf(LocalTime.of(17, 45), null)
        val sessions = listOf<dev.cadence.core.TrainingWindow?>(
            null,
            TrainingWindow(LocalTime.of(20, 0), LocalTime.of(21, 0), hard = true),
            // Four hours long: it genuinely cannot fit inside a short day.
            TrainingWindow(LocalTime.of(20, 0), LocalTime.of(0, 0), hard = true)
        )
        var combinations = 0
        for ((wakeHour, wakeMinute) in wakes) {
            for ((bedHour, bedMinute) in beds) {
                for (sunset in sunsets) {
                    for (session in sessions) {
                        combinations++
                        val wake = LocalTime.of(wakeHour, wakeMinute)
                        val bed = LocalTime.of(bedHour, bedMinute)
                        val day = DayPlanner.assemble(
                            library,
                            officeDay.copy(
                                wake = wake,
                                bed = bed,
                                sunset = sunset,
                                training = session,
                                now = wake.plusHours(3)
                            )
                        )
                        val label = "wake $wake bed $bed sunset $sunset session ${session?.start}"
                        val starts = real(day).map { it.startMinute }
                        assertEquals(starts.distinct().size, starts.size, "$label: two slots share a minute: " +
                            real(day).joinToString { "${it.protocolId}@${it.start}" })
                        assertEquals(starts.sorted(), starts, "$label: slots are not in time order")
                        assertEquals(
                            day.wanted,
                            real(day).size + day.unplaced.size,
                            "$label: ${day.wanted} wanted, ${real(day).size} placed, unplaced ${day.unplaced}"
                        )
                        val bedMinute = day.absolute(bed)
                        real(day).forEach { slot ->
                            assertTrue(
                                slot.startMinute >= day.wakeMinute,
                                "$label: ${slot.protocolId} starts at ${slot.start}, before the $wake wake"
                            )
                            assertTrue(
                                slot.endMinute <= bedMinute,
                                "$label: ${slot.protocolId} ends at ${slot.end}, after the $bed bedtime"
                            )
                        }
                        assertTrue(
                            day.slots.any { it.protocolId == "food.window" },
                            "$label: the eating window was dropped"
                        )
                        if (session != null) {
                            val placedSession = day.slots.firstOrNull { it.protocolId == "train.timing" }
                            if (placedSession != null) {
                                assertTrue(
                                    placedSession.startMinute >= day.wakeMinute &&
                                        placedSession.endMinute <= bedMinute,
                                    "$label: the session is placed at ${placedSession.start}-${placedSession.end}, " +
                                        "outside the $wake to $bed day"
                                )
                            } else {
                                assertTrue(
                                    "train.timing" in day.unplaced,
                                    "$label: the session is neither placed nor reported"
                                )
                            }
                        }
                        if (bedMinute - day.wakeMinute >= 12 * 60 && session == null) {
                            assertEquals(emptyList(), day.unplaced, "$label: a full day dropped ${day.unplaced}")
                        }
                    }
                }
            }
        }
        // The axes themselves, written out, so deleting a wake fails here rather than
        // shrinking both sides of a self-referential count. Then the product, which is
        // only as good as these lists.
        assertEquals(
            setOf("05:00", "06:00", "07:00", "08:30", "09:00", "10:00", "14:00", "18:00", "20:00"),
            wakes.map { "%02d:%02d".format(it.first, it.second) }.toSet(),
            "the wake axis lost a case"
        )
        assertEquals(
            setOf("21:00", "22:00", "22:30", "23:00", "23:30", "00:00", "00:30", "01:00", "01:30", "02:00"),
            beds.map { "%02d:%02d".format(it.first, it.second) }.toSet(),
            "the bed axis lost a case"
        )
        assertEquals(
            setOf("17:45", "null"),
            sunsets.map { it?.toString() ?: "null" }.toSet(),
            "the sunset axis lost a case"
        )
        assertEquals(
            setOf("null", "20:00-21:00", "20:00-00:00"),
            sessions.map { it?.let { w -> "${w.start}-${w.end}" } ?: "null" }.toSet(),
            "the session axis lost a case"
        )
        val expected = wakes.size * beds.size * sunsets.size * sessions.size
        println("grid: ${wakes.size} wakes x ${beds.size} beds x ${sunsets.size} sunsets x " +
            "${sessions.size} sessions = $combinations combinations")
        assertEquals(expected, combinations, "the grid did not cover every combination")
    }

    @Test
    fun `his session outranks the evening light`() {
        val day = DayPlanner.assemble(
            library,
            officeDay.copy(
                wake = LocalTime.of(7, 0),
                bed = LocalTime.of(22, 0),
                training = TrainingWindow(LocalTime.of(20, 0), LocalTime.of(21, 0), hard = true),
                now = LocalTime.of(9, 0)
            )
        )
        val session = day.slots.firstOrNull { it.protocolId == "train.timing" }
        assertTrue(session != null, "the session was not placed: unplaced ${day.unplaced}")
        assertEquals(LocalTime.of(20, 0), session!!.start, "the session moved off the hour he chose")
        val light = day.slots.firstOrNull { it.protocolId == "light.evening-dim" }
        assertTrue(light != null, "the evening light vanished instead of moving: unplaced ${day.unplaced}")
        assertTrue(
            light!!.startMinute != session.startMinute,
            "the light and the session are on the same minute"
        )
    }

    @Test
    fun `a late session with no room in front of it is reported, not hidden`() {
        // A five-hour day: the session cannot fit anywhere.
        val day = DayPlanner.assemble(
            library,
            officeDay.copy(
                wake = LocalTime.of(18, 0),
                bed = LocalTime.of(23, 0),
                training = TrainingWindow(LocalTime.of(20, 0), LocalTime.of(22, 0), hard = true),
                now = LocalTime.of(18, 30)
            )
        )
        val session = day.slots.firstOrNull { it.protocolId == "train.timing" }
        assertTrue(
            session == null || session.endMinute <= day.absolute(LocalTime.of(23, 0)),
            "the session was placed at ${session?.start}-${session?.end}, past the 23:00 bedtime"
        )
        assertTrue(
            session != null || "train.timing" in day.unplaced,
            "the session is neither placed nor reported: unplaced=${day.unplaced}"
        )
        assertEquals(day.wanted, real(day).size + day.unplaced.size, "a slot vanished without being reported")
    }

    @Test
    fun `with no sunset the day still has its light and its eating window`() {
        val day = DayPlanner.assemble(library, officeDay.copy(sunset = null))
        assertTrue(day.usingDefaultLightTimes, "the day does not say it used default light times")
        assertTrue(
            day.slots.any { it.protocolId == "light.afternoon" },
            "the afternoon light was dropped with no sunset: ${day.slots.map { it.protocolId }}"
        )
        assertTrue(day.slots.any { it.protocolId == "food.window" }, "the eating window was dropped")
        val withSunset = DayPlanner.assemble(library, officeDay.copy(sunset = LocalTime.of(17, 45)))
        assertTrue(!withSunset.usingDefaultLightTimes, "a day with a real sunset claims to be using defaults")
    }

    // The three below are the exact inputs the random sweep found, kept as named cases so
    // a regression is caught by its own name rather than by a seed nobody re-reads.

    @Test
    fun `a collapsed day does not count its marker as a wanted slot`() {
        val day = DayPlanner.assemble(
            library,
            DayInputs(
                wake = LocalTime.of(20, 40),
                bed = LocalTime.of(15, 35),
                missedShown = 4,
                now = LocalTime.of(11, 20)
            )
        )
        assertTrue(day.minimal)
        assertEquals(day.wanted, real(day).size + day.unplaced.size, "the short day counted a marker as a slot")
    }

    @Test
    fun `a collapsed day never puts a slot before the wake`() {
        val day = DayPlanner.assemble(
            library,
            DayInputs(
                wake = LocalTime.of(18, 45),
                bed = LocalTime.of(19, 0),
                missedShown = 4,
                now = LocalTime.of(14, 40)
            )
        )
        assertTrue(day.minimal)
        day.slots.forEach { slot ->
            assertTrue(
                slot.startMinute >= day.wakeMinute,
                "${slot.protocolId} starts at ${slot.start}, before the 18:45 wake"
            )
        }
    }

    @Test
    fun `a collapsed day with no room stays coherent rather than stacking`() {
        // A zero-length day and a two-hour day: nothing fits, so the three must not pile up.
        for ((wake, bed) in listOf(LocalTime.of(17, 50) to LocalTime.of(17, 50), LocalTime.of(2, 35) to LocalTime.of(4, 40))) {
            val day = DayPlanner.assemble(
                library,
                DayInputs(wake = wake, bed = bed, missedShown = 4, now = wake)
            )
            assertTrue(day.minimal, "a missed morning did not collapse the day")
            val starts = real(day).map { it.startMinute }
            assertEquals(starts.distinct().size, starts.size, "two of the three share a minute: $starts")
            real(day).forEach { slot ->
                assertTrue(
                    slot.startMinute >= day.wakeMinute && slot.endMinute <= day.absolute(bed),
                    "${slot.protocolId} runs from ${slot.start} to ${slot.end}, outside $wake to $bed"
                )
            }
            assertEquals(day.wanted, real(day).size + day.unplaced.size, "the short day lost a slot silently")
        }
    }

    @Test
    fun `the day is over at the bedtime, whatever a window says`() {
        // The moment to check "a card is open" is taken from the day itself rather than written
        // down: which slots are prompted at 21:30 is the day model's business and it has changed
        // since this test was written, which is a fact about the test's assumption and not about
        // the bedtime rule the test is named for.
        val midday = DayPlanner.assemble(library, officeDay.copy(bed = LocalTime.of(23, 0), now = LocalTime.of(12, 0)))
        val whileOpen = midday.prompts.firstOrNull()?.start ?: LocalTime.of(12, 0)
        val before = DayPlanner.assemble(library, officeDay.copy(bed = LocalTime.of(23, 0), now = whileOpen))
        assertTrue(
            before.current != null,
            "nothing is open at $whileOpen, which is a prompted slot's own start on a 23:00 bed"
        )
        val after = DayPlanner.assemble(library, officeDay.copy(bed = LocalTime.of(23, 0), now = LocalTime.of(23, 15)))
        assertTrue(
            after.current == null,
            "at 23:15 on a 23:00 bedtime the open card is ${after.current?.protocolId} " +
                "at ${after.current?.start}, which is past the bedtime"
        )
        assertEquals(after.absolute(LocalTime.of(23, 0)), after.bedMinute, "the day does not carry its bedtime")
    }

    @Test
    fun `assembleToday is the app's own two passes, in one call`() {
        val at = LocalTime.of(15, 0)
        val shown = setOf("light.morning", "focus.block", "rest.nsdr")
        val inputs = officeDay.copy(now = at, shown = shown, done = emptySet())

        val byHand = run {
            val provisional = DayPlanner.assemble(library, inputs)
            DayPlanner.assemble(
                library,
                inputs.copy(missedShown = DayPlanner.missedShownSlots(provisional, at, shown))
            )
        }
        val inOne = DayPlanner.assembleToday(library, inputs)

        assertEquals(byHand.slots.map { it.protocolId }, inOne.slots.map { it.protocolId })
        assertEquals(byHand.minimal, inOne.minimal)
        assertTrue(inOne.minimal, "three shown and none done did not collapse the day")
    }

}
