package dev.cadence.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cadence.core.ConditioningMode
import dev.cadence.core.ConditioningPrescriptions
import dev.cadence.core.CustomItem
import dev.cadence.core.CustomPlan
import dev.cadence.core.CustomPlans
import dev.cadence.core.Exercise
import dev.cadence.core.LibraryIndex
import dev.cadence.core.Profile

/**
 * The plan builder.
 *
 * Days, the weekday each one falls on, and the exercises in them with their
 * sets, reps or seconds and rest. Everything is saved as it changes, so leaving
 * the screen never loses a day he just built.
 */
@Composable
fun PlanEditorScreen(
    store: Store,
    planId: String,
    index: LibraryIndex,
    profile: Profile,
    onChanged: () -> Unit,
    onBack: () -> Unit
) {
    var plan by remember(planId) { mutableStateOf(store.plans().firstOrNull { it.id == planId }) }
    var pickingForDay by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // Which day's conditioning panel is open, and what it is set to. The mode and the room are
    // the two facts a conditioning item stores; the dose itself is resolved by the app, so a
    // change to the prescription reaches this plan instead of leaving old numbers frozen in it.
    var conditioningForDay by remember { mutableStateOf<Int?>(null) }
    var conditioningMode by remember { mutableStateOf(ConditioningMode.RunWalk) }
    var conditioningRoom by remember { mutableStateOf(20 * 60) }
    var pickingIsConditioning by remember { mutableStateOf(false) }

    val current = plan
    if (current == null) {
        Column(Modifier.padding(20.dp)) {
            Text("That plan is gone.", color = Ink.text)
            TextButton(onClick = onBack) { Text("Back", color = Ink.accent) }
        }
        return
    }

    fun save(updated: CustomPlan) {
        plan = updated
        store.savePlan(updated)
        onChanged()
    }

    val picking = pickingForDay
    if (picking != null) {
        ExercisePicker(
            index = index,
            profile = profile,
            onPick = { exercise ->
                val item = if (pickingIsConditioning) {
                    itemFor(exercise).copy(
                        mode = conditioningMode.name,
                        roomSeconds = conditioningRoom
                    )
                } else {
                    itemFor(exercise)
                }
                save(CustomPlans.addItem(current, picking, item))
                pickingForDay = null
                pickingIsConditioning = false
                conditioningForDay = null
            },
            onCancel = { pickingForDay = null }
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        ScreenHeader("My plan", action = "Done", onAction = onBack)

        Spacer(Modifier.height(10.dp))
        SearchField(current.name, { save(CustomPlans.rename(current, it)) }, placeholder = "Plan name")
        Spacer(Modifier.height(10.dp))

        val used = store.selectedPlanId == current.id
        // The flag gets its own line. Beside the explanation it had to either clip or
        // shrink the sentence, and a control that overflows the screen reads as broken
        // whatever it does.
        Column {
            Text("Use on Today", color = Ink.text, style = Type.body)
            Spacer(Modifier.height(2.dp))
            Text(
                "The day that matches today's weekday is what you see on Today.",
                color = Ink.muted,
                style = Type.micro
            )
            Spacer(Modifier.height(Space.s))
            Flag(if (used) "Used on Today" else "Not used on Today", used) {
                store.selectedPlanId = if (used) null else current.id
                onChanged()
            }
        }

        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Days")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { save(CustomPlans.addDay(current)) }) {
                Text("Add day", color = Ink.accent)
            }
        }

        current.days.forEachIndexed { dayIndex, day ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(day.label, color = Ink.text, style = Type.bodyStrong)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { save(CustomPlans.removeDay(current, dayIndex)) }) {
                        Text("remove", color = Ink.muted, style = Type.caption)
                    }
                }
                Spacer(Modifier.height(4.dp))
                val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                WrappingChoices(
                    labels = listOf("Any day") + dayNames,
                    selected = { label ->
                        if (label == "Any day") day.weekday < 0 else dayNames.indexOf(label) == day.weekday
                    },
                    onClick = { label ->
                        val weekday = if (label == "Any day") -1 else dayNames.indexOf(label)
                        save(CustomPlans.setWeekday(current, dayIndex, weekday))
                    }
                )

                Spacer(Modifier.height(10.dp))
                day.items.forEachIndexed { itemIndex, item ->
                    val open = editing == dayIndex to itemIndex
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, color = Ink.text, style = Type.body)
                                Text(item.prescription, color = Ink.muted, style = Type.micro)
                            }
                            TextButton(onClick = {
                                editing = if (open) null else (dayIndex to itemIndex)
                            }) { Text(if (open) "close" else "edit", color = Ink.accent, style = Type.caption) }
                        }
                        if (open) {
                            PlanItemControls(
                                item = item,
                                onChange = { updated -> save(CustomPlans.updateItem(current, dayIndex, itemIndex, updated)) },
                                onRemove = {
                                    save(CustomPlans.removeItem(current, dayIndex, itemIndex))
                                    editing = null
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                SecondaryButton("Add exercise") { pickingForDay = dayIndex }
                Spacer(Modifier.height(6.dp))
                // The generator's own idea, available to the person planning: pick the shape and
                // how much time there is, and the app prescribes the rounds, the warm-up and the
                // cool-down exactly as it does for a generated session.
                SecondaryButton("Add conditioning") {
                    conditioningForDay = if (conditioningForDay == dayIndex) null else dayIndex
                }
                if (conditioningForDay == dayIndex) {
                    Spacer(Modifier.height(6.dp))
                    ConditioningPanel(
                        mode = conditioningMode,
                        roomSeconds = conditioningRoom,
                        onMode = { conditioningMode = it },
                        onRoom = { conditioningRoom = it },
                        onPickMovement = {
                            pickingIsConditioning = true
                            pickingForDay = dayIndex
                        }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(18.dp))
        TextButton(onClick = {
            store.deletePlan(current.id)
            onBack()
        }) { Text("Delete this plan", color = Ink.warn) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun NumberStepper(label: String, value: Int, step: Int = 1, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Ink.muted, fontSize = 10.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Where two expanded targets did meet, Compose hit-tests children in reverse draw
            // order, so the later sibling wins: the plus on the left loses to the minus on its
            // right. Nothing overlaps at 360dp today, and a sixth control could change that.
            // A Box the size of the glyph rather than a TextButton: three of these share the width
            // at 360dp, and a button's own minimum width plus its padding pushed the third one's
            // plus sign off the edge of the card. The hit target is 32dp square, which is a thumb
            // and not a hairline.
            // Drawn at 32dp, touched at the Material 48dp: minimumInteractiveComponentSize
            // expands the touch area to the recommended size and keeps the glyph where it is.
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .minimumInteractiveComponentSize()
                    .clickable { onChange(value - step) }
                    // Five controls reading "minus" and "plus" to a screen reader is not a
                    // usable screen, and this app's claim is that anyone can use it.
                    .semantics { contentDescription = "decrease $label" },
                contentAlignment = Alignment.Center
            ) { Text("−", color = Ink.text, fontSize = 16.sp) }
            Box(
                modifier = Modifier
                    .widthIn(min = 30.dp)
                    .semantics { contentDescription = "$label $value" },
                contentAlignment = Alignment.Center
            ) {
                Text("$value", color = Ink.text, style = Type.body)
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .minimumInteractiveComponentSize()
                    .clickable { onChange(value + step) }
                    .semantics { contentDescription = "increase $label" },
                contentAlignment = Alignment.Center
            ) { Text("+", color = Ink.text, fontSize = 16.sp) }
        }
    }
}

/** A sensible starting prescription for a freshly added exercise. */
private fun itemFor(exercise: Exercise): CustomItem = CustomItem(
    slug = exercise.slug,
    name = exercise.name,
    sets = if (exercise.timed) 2 else 3,
    reps = if (exercise.timed) 0 else 10,
    seconds = if (exercise.timed) 30 else 0,
    restSeconds = if (exercise.timed) 20 else 60
)

/**
 * The controls for one item, in their own composable so a render can see them.
 *
 * They live behind the item's "edit" toggle, which meant the two ends could be built, saved and
 * walked without any picture of the row that sets them. The last clipping defect in this app was
 * found by looking at a render, and a control no render reaches is a control nobody has looked at.
 */
@Composable
internal fun PlanItemControls(
    item: CustomItem,
    onChange: (CustomItem) -> Unit,
    onRemove: () -> Unit
) {
    // Twelve dp of inset, not for looks: the minus and plus are drawn at 32dp and touched at
    // 48dp, and the outer controls' expansion ran 9dp past the card's inner edge, where the
    // rounded corner clipped it. StepperTargetTest measures the containment.
    Column(modifier = Modifier.padding(horizontal = 12.dp)) {
        // Wraps rather than overflows: three controls plus their labels ran off the card at
        // 360dp and the third one, rest, was never on screen. A render found it, which is the
        // whole reason these controls were lifted out of the screen.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                NumberStepper("sets", item.sets) { value ->
                    onChange(item.copy(sets = value.coerceIn(1, 10)))
                }
            }
            Box(Modifier.weight(1f)) {
                NumberStepper(
                    if (item.timed) "sec" else "reps",
                    if (item.timed) item.seconds else item.reps
                ) { value ->
                    onChange(
                        if (item.timed) item.copy(seconds = value.coerceIn(10, 600))
                        else item.copy(reps = value.coerceIn(1, 50))
                    )
                }
            }
            Box(Modifier.weight(1f)) {
                NumberStepper("rest", item.restSeconds) { value ->
                    onChange(item.copy(restSeconds = value.coerceIn(0, 300)))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        // The two ends he sets are the same two ends the app's own conditioning block carries, so
        // the runner walks them here exactly as it does there. Fifteen-second steps: ninety taps
        // to reach a ninety-second warm-up is not a control, it is a punishment.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                NumberStepper("warm-up", item.warmupSeconds, step = 15) { value ->
                    onChange(item.copy(warmupSeconds = value.coerceIn(0, 300)))
                }
            }
            Box(Modifier.weight(1f)) {
                NumberStepper("cool-down", item.cooldownSeconds, step = 15) { value ->
                    onChange(item.copy(cooldownSeconds = value.coerceIn(0, 300)))
                }
            }
        }
        TextButton(onClick = onRemove) {
            Text("Remove exercise", color = Ink.warn, style = Type.caption)
        }
    }
}

