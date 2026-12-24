package dev.cadence.core

import java.io.File
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The day engine, swept over the clock and the day flags rather than spot-checked.
 *
 * Every other day test passes one input and asserts one slot. This file assembles
 * the day in 18,432 combinations (96 times of day, four done-states, four flag
 * states, three missed-slot counts, four wake/bed schedules, a hard session in
 * every one) and asserts the rules that have to hold in all of them. The total is
 * read back off this header by `the header states the grid's size`, so a schedule
 * added to the list below fails there rather than leaving the two out of step. It exists because a bug reached a screen that 101 green tests could
 * not see: the app collapsed the whole day to three slots every afternoon.
 *
 * Two thresholds are decisions, not accidents, and they are named here so that a
 * later edit has to argue with a constant instead of quietly changing behaviour:
 *
 *  - [STALE_OPEN_MINUTES]: how long the open card may stay open after its slot
 *    started. The day design keeps the morning anchor visible for two hours after
 *    waking, so 120 minutes is the design's own number. Anything older is a card
 *    asking for something that is no longer due.
 *  - [COLLAPSE_AFTER_MISSES]: a day may only collapse to the short version when
 *    this many anchors *that a person can tick* are past and undone. The wake time
 *    and the caffeine cut-off are boundaries, not tasks, and do not count.
 */
class DayPropertyTest {

    private val library = Protocols.parse(File("../protocols/protocols.json").readText())
    private val referenceOnly = library.protocols.filter { it.isReferenceOnly }.map { it.id }.toSet()
    private val training = TrainingWindow(LocalTime.of(18, 0), LocalTime.of(18, 45))

    private val doneStates = listOf(
        emptySet(),
        setOf("light.morning"),
        setOf("sleep.consistency", "light.morning"),
        setOf("sleep.consistency", "light.morning", "caffeine.cutoff")
    )

    /** heat, short night, late training */
    private val flagStates = listOf(
        Triple(false, false, false),
        Triple(true, false, false),
        Triple(false, true, false),
        Triple(false, false, true)
    )

    /**
     * Nothing missed, one anchor missed, and enough to collapse the day. The collapse is
     * the branch the grid could not reach while this list was a constant zero: the engine
     * only shortens the day at three, so a grid that always passed zero asserted a rule it
     * could never break. A collapse on the 09:30-to-01:30 schedule is the case the day-minute
     * space exists for, because that is where a wall-clock comparison reads 00:45 as earlier
     * than 23:00.
     */
    private val missedStates = listOf(0, 1, 3)

    /** Early riser, the default, and someone who goes to bed after midnight. */
    private val schedules = listOf(
        LocalTime.of(5, 0) to LocalTime.of(21, 30),
        LocalTime.of(7, 0) to LocalTime.of(23, 0),
        LocalTime.of(9, 30) to LocalTime.of(1, 30),
        // A night that starts after the evening. It puts the bedtime near the clock's own
        // late hours, which is where a card surviving past bedtime would show up if the
        // placement bound ever stopped holding. A 22:00-to-02:00 day is deliberately not
        // here: it is a four-hour night, and it breaks a different rule - the morning light
        // lands after the evening one - so it is a schedule the library does not model
        // rather than a case this test should cover.
        LocalTime.of(19, 0) to LocalTime.of(23, 0)
    )

    private fun day(
        now: LocalTime,
        done: Set<String>,
        heat: Boolean,
        shortNight: Boolean,
        lateTraining: Boolean,
        missed: Int = 0,
        wake: LocalTime = LocalTime.of(7, 0),
        bed: LocalTime = LocalTime.of(23, 0)
    ): Day = DayPlanner.assemble(
        library,
        DayInputs(
            wake = wake,
            bed = bed,
            sunset = LocalTime.of(17, 45),
            lastMeal = null,
            heat = heat,
            shortNight = shortNight,
            lateTraining = lateTraining,
            yesterdayHard = false,
            training = training,
            done = done,
            missedShown = missed,
            now = now
        )
    )

    private fun clock(): List<LocalTime> =
        (0 until 96).map { LocalTime.of(it / 4, (it % 4) * 15) }

