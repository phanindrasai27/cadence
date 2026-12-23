package dev.cadence.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
                save(CustomPlans.addItem(current, picking, itemFor(exercise)))
                pickingForDay = null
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
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NumberStepper("sets", item.sets) { value ->
                                    save(
                                        CustomPlans.updateItem(
                                            current, dayIndex, itemIndex,
                                            item.copy(sets = value.coerceIn(1, 10))
                                        )
                                    )
                                }
                                NumberStepper(if (item.timed) "sec" else "reps", if (item.timed) item.seconds else item.reps) { value ->
                                    save(
                                        CustomPlans.updateItem(
                                            current, dayIndex, itemIndex,
                                            if (item.timed) item.copy(seconds = value.coerceIn(10, 600))
                                            else item.copy(reps = value.coerceIn(1, 50))
                                        )
                                    )
                                }
                                NumberStepper("rest", item.restSeconds) { value ->
                                    save(
                                        CustomPlans.updateItem(
                                            current, dayIndex, itemIndex,
                                            item.copy(restSeconds = value.coerceIn(0, 300))
                                        )
                                    )
                                }
                            }
                            TextButton(onClick = {
                                save(CustomPlans.removeItem(current, dayIndex, itemIndex))
                                editing = null
                            }) { Text("Remove exercise", color = Ink.warn, style = Type.caption) }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                SecondaryButton("Add exercise") { pickingForDay = dayIndex }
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
private fun NumberStepper(label: String, value: Int, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Ink.muted, fontSize = 10.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onChange(value - 1) }) { Text("−", color = Ink.text, fontSize = 16.sp) }
            Box(Modifier.width(34.dp), contentAlignment = Alignment.Center) {
                Text("$value", color = Ink.text, style = Type.body)
            }
            TextButton(onClick = { onChange(value + 1) }) { Text("+", color = Ink.text, fontSize = 16.sp) }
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
