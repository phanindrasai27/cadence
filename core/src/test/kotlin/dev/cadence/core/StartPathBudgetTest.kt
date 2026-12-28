package dev.cadence.core

import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The start-path CPU cost: the work the app does before the day screen exists,
 * measured on the assets it actually ships.
 *
 * This is not a device cold start and must never be quoted as one. It is the CPU
 * cost of parsing, merging, indexing and assembling, on the JVM, with the file
 * reading done outside the clock. A device adds class loading, Compose and disk.
 *
 * Why there is no millisecond budget here any more. This test used to assert the
 * whole path under 60 ms with no step over 25 ms except the exercise parse at 40 ms.
 * On this machine (one core) the parse measures 34 ms, which is 15% of headroom, and
 * under eight competing CPU loops it measures 42 ms: the budget was crossed by the
 * runner being busy, not by the code getting slower (#131, #111). A gate that fails
 * because the machine was busy teaches people to re-run until it is green, which is
 * worse than no gate.
 *
 * What is asserted instead is the thing the budget was protecting: that the parse
 * costs about the same per record at ten times the size, so a change that makes it
 * quadratic goes red whatever the machine is doing. The two measurements are taken in
 * the same process, moments apart, so load lands on both and cancels. The per-step
 * table is still printed, because the numbers are worth reading; nothing is asserted
 * on them.
 *
 * The comparison used to be the full library against a hundred-record slice, and that
 * failed on a clean tree two runs in three (#209): a hundred records parse in a fraction
 * of a millisecond, so the ratio measured the clock rather than the parse, and it swung
 * from 0.6 to 4.5 on correct code. Ten times the records is a contrast a quadratic parse
 * cannot survive and a clock cannot fake, because both sides are tens of milliseconds.
 */
class StartPathBudgetTest {

    private val root = File(
        System.getProperty("cadence.repoRoot")
            ?: error("cadence.repoRoot is not set; the test needs the repo, not a copy")
    )

    private val libraryText = File(root, "library/library.json").readText()
    private val protocolsText = File(root, "protocols/protocols.json").readText()

    /** Median of [runs] timings in milliseconds, after [warmUps] untimed runs. */
    private fun median(runs: Int = 20, warmUps: Int = 5, block: () -> Unit): Double {
        repeat(warmUps) { block() }
        val samples = (1..runs).map {
            val start = System.nanoTime()
            block()
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()
        return samples[samples.size / 2]
    }

    /**
     * The shipped library repeated [times] times, as one JSON array of the same shape.
     *
     * Written by hand rather than through a JSON library so the test adds no dependency: the
     * file is one array of objects, so the body between the outer brackets is the text to
     * repeat.
     */
    private fun repeated(text: String, times: Int): String {
        val open = text.indexOf('[')
        val close = text.lastIndexOf(']')
        require(open >= 0 && close > open) { "the shipped library is not one JSON array" }
        val body = text.substring(open + 1, close).trim().removeSuffix(",").trim()
        return "[" + (1..times).joinToString(",") { body } + "]"
    }

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight"))

    @Test
    fun `the exercise parse costs the same per record at ten times the size`() {
        val records = Catalog.parse(libraryText)
        assertEquals(897, records.size, "the shipped library is no longer 897 records")

        val tenTimes = repeated(libraryText, 10)
        assertEquals(
            8970, Catalog.parse(tenTimes).size,
            "the ten-times library does not parse to ten times the records"
        )

        // Ten times the records: a parse that stays linear keeps its per-record cost, and one
        // that has gone quadratic multiplies it by ten. Both sides are tens of milliseconds,
        // which is the point. The old test compared a hundred-record slice, which parses in a
        // fraction of a millisecond, against the full library, and on correct code that ratio
        // came out anywhere between 0.6 and 4.5 (#209): it was measuring the clock.
        val fullMs = median(runs = 10, warmUps = 3) { Catalog.parse(libraryText) }
        val tenMs = median(runs = 10, warmUps = 3) { Catalog.parse(tenTimes) }
        val perRecordFull = fullMs / 897
        val perRecordTen = tenMs / 8970

        println(
            "exercise parse: %.4f ms per record at 897 (%.2f ms), %.4f at ten times the size (%.2f ms)"
                .format(perRecordFull, fullMs, perRecordTen, tenMs)
        )
        assertTrue(
            perRecordTen < perRecordFull * 2.0,
            ("the parse costs %.4f ms per record at 897 and %.4f at ten times the size: it has "
                + "stopped scaling linearly, which is what this test is for").format(perRecordFull, perRecordTen)
        )
    }

    @Test
    fun `the start path does the work it says it does`() {
        val records = Catalog.parse(libraryText)
        val merged = Builtin.merge(records)
        val built = LibraryIndex(merged)
        val library = Protocols.parse(protocolsText)
        val inputs = DayInputs(
            wake = LocalTime.of(7, 0),
            bed = LocalTime.of(23, 0),
            sunset = LocalTime.of(17, 49),
            now = LocalTime.of(9, 0)
        )
        val day = DayPlanner.assemble(library, inputs)
        val schedule = Schedule.today(TrainingState(), Programs.all, merged, profile, LocalDate.of(2026, 12, 23))

        val search = built.search("core")

        val steps = linkedMapOf(
            "Protocols.parse" to median { Protocols.parse(protocolsText) },
            "exercise parse (897 records)" to median { Catalog.parse(libraryText) },
            "Builtin.merge" to median { Builtin.merge(records) },
            "LibraryIndex" to median { LibraryIndex(merged) },
            "LibraryIndex.search" to median { built.search("core") },
            "Schedule.today" to median { Schedule.today(TrainingState(), Programs.all, merged, profile, LocalDate.of(2026, 12, 23)) },
            "DayPlanner.assemble" to median { DayPlanner.assemble(library, inputs) }
        )
        println("start-path CPU cost (median of 20 after 5 warm-ups, ms; printed, not asserted):")
        steps.forEach { (name, ms) -> println("  %-30s %7.3f".format(name, ms)) }
        println("  %-30s %7.3f".format("total", steps.values.sum()))

        assertEquals(897, records.size, "the shipped library is no longer 897 records")
        assertEquals(901, merged.size, "the merge no longer returns 897 shipped records plus 4 builtins")
        assertEquals(104, search.size, "search('core') no longer returns 104 results")
        assertEquals(14, day.slots.size, "the day no longer assembles to 14 slots")
        assertEquals(8, schedule.blocks.size, "the generated session no longer has 8 blocks")
        assertTrue(library.valid, "the shipped protocols do not validate")
    }
}
