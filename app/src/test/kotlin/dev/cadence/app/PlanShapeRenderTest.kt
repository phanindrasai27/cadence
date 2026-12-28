package dev.cadence.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import dev.cadence.core.Builtin
import dev.cadence.core.Catalog
import dev.cadence.core.CustomDay
import dev.cadence.core.CustomItem
import dev.cadence.core.CustomPlan
import dev.cadence.core.CustomPlans
import dev.cadence.core.Exercise
import dev.cadence.core.LibraryIndex
import dev.cadence.core.Profile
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
 * A plan he builds carries the same two ends as the app's own block, in the editor and on Today.
 *
 * The steppers are only half of it. A plan item can carry a warm-up and a cool-down, the runner
 * walks them, and the row that shows the plan has to say so, or the app promises in the data what
 * it hides on the screen. Both pictures are at 360dp: the editor's row already carried three
 * steppers, and a fourth and fifth control is how a label gets clipped.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class PlanShapeRenderTest {

    private val width = 945
    private val height = 2100

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(if (shipped.isNotEmpty()) shipped else Catalog.bundled())
    }

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight", "Dumbbell", "Band"))

    private fun plan(): CustomPlan {
        val rower = library.first { it.name.contains("Row", ignoreCase = true) }
        val pushup = library.first { it.name.contains("Push-Up", ignoreCase = true) }
        return CustomPlan(
            id = "plan-1",
            name = "Mine",
            days = listOf(
                CustomDay(
                    label = "Day 1",
                    items = listOf(
                        CustomItem(slug = pushup.slug, name = pushup.name, sets = 3, reps = 10, restSeconds = 60),
                        CustomItem(
                            slug = rower.slug, name = rower.name, sets = 4, seconds = 120, restSeconds = 60,
                            warmupSeconds = 90, cooldownSeconds = 60
                        )
                    )
                )
            )
        )
    }

    private fun capture(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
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
        val out = File("/tmp/shots").apply { mkdirs() }
        val file = File(out, "$name.png")
        FileOutputStream(file).use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) }
        bitmap.recycle()
        controller.pause().stop().destroy()
        assertTrue("$name.png was not written", file.exists())
        assertTrue("$name.png is a blank frame", file.length() > 2_000)
        println("$name.png ${file.length()} bytes")
    }

    /** The panel a person opens to say "twenty minutes of short intervals". */
    @Test
    fun theConditioningPanelAt360dp() {
        capture("plan-4-conditioning-panel") {
            androidx.compose.foundation.layout.Column(modifier = Modifier.padding(16.dp)) {
                ConditioningPanel(
                    mode = dev.cadence.core.ConditioningMode.ShortIntervals,
                    roomSeconds = 20 * 60,
                    onMode = {},
                    onRoom = {},
                    onPickMovement = {}
                )
            }
        }
    }

    /** The same choice, resolved: what the day screen shows him for a conditioning item. */
    @Test
    fun todayShowsAConditioningItemAsThePrescriptionItIs() {
        val rower = library.first { it.name.contains("Row", ignoreCase = true) }
        val plan = CustomPlan(
            id = "plan-c",
            name = "Mine",
            days = listOf(
                CustomDay(
                    label = "Day 1",
                    items = listOf(
                        CustomItem(
                            slug = rower.slug, name = rower.name,
                            mode = "ShortIntervals", roomSeconds = 20 * 60
                        )
                    )
                )
            )
        )
        val resolved = CustomPlans.resolve(plan, plan.days.first(), library, profile, LocalDate.of(2026, 12, 23))
        capture("plan-5-today-conditioning") {
            TodayScreen(
                session = resolved.session,
                loggedToday = null,
                profile = profile,
                activeProgram = null,
                active = null,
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
    fun theEditorSetsTheTwoEnds() {
        val store = Store(RuntimeEnvironment.getApplication())
        val plan = plan()
        store.savePlan(plan)
        capture("plan-1-editor") {
            PlanEditorScreen(
                store = store,
                planId = plan.id,
                index = LibraryIndex(library),
                profile = profile,
                onChanged = {},
                onBack = {}
            )
        }
    }

    /**
     * The item's five controls at their widest: a timed effort, every stepper at its ceiling, so
     * the three-digit values are the ones on screen. This is the render that was missing when the
     * steppers first shipped: they were compiled, saved and walked, and nobody had looked at them.
     */
    @Test
    fun theControlsForAnItemAtTheirWidest() {
        val rower = library.first { it.name.contains("Row", ignoreCase = true) }
        val item = CustomItem(
            slug = rower.slug, name = rower.name, sets = 10, seconds = 600, restSeconds = 300,
            warmupSeconds = 300, cooldownSeconds = 300
        )
        capture("plan-3-controls") {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.padding(16.dp)
            ) {
                androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth()) {
                    PlanItemControls(item = item, onChange = {}, onRemove = {})
                }
            }
        }
    }

    @Test
    fun todayShowsTheTwoEndsHeSet() {
        val plan = plan()
        val resolved = CustomPlans.resolve(plan, plan.days.first(), library, profile, LocalDate.of(2026, 12, 23))
        capture("plan-2-today") {
            TodayScreen(
                session = resolved.session,
                loggedToday = null,
                profile = profile,
                activeProgram = null,
                active = null,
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
}
