package dev.cadence.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.unit.dp
import dev.cadence.core.Builtin
import dev.cadence.core.Catalog
import dev.cadence.core.Exercise
import dev.cadence.core.LibraryIndex
import dev.cadence.core.Profile
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Every row on the library's first page draws its picture, and the test finds that out by
 * looking at the screen rather than by repeating the screen's own filter.
 *
 * Two passes. The first draws the screen as it comes and asks it which rows are holes: the row
 * tags its empty box, so a hole is a fact the screen reports rather than a fact the test
 * computes. Those rows' drawings are then decoded, and a second composition is drawn and
 * asserted to carry no hole at all.
 *
 * The reason it is built this way: an earlier version warmed the first page of its own search,
 * which was a different page from the one the screen shows, so it reported "48 of 48 drawings
 * warm" while two of the four visible rows were empty. The number was true and it was about
 * decoding, not about the screen. This asks the screen.
 */
// A real window and real pixels. Without these the window is 320x470 px, which composes one
// row, and a one-row screen cannot say anything about a page of them.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class LibraryRenderTest {

    @get:Rule
    // Hosted on the debug screenshot activity: createComposeRule cannot resolve its own
    // ComponentActivity in this module under Robolectric.
    val compose = createAndroidComposeRule<ScreenshotActivity>()

    /**
     * The row's empty box, as the library screen tags it: `THUMB_PLACEHOLDER_TAG` in
     * LibraryScreen.kt, which is the UI lane's file. The copy is here because that constant is
     * not on this branch yet; the pass-one count printed below is what says whether the tag is
     * still being found, so a stale copy shows up as zero rows rather than as a silent pass.
     */
    private val placeholder = "exercise-thumb-placeholder"

    /**
     * The size the rows ask for: a 56dp box at this device's density. Measured at runtime rather
     * than written down, because the cache key is the path plus this number, and a warm-up at a
     * different size fills a key nothing reads, which is the failure this whole test exists to
     * catch one layer down.
     */
    private fun thumbPx(): Int =
        (56 * RuntimeEnvironment.getApplication().resources.displayMetrics.density).toInt()

    /**
     * The text of the row a hole sits in.
     *
     * The tag is on the box, and the box carries no text of its own, so the hole's own node has
     * nothing to name it. Asking the unmerged tree for a hole therefore gives a node whose text is
     * null, and a failure that reads "0 of them could be matched to an exercise" sends the next
     * person to the matching code when the real answer is "ask the row". So: walk up to the
     * nearest ancestor that has text.
     */
    private fun rowTextOf(node: SemanticsNode): String? {
        var current: SemanticsNode? = node
        while (current != null) {
            val texts = current.config.getOrNull(SemanticsProperties.Text)
            if (texts != null) return texts.joinToString(" ") { it.text }
            current = current.parent
        }
        return null
    }

    /** One row the screen drew: the exercise it names and how many empty boxes it carries. */
    private class Row(val exercise: String, val holes: Int)

    /** The exercise a text names, by the rule the row itself is built on: the name comes first. */
    private fun exerciseNamed(text: String, candidates: List<Exercise> = library): String? =
        candidates.firstOrNull { text.startsWith(it.name) }?.name

    private fun textOf(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }

    /** The clickable node that holds this one: the row's card. */
    private fun rowHolding(node: SemanticsNode): SemanticsNode {
        var current: SemanticsNode? = node
        while (current != null && !current.config.contains(SemanticsActions.OnClick)) current = current.parent
        return current ?: node
    }

    /**
     * Whether this node sits inside the scrolling list.
     *
     * This is what separates a row from a chip. Both are clickable and both hold a text, and the
     * movement chips are labelled Core, Push, Pull, Squat and Hinge, so a library that ever grows
     * an exercise called Core makes a chip whose first text starts with an exercise name. The row
     * count cannot be a text rule alone; the list is the thing rows are in.
     */
    private fun insideTheList(node: SemanticsNode): Boolean {
        var current: SemanticsNode? = node
        while (current != null) {
            if (current.config.contains(SemanticsProperties.VerticalScrollAxisRange)) return true
            current = current.parent
        }
        return false
    }

    /**
     * The rows the screen actually drew, and the empty boxes each of them carries, from ONE tree.
     *
     * This used to be two queries: `rowsDrawn()` asked the merged tree for any node whose first
     * text started with an exercise name, and the holes came from the unmerged tree's tag. Two
     * trees, two notions of a row, and an assertion comparing their counts, so the counts could
     * disagree without a defect on screen: a merged text node with no tagged box under it (a row
     * composed at the LazyColumn edge without being placed), or a node that is not a row at all
     * whose first text happens to start with an exercise name (a chip, a header, a count line).
     * Either one moves the row count by one and the failure then reads "the hole query is blind",
     * which is a statement about the query rather than about the screen.
     *
     * So both numbers come from the unmerged tree and from the same nodes: a row is the clickable
     * container that holds a text naming an exercise, and a hole is a tagged box attributed to the
     * container that holds it. The counts can now only disagree if a tagged box belongs to no row,
     * and every assertion can name the exercise it is about.
     */
    private fun rowsOnScreen(list: List<Exercise> = library): List<Row> {
        val anyText = SemanticsMatcher("carries text") { it.config.contains(SemanticsProperties.Text) }
        val named = LinkedHashMap<Int, String>()
        compose.onAllNodes(anyText, useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
            val exercise = textOf(node)?.let { exerciseNamed(it, list) } ?: return@forEach
            val row = rowHolding(node)
            if (!insideTheList(row)) return@forEach
            if (!named.containsKey(row.id)) named[row.id] = exercise
        }
        val holesByRow = compose.onAllNodesWithTag(placeholder, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .groupingBy { rowHolding(it).id }
            .eachCount()
        return named.map { (id, exercise) -> Row(exercise, holesByRow[id] ?: 0) }
    }

    private val library: List<Exercise> = run {
        val file = File("../library/library.json")
        val shipped = if (file.exists()) Catalog.parse(file.readText()) else emptyList()
        Builtin.merge(shipped)
    }

    private val profile = Profile(weightKg = 72.0, minutes = 30, equipment = setOf("Bodyweight", "Dumbbell", "Band"))

    @Test
    fun `every row on the first page draws its drawing`() {
        val index = LibraryIndex(library)
        // setContent may be called once per test, so the second pass is a new key on the same
        // content: the screen's own state is built again, which is when a warm cache is read.
        val pass = mutableStateOf(0)

        compose.setContent {
            // A fixed frame: Robolectric's window has no size, and a row laid out at zero
            // pixels is not displayed whatever it contains.
            CadenceTheme {
                Box(Modifier.size(400.dp, 2400.dp)) {
                    key(pass.value) { LibraryScreen(index = index, profile = profile, onOpen = {}) }
                }
            }
        }
        compose.waitForIdle()
        // useUnmergedTree: the tag sits on a Box inside the row, and the row is clickable, so
        // the row merges its descendants and a merged-tree query returns nothing however many
        // holes there are. This test reported "0 holes of 0 tagged rows" for that reason, which
        // read as a clean screen and was in fact a query that could not see one.
        val holes = compose.onAllNodesWithTag(placeholder, useUnmergedTree = true).fetchSemanticsNodes()
        val names = holes.mapNotNull { node -> rowTextOf(node) }
        val rowExercises = names.mapNotNull { text ->
            library.firstOrNull { text.startsWith(it.name) }
        }.distinct()
        // The cache's own size, read rather than assumed: a warm-up that returns is not a bitmap
        // that is present, and a cache already at its cap explains holes that no filter would.
        // The identity step runs against every drawn row, not only against the holes: a row whose
        // merged text stops starting with the exercise's name is the thing the warm-up depends on,
        // and when there are no holes a version that only identified holes would never run it.
        val rows = rowsOnScreen()
        println("library render, pass 1: ${holes.size} holes of ${names.size} tagged rows, " +
            "${rows.size} rows identified of ${library.size} in the library, " +
            "thumbnails ${Art.thumbSizeKb()} of ${Art.THUMB_CAP_KB} KB before warming")

        // A picture from the harness that waits. ScreenshotTest draws once and captures the
        // frame before a decode lands, so it cannot show a drawing; this composition has
        // already waited for the images, so the same screen photographed here has them.
        runCatching {
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            java.io.File("/tmp/shots").mkdirs()
            java.io.FileOutputStream("/tmp/shots/library-warm.png").use { out ->
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            println("library render: captured /tmp/shots/library-warm.png at ${image.width}x${image.height}")
        }.onFailure { failure ->
            println("library render: captureToImage unavailable: ${failure::class.simpleName}: ${failure.message}")
            // Second and last attempt: draw the window the composition is already laid out in.
            // No idle wait, because that is what timed out.
            runCatching {
                val view = compose.activity.window.decorView
                val bitmap = android.graphics.Bitmap.createBitmap(
                    view.width.coerceAtLeast(1), view.height.coerceAtLeast(1),
                    android.graphics.Bitmap.Config.ARGB_8888
                )
                view.draw(android.graphics.Canvas(bitmap))
                java.io.File("/tmp/shots").mkdirs()
                java.io.FileOutputStream("/tmp/shots/library-warm.png").use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                }
                println("library render: captured window at ${bitmap.width}x${bitmap.height}")
            }.onFailure { second ->
                println("library render: window capture unavailable: ${second::class.simpleName}: ${second.message}")
            }
        }

        // Zero holes means one of two things and they are not the same: every row drew, or no row
        // was looked at. The row count is what separates them. A device's cache is warm in the
        // ordinary case, so this is the state to assert in rather than a cold one.
        assertTrue(
            "no row was drawn at all, so ${holes.size} holes is a statement about an empty screen " +
                "rather than about pictures; thumbnails ${Art.thumbSizeKb()} KB of ${Art.THUMB_CAP_KB} KB",
            rows.isNotEmpty()
        )
        // A hole is a row, so every tagged box has to belong to one. This is the identity step
        // firing on every run, and it now compares the two counts inside one tree: if the row's
        // text stops naming its exercise, no container is identified while the tags remain, and
        // the failure says how many boxes were left without a row.
        val attributed = rows.sumOf { it.holes }
        assertTrue(
            "the screen tagged ${holes.size} boxes as empty and $attributed of them sit in one of " +
                "${rows.size} identified rows, so the row query and the hole query disagree about " +
                "what a row is",
            attributed == holes.size
        )
        assertTrue(
            "a row carries at most one thumbnail, and these carry more: " +
                rows.filter { it.holes > 1 }.joinToString { "${it.exercise}=${it.holes}" },
            rows.all { it.holes <= 1 }
        )

        if (holes.isEmpty()) {
            println("library render: no holes among ${rows.size} drawn rows; thumbnails " +
                "${Art.thumbSizeKb()} of ${Art.THUMB_CAP_KB} KB, frames ${Art.sizeKb()} of ${Art.CAP_KB} KB")
            return
        }

        assertTrue(
            "the screen reported ${holes.size} holes and only ${rowExercises.size} of them could be " +
                "matched to an exercise by their row text, so the warm-up would be guesswork",
            rowExercises.size == holes.size
        )

        val app = RuntimeEnvironment.getApplication()
        val px = thumbPx()
        // The drawings the rows actually show: the first of each exercise's frames, decoded into
        // the thumbnail cache at the size the row asks for. Full-size frames were what filled the
        // 32 MB cache to its cap and left rows empty, so warming them would repeat the bug.
        val paths = rowExercises.mapNotNull { it.images.firstOrNull() }
        val warm = kotlinx.coroutines.runBlocking {
            paths.count { path -> Art.loadThumb(app, path, px) != null }
        }
        println("library render: thumbnails at ${px}px, ${Art.thumbSizeKb()} of ${Art.THUMB_CAP_KB} KB")
        assertTrue("decoded $warm of ${paths.size} thumbnails at ${px}px for the rows on screen", warm == paths.size)

        pass.value = 1
        compose.waitForIdle()
        val after = compose.onAllNodesWithTag(placeholder, useUnmergedTree = true).fetchSemanticsNodes()
        println("library render, pass 2: ${after.size} holes after warming ${paths.size} drawings " +
            "for ${rowExercises.size} rows; thumbnails ${Art.thumbSizeKb()} of ${Art.THUMB_CAP_KB} KB, " +
            "frames ${Art.sizeKb()} of ${Art.CAP_KB} KB")
        assertTrue(
            "${after.size} rows still carry the empty box after their drawings were decoded, " +
                "so the pictures on this screen are not the pictures the data holds",
            after.isEmpty()
        )
    }

    /**
     * The detector itself, on a screen where every row is a hole.
     *
     * The test above asserts that there are no empty boxes. This one asserts that the query can
     * find one, because a tag that stops being emitted - or a query that stops seeing it, which is
     * what was happening: the tag sits inside a clickable row, the row merges its descendants, and
     * a merged-tree query returns nothing however many holes there are - turns the other test
     * green by finding nothing at all. It reported "0 holes of 0 tagged rows" and read as a clean
     * screen.
     *
     * Every exercise here carries a drawing path that does not exist, so every row is a hole by
     * construction and the only thing being measured is whether the test can see it.
     */
    @Test
    fun `no exercise is named exactly like a muscle, so a row cannot be mistaken for a chip`() {
        // rowsDrawn() identifies a row by its text being exactly an exercise's name. A muscle chip
        // prints its label, so the day a muscle label equals an exercise name the matcher stops
        // being able to tell them apart and the row counts go wrong in the direction that reads as
        // a real finding. This is the assertion that keeps that from happening silently.
        val names = library.map { it.name }.toSet()
        val clash = dev.cadence.core.Muscle.entries.map { it.label }.filter { it in names }
        assertTrue("these muscle labels are also exercise names: $clash", clash.isEmpty())
    }

    @Test
    fun `a row with no drawing is a hole this test can see`() {
        val broken = library.take(12).map {
            it.copy(images = listOf("exercises/this-file-does-not-exist.webp"))
        }
        val index = LibraryIndex(broken)
        compose.setContent {
            CadenceTheme {
                Box(Modifier.size(400.dp, 2400.dp)) {
                    LibraryScreen(index = index, profile = profile, onOpen = {})
                }
            }
        }
        compose.waitForIdle()
        val rows = rowsOnScreen()
        val holes = compose.onAllNodesWithTag(placeholder, useUnmergedTree = true).fetchSemanticsNodes()
        println("hole detector: ${holes.size} holes among ${rows.size} drawn rows, none of whose drawings exist")
        assertTrue("no row was drawn, so this test would prove nothing about holes", rows.isNotEmpty())
        // Every row here has a drawing that does not exist, so every row must report exactly one
        // empty box. Asking per row rather than in total is the difference between "the query is
        // blind" and "this row is not visible to the query": the failure names the exercises.
        val wrong = rows.filter { it.holes != 1 }
        assertTrue(
            "the screen drew ${rows.size} rows whose drawings do not exist, and these did not " +
                "report exactly one empty box: " +
                wrong.joinToString { "${it.exercise} reported ${it.holes}" },
            wrong.isEmpty()
        )
    }

    /**
     * A stand-in for a library row, with the row's contract and nothing else: it draws the
     * drawing when the cache holds it, and tags the empty box when it does not, on a node whose
     * merged text is the exercise's name.
     *
     * It exists because the two-pass machinery needs proving on the same branch it lives on, and
     * the real row's drawings are not in this tree. The stand-in is not evidence about the
     * screen; it is evidence that the test can find a hole, identify the exercise behind it,
     * warm it, and see the hole go.
     */
    @Composable
    private fun StubRow(exercise: Exercise) {
        val px = thumbPx()
        val cached = exercise.images.firstOrNull()?.let { Art.cachedThumb(it, px) }
        Row(
            Modifier
                .size(320.dp, 48.dp)
                .then(if (cached == null) Modifier.testTag(placeholder) else Modifier)
                .semantics(mergeDescendants = true) {}
        ) {
            Text(exercise.name)
        }
    }

    @Test
    fun `the two-pass harness finds a hole, identifies its exercise and clears it`() {
        // The last exercise in the library, not the first: the JVM is shared between test classes
        // and a decoded thumbnail outlives the test that made it, so a row the library render has
        // just warmed would start this test warm and its first pass would prove nothing.
        val row = library.last { it.images.isNotEmpty() }
        val pass = mutableStateOf(0)

        compose.setContent {
            CadenceTheme { Box(Modifier.size(400.dp, 2400.dp)) { key(pass.value) { StubRow(row) } } }
        }
        compose.waitForIdle()
        // Merged tree here, unlike the screen's own queries: the stand-in puts the tag on the node
        // that merges its descendants, so the tag and the row's text arrive together. On the real
        // screen the tag is on a Box inside the row, which is why that test has to ask the
        // unmerged tree for it.
        val holes = compose.onAllNodesWithTag(placeholder).fetchSemanticsNodes()
        assertTrue(
            "the stand-in row with a cold cache did not tag its empty box; if ${row.slug}'s " +
                "thumbnail was already decoded by another test in this JVM, this test starts warm " +
                "and its first pass proves nothing",
            holes.size == 1
        )
        val text = holes.single().config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
        assertTrue("the hole's row text is '${text}', not '${row.name}'", text != null && text.startsWith(row.name))

        val app = RuntimeEnvironment.getApplication()
        val px = thumbPx()
        val paths = row.images
        val warm = kotlinx.coroutines.runBlocking { paths.count { Art.loadThumb(app, it, px) != null } }
        assertTrue("decoded $warm of ${paths.size} thumbnails at ${px}px", warm == paths.size)

        pass.value = 1
        compose.waitForIdle()
        val after = compose.onAllNodesWithTag(placeholder).fetchSemanticsNodes()
        assertTrue("the hole survived a warm cache, so the second pass proves nothing", after.isEmpty())
    }

    /**
     * The drawings are what the pixels are.
     *
     * Every other check on this screen reads a fact the screen reports about itself: a tag it
     * emits while a box is empty, a row of text it merged, a file that exists. None of them
     * survives the case that matters, a drawing that is decoded, cached and never painted: the
     * box is not empty by the screen's own account, so no tag is emitted, the row still reads
     * "no holes", and both this class and the render harness are green on a screen with no
     * pictures on it. That is not a hypothesis: it was measured by making ExerciseThumb decode
     * its drawing and draw nothing, and both suites passed.
     *
     * So this asks the pixels. The same screen is composed twice in one composition, once with
     * the shipped library and once with every exercise's images pointed at a path that does not
     * exist, and the two frames are compared. If the drawings reach the screen, the frames differ
     * by the thumbnails. If they do not, the frames are the same picture and the difference is
     * zero, whatever the screen says about holes.
     *
     * It needs no measured bottom, so it applies to a screen the size harness has to declare
     * rather than measure, and it holds no colour constant: it compares the screen to itself.
     */
    @Test
    fun `the drawings on the first page are what the pixels are`() {
        val index = LibraryIndex(library)
        val noDrawings = library.map { it.copy(images = listOf("exercises/this-file-does-not-exist.webp")) }
        val indexWithout = LibraryIndex(noDrawings)

        // The state a device is in: the drawings the first rows ask for are already decoded at
        // the size the rows ask for. A cold cache would make both frames hole-shaped and the
        // comparison would prove nothing.
        val app = RuntimeEnvironment.getApplication()
        val px = thumbPx()
        val page = index.search(query = "", category = null, equipment = profile.equipment).take(12)
        val warmed = kotlinx.coroutines.runBlocking {
            page.count { exercise -> exercise.images.firstOrNull()?.let { Art.loadThumb(app, it, px) != null } == true }
        }
        println("differential: warmed $warmed of ${page.size} first-page drawings at ${px}px")
        assertTrue("no drawing was decoded, so the comparison would be two empty screens", warmed > 0)

        val pass = mutableStateOf(0)
        compose.setContent {
            CadenceTheme {
                Box(Modifier.size(400.dp, 2400.dp)) {
                    key(pass.value) {
                        LibraryScreen(
                            index = if (pass.value == 0) index else indexWithout,
                            profile = profile,
                            onOpen = {}
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val withDrawings = frame()
        pass.value = 1
        compose.waitForIdle()
        val withoutDrawings = frame()

        val differing = countDiffering(withDrawings, withoutDrawings)
        val total = withDrawings.width * withDrawings.height
        println("differential: $differing of $total sampled pixels differ between this screen with its drawings and the same screen with none")
        withDrawings.recycle()
        withoutDrawings.recycle()

        // Measured on the shipped library: 2383 of 3.3M sampled pixels, about 9,500 real ones,
        // are the thumbnails. Both frames lay out identically and the tagged box paints nothing,
        // so anything above noise is a drawing; 250 is far under what the pictures paint and far
        // above what two identical layouts can produce.
        assertTrue(
            "the library drawn with its drawings and the same library drawn with none differ in " +
                "$differing of $total sampled pixels: the screen is not painting its drawings, and " +
                "no hole was reported because a decoded drawing that is never painted is not a hole",
            differing > 250
        )
    }

    /**
     * A label that starts with an exercise name is not a row.
     *
     * The library is data: 897 records today, regenerated from library.json, and an exercise
     * called "Core" is a data change nobody would call a defect. The movement chips on this
     * screen are labelled Core, Push, Pull, Squat and Hinge, and the row count used to be "any
     * node whose first text starts with an exercise name", so such an exercise puts a chip into
     * the row count. The identity assertion then fails on a correct screen with the message
     * "the hole query is blind", which blames the query for a counting error - and that is the
     * message #224 was read as.
     *
     * The test keeps the text-only count beside the structural one so the difference is a number
     * in the log rather than a paragraph in a commit message: with an exercise called Core in the
     * library, the text rule counts one more row than the screen has, and the structural count
     * agrees with the holes.
     */
    @Test
    fun `a chip whose label starts with an exercise name is not a row`() {
        val named = library + library.first().copy(slug = "core-for-the-chip", name = "Core")
        val broken = named.map { it.copy(images = listOf("exercises/this-file-does-not-exist.webp")) }
        compose.setContent {
            CadenceTheme {
                Box(Modifier.size(400.dp, 2400.dp)) {
                    LibraryScreen(index = LibraryIndex(broken), profile = profile, onOpen = {})
                }
            }
        }
        compose.waitForIdle()

        val rows = rowsOnScreen(named)
        val holes = compose.onAllNodesWithTag(placeholder, useUnmergedTree = true).fetchSemanticsNodes()

        // The count this test exists to keep out: every node, in the merged tree, whose first
        // text starts with an exercise name - a chip included. It is the rule the row count used
        // to be, kept here so the difference is a number rather than a claim.
        val byTextAlone = compose.onAllNodes(
            SemanticsMatcher("any node whose first text names an exercise") { node ->
                val first = node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
                first != null && exerciseNamed(first, named) != null
            }
        ).fetchSemanticsNodes().size

        println(
            "chip name: ${rows.size} rows, ${holes.size} holes, $byTextAlone counted by text alone " +
                "with an exercise called Core in the library"
        )
        assertTrue("no row was drawn, so this test would prove nothing", rows.isNotEmpty())
        assertTrue(
            "the structural count found ${rows.size} rows and the hole query ${holes.size}; every " +
                "row here has a broken drawing, so the two must agree",
            rows.size == holes.size
        )
        assertTrue(
            "the text-only count found $byTextAlone rows where the screen has ${rows.size}: a label " +
                "that starts with an exercise name was counted as a row",
            byTextAlone > rows.size
        )
        // The assertion this replaced, on the same screen: `holes.size >= rows` with the text-only
        // row count is false here, so a correct screen would fail with "the hole query is blind".
        assertTrue(
            "the text-only row count ($byTextAlone) does not exceed the holes (${holes.size}), so " +
                "this screen would not have shown the defect",
            byTextAlone > holes.size
        )
    }

    /** The window's pixels, drawn the way a device draws it. */
    private fun frame(): Bitmap {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(
            view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888
        )
        view.draw(Canvas(bitmap))
        return bitmap
    }

    /** Pixels that differ, sampled every second pixel in both directions. */
    private fun countDiffering(a: Bitmap, b: Bitmap): Int {
        if (a.width != b.width || a.height != b.height) return -1
        var count = 0
        var y = 0
        while (y < a.height) {
            var x = 0
            while (x < a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) count++
                x += 2
            }
            y += 2
        }
        return count
    }
}