/**
 * The app's own prescription, as a thing a person can choose.
 *
 * Two controls because there are two facts: which shape, and how much time there is. The dose is
 * not shown here as numbers to edit, because the numbers are the app's job; the panel says what
 * the choice means and the day screen shows what it resolved to.
 */
@Composable
internal fun ConditioningPanel(
    mode: ConditioningMode,
    roomSeconds: Int,
    onMode: (ConditioningMode) -> Unit,
    onRoom: (Int) -> Unit,
    onPickMovement: () -> Unit
) {
    Card {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("Conditioning", color = Ink.text, style = Type.bodyStrong)
            Spacer(Modifier.height(2.dp))
            Text(
                "The app prescribes the rounds, the warm-up and the cool-down for the shape you pick.",
                color = Ink.muted,
                style = Type.micro
            )
            Spacer(Modifier.height(8.dp))
            WrappingChoices(
                labels = ConditioningPrescriptions.modes().map { it.label },
                selected = { label -> ConditioningPrescriptions.modes().firstOrNull { it.label == label } == mode },
                onClick = { label ->
                    ConditioningPrescriptions.modes().firstOrNull { it.label == label }?.let(onMode)
                }
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    // Five-minute steps: a conditioning session is chosen in blocks of time, not
                    // in seconds, and the prescription rounds the shape to whatever room it gets.
                    NumberStepper("minutes", roomSeconds / 60, step = 5) { value ->
                        onRoom(value.coerceIn(10, 60) * 60)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            SecondaryButton("Choose the movement", onClick = onPickMovement)
        }
    }
}
