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
import dev.cadence.core.Category
import dev.cadence.core.DayInputs
import dev.cadence.core.DayPlanner
import dev.cadence.core.Exercise
import dev.cadence.core.Planner
import dev.cadence.core.Profile
import dev.cadence.core.Protocols
import dev.cadence.core.TrainingWindow
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The finisher line on the narrowest phone, with the longest movement name in the library.
 *
 * The line is the one a person reads every day and it carries a name and a structure: "Finisher:
 * Swimming, Breaststroke, 7 x 30s (warm-up 1 min, cool-down 1 min)". A line that wraps or runs off
 * the side is the failure, and the evidence is a picture at 360dp rather than a number, because
 * the question is whether it reads.
 *
 * Drawn by hand rather than through the compose test rule: at this width every query on that rule
 * waits for an idle composition the day screen never reaches, and the picture does not need the
 * question.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xxhdpi")
class FinisherWidthTest {

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val profile = Profile(weightKg = 72.0, minutes = 20, equipment = setOf("Bodyweight"))
    private val today = LocalDate.of(2026, 12, 23)

    @Test
    fun `the finisher line on a 360dp phone, with the longest name in the library`() {
        val session = Planner.plan(library, profile, today, cardioMinutesThisWeek = 0)
        val longest = library.filter { it.category == Category.Cardio }.maxBy { it.name.length }
        assertTrue("no cardio movement in the library", longest.name.isNotBlank())
        val withLongest = session.copy(
            blocks = session.blocks.map {
                if (it.role == Planner.CONDITIONING_ROLE) it.copy(exercise = longest) else it
            }
        )
        val conditioning = withLongest.blocks.lastOrNull { it.role == Planner.CONDITIONING_ROLE }
        assertTrue("the fixture has no finisher to draw", conditioning != null)

        val density = RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val width = (360 * density).toInt()
        val height = (740 * density).toInt()
        val day = DayPlanner.assemble(
            Protocols.parse(File("../protocols/protocols.json").readText()),
            DayInputs(
                wake = LocalTime.of(7, 0),
                bed = LocalTime.of(23, 0),
                now = LocalTime.of(9, 0),
                sunset = LocalTime.of(17, 49),
                done = setOf("light.morning"),
                training = TrainingWindow(LocalTime.of(18, 0), LocalTime.of(18, 45))
            )
        )

        val controller = Robolectric.buildActivity(ScreenshotActivity::class.java).setup()
        val activity = controller.get()
        val view = ComposeView(activity).apply {
            setContent {
                CadenceTheme {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        DayScreen(
                            day = day,
                            date = today,
                            now = LocalTime.of(9, 0),
                            bed = LocalTime.of(23, 0),
                            training = withLongest,
                            version = "test",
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
            }
        }
        activity.setContentView(view)
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        // Tall enough to hold the whole screen, so the line is drawn even though it starts below
        // the fold on a phone this size: the crop below keeps the top 740dp, and a second picture
        // keeps the part the card is in.
        val tall = (2200 * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(tall, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, tall)
        repeat(12) {
            looper.idleFor(java.time.Duration.ofMillis(100))
            view.invalidate()
        }
        val full = Bitmap.createBitmap(width, tall, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(full))

        val out = File("/tmp/shots").apply { mkdirs() }
        val file = File(out, "20-finisher-360dp.png")
        FileOutputStream(file).use { full.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("no render was written", file.length() > 2_000)
        println("FINISHER ${conditioning!!.exercise.name}: ${conditioning.prescription} / ${conditioning.structure}")
        println("FINISHER picture ${file.absolutePath} ${width}x${tall}px at density $density")
        controller.pause().stop().destroy()
    }
}