    @Test
    fun `the day obeys its rules across the clock and the flags`() {
        // A rule that goes vacuously true when its subject disappears is the quietest
        // failure there is. The reference-only rule has one subject in the whole library,
        // so if that entry loses its flag the rule stops testing anything without saying so.
        assertTrue(
            referenceOnly.isNotEmpty(),
            "the library has no reference-only protocol, so the rule about placing one tests nothing"
        )
        val violations = mutableListOf<String>()
        var cells = 0
        var collapsed = 0

        for ((wake, bed) in schedules) for (now in clock()) for (done in doneStates)
        for ((heat, short, late) in flagStates) for (missed in missedStates) {
            val assembled = day(now, done, heat, short, late, missed, wake, bed)
            cells++
            if (assembled.minimal) collapsed++
            val where = "wake=$wake bed=$bed now=$now done=${done.size} heat=$heat short=$short late=$late missed=$missed"
            val ordered = assembled.slots.sortedBy { it.start }
            val lightsDown = ordered.firstOrNull { it.protocolId == "light.evening-dim" }?.start

            if (assembled.prompts.size > 3) {
                violations += "$where: ${assembled.prompts.size} prompts, the cap is 3"
            }
            assembled.prompts.filter { it.protocolId != "light.evening-dim" }.forEach { slot ->
                if (lightsDown != null && !slot.start.isBefore(lightsDown)) {
                    violations += "$where: ${slot.protocolId} is prompted at ${slot.start}, after lights down at $lightsDown"
                }
            }
            assembled.slots.filter { it.protocolId in referenceOnly }.forEach { slot ->
                violations += "$where: ${slot.protocolId} is reference-only and was placed on the day"
            }
            assembled.slots.filter { it.done && it.prompted }.forEach { slot ->
                violations += "$where: ${slot.protocolId} is done and still prompted"
            }
            // A zero-length slot is a marker (a cut-off, lights down), not an activity:
            // sitting inside a block is what a boundary is for.
            ordered.filter { it.start != it.end }.zipWithNext { a, b ->
                if (b.start.isBefore(a.end)) {
                    violations += "$where: ${a.protocolId} (${a.start}-${a.end}) overlaps ${b.protocolId} at ${b.start}"
                }
            }
            ordered.forEach { slot ->
                if (library.byId(slot.protocolId) == null) {
                    violations += "$where: ${slot.protocolId} is not in the library"
                }
            }
            if (assembled.minimal) {
                if (assembled.slots.size != 3) {
                    violations += "$where: the short day has ${assembled.slots.size} slots, not 3"
                }
                if (assembled.sentence.contains("miss", ignoreCase = true)) {
                    violations += "$where: the short day mentions the misses"
                }
            } else {
                val open = assembled.current
                // Outside the day (before waking, after bedtime) nothing is expected to
                // be open: the next thing is tomorrow's morning.
                val insideDay = now in wake..bed || (bed < wake && (now >= wake || now <= bed))
                // Only a prompted slot is owed a card. The day deliberately keeps most of
                // its slots closed, so "upcoming" is not the same as "should be open".
                // A prompt whose window has closed owes nothing: the design says the day
                // stops prompting after lights down, so an empty evening is correct.
                // Compare in day minutes, not wall-clock times: a 01:30 bedtime puts the
                // evening after midnight, and 00:45 is later than 23:00, not earlier.
                val promptedAhead = assembled.prompts.count {
                    !it.done && assembled.absolute(it.start) > assembled.absolute(now)
                }
                if (open == null && promptedAhead > 0 && insideDay) {
                    violations += "$where: nothing is open, but $promptedAhead prompted slots are ahead"
                }
                // Staleness is a question about a live day: "what should I do now".
                // After bedtime the question is whether anything should be open at
                // all, which is its own test below.
                if (open != null && assembled.absolute(now) < assembled.bedMinute) {
                    val ageMinutes = assembled.absolute(now) - assembled.absolute(open.start)
                    if (ageMinutes > STALE_OPEN_MINUTES) {
                        violations += "$where: the open card ${open.protocolId} started $ageMinutes minutes ago"
                    }
                }
            }
        }

        // Every branch of the grid has to be reached, or the rule that lives in it is
        // decoration. The collapsed day was unreachable for as long as this grid passed a
        // constant zero for missed slots, and the assertions inside that branch could not fire.
        val expected = schedules.size * clock().size * doneStates.size * flagStates.size * missedStates.size
        assertTrue(
            cells == expected,
            "the grid assembled $cells days, not the $expected its dimensions imply"
        )
        assertTrue(
            collapsed > 0,
            "the grid never collapsed the day, so the assertions inside that branch cannot fire"
        )
        println("DayPropertyTest: $cells days assembled, $collapsed of them collapsed")

        assertTrue(
            violations.isEmpty(),
            "${violations.size} rule violations across the grid:\n" + violations.take(25).joinToString("\n")
        )
    }

