package dev.cadence.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cadence.core.Category
import dev.cadence.core.Equipment
import dev.cadence.core.Exercise
import dev.cadence.core.LibraryIndex
import dev.cadence.core.Muscle
import dev.cadence.core.Pattern
import dev.cadence.core.Profile

/**
 * 897 exercises, and a way in that is not a scroll: search, what you have, what
 * you want to train.
 */
@Composable
fun LibraryScreen(
    index: LibraryIndex,
    profile: Profile,
    onOpen: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<Category?>(null) }
    var onlyMyKit by remember { mutableStateOf(true) }
    var pattern by remember { mutableStateOf<Pattern?>(null) }
    var muscles by remember { mutableStateOf(setOf<Muscle>()) }

    val results = remember(query, category, onlyMyKit, pattern, muscles, profile) {
        index.search(
            query = query,
            category = category,
            equipment = if (onlyMyKit) profile.equipment else emptySet(),
            patterns = pattern?.let { setOf(it) } ?: emptySet(),
            muscles = muscles
        )
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Library")
        Spacer(Modifier.height(10.dp))

        SearchField(query, onChange = { query = it })

        Spacer(Modifier.height(10.dp))
        WrappingChoices(
            labels = listOf("My kit", "All"),
            selected = { if (it == "All") !onlyMyKit else onlyMyKit },
            onClick = { onlyMyKit = it == "My kit" }
        )
        Spacer(Modifier.height(8.dp))
        SectionLabel("kind")
        WrappingChoices(
            labels = Category.entries.map { it.label },
            selected = { label -> category?.label == label },
            onClick = { label ->
                val picked = Category.entries.firstOrNull { it.label == label }
                category = if (category == picked) null else picked
            }
        )
        Spacer(Modifier.height(8.dp))
        SectionLabel("movement")
        WrappingChoices(
            labels = listOf(Pattern.Push, Pattern.Pull, Pattern.Squat, Pattern.Hinge, Pattern.Core)
                .map { it.name },
            selected = { name -> pattern?.name == name },
            onClick = { name ->
                val picked = Pattern.entries.firstOrNull { it.name == name }
                pattern = if (pattern == picked) null else picked
            }
        )

        Spacer(Modifier.height(8.dp))
        SectionLabel("muscle")
        // Built from the data, not from Muscle.entries: a chip that answers with an empty list
        // reads as "nothing trains this", so a value with nothing behind it is not offered
        // (LibraryMuscleTest pins both halves of that).
        WrappingChoices(
            labels = index.musclesInUse().map { it.label },
            selected = { label -> muscles.any { it.label == label } },
            onClick = { label ->
                val picked = Muscle.entries.firstOrNull { it.label == label } ?: return@WrappingChoices
                muscles = if (picked in muscles) muscles - picked else muscles + picked
            }
        )

        Spacer(Modifier.height(12.dp))
        Text(
            text = if (onlyMyKit) "${results.size} of ${index.all.size} exercises, with your kit"
            else "${results.size} of ${index.all.size} exercises",
            color = Ink.muted,
            style = Type.caption
        )
        Spacer(Modifier.height(6.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.slug }) { exercise ->
                Card(onClick = { onOpen(exercise.slug) }) {
                    // One node per row, and it starts with the name: a screen reader should
                    // say the exercise before anything about it, and a test that reads the
                    // merged text to identify the row needs the name first for the same
                    // reason. The thumbnail carries no description, so it contributes nothing.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.semantics(mergeDescendants = true) {}
                    ) {
                        ExerciseThumb(exercise.images)
                        Spacer(Modifier.width(Space.m))
                        Column(Modifier.weight(1f)) {
                            Text(exercise.name, color = Ink.text, style = Type.bodyStrong)
                            Text(
                                text = exercise.primary.joinToString(", ") { it.label } +
                                    " · " + exercise.equipment.joinToString(", "),
                                color = Ink.muted,
                                style = Type.micro
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String = "Search: press, pull, abs, plank") {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Ink.surfaceHigh)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = Ink.muted, style = Type.body)
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = Type.body.copy(color = Ink.text),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** One exercise, with its two frames and everything the library says about it. */
@Composable
fun ExerciseDetailScreen(exercise: Exercise?, onBack: () -> Unit) {
    if (exercise == null) {
        Column(Modifier.padding(20.dp)) {
            Text("That exercise is not in the library.", color = Ink.text)
            TextButton(onClick = onBack) { Text("Back", color = Ink.accent) }
        }
        return
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        ScreenHeader(exercise.name, onBack = onBack)
        Text(
            exercise.category.label + " · " + exercise.difficulty.name.lowercase() +
                if (exercise.timed) " · timed" else " · reps",
            color = Ink.muted,
            style = Type.caption
        )
        Spacer(Modifier.height(12.dp))
        MovementFrames(exercise, height = 170)

        Spacer(Modifier.height(14.dp))
        ChipRow(
            listOf(
                exercise.primary.joinToString(", ") { it.label },
                exercise.equipment.joinToString(", "),
                "MET ${exercise.met}" + if (exercise.energyEstimated) " (estimate)" else ""
            )
        )

        if (exercise.note.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(exercise.note, color = Ink.muted, style = Type.label)
        }

        if (exercise.instructions.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            SectionLabel("How it is done")
            Spacer(Modifier.height(6.dp))
            exercise.instructions.forEach { line ->
                Text("• $line", color = Ink.text, style = Type.label, modifier = Modifier.padding(bottom = 4.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "These come from the exercise dataset and are written for someone in a gym, not as coaching.",
                color = Ink.muted,
                style = Type.micro
            )
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "id ${exercise.slug} · " + when (exercise.metSource) {
                dev.cadence.core.MetSource.Movekit -> "MET from the exercise index"
                dev.cadence.core.MetSource.Compendium -> "MET from the Compendium of Physical Activities"
                dev.cadence.core.MetSource.Default -> "no measured MET: kcal shown as an estimate"
            },
            color = Ink.muted,
            style = Type.micro
        )
        Spacer(Modifier.height(24.dp))
    }
}

/** A picker used by the plan builder: search, then tap to add. */
@Composable
fun ExercisePicker(
    index: LibraryIndex,
    profile: Profile,
    onPick: (Exercise) -> Unit,
    onCancel: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val results = remember(query, profile) {
        index.search(query, equipment = profile.equipment).take(60)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Add exercise", action = "Cancel", onAction = onCancel)
        Spacer(Modifier.height(8.dp))
        SearchField(query, onChange = { query = it })
        Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.slug }) { exercise ->
                Card(onClick = { onPick(exercise) }) {
                    Text(exercise.name, color = Ink.text, style = Type.body)
                    Text(
                        exercise.primary.joinToString(", ") { it.label } +
                            " · " + exercise.equipment.joinToString(", "),
                        color = Ink.muted,
                        style = Type.micro
                    )
                }
            }
        }
    }
}

/**
 * The library is the one screen with pictures in it and it shipped them blank, which made
 * 337 exercises read as a list of words. This is the START drawing at 56dp, decoded off the
 * main thread, inside a fixed box so a row is the same height before and after its image
 * lands and the list cannot jump under a thumb.
 */
@Composable
private fun ExerciseThumb(images: List<String>, size: Int = 56) {
    val context = LocalContext.current
    val path = images.firstOrNull()
    // Seeded from the cache, the way MovementFrames already does it: a drawing that has been
    // decoded once draws on the first frame instead of after a decode, so a library scrolled
    // back over does not flash grey. A cold one still arrives asynchronously.
    val px = (size * context.resources.displayMetrics.density).toInt()
    val bitmap by produceState(initialValue = path?.let { Art.cachedThumb(it, px) }, path, px) {
        if (value == null) value = path?.let { runCatching { Art.loadThumb(context, it, px) }.getOrNull() }
    }
    // While there is no drawing, the box carries a tag. Any render can then assert that no
    // placeholder is present, which catches a cold image cache on every screen that shows
    // pictures, rather than relying on each screen's test to remember to warm one.
    val placeholder = if (bitmap == null) Modifier.testTag(THUMB_PLACEHOLDER_TAG) else Modifier
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(Radius.chip))
            .background(Ink.surfaceHigh.copy(alpha = 0.5f))
            .then(placeholder),
        contentAlignment = Alignment.Center
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp)
            )
        }
    }
}

/**
 * The tag a thumbnail box carries while it has no drawing. A render that finds this tag
 * anywhere on screen is a render of holes, whatever else it shows.
 */
const val THUMB_PLACEHOLDER_TAG = "exercise-thumb-placeholder"
