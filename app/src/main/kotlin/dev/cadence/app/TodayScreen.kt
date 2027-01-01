package dev.cadence.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cadence.core.ActiveProgram
import dev.cadence.core.LoggedSession
import dev.cadence.core.PlannedBlock
import dev.cadence.core.Program
import dev.cadence.core.Profile
import dev.cadence.core.Session
import dev.cadence.core.SessionSource
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Today, which is the whole promise of the app: it opens on the plan for the
 * day, with no taps, whichever of the three sources that plan came from.
 */
@Composable
fun TodayScreen(
    session: Session?,
    loggedToday: LoggedSession?,
    profile: Profile,
    activeProgram: Program?,
    active: ActiveProgram?,
    librarySize: Int,
    needsWeight: Boolean,
    saveRefused: Boolean = false,
    onSetWeight: (Double) -> Unit,
    onStart: () -> Unit,
    onSetup: () -> Unit,
    onPlans: () -> Unit,
    onLibrary: () -> Unit
) {
    var weight by remember { mutableStateOf(72.0) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "CADENCE",
                color = Ink.muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onPlans) { Text("Plans", color = Ink.accent) }
            TextButton(onClick = onLibrary) { Text("Library", color = Ink.muted) }
            TextButton(onClick = onSetup) { Text("Setup", color = Ink.muted) }
        }

        Text(
            text = session?.day?.format(DateTimeFormatter.ofPattern("EEEE d MMMM")) ?: "",
            color = Ink.muted,
            fontSize = 14.sp
        )

        if (saveRefused) {
            Spacer(Modifier.height(12.dp))
            Card {
                Text(
                    "Your last session was not saved",
                    color = Ink.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "The log on this device could not be read, and writing over it would have " +
                        "taken every session before this one with it. So nothing was written: the " +
                        "session you just finished is not in your history.",
                    color = Ink.muted,
                    fontSize = 12.sp
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        if (needsWeight) {
            Card {
                Text("Your weight", color = Ink.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "kcal is worked out from your body weight. Until you set it, the app does not show an energy number at all.",
                    color = Ink.muted,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepperButton("-2.5") { weight = (weight - 2.5).coerceAtLeast(35.0) }
                    Text(
                        text = "${weight.roundToInt()} kg",
                        color = Ink.text,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                    StepperButton("+2.5") { weight = (weight + 2.5).coerceAtMost(200.0) }
                }
                Spacer(Modifier.height(10.dp))
                PrimaryButton("Save weight") { onSetWeight(weight) }
            }
            Spacer(Modifier.height(12.dp))
        }

        when {
            session == null -> Card { Text("Loading the library…", color = Ink.muted, fontSize = 15.sp) }
            session.isEmpty -> Card {
                Text("Nothing to plan", color = Ink.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "No exercise in the library matches ${profile.equipment.joinToString(", ")} " +
                        "at ${profile.maxDifficulty.name.lowercase()} level. Add kit in Setup, or pick a plan.",
                    color = Ink.muted,
                    fontSize = 14.sp
                )
            }
            else -> SessionCard(session, activeProgram, active, showEnergy = !needsWeight)
        }

        if (loggedToday != null) {
            Spacer(Modifier.height(12.dp))
            Card {
                Text("Logged today", color = Ink.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${loggedToday.sets} sets · ${loggedToday.kcal.roundToInt()} kcal",
                    color = Ink.text,
                    fontSize = 15.sp
                )
                Text(
                    text = if (active != null) {
                        "The program moves on when you train it."
                    } else {
                        "Tomorrow is planned from what this week is still missing."
                    },
                    color = Ink.muted,
                    fontSize = 13.sp
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        PrimaryButton(
            text = when {
                loggedToday != null -> "Train again"
                else -> "Start session"
            },
            enabled = session != null && !session.isEmpty,
            onClick = onStart
        )

        Spacer(Modifier.height(14.dp))

        Text(
            text = "$librarySize exercises bundled · works with no account and no network",
            color = Ink.muted,
            fontSize = 11.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Exercises: Free Exercise DB (Unlicense) · METs: MoveKit, CC BY 4.0 · " +
                "Drawings: Everkinetic, CC BY-SA 4.0 · full notices in Setup",
            color = Ink.muted,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun SessionCard(session: Session, program: Program?, active: ActiveProgram?, showEnergy: Boolean) {
    Card {
        Text(
            text = when (session.source) {
                SessionSource.Program -> "PROGRAM"
                SessionSource.Custom -> "MY PLAN"
                SessionSource.Generated -> "TODAY"
            },
            color = Ink.muted,
            fontSize = 11.sp,
            letterSpacing = 1.5.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (session.title.isNotBlank()) session.title else "${session.blocks.size} exercises",
            color = Ink.text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        if (session.week > 0 && program != null) {
            Text(
                text = "Week ${session.week} of ${program.weekCount}",
                color = Ink.muted,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Stat("${session.minutes}", "minutes")
            if (showEnergy) {
                if (showEnergy) {
                Stat("${session.kcal.roundToInt()}", if (session.energyEstimated) "kcal est." else "kcal")
            } else {
                Stat("—", "kcal")
            }
            } else {
                Stat("—", "kcal")
            }
            Stat("${session.sets}", "sets")
        }

        Spacer(Modifier.height(14.dp))
        ChipRow(session.muscles.take(4).map { it.label })

        Spacer(Modifier.height(16.dp))
        // The card carries the first six blocks, and always the last one as well. The generator
        // puts conditioning at the end of the session, so a finisher that fell behind "and N
        // more" was a part of the session nobody could see before starting it. Seven fits: six
        // rows and the last, with the elision line between them only when there is something
        // left out.
        val blocks = session.blocks
        val head = if (blocks.size <= 7) blocks else blocks.take(6)
        head.forEach { block -> BlockRow(block) }
        if (blocks.size > 7) {
            Text(
                text = "and ${blocks.size - 7} more",
                color = Ink.muted,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
            BlockRow(blocks.last())
        }
        if (session.energyEstimated && showEnergy) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Some of this session has no measured MET, so its kcal is an estimate.",
                color = Ink.muted,
                fontSize = 11.sp
            )
        }
        if (active != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Program days: " + active.weekdays.joinToString(", ") { shortWeekday(it) },
                color = Ink.muted,
                fontSize = 11.sp
            )
        }
    }
}

/** A fixed-width stepper: a full-width button here would push its pair off the row. */
@Composable
private fun StepperButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(64.dp)
            .height(44.dp)
            .background(Ink.surfaceHigh, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Ink.text, fontSize = 15.sp)
    }
}

private fun shortWeekday(index: Int): String =
    listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").getOrElse(index) { "?" }

/** One exercise in the session list: what it is, what it is for, and what to do. */
@Composable
private fun BlockRow(block: PlannedBlock) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(block.exercise.name, color = Ink.text, fontSize = 15.sp)
            // A conditioning block is one row: the role and the shape of the session it
            // prescribes, so the warm-up and the cool-down are part of this row rather than rows
            // of their own. A block he built himself has no role but can still have the same two
            // ends, so the shape is drawn on its own when there is no role to put in front of it:
            // the data has the ends and the runner walks them, and a row that hid them would be
            // the app promising something it does not show.
            val detail = when {
                block.role.isNotBlank() && block.structure.isNotBlank() -> "${block.role} · ${block.structure}"
                block.role.isNotBlank() -> block.role
                else -> block.structure
            }
            if (detail.isNotBlank()) {
                Text(text = detail, color = Ink.muted, fontSize = 11.sp)
            }
        }
        Text(block.prescription, color = Ink.muted, fontSize = 13.sp)
    }
}