    /**
     * The app's own input construction, reproduced: MainActivity assembles once to
     * count the anchors already behind him, then assembles again with that count.
     *
     * This mirrors app/src/main/kotlin/dev/cadence/app/MainActivity.kt rather than
     * It no longer mirrors the count: `DayPlanner.missedShownSlots` and
     * `DayPlanner.assembleToday` are the one implementation, and this calls them. The only
     * thing modelled here is what the app would have shown him, which for a test is the
     * prompts of the first pass.
     */
    private fun appDay(now: LocalTime, done: Set<String>): Day {
        val inputs = DayInputs(
                wake = LocalTime.of(7, 0),
                bed = LocalTime.of(23, 0),
                sunset = LocalTime.of(17, 45),
                heat = false,
                shortNight = false,
                lateTraining = false,
                yesterdayHard = false,
                training = training,
                done = done,
                missedShown = 0,
                now = now
            )
        val first = DayPlanner.assemble(library, inputs)
        val shown = first.prompts.map { it.protocolId }.toSet()
        // The app's own two passes, in core, called rather than mirrored.
        return DayPlanner.assembleToday(library, inputs.copy(shown = shown))
    }

    /**
     * The header's total is the number a reader trusts, so it is checked against the grid
     * rather than maintained beside it. Reading this file is deliberate: a constant in the
     * test asserting another constant would go stale in exactly the same way, and the
     * dimension lists are the only place the grid's size actually comes from.
     */
    @Test
    fun `the header states the grid's size`() {
        val source = File("src/test/kotlin/dev/cadence/core/DayPropertyTest.kt").readText()
        val stated = Regex("the day in ([0-9,]+) combinations").find(source)?.groupValues?.get(1)
        assertNotNull(stated, "the header no longer states the grid's size in the form this test reads")
        val claimed = stated.replace(",", "").toInt()
        val expected = schedules.size * clock().size * doneStates.size * flagStates.size * missedStates.size
        assertEquals(expected, claimed, "the header says $claimed combinations, the grid assembles $expected")
    }

    /**
     * The bound the bedtime relies on. `current` has no bedtime check: it does not need one
     * because every slot is placed inside the day, and a slot ending exactly at the bedtime
     * is never prompted. This is the test that holds that up - if placement ever lets a slot
     * end after the bedtime, this fails here rather than showing up as a card at midnight.
     */
    @Test
    fun `no slot is placed outside the day`() {
        val outside = mutableListOf<String>()
        for ((wake, bed) in schedules) for (now in clock()) for (done in doneStates) {
            val assembled = day(now, done, heat = false, shortNight = false, lateTraining = false, wake = wake, bed = bed)
            assembled.slots.forEach { slot ->
                if (slot.startMinute < assembled.wakeMinute || slot.endMinute > assembled.bedMinute) {
                    outside += "wake=$wake bed=$bed now=$now: ${slot.protocolId} sits at " +
                        "${slot.startMinute}..${slot.endMinute}, outside ${assembled.wakeMinute}..${assembled.bedMinute}"
                }
            }
        }
        assertTrue(outside.isEmpty(), "${outside.size} slots sit outside their day:\n" + outside.take(10).joinToString("\n"))
    }

