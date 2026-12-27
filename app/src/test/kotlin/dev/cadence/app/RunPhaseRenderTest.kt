package dev.cadence.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import dev.cadence.core.Builtin
import dev.cadence.core.Catalog
import dev.cadence.core.ConditioningMode
import dev.cadence.core.ConditioningPrescriptions
import dev.cadence.core.Exercise
import dev.cadence.core.PlannedBlock
import dev.cadence.core.Planner
import dev.cadence.core.Profile
import dev.cadence.core.Session
import dev.cadence.core.SessionRun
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
 * The runner at a narrow phone's width, once per phase of a conditioning block.
 *
 * The unit tests can say a run is in its warm-up; only the picture says whether the card, the
 * countdown and the progress bar agree with it. These are captured at 360dp, the narrowest
 * layout the app claims, because a label that fits at 411dp is not evidence about a 360dp phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class RunPhaseRenderTest {

    /** 360dp at xxhdpi (2.625), the width the capture claims to be. */
    private val width = 945
    private val height = 2100

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight", "Dumbbell", "Band"))

    /** One conditioning block, built by the app's own prescription, so the numbers are real. */
    private fun conditioningSession(): Session {
        val exercise = library.first { it.mode == ConditioningMode.RunWalk }
        val dose = ConditioningPrescriptions.forMode(ConditioningMode.RunWalk, 30 * 60)
            ?: error("no Run prescription at 30 minutes")
        val block = PlannedBlock(
            exercise = exercise,
            sets = dose.rounds,
            reps = 0,
            restSeconds = dose.recoverySeconds,
            seconds = dose.workSeconds,
            role = Planner.CONDITIONING_ROLE,
            warmupSeconds = dose.warmupSeconds,
            cooldownSeconds = dose.cooldownSeconds,
            structure = dose.structure
        )
        println(
            "render dose: ${dose.rounds} x ${dose.workSeconds}s, warm-up ${dose.warmupSeconds}s, " +
                "cool-down ${dose.cooldownSeconds}s, recovery ${dose.recoverySeconds}s"
        )
        return Session(
            day = LocalDate.of(2026, 12, 23),
            blocks = listOf(block),
            workSeconds = block.workSeconds,
            clockSeconds = dose.clockSeconds,
            kcal = 200.0
        )
    }

    private fun capture(name: String, run: SessionRun) {
        println("$name: phase ${run.phase}, set ${run.setIndex} of ${run.current?.block?.sets}, " +
            "counts down ${run.phaseSeconds}s, progress ${run.progress}")
        val controller = Robolectric.buildActivity(ScreenshotActivity::class.java).setup()
        val activity = controller.get()
        val view = ComposeView(activity).apply {
            setContent {
                CadenceTheme {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        RunScreen(run = run, profile = profile, alternatives = { emptyList() }, hasWeight = true, onFinish = {}, onQuit = {})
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
        val out = File("/tmp/shots").apply { mkdirs() }
        val file = File(out, "$name.png")
        FileOutputStream(file).use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) }
        bitmap.recycle()
        controller.pause().stop().destroy()
        assertTrue("$name.png was not written", file.exists())
        assertTrue("$name.png is a blank frame", file.length() > 2_000)
        val decoded = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
        assertTrue("$name.png does not decode", decoded != null)
        assertEquals("$name.png is not $width px wide", width, decoded.width)
        println("$name.png ${file.length()} bytes, ${decoded.width}x${decoded.height}")
    }

    @Test
    fun warmup() {
        val run = SessionRun(conditioningSession())
        assertEquals(SessionRun.Phase.Warmup, run.phase)
        capture("run-phase-1-warmup", run)
    }

    @Test
    fun secondRound() {
        val run = SessionRun(conditioningSession())
        run.completeSet() // the warm-up
        run.completeSet() // the first round
        assertEquals(SessionRun.Phase.Work, run.phase)
        assertEquals(2, run.setIndex)
        capture("run-phase-2-set2", run)
    }

    @Test
    fun cooldown() {
        val run = SessionRun(conditioningSession())
        run.completeSet() // the warm-up
        repeat(run.current!!.block.sets) { run.completeSet() } // every round
        assertEquals(SessionRun.Phase.Cooldown, run.phase)
        assertTrue("the bar is already full in the cool-down", run.progress < 1f)
        capture("run-phase-3-cooldown", run)
    }
}
