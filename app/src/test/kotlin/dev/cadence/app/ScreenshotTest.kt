package dev.cadence.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {

    private val width = 1080
    private val height = 2340

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight", "Dumbbell", "Band"))

    private val today = LocalDate.of(2026, 12, 23)

    @Test
    fun artDecodesFromTheBundledLibrary() {
        val app = RuntimeEnvironment.getApplication()
        val exercise = library.first { it.images.size == 2 }
        val bitmap = kotlinx.coroutines.runBlocking { Art.load(app, exercise.images.first()) }
        org.junit.Assert.assertNotNull("no bitmap for ${exercise.images.first()}", bitmap)
        org.junit.Assert.assertTrue(bitmap!!.width > 0 && bitmap.height > 0)
    }

    private fun render(name: String, height: Int = 4800, content: @Composable () -> Unit) {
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
        // A fixed height silently stops being evidence the moment a section is added below
        // it: the suite stays green while the new section is never drawn. The sheet scrolls,
        // so its height cannot be measured unconstrained; instead the frame has to prove it
        // reached the end of the content, which the bottom-margin check below does.
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, height)
        val frame = height
        // Image decoding runs off the main thread; pump a little so the frames land
        // before the bitmap is drawn.
        repeat(12) {
            looper.idleFor(java.time.Duration.ofMillis(100))
            view.invalidate()
        }

        val bitmap = Bitmap.createBitmap(width, frame, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        // The frame height is derived from the content, not chosen: draw at a generous cap,
        // then cut the bitmap back to the last row that is not background. A frame that
        // still reaches the cap is the one case the cap cannot resolve, so that fails.
        val background = bitmap.getPixel(1, 1)
        var lastContent = 0
        var y = frame - 1
        while (y >= 0) {
            var x = 0
            var rowHasContent = false
            while (x < width) {
                if (bitmap.getPixel(x, y) != background) { rowHasContent = true; break }
                x += 2
            }
            if (rowHasContent) { lastContent = y; break }
            y -= 1
        }
        assertTrue(
            "$name.png still has content on its last row at the ${frame}px cap, so the sheet is taller than the frame it was drawn in",
            lastContent < frame - 1
        )
        val croppedHeight = minOf(frame, lastContent + 1 + 48)
        val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, minOf(frame, lastContent + 1 + 48))
        val out = File("/tmp/shots").apply { mkdirs() }
        val file = File(out, "$name.png")
        FileOutputStream(file).use { stream ->
            cropped.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        // Eighteen full-height frames in one JVM is enough to get the test process killed for
        // memory (exit 137), which reads as a failing build. Drop each frame once it is written.
        bitmap.recycle()
        cropped.recycle()
        controller.pause().stop().destroy()

        // A screenshot that renders nothing must fail the build. The upload alone cannot
        // tell an empty frame from a correct one, and this is the only automated evidence
        // the layout is right.
        assertTrue("$name.png was not written", file.exists())
        assertTrue("$name.png is only ${file.length()} bytes, which is a blank frame", file.length() > 2_000)
        val decoded = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
        assertTrue("$name.png does not decode", decoded != null)
        assertEquals("$name.png is not $width px wide", width, decoded.width)
        assertEquals("$name.png is not $croppedHeight px tall", croppedHeight, decoded.height)
        // The bottom 48px must be background: that is the proof the crop landed after the
        // last thing drawn rather than through it.
        val backgroundColour = decoded.getPixel(1, 1)
        var cut = false
        for (y in decoded.height - 24 until decoded.height) {
            for (x in 0 until decoded.width step 4) {
                if (decoded.getPixel(x, y) != backgroundColour) { cut = true; break }
            }
            if (cut) break
        }
        assertTrue("$name.png reaches the bottom edge after cropping: content is cut off", !cut)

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
        decoded.recycle()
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
        render("03-run") {
            RunScreen(run = run, profile = profile, alternatives = { emptyList() }, onFinish = {}, onQuit = {})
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
        render("05-program", height = 7600) {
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

    @Test
    fun libraryList() {
        render("06-library", height = 6200) {
            LibraryScreen(index = LibraryIndex(library), profile = profile, onOpen = {})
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
        render("14-done", height = 3600) {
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
        render("16-conflict", height = 2600) {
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
        render("12-protocol", height = 8000) { ProtocolSheet(protocol, protocols.version, doseSummary = protocols.doseSummary, onClose = {}) }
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
}
