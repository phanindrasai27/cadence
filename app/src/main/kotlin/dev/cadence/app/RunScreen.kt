package dev.cadence.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import dev.cadence.core.Exercise
import dev.cadence.core.Profile
import dev.cadence.core.SessionRun
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * A session in progress. The screen is used out of breath, one-handed, at arm's length, so
 * the order here is: what to do now, what is left, and nothing else that can be tapped by
 * accident.
 *
 * Two things moved in this pass, both for reasons that can be measured rather than argued.
 *
 * The number he reads mid-set is now the biggest thing in the card. It used to be "Set 2 of 3"
 * at 20sp with "5 reps" at 17sp under it, three points apart, so the count and the prescription
 * competed and neither was the answer to "how many do I do".
 *
 * The actions left the scroll. They sit in a fixed band at the bottom, so a taller card, an open
 * swap list or a rest notice can never push the set control out of reach of the thumb that is
 * already there. Before this, opening the swap list pushed "Set done" below the fold.
 *
 * The exit did not get bigger. "End" was a 13sp word in the muted colour with no border, which
 * made the only way out indistinguishable from a caption; it is a bordered control now, at a
 * 44dp target, still in the top corner away from the thumb. What guards it is the confirm below,
 * not its size: a bigger End is a bigger target for the same mis-tap, and ending a session by
 * accident is worse than a slow exit.
 */
@Composable
fun RunScreen(
    run: SessionRun,
    profile: Profile,
    alternatives: (Exercise) -> List<Exercise>,
    /**
     * False until he sets a weight, which is when an energy figure stops being a guess. No
     * default, for the same reason as ProgressScreen: a default of true re-enables the number for
     * any call site that forgets, silently.
     */
    hasWeight: Boolean,
    onFinish: () -> Unit,
    onQuit: () -> Unit
) {
    val context = LocalContext.current
    val rest = remember { RestTimer(context) }

    // A propped-up phone must not lock mid-set: the countdown has to stay readable.
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var version by remember { mutableIntStateOf(0) }
    var showSwap by remember { mutableStateOf(false) }
    var showQuitConfirm by remember { mutableStateOf(false) }

    // The countdown ticks here while the screen is open; the service keeps its own clock so the
    // notification stays right when the screen is off.
    LaunchedEffect(rest.running) {
        while (rest.running) {
            delay(1000)
            rest.tick()
            version += 1
        }
    }

    val block = run.current

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = Space.xl, vertical = Space.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (block == null) "SESSION COMPLETE"
                        else "EXERCISE ${(run.index + 1).coerceAtMost(run.blocks.size)} OF ${run.blocks.size}",
                        style = Type.section,
                        color = Ink.muted
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (block == null) "${run.totalSets} sets logged"
                        // One unit per indicator. The bar counts parts, so the header cannot
                        // count sets while a part is under way: "8 of 8 sets done" in the
                        // cool-down read as finished with a minute still owed, and "0 of 8"
                        // in the warm-up read as nothing started while a part was in progress.
                        else when (run.phase) {
                            SessionRun.Phase.Warmup -> "Warm-up"
                            SessionRun.Phase.Cooldown -> "Cool-down"
                            SessionRun.Phase.Work -> "${run.doneSets} of ${run.totalSets} sets done"
                        },
                        style = Type.caption,
                        color = Ink.dim
                    )
                }
                Row(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(Radius.chip))
                        .border(1.dp, Ink.line, RoundedCornerShape(Radius.chip))
                        .pressable { showQuitConfirm = true }
                        .padding(horizontal = Space.m),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("End", style = Type.label, color = Ink.dim)
                }
            }
            Spacer(Modifier.height(Space.m))
            Bar(run.progress, Ink.accent)
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.xl)
        ) {
            if (block == null) {
                Spacer(Modifier.height(Space.l))
                val done = run.log(profile.weightKg)
                Card {
                    Text("Session done", style = Type.headline, color = Ink.text)
                    Spacer(Modifier.height(Space.s))
                    Text(
                        if (hasWeight) {
                            "${done.sets} sets · ${done.workSeconds / 60} work min · ${done.kcal.roundToInt()} kcal"
                        } else {
                            // No weight means no energy figure: the same rule the store states.
                            "${done.sets} sets · ${done.workSeconds / 60} work min"
                        },
                        style = Type.body,
                        color = Ink.dim
                    )
                    if (done.blocks.any { it.skipped }) {
                        Spacer(Modifier.height(Space.xs))
                        Text("Skipped exercises are logged as skipped.", style = Type.caption, color = Ink.muted)
                    }
                }
            } else {
                Spacer(Modifier.height(Space.l))
                Text(block.block.exercise.name, style = Type.title, color = Ink.text)
                if (block.block.role.isNotBlank()) {
                    Text(block.block.role, style = Type.caption, color = Ink.muted)
                }

                Spacer(Modifier.height(Space.m))
                MovementFrames(block.block.exercise, height = 200)

                Spacer(Modifier.height(Space.l))
                SetCard(
                    setIndex = run.setIndex,
                    sets = block.block.sets,
                    // The warm-up and the cool-down are parts of the same block, so the card
                    // names the part he is in and counts the seconds that part lasts. Before
                    // this the runner walked the rounds only, and the two minutes the card
                    // promised at each end never appeared in the session at all.
                    phase = run.phase,
                    phaseSeconds = run.phaseSeconds,
                    reps = when {
                        block.block.timed -> run.phaseSeconds.toString()
                        else -> block.block.reps.toString()
                    },
                    unit = when {
                        block.block.timed -> "seconds"
                        block.block.exercise.unilateral -> "reps per side"
                        else -> "reps"
                    },
                    restSeconds = block.block.restSeconds,
                    // The MET line answers "how sure is the energy number", which is a question
                    // about an exercise being measured. Nothing is being measured in a warm-up.
                    energy = if (run.phase == SessionRun.Phase.Work) energyLine(block.block.exercise) else ""
                )

                if (rest.running) {
                    Spacer(Modifier.height(Space.m))
                    Card(emphasis = CardEmphasis.Quiet) {
                        Text("REST", style = Type.section, color = Ink.accent)
                        Text(rest.label, style = Type.number, color = Ink.text)
                        rest.notice?.let { notice ->
                            Spacer(Modifier.height(Space.xs))
                            Text(notice, style = Type.caption, color = Ink.warn)
                        }
                    }
                }

                if (showSwap) {
                    Spacer(Modifier.height(Space.l))
                    SectionLabel("Swap for")
                    Spacer(Modifier.height(Space.s))
                    val options = alternatives(block.block.exercise)
                    if (options.isEmpty()) {
                        Text(
                            "Nothing else in the library trains the same muscles with your kit.",
                            style = Type.body,
                            color = Ink.muted
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                            options.forEach { option ->
                                Card(onClick = {
                                    run.swap(option)
                                    showSwap = false
                                    version += 1
                                }) {
                                    Text(option.name, style = Type.bodyStrong, color = Ink.text)
                                    Text(
                                        option.primary.joinToString(", ") { it.label } +
                                            " · " + option.equipment.joinToString(", "),
                                        style = Type.micro,
                                        color = Ink.muted
                                    )
                                }
                            }
                        }
                    }
                }

                if (showQuitConfirm) {
                    Spacer(Modifier.height(Space.l))
                    Card {
                        Text("End this session?", style = Type.bodyStrong, color = Ink.text)
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            "The sets you finished are logged; the rest is not.",
                            style = Type.label,
                            color = Ink.muted
                        )
                        Spacer(Modifier.height(Space.m))
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                            Box(Modifier.weight(1f)) {
                                SecondaryButton("Keep going") { showQuitConfirm = false }
                            }
                            Box(Modifier.weight(1f)) {
                                PrimaryButton("End and log", onClick = onFinish)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(Space.l))
        }

        // Fixed, so the control is always where the thumb already is, and separated from the
        // content above it so a scrolled card does not appear to continue into the buttons.
        Hairline()
        Column(Modifier.padding(horizontal = Space.xl, vertical = Space.m)) {
            if (block == null) {
                PrimaryButton("Finish and log it", onClick = onFinish)
            } else {
                if (rest.running) {
                    PrimaryButton("Skip rest") {
                        rest.skip()
                        version += 1
                    }
                } else {
                    // The button finishes the part he is in, so it is named for that part: a
                    // "Set done" in the warm-up asks him to agree to a set he has not started.
                    PrimaryButton(
                        when (run.phase) {
                            SessionRun.Phase.Warmup -> "Warm-up done"
                            SessionRun.Phase.Cooldown -> "Cool-down done"
                            SessionRun.Phase.Work -> "Set done"
                        }
                    ) {
                        run.completeSet()
                        val pause = run.restAfterSet()
                        if (pause > 0 && !run.finished) {
                            rest.start(pause, "Next: ${run.current?.block?.exercise?.name ?: "finish"}")
                        }
                        version += 1
                    }
                }
                Spacer(Modifier.height(Space.s))
                // One height for both: at 360dp "Skip exercise" takes two lines, and a row whose
                // buttons size themselves leaves the pair ragged at the bottom of the screen.
                Row(
                    modifier = Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(Space.s)
                ) {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        SecondaryButton("Skip exercise") {
                            run.skipExercise()
                            rest.skip()
                            version += 1
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        SecondaryButton(if (showSwap) "Hide swaps" else "Swap") { showSwap = !showSwap }
                    }
                }
            }
        }
    }
}

