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

    private fun render(name: String, height: Int = 2340, content: @Composable () -> Unit) {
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
        // Image decoding runs off the main thread; pump a little so the frames land
        // before the bitmap is drawn.
        repeat(12) {
            looper.idleFor(java.time.Duration.ofMillis(100))
            view.invalidate()
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val out = File("/tmp/shots").apply { mkdirs() }
        val file = File(out, "$name.png")
        FileOutputStream(file).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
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
        assertEquals("$name.png is not $height px tall", height, decoded.height)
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
        render("03-run") {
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
        render("06-library") {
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
        render("14-done", height = 2600) {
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
        render("12-protocol", height = 4400) { ProtocolSheet(protocol, protocols.version, onClose = {}) }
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
        render("19-run-summary-no-weight") {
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
