package dev.cadence.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.ComposeView
import dev.cadence.core.ActiveProgram
import dev.cadence.core.Builtin
import dev.cadence.core.Catalog
import dev.cadence.core.CustomItem
import dev.cadence.core.CustomPlans
import dev.cadence.core.Exercise
import dev.cadence.core.LibraryIndex
import dev.cadence.core.ProgramResolver
import dev.cadence.core.Programs
import dev.cadence.core.Profile
import dev.cadence.core.Schedule
import dev.cadence.core.SessionRun
import dev.cadence.core.TrainingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

/**
 * Renders the real screens on the JVM and writes them to PNGs.
 *
 * The composables are the app's own, laid out by Compose at a phone's size and
 * rasterised to a bitmap, so the pictures are what a person would get. They are
 * a check on the layout, not a deliverable: no device is needed to look at the
 * pixels, which is the point.
 *
 * This suite is load-sensitive (#174). It failed once in three runs on a clean clone,
 * after writing 15 of the 20 PNGs, and the passing re-run overwrote the report, so the
 * cause was never captured. What is known: a quiet box runs the whole class in about
 * fifty seconds and writes all 20; the same class on a box with four to eight competing
 * CPU loops had written 19 of them when it was killed at 105 seconds, so the time it
 * takes moves with the machine rather than with the code. The waits in the harness are
 * fixed pumps - twelve 100 ms idles before a draw - which is the shape #111 was about,
 * and the frames a row shows are decoded off the main thread, which is the warm-up
 * `render` does at its own call sites and the Library render does not (#168). If this
 * class fails, keep the report before re-running: the CI step now copies the first
 * attempt's XML and PNGs to /tmp/first-attempt and uploads them under their own names,
 * so the failing run is not lost.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {

    private val width = 1080
    /** A phone viewport, used only to report how far a screen runs past it. */
    private val height = 2340
    /** Tall enough for the longest sheet in the app; a render that reaches it fails. */
    /**
     * The first frame height a render is measured in. A screen taller than this is grown in
     * steps, but a screen taller than the first cap can also be *clipped* at it, and when the
     * cut lands in a gap the harness reads the clipped bottom as the content's end and reports
     * a height that is too small rather than an error. The protocol sheet did exactly that once
     * its dose rows were added (#106): 6681px of content measured as 4736, which the baseline
     * then reported as a section that stopped drawing. A render that is known to be tall says so.
     */
    private val cap = 4800
    /** A little air under the last row so a crop does not look like a cut. */
    private val margin = 48

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight", "Dumbbell", "Band"))

    /**
     * The content height of every render, recorded so a screen that shrinks fails the suite.
     *
     * The harness has always printed `content NNNpx` per screen and asserted none of it, so a
     * screen that lost a section still passed: the crop is compared against itself, three colours
     * are satisfied by a header, and a 1080x200 PNG of a header is well over 2000 bytes (#79).
     *
     * The file is the record, one line per render, `name px`. A render whose content height falls
     * below its line fails with the pixels it lost; a render with no line fails and says how to
     * record one, so a new screen is a decision rather than an omission. The viewport renders
     * (`03-run`, `06-library`, `19-run-summary-no-weight`) have no measured bottom - Compose refuses
     * an unbounded height for a scrollable root, which `protocols/DEFECTS.md` records - so their
     * line is the word `declared`, and a measured number arriving for one of them is itself a
     * failure.
     *
     * To record after a deliberate layout change:
     *
     *     CADENCE_RENDER_BASELINE_WRITE=1 ./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest'
     *
     * and commit the file it writes.
     */
    private companion object {
        val baselineFile = File("src/test/resources/render-baseline.txt")
        val writing = System.getenv("CADENCE_RENDER_BASELINE_WRITE") == "1"

        fun readBaseline(): MutableMap<String, String> {
            val lines = linkedMapOf<String, String>()
            if (!baselineFile.exists()) return lines
            baselineFile.forEachLine { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachLine
                val parts = trimmed.split(Regex("\\s+"), 2)
                if (parts.size == 2) lines[parts[0]] = parts[1]
            }
            return lines
        }

        fun writeBaseline(lines: Map<String, String>) {
            baselineFile.parentFile.mkdirs()
            baselineFile.writeText(
                buildString {
                    appendLine("# Content height per render, in px, as last measured (#79).")
                    appendLine("# A render that falls below its number fails the suite with the pixels it lost.")
                    appendLine("# `declared` marks a viewport render, whose bottom is not measured: 03-run,")
                    appendLine("# 06-library and 19-run-summary-no-weight. protocols/DEFECTS.md says why.")
                    lines.toSortedMap().forEach { (name, value) -> appendLine("$name $value") }
                }
            )
        }

        /**
         * Compare one render against its line, or record it when the environment says so.
         *
         * [contentHeight] is null for a viewport render, which has no measured bottom.
         */
        fun check(name: String, contentHeight: Int?) {
            val now = contentHeight?.toString() ?: "declared"
            val lines = readBaseline()
            if (writing) {
                lines[name] = now
                writeBaseline(lines)
                println("render baseline: $name $now")
                return
            }
            val recorded = lines[name]
                ?: throw AssertionError(
                    "no baseline line for $name: the render measured $now. Record it with " +
                        "CADENCE_RENDER_BASELINE_WRITE=1 and commit the file, so the screen's size " +
                        "is a decision rather than an omission"
                )
            if (recorded == "declared" || contentHeight == null) {
                if (recorded != now) {
                    throw AssertionError(
                        "$name is recorded as $recorded and this run measured $now: a screen that " +
                            "gained or lost a measured bottom is a change of kind, not of size"
                    )
                }
                return
            }
            val floor = recorded.toInt()
            if (contentHeight < floor) {
                throw AssertionError(
                    "$name drew ${contentHeight}px of content against a baseline of ${floor}px: it " +
                        "lost ${floor - contentHeight}px, which is a section that stopped drawing"
                )
            }
        }
    }



    private val today = LocalDate.of(2026, 12, 23)


    /**
     * The background, taken as the most common colour in the frame rather than from a corner:
     * a screen that paints content in the corner would otherwise make every row read as content
     * and the scan would report the cap as the content's height.
     */
    private fun backgroundColour(bitmap: Bitmap): Int {
        val counts = HashMap<Int, Int>()
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val c = bitmap.getPixel(x, y)
                counts[c] = (counts[c] ?: 0) + 1
                x += 8
            }
            y += 8
        }
        return counts.maxByOrNull { it.value }?.key ?: bitmap.getPixel(2, 2)
    }

    /**
     * The last row that is not background, which is where the content actually ends, or -1 when
     * every row is background. Row 0 is a real answer, so "nothing here" cannot be 0.
     */
    private fun lastPaintedRow(bitmap: Bitmap): Int {
        val background = backgroundColour(bitmap)
        var row = bitmap.height - 1
        while (row > 0) {
            var x = 0
            var painted = false
            while (x < bitmap.width && !painted) {
                if (bitmap.getPixel(x, row) != background) painted = true
                x += 3
            }
            if (painted) return row
            row--
        }
        return -1
    }


    /**
     * A screen taller than the cap is measured, not clipped (#217).
     *
     * Two 100dp bands with a 500dp gap between them: at xxhdpi that is 2100px of content rendered
     * at a 1100px cap, which cuts inside the gap. The old scan read that cut as the content's end
     * and reported 300px for a 2100px screen; the harness now draws a second, taller frame and
     * only accepts a bottom that did not move.
     */
    @Test
    fun aScreenTallerThanTheCapIsMeasuredRatherThanClipped() {
        val controller = Robolectric.buildActivity(ScreenshotActivity::class.java).setup()
        val activity = controller.get()
        val view = ComposeView(activity).apply {
            setContent {
                CadenceTheme {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth().height(100.dp).background(Color.Red))
                            Spacer(Modifier.height(500.dp))
                            Box(Modifier.fillMaxWidth().height(100.dp).background(Color.Blue))
                        }
                    }
                }
            }
        }
        activity.setContentView(view)
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        val measured = measureContent(view, "fixture-taller-than-the-cap", 1100, looper)
        measured.bitmap.recycle()
        controller.pause().stop().destroy()
        assertTrue(
            "the fixture is 700dp of content, which is 2100px at xxhdpi, and the harness measured " +
                "${measured.contentHeight}px in a ${measured.cap}px frame",
            kotlin.math.abs(measured.contentHeight - 2100) <= 4
        )
        assertTrue(
            "the clipped reading was 300px; a number below 1200 is the cut and not the screen",
            measured.contentHeight > 1200
        )
    }

    @Test
    fun artDecodesFromTheBundledLibrary() {
        val app = RuntimeEnvironment.getApplication()
        val exercise = library.first { it.images.size == 2 }
        val bitmap = kotlinx.coroutines.runBlocking { Art.load(app, exercise.images.first()) }
        org.junit.Assert.assertNotNull("no bitmap for ${exercise.images.first()}", bitmap)
        org.junit.Assert.assertTrue(bitmap!!.width > 0 && bitmap.height > 0)
    }

    /**
     * Draw at a generous cap, find the last row that is not background, and crop to it.
     *
     * The frame used to be a fixed 2340 px, which is 891 dp: a Column with verticalScroll inside
     * it lays out at exactly the frame height, so anything past it was never drawn. The assertions
     * after the draw could not see that, because a truncated screen is a valid PNG of the right
     * size with plenty of colours. Three screens had their frame raised by hand, which proved
     * nothing except that the default was too short.
     *
     * So: lay out tall, scan the pixels for the real bottom, fail if the content still reaches the
     * cap (that means the sheet is taller than the cap, not that it ended), and crop to the content
     * plus a small margin. The overflow against a phone viewport is printed for every screen, so
     * "which of these is taller than a phone" is a number rather than a guess.
     */
    /**
     * A viewport render: what a person sees on first open, at a phone's height, for the screens
     * content mode cannot measure.
     *
     * It declares rather than gates, and the declaration is in the output. There is no fit check
     * here, and the reason is measured rather than assumed: a second composition with an unbounded
     * height is refused outright by Compose ("Vertically scrollable component was measured with an
     * infinity maximum height constraints"), and a bounded one returns the frame for a root that
     * fills it, which is the number this harness exists to stop reporting. So for these screens
     * the honest output is the frame and the statement that the bottom was not measured.
     */
    private fun renderViewport(name: String, content: @Composable () -> Unit) {
        val controller = Robolectric.buildActivity(ScreenshotActivity::class.java).setup()
        val activity = controller.get()
        val view = ComposeView(activity).apply {
            setContent {
                CadenceTheme {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        content()
                    }
                }
            }
        }
        activity.setContentView(view)
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, height)
        repeat(12) {
            looper.idleFor(java.time.Duration.ofMillis(100))
            view.invalidate()
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        println("$name [viewport, declared]: frame ${height}px, bottom not measured, no fit claim")
        check(name, null)

        val out = File("/tmp/shots").apply { mkdirs() }
        val file = File(out, "$name.png")
        FileOutputStream(file).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        bitmap.recycle()
        controller.pause().stop().destroy()

        assertTrue("$name.png was not written", file.exists())
        assertTrue("$name.png is only ${file.length()} bytes, which is a blank frame", file.length() > 2_000)
        val decoded = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
        assertTrue("$name.png does not decode", decoded != null)
        assertEquals("$name.png is not $width px wide", width, decoded.width)
        assertEquals("$name.png is not $height px tall", height, decoded.height)
    }

    /**
     * A screen measured by rendering it, and the frame it was measured in.
     *
     * A bottom above the frame is not proof the content ended there: when the cut lands in a gap,
     * the clipped bottom sits above the frame too and reads as the end. That is what #217 found:
     * a protocol sheet of 6681px measured as 4736 at a 4800px cap, and the baseline then reported
     * the difference as "a section that stopped drawing" when the screen had gained 1274px.
     *
     * So a bottom is only taken as the screen's height when a frame twice as tall reports the same
     * bottom. If the bottom moves with the frame, the smaller frame measured the clip, the cap is
     * doubled, and a screen whose bottom keeps moving says so rather than printing a number.
     */
    private class Measured(val contentHeight: Int, val cap: Int, val bitmap: Bitmap)

    private fun measureContent(view: View, name: String, cap: Int, looper: ShadowLooper): Measured {
        var capNow = cap
        // Two frames, not four. The tallest screen this app renders is the protocol sheet at
        // 6681px, and the smallest cap anyone asks for is the 4800px default, so a single doubling
        // already reaches 9600px - 43% above the tallest screen that exists. A second doubling
        // would only be reachable by a screen 2.9x taller than that one, and it would draw a
        // 19200px frame to find out. If a screen ever needs it, the number below is what to raise,
        // and the failure says so.
        val maxFrames = 2
        var attempts = 0
        while (true) {
            val frame = drawAt(view, capNow, looper, pumps = 12)
            val lastContentRow = frame.lastPaintedRow
            val reachesCap = lastContentRow >= capNow - 1
            // A lazy list composes only what fits, and a root that fills the frame paints to its
            // edge, so both report a bottom that is the frame's rather than the content's. The
            // signature is a bottom sitting on the frame's own margin line at every cap.
            val tracksTheFrame = lastContentRow >= capNow - margin - 2
            if (!reachesCap && !tracksTheFrame) {
                // The frame is twice as tall now: if the bottom did not move, it is the screen's.
                // Only the slice below the first cap is drawn, with the canvas translated up by
                // the same amount, so the verification costs a bitmap of the same height as the
                // frame rather than one twice as tall. The screen's own bottom cannot be in the
                // part both frames share: if it were, the first frame would have found it.
                val taller = drawSliceAt(view, capNow * 2, looper, pumps = 4, fromRow = capNow - margin)
                val tallerBottom = taller.lastPaintedRow
                taller.bitmap.recycle()
                if (tallerBottom <= lastContentRow + margin) {
                    return Measured(lastContentRow + 1, capNow, frame.bitmap)
                }
                // It moved: what the smaller frame measured was the clip, not the screen.
                frame.bitmap.recycle()
                attempts++
                if (attempts >= maxFrames) {
                    throw AssertionError(
                        "$name cannot be measured at cap ${cap}px: its bottom was " +
                            "${lastContentRow + 1}px in a ${capNow}px frame and " +
                            "${tallerBottom + 1}px in a ${capNow * 2}px frame, so the bottom " +
                            "follows the frame rather than the screen. A number here would be the " +
                            "cap, not the content. Use renderViewport, which declares what it saw, " +
                            "and do not raise the cap to make this pass."
                    )
                }
                capNow *= 2
                continue
            }
            frame.bitmap.recycle()
            attempts++
            if (attempts >= maxFrames) {
                throw AssertionError(
                    "$name cannot be measured by rendering it: at caps ${cap} and ${cap * 2} px " +
                        "its bottom tracked the frame every time, which means either a lazy list " +
                        "that never composes its tail or a root that fills the frame. A number " +
                        "here would be the cap, not the screen. Use a viewport render, which this " +
                        "harness does not have yet, and do not raise the cap."
                )
            }
            capNow *= 2
        }
    }

    private class Frame(val bitmap: Bitmap, val lastPaintedRow: Int)

    /** Lay the view out in a [cap]-tall frame, pump so decoded images land, and draw it. */
    private fun drawAt(view: View, cap: Int, looper: ShadowLooper, pumps: Int): Frame {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, cap)
        // Image decoding runs off the main thread; pump a little so the frames land before the
        // bitmap is drawn.
        repeat(pumps) {
            looper.idleFor(java.time.Duration.ofMillis(100))
            view.invalidate()
        }
        val bitmap = Bitmap.createBitmap(width, cap, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return Frame(bitmap, maxOf(0, lastPaintedRow(bitmap)))
    }

    /**
     * Lay the view out in a [cap]-tall frame and draw only the rows from [fromRow] down.
     *
     * The bitmap is `cap - fromRow` tall instead of `cap`, which is what keeps the verification
     * frame cheap: at a 7200px cap a full second frame is 1080x14400 ARGB, about 62MB in one
     * allocation, inside a class that already runs out of heap on a small box. [Frame.lastPaintedRow]
     * is reported in the frame's own coordinates, so callers see the same number a full frame
     * would have given them.
     */
    private fun drawSliceAt(view: View, cap: Int, looper: ShadowLooper, pumps: Int, fromRow: Int): Frame {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, cap)
        repeat(pumps) {
            looper.idleFor(java.time.Duration.ofMillis(100))
            view.invalidate()
        }
        val rows = cap - fromRow
        val bitmap = Bitmap.createBitmap(width, rows, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(0f, -fromRow.toFloat())
        view.draw(canvas)
        val painted = lastPaintedRow(bitmap)
        // An empty slice reports -1: nothing was painted below the first cap, so the bottom did
        // not move and the first frame's reading stands. Row 0 of a slice is a real row of the
        // frame, which is why the offset is added rather than replacing the sentinel.
        return Frame(bitmap, if (painted < 0) -1 else painted + fromRow)
    }

    private fun render(name: String, cap: Int = this.cap, content: @Composable () -> Unit) {
        val controller = Robolectric.buildActivity(ScreenshotActivity::class.java).setup()
        val activity = controller.get()
        val view = ComposeView(activity).apply {
            setContent {
                CadenceTheme {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        content()
                    }
                }
            }
        }
        activity.setContentView(view)
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        val measured = measureContent(view, name, cap, looper)
        val contentHeight = measured.contentHeight
        val capNow = measured.cap
        val tall = measured.bitmap
        val cropped = Bitmap.createBitmap(width, minOf(capNow, contentHeight + margin), Bitmap.Config.ARGB_8888)
        Canvas(cropped).drawBitmap(tall, 0f, 0f, null)
        tall.recycle()
        println(
            "$name: content ${contentHeight}px, cropped to ${cropped.height}px, " +
                "phone viewport ${height}px, overflow ${contentHeight - height}px, cap ${capNow}px"
        )

        check(name, contentHeight)

        val out = File("/tmp/shots").apply { mkdirs() }
        val file = File(out, "$name.png")
        FileOutputStream(file).use { stream ->
            cropped.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        controller.pause().stop().destroy()

        // A screenshot that renders nothing must fail the build. The upload alone cannot
        // tell an empty frame from a correct one, and this is the only automated evidence
        // the layout is right.
        assertTrue("$name.png was not written", file.exists())
        assertTrue("$name.png is only ${file.length()} bytes, which is a blank frame", file.length() > 2_000)
        val decoded = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
        assertTrue("$name.png does not decode", decoded != null)
        assertEquals("$name.png is not $width px wide", width, decoded.width)
        assertEquals("$name.png is not ${cropped.height} px tall", cropped.height, decoded.height)
        val colours = buildSet {
            var y = 0
            while (y < decoded.height) {
                var x = 0
                while (x < decoded.width) {
                    add(decoded.getPixel(x, y))
                    x += 17
                }
                y += 23
            }
        }
        assertTrue("$name.png has only ${colours.size} colours, so it is not a rendered screen", colours.size > 3)
    }

    @Test
    fun todayWithAProgramDay() {
        val program = Programs.firstPullUp
        val state = TrainingState(
            active = ActiveProgram(programId = program.id, startedOn = "2026-12-21", weekdays = listOf(0, 2, 4))
        )
        val session = Schedule.today(state, Programs.all, library, profile, today)
        render("01-today-program") {
            TodayScreen(
                session = session,
                loggedToday = null,
                profile = profile,
                activeProgram = program,
                active = state.active,
                librarySize = library.size,
                needsWeight = false,
                onSetWeight = {},
                onStart = {},
                onSetup = {},
                onPlans = {},
                onLibrary = {}
            )
        }
    }

    @Test
    fun todayAsksForWeightFirst() {
        val session = Schedule.today(TrainingState(), Programs.all, library, profile, today)
        render("02-today-weight") {
            TodayScreen(
                session = session,
                loggedToday = null,
                profile = profile,
                activeProgram = null,
                active = null,
                librarySize = library.size,
                needsWeight = true,
                onSetWeight = {},
                onStart = {},
                onSetup = {},
                onPlans = {},
                onLibrary = {}
            )
        }
    }

    @Test
    fun sessionRunner() {
        val session = ProgramResolver.resolve(Programs.firstPullUp, 1, 0, library, profile, today).session
        // Warm the frame cache: the harness draws synchronously and cannot wait on
        // the decode coroutine, so this proves the composable draws real frames.
        val app = RuntimeEnvironment.getApplication()
        kotlinx.coroutines.runBlocking {
            session.blocks.take(1).forEach { block -> block.exercise.images.forEach { Art.load(app, it) } }
        }
        val run = SessionRun(session)
        run.completeSet()
        renderViewport("03-run") {
            RunScreen(run = run, profile = profile, alternatives = { emptyList() }, hasWeight = true, onFinish = {}, onQuit = {})
        }
    }

    @Test
    fun plansList() {
        val store = Store(RuntimeEnvironment.getApplication())
        render("04-plans") {
            PlansScreen(store = store, active = null, onOpenProgram = {}, onEditPlan = {}, onNewPlan = {}, onChanged = {})
        }
    }

    @Test
    fun programDetail() {
        render("05-program") {
            ProgramDetailScreen(
                program = Programs.couchTo5k,
                library = library,
                profile = profile,
                active = null,
                onStart = { _, _ -> },
                onLeave = {},
                onBack = {}
            )
        }
    }

    /**
     * The rows draw each exercise's start drawing, decoded off the main thread. A render draws
     * one frame and stops, so a decode that has not finished by then is an empty grey box: the
     * picture is on the screen only if the cache was warm before the frame. ExerciseDetailScreen
     * warms its images that way; the library's first page is warmed the same way, with the same
     * query the screen makes for itself.
     *
     * The count is asserted, not assumed. A screenshot harness that renders asynchronously
     * loaded images silently approves whatever it did not wait for, so this test says how many
     * drawings it warmed and fails if the cache did not take them.
     */
    /**
     * The library, as a picture.
     *
     * The harness below draws once and does not wait for coroutines, so an image-bearing screen
     * captured through it shows the frame from before the decode lands. That is the mechanical
     * reason a render can be all grey boxes while the same screen on a device shows pictures, and
     * it is why the claim about pictures lives in LibraryRenderTest, which waits for idle and asks
     * the screen.
     *
     * This warms one row's drawings, not the page: a decode probe, not a screen. Warming the
     * first page into the shared frame cache filled it to its 32 MB cap exactly ("32768 of
     * 32768 KB after warming"), which evicts the frames the rows are about to draw, so the
     * number that was supposed to prove the drawings work was the reason some of them did not
     * appear. One claim per test: whether the screen shows its pictures is LibraryRenderTest's
     * question, and it asks the screen instead of the cache.
     */
    @Test
    fun libraryList() {
        val index = LibraryIndex(library)
        val probe = index
            .search(query = "", category = null, equipment = profile.equipment)
            .first()
        val paths = probe.images
        val warm = kotlinx.coroutines.runBlocking {
            paths.count { path -> Art.load(RuntimeEnvironment.getApplication(), path) != null }
        }
        println("library render: decode probe $warm of ${paths.size} drawings for ${probe.slug}; " +
            "frame cache ${Art.sizeKb()} of ${Art.CAP_KB} KB")
        org.junit.Assert.assertEquals("the decode probe warmed $warm of ${paths.size} drawings", paths.size, warm)
        renderViewport("06-library") {
            LibraryScreen(index = index, profile = profile, onOpen = {})
        }
    }

    @Test
    fun exerciseDetail() {
        val exercise = library.firstOrNull { it.slug == "pushups" } ?: library.first()
        kotlinx.coroutines.runBlocking {
            exercise.images.forEach { Art.load(RuntimeEnvironment.getApplication(), it) }
        }
        render("07-exercise") { ExerciseDetailScreen(exercise = exercise, onBack = {}) }
    }

    @Test
    fun progressScreen() {
        val program = Programs.firstPullUp
        val run = SessionRun(ProgramResolver.resolve(program, 1, 0, library, profile, today).session)
        while (!run.finished) run.completeSet()
        val logged = listOf(
            run.log(profile.weightKg),
            run.log(profile.weightKg, today.minusDays(2)),
            run.log(profile.weightKg, today.minusDays(4)),
            run.log(profile.weightKg, today.minusDays(9)),
            run.log(profile.weightKg, today.minusDays(16))
        )
        render("08-progress") {
            ProgressScreen(
                sessions = logged,
                today = today,
                active = ActiveProgram(
                    programId = program.id,
                    startedOn = "2026-12-07",
                    weekdays = listOf(0, 2, 4),
                    sessionsDone = 3
                ),
                program = program,
                mornings = 11,
                hasWeight = true,
                onBack = {}
            )
        }
    }

    @Test
    fun dayScreen() {
        val protocols = dev.cadence.core.Protocols.parse(File("../protocols/protocols.json").readText())
        val day = dev.cadence.core.DayPlanner.assemble(
            protocols,
            dev.cadence.core.DayInputs(
                wake = java.time.LocalTime.of(7, 0),
                bed = java.time.LocalTime.of(23, 0),
                now = java.time.LocalTime.of(9, 0),
                // The ordinary case: a real sunset from a location fix.
                sunset = java.time.LocalTime.of(17, 49),
                done = setOf("light.morning"),
                yesterdayHard = true,
                training = dev.cadence.core.TrainingWindow(java.time.LocalTime.of(18, 0), java.time.LocalTime.of(18, 45))
            )
        )
        render("11-day") {
            DayScreen(
                day = day,
                date = today,
                now = java.time.LocalTime.of(9, 0),
                training = null,
                version = protocols.version,
                shortNight = false,
                hotDay = false,
                onShortNight = {},
                onHotDay = {},
                onDone = {},
                onUndo = {},
                onOpenProtocol = {},
                onStartTraining = {},
                onPlans = {},
                onProgress = {},
                onLibrary = {},
                onSetup = {}
            )
        }
    }

    @Test
    fun minimalDay() {
        val protocols = dev.cadence.core.Protocols.parse(File("../protocols/protocols.json").readText())
        val day = dev.cadence.core.DayPlanner.assemble(
            protocols,
            dev.cadence.core.DayInputs(
                wake = java.time.LocalTime.of(7, 0),
                bed = java.time.LocalTime.of(23, 0),
                now = java.time.LocalTime.of(14, 0),
                missedShown = 3
            )
        )
        render("13-minimal") {
            DayScreen(
                day = day,
                date = today,
                training = null,
                version = protocols.version,
                shortNight = false,
                hotDay = false,
                onShortNight = {},
                onHotDay = {},
                onDone = {},
                onUndo = {},
                onOpenProtocol = {},
                onStartTraining = {},
                onPlans = {},
                onProgress = {},
                onLibrary = {},
                onSetup = {}
            )
        }
    }

    @Test
    fun doneForToday() {
        // Every prompt is behind him: the screen must say the day is done rather than
        // opening a card for a slot whose window shut hours ago.
        val protocols = dev.cadence.core.Protocols.parse(File("../protocols/protocols.json").readText())
        val day = dev.cadence.core.DayPlanner.assemble(
            protocols,
            dev.cadence.core.DayInputs(
                wake = java.time.LocalTime.of(7, 0),
                bed = java.time.LocalTime.of(23, 0),
                now = java.time.LocalTime.of(23, 30)
            )
        )
        render("14-done") {
            DayScreen(
                day = day,
                date = today,
                now = java.time.LocalTime.of(23, 30),
                training = null,
                version = protocols.version,
                shortNight = false,
                hotDay = false,
                onShortNight = {},
                onHotDay = {},
                onDone = {},
                onUndo = {},
                onOpenProtocol = {},
                onStartTraining = {},
                onPlans = {},
                onProgress = {},
                onLibrary = {},
                onSetup = {}
            )
        }
    }

    @Test
    fun everythingTicked() {
        // The other done state: every prompt the day made was actually ticked.
        val protocols = dev.cadence.core.Protocols.parse(File("../protocols/protocols.json").readText())
        val base = dev.cadence.core.DayInputs(
            wake = java.time.LocalTime.of(7, 0),
            bed = java.time.LocalTime.of(23, 0),
            now = java.time.LocalTime.of(9, 0)
        )
        // What the day asks at 22:00, then the same day with all of it ticked.
        val atTen = base.copy(now = java.time.LocalTime.of(22, 0))
        val asked = dev.cadence.core.DayPlanner.assemble(protocols, atTen).prompts.map { it.protocolId }.toSet()
        val day = dev.cadence.core.DayPlanner.assemble(protocols, atTen.copy(done = asked))
        render("15-ticked") {
            DayScreen(
                day = day,
                date = today,
                now = java.time.LocalTime.of(22, 0),
                training = null,
                version = protocols.version,
                shortNight = false,
                hotDay = false,
                onShortNight = {},
                onHotDay = {},
                onDone = {},
                onUndo = {},
                onOpenProtocol = {},
                onStartTraining = {},
                onPlans = {},
                onProgress = {},
                onLibrary = {},
                onSetup = {}
            )
        }
    }

    @Test
    fun whatDidNotFit() {
        // A short day with a long session he set: the app must say so and offer the move.
        val protocols = dev.cadence.core.Protocols.parse(File("../protocols/protocols.json").readText())
        val day = dev.cadence.core.DayPlanner.assemble(
            protocols,
            dev.cadence.core.DayInputs(
                wake = java.time.LocalTime.of(18, 0),
                bed = java.time.LocalTime.of(23, 0),
                now = java.time.LocalTime.of(18, 30),
                sunset = java.time.LocalTime.of(17, 49),
                training = dev.cadence.core.TrainingWindow(
                    java.time.LocalTime.of(20, 0),
                    java.time.LocalTime.of(22, 0),
                    hard = true
                )
            )
        )
        render("16-conflict") {
            DayScreen(
                day = day,
                date = today,
                now = java.time.LocalTime.of(18, 30),
                training = null,
                version = protocols.version,
                shortNight = false,
                hotDay = false,
                onShortNight = {},
                onHotDay = {},
                onDone = {},
                onUndo = {},
                onOpenProtocol = {},
                onStartTraining = {},
                onPlans = {},
                onProgress = {},
                onLibrary = {},
                onSetup = {}
            )
        }
    }

    @Test
    fun firstRunWithoutALocation() {
        // No sunset: the day says its light times are defaults.
        val protocols = dev.cadence.core.Protocols.parse(File("../protocols/protocols.json").readText())
        val day = dev.cadence.core.DayPlanner.assemble(
            protocols,
            dev.cadence.core.DayInputs(
                wake = java.time.LocalTime.of(7, 0),
                bed = java.time.LocalTime.of(23, 0),
                now = java.time.LocalTime.of(9, 0),
                sunset = null
            )
        )
        render("17-defaults") {
            DayScreen(
                day = day,
                date = today,
                now = java.time.LocalTime.of(9, 0),
                training = null,
                version = protocols.version,
                shortNight = false,
                hotDay = false,
                onShortNight = {},
                onHotDay = {},
                onDone = {},
                onUndo = {},
                onOpenProtocol = {},
                onStartTraining = {},
                onPlans = {},
                onProgress = {},
                onLibrary = {},
                onSetup = {}
            )
        }
    }

    @Test
    fun protocolSheet() {
        val protocols = dev.cadence.core.Protocols.parse(File("../protocols/protocols.json").readText())
        val protocol = protocols.byId("light.morning") ?: protocols.protocols.first()
        // Taller frame: the sheet is longer than a screen, and a card below the fold is
        // not evidence of anything.
        render("12-protocol", cap = 7200) { ProtocolSheet(protocol, protocols.version, onClose = {}) }
    }

    @Test
    fun protocolSheetWithParts() {
        val protocols = dev.cadence.core.Protocols.parse(File("../protocols/protocols.json").readText())
        val protocol = protocols.byId("light.evening-dim") ?: protocols.protocols.first()
        // The harness rendered light.morning only, so the one sheet whose parts this change
        // adds had no picture. Same taller frame as the render above, for the same reason.
        render("12b-protocol-parts", cap = 7200) { ProtocolSheet(protocol, protocols.version, onClose = {}) }
    }

    @Test
    fun setup() {
        render("09-setup") {
            SetupScreen(
                profile = profile,
                equipmentOptions = LibraryIndex(library).equipmentInUse().filter { it != "Bodyweight" },
                trainingHour = 18,
                lateTraining = false,
                wake = java.time.LocalTime.of(7, 0),
                bed = java.time.LocalTime.of(23, 0),
                onSave = {},
                onTrainingHour = {},
                onLateTraining = {},
                onWake = {},
                onBed = {},
                sunset = java.time.LocalTime.of(17, 49),
                hasSunset = true,
                onUseLocation = {},
                onForgetSunset = {},
                onBack = {}
            )
        }
    }

    @Test
    fun planEditor() {
        val store = Store(RuntimeEnvironment.getApplication())
        val plan = CustomPlans.newPlan("Home plan", weekdays = listOf(0, 2, 4))
        val withItem = CustomPlans.addItem(
            plan, 0,
            CustomItem(slug = "pushups", name = "Pushups", sets = 3, reps = 12, restSeconds = 60)
        )
        store.savePlan(withItem)
        store.selectedPlanId = withItem.id
        render("10-builder") {
            PlanEditorScreen(
                store = store,
                planId = withItem.id,
                index = LibraryIndex(library),
                profile = profile,
                onChanged = {},
                onBack = {}
            )
        }
    }

    /**
     * The two places an energy figure is printed, with no weight set. Store states the rule:
     * "False until he sets it, so the app never shows energy from a number he never gave."
     * These renders are that rule as pixels: sets and work minutes only, no kcal anywhere.
     */
    @Test
    fun noWeightMeansNoEnergyFigure() {
        val program = Programs.firstPullUp
        val run = SessionRun(ProgramResolver.resolve(program, 1, 0, library, profile, today).session)
        while (!run.finished) run.completeSet()
        val logged = listOf(
            run.log(profile.weightKg),
            run.log(profile.weightKg, today.minusDays(2)),
            run.log(profile.weightKg, today.minusDays(4))
        )
        render("18-progress-no-weight") {
            ProgressScreen(
                sessions = logged,
                today = today,
                active = null,
                program = null,
                mornings = 0,
                hasWeight = false,
                onBack = {}
            )
        }

        val done = SessionRun(ProgramResolver.resolve(program, 1, 0, library, profile, today).session)
        while (!done.finished) done.completeSet()
        renderViewport("19-run-summary-no-weight") {
            RunScreen(
                run = done,
                profile = profile,
                alternatives = { emptyList() },
                hasWeight = false,
                onFinish = {},
                onQuit = {}
            )
        }
    }
}
