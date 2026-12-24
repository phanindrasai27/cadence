package dev.cadence.core

import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The day's invariants over thousands of random inputs, not a hand-picked grid.
 *
 * The grids cover the shapes someone thought of. This covers the ones nobody did: a
 * random wake, a random bedtime, a random sunset, a random session, and then the
 * properties that must hold whatever came in. A fixed seed keeps it reproducible, and a
 * failure prints the inputs that produced it.
 */
class DayInvariantsTest {

    private val library: ProtocolLibrary by lazy {
        Protocols.parse(java.io.File("../protocols/protocols.json").readText())
    }

    private fun randomTime(random: Random): LocalTime =
        LocalTime.of(random.nextInt(24), random.nextInt(12) * 5)

    @Test
    fun `every day the planner can be given keeps its invariants`() {
        val random = Random(20261223)
        val runs = 2000
        var withSession = 0
        var minimal = 0
        var withUnplaced = 0
        var refusals = 0
        repeat(runs) { index ->
            val wake = randomTime(random)
            val bed = randomTime(random)
            val inputs = DayInputs(
                wake = wake,
                bed = bed,
                sunset = if (random.nextBoolean()) randomTime(random) else null,
                lastMeal = if (random.nextBoolean()) randomTime(random) else null,
                heat = random.nextBoolean(),
                shortNight = random.nextBoolean(),
                lateTraining = random.nextBoolean(),
                yesterdayHard = random.nextBoolean(),
                training = if (random.nextBoolean()) {
                    val start = randomTime(random)
                    TrainingWindow(start, start.plusMinutes(random.nextLong(10, 180)), random.nextBoolean())
                } else null,
                done = library.protocols.map { it.id }.filter { random.nextInt(5) == 0 }.toSet(),
                missedShown = random.nextInt(5),
                shown = library.protocols.map { it.id }.filter { random.nextInt(6) == 0 }.toSet(),
                now = randomTime(random)
            )
            val label = "run $index: $inputs"
            val day = DayPlanner.assemble(library, inputs)

            if (inputs.training != null) withSession++
            if (day.minimal) minimal++
            if (day.unplaced.isNotEmpty()) withUnplaced++
            if ("cold.exposure" in day.unplaced) refusals++

            val real = day.slots.filter { !it.isMarker }
            assertEquals(day.wanted, real.size + day.unplaced.size, "$label: slots vanished")
            // A refusal has to carry its reason to the screen, and a reason that names nothing on
            // the day is a sentence about a slot nobody can find. Both halves are asserted, because
            // the reporting half is the half that can be deleted while every tick stays green.
            assertEquals(
                day.unplaced.filter { it in day.unplacedReasons }.toSet(), day.unplacedReasons.keys,
                "$label: a reason is attached to something not on the unplaced list, or a refusal " +
                    "reached the screen without one"
            )
            day.unplacedReasons.forEach { (id, reason) ->
                assertTrue(reason.isNotBlank(), "$label: $id was refused with a blank reason")
            }
            assertEquals(real.map { it.startMinute }.sorted(), real.map { it.startMinute }, "$label: out of order")

            val bedMinute = day.absolute(bed)
            real.forEach { slot ->
                assertTrue(slot.startMinute >= day.wakeMinute, "$label: ${slot.protocolId} starts before the wake")
                assertTrue(slot.endMinute <= bedMinute, "$label: ${slot.protocolId} ends after the bed")
                assertTrue(slot.endMinute >= slot.startMinute, "$label: ${slot.protocolId} ends before it starts")
            }

            val ordered = real.sortedBy { it.startMinute }
            ordered.zipWithNext().forEach { (a, b) ->
                assertTrue(
                    b.startMinute >= a.endMinute,
                    "$label: ${a.protocolId} and ${b.protocolId} overlap"
                )
            }

            day.current?.let { open ->
                assertTrue(open.prompted, "$label: the open card is not a prompted slot")
                assertTrue(!open.done, "$label: the open card is already done")
                assertTrue(open.startMinute in 0..(48 * 60), "$label: the open card is not on the day")
            }

            if (day.minimal) {
                val ids = day.slots.map { it.protocolId }.toSet()
                assertTrue(
                    ids.all { it in setOf("light.morning", "caffeine.cutoff", "light.evening-dim") },
                    "$label: the short day holds something other than the three: $ids"
                )
            }
        }
        println(
            "day invariants: $runs random days, $withSession with a session, $minimal collapsed, " +
                "$withUnplaced with something unplaced, $refusals with cold exposure refused"
        )
        // The reporting half is only worth having if this sweep reaches the case that uses it: a
        // floor of zero would pass on a sweep that never refuses a cold exposure, which is the same
        // coverage-shaped hole as a dimension quietly cut. The number printed above is the floor.
        assertTrue(
            refusals >= 23,
            "only $refusals of $runs days were refused a cold exposure, and this seed is known to produce " +
                "exactly 23: the refusal stopped refusing on days it used to. Raise this floor when the " +
                "rule reaches more days, never lower it - a floor chosen just under the observed count " +
                "is a number chosen to pass, and it lets the rule go quiet on the difference"
        )
    }
}
