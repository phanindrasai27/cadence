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
 * costs about the same per record at two sizes, so a change that makes it quadratic
 * goes red whatever the machine is doing. The two measurements are taken in the same
 * process, moments apart, so load lands on both and cancels. The per-step table is
 * still printed, because the numbers are worth reading; nothing is asserted on them.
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
     * The first [n] records of the shipped library, as JSON of the same shape.
     *
     * The library file is one array of objects, so the slice is the text up to the
     * close of the nth top-level object, with the array closed after it. Written by
     * hand rather than through a JSON library so the test adds no dependency and the
     * slice carries exactly the fields the full file carries.
     */
    private fun firstRecords(text: String, n: Int): String {
        var depth = 0
        var inString = false
        var escape = false
        var seen = 0
        for (i in text.indices) {
            val c = text[i]
            if (inString) {
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '[', '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 1) {
                        seen++
                        if (seen == n) return text.substring(0, i + 1) + "]"
                    }
                }
                ']' -> depth--
            }
        }
        error("the shipped library has fewer than $n records")
    }

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight"))

    @Test
    fun `the exercise parse costs the same per record at two sizes`() {
        val records = Catalog.parse(libraryText)
        assertEquals(897, records.size, "the shipped library is no longer 897 records")

        val small = firstRecords(libraryText, 100)
        assertEquals(100, Catalog.parse(small).size, "the 100-record slice does not parse to 100 records")

        val perRecordFull = median { Catalog.parse(libraryText) } / records.size
        val perRecordSmall = median { Catalog.parse(small) } / 100

        println("exercise parse: %.4f ms per record at 897, %.4f at 100".format(perRecordFull, perRecordSmall))
        assertTrue(
            perRecordFull < perRecordSmall * 3.0,
            ("the parse costs %.4f ms per record at 897 and %.4f at 100: it has stopped scaling "
                + "linearly, which is what this test is for").format(perRecordFull, perRecordSmall)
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