/**
 * The set card. The prescription is the biggest thing in it because it is the only number he
 * has to read while moving; the set count is a label above it and the rest length is context.
 */
@Composable
private fun SetCard(
    setIndex: Int,
    sets: Int,
    phase: SessionRun.Phase,
    phaseSeconds: Int,
    reps: String,
    unit: String,
    restSeconds: Int,
    energy: String
) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when (phase) {
                        SessionRun.Phase.Warmup -> "WARM-UP"
                        SessionRun.Phase.Cooldown -> "COOL-DOWN"
                        SessionRun.Phase.Work -> "SET $setIndex OF $sets"
                    },
                    style = Type.section,
                    color = Ink.muted
                )
                Spacer(Modifier.height(Space.xs))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(reps, style = Type.number, color = Ink.accent)
                    Spacer(Modifier.width(Space.s))
                    Text(
                        unit,
                        style = Type.body,
                        color = Ink.dim,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
            }
            if (phase == SessionRun.Phase.Work) {
                Text("${restSeconds}s rest", style = Type.caption, color = Ink.muted)
            }
        }
        Spacer(Modifier.height(Space.s))
        if (energy.isNotBlank()) Text(energy, style = Type.micro, color = Ink.muted)
    }
}

/** The one number the app is allowed to show, and where it came from. */
private fun energyLine(exercise: Exercise): String = when {
    exercise.energyEstimated ->
        "kcal is an estimate: this exercise has no measured MET in the library."
    else ->
        "MET ${exercise.met} from the exercise index · ${exercise.category.label}"
}