    /**
     * After bedtime the day is over and nothing should be waiting on him.
     *
     * It used to be the open 21:00 lights-down card at 23:15 in 48 of the grid's cells.
     * The day now closes at its own bedtime, so the question is asked of the field the
     * day carries, `bedMinute`, not of a constant: the 01:30 schedule puts the evening
     * after midnight, where comparing LocalTimes would call 00:45 earlier than 23:00.
     */
    @Test
    fun `the screen's bedtime question is asked on the day's own minutes`() {
        val late = day(
            LocalTime.of(12, 0), emptySet(),
            heat = false, shortNight = false, lateTraining = false,
            wake = LocalTime.of(9, 30), bed = LocalTime.of(1, 30)
        )
        // The comparison the screen used, kept here as the defect it was: two wall-clock
        // times say noon is past a 01:30 bedtime.
        assertTrue(
            !LocalTime.of(12, 0).isBefore(LocalTime.of(1, 30)),
            "the wall-clock comparison no longer produces the case this test exists for"
        )
        assertFalse(late.pastBedtime(LocalTime.of(12, 0), LocalTime.of(1, 30)), "noon is not past a 01:30 bedtime")
        assertFalse(late.pastBedtime(LocalTime.of(0, 45), LocalTime.of(1, 30)), "00:45 is before a 01:30 bedtime")
        assertTrue(late.pastBedtime(LocalTime.of(1, 30), LocalTime.of(1, 30)), "the bedtime minute itself is past")
        assertTrue(late.pastBedtime(LocalTime.of(2, 0), LocalTime.of(1, 30)), "02:00 is past a 01:30 bedtime")
        // And the ordinary case still works: a 23:00 bedtime closes at 23:00.
        val early = day(
            LocalTime.of(22, 0), emptySet(),
            heat = false, shortNight = false, lateTraining = false,
            wake = LocalTime.of(7, 0), bed = LocalTime.of(23, 0)
        )
        assertFalse(early.pastBedtime(LocalTime.of(22, 0), LocalTime.of(23, 0)), "22:00 is before a 23:00 bedtime")
        assertTrue(early.pastBedtime(LocalTime.of(23, 30), LocalTime.of(23, 0)), "23:30 is past a 23:00 bedtime")
        assertTrue(early.pastBedtime(LocalTime.of(23, 0), null), "with no override the day's own bedtime is used")
    }

    @Test
    fun `after bedtime nothing is open`() {
        val stillOpen = mutableListOf<String>()
        for ((wake, bed) in schedules) for (now in clock()) for (done in doneStates) {
            val assembled = day(now, done, heat = false, shortNight = false, lateTraining = false, wake = wake, bed = bed)
            if (assembled.bedMinute != assembled.absolute(bed)) {
                stillOpen += "wake=$wake bed=$bed now=$now: the day carries bedMinute ${assembled.bedMinute}, not ${assembled.absolute(bed)}"
                continue
            }
            if (assembled.absolute(now) < assembled.bedMinute) continue
            assembled.current?.let { stillOpen += "wake=$wake bed=$bed now=$now: ${it.protocolId} is still open" }
        }
        assertTrue(stillOpen.isEmpty(), "${stillOpen.size} cells keep a card open after bedtime:\n" + stillOpen.take(10).joinToString("\n"))
    }

    /**
     * The rule the app breaks today. Kept as a decision with a named threshold
     * rather than dropped, and quarantined so the build stays green while the day
     * screen is rebuilt. Enabling this is the acceptance test for that rebuild.
     */
    @Test
    fun `a day collapses only when three anchors a person can tick are missed`() {
        val collapses = mutableListOf<String>()

        for (now in clock()) for (done in doneStates) {
            val assembled = appDay(now, done)
            if (!assembled.minimal) continue
            val tickable = assembled.slots.filter { it.role == SlotRole.Anchor && it.doneLabel.isNotBlank() }
            val missed = tickable.count { it.start.isBefore(now) && !it.done }
            if (missed < COLLAPSE_AFTER_MISSES) {
                collapses += "now=$now done=${done.size}: short day with $missed missed anchors a person can tick"
            }
        }

        assertTrue(
            collapses.isEmpty(),
            "${collapses.size} cells collapse the day without $COLLAPSE_AFTER_MISSES missed anchors:\n" +
                collapses.take(10).joinToString("\n")
        )
    }

    private companion object {
        /** The sweep's wake time. */
        val WakeTime: LocalTime = LocalTime.of(7, 0)

        /** The design keeps the morning open for two hours; older than that is stale. */
        const val STALE_OPEN_MINUTES = 120

        /** Anchors a person can tick, missed, before the day may collapse. */
        const val COLLAPSE_AFTER_MISSES = 3
    }
}
