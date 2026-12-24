package dev.cadence.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cadence.core.Difficulty
import dev.cadence.core.Equipment
import dev.cadence.core.Profile
import kotlin.math.roundToInt

/** What the app knows about him: weight for the energy maths, and the kit he has. */
@Composable
fun SetupScreen(
    profile: Profile,
    equipmentOptions: List<String>,
    trainingHour: Int,
    lateTraining: Boolean,
    wake: java.time.LocalTime,
    bed: java.time.LocalTime,
    onSave: (Profile) -> Unit,
    onTrainingHour: (Int) -> Unit,
    onLateTraining: (Boolean) -> Unit,
    onWake: (java.time.LocalTime) -> Unit,
    onBed: (java.time.LocalTime) -> Unit,
    /** Today's sunset from the fix he allowed, or null when the app has none. */
    sunset: java.time.LocalTime?,
    hasSunset: Boolean,
    onUseLocation: () -> Unit,
    onForgetSunset: () -> Unit,
    onBack: () -> Unit
) {
    var weight by remember { mutableStateOf(profile.weightKg) }
    var minutes by remember { mutableStateOf(profile.minutes) }
    var difficulty by remember { mutableStateOf(profile.maxDifficulty) }
    var kit by remember { mutableStateOf(profile.equipment) }

    // One commit for both ways out. The arrow is the exit a thumb reaches without
    // scrolling past the credits block, so it must keep what he set rather than
    // silently drop it; Save below is the same action for anyone who scrolls.
    val commit: () -> Unit = {
        onSave(
            profile.copy(
                weightKg = weight,
                minutes = minutes,
                maxDifficulty = difficulty,
                equipment = kit + Equipment.Bodyweight
            )
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        ScreenHeader("Setup", onBack = { commit(); onBack() })

        Spacer(Modifier.height(16.dp))
        SectionLabel("Body weight")
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Stepper("−") { weight = (weight - 2.5).coerceAtLeast(35.0) }
            Text(
                text = "${weight.roundToInt()} kg",
                color = Ink.text,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(120.dp)
            )
            Stepper("+") { weight = (weight + 2.5).coerceAtMost(200.0) }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("Wake and bed")
        Spacer(Modifier.height(4.dp))
        Text("The day is built from these two, not from the clock.", color = Ink.muted, style = Type.micro)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Wake", color = Ink.text, style = Type.body, modifier = Modifier.width(70.dp))
            Stepper("-") { onWake(wake.minusMinutes(15)) }
            Text(
                text = wake.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")),
                color = Ink.text,
                style = Type.headline,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(90.dp)
            )
            Stepper("+") { onWake(wake.plusMinutes(15)) }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bed", color = Ink.text, style = Type.body, modifier = Modifier.width(70.dp))
            Stepper("-") { onBed(bed.minusMinutes(15)) }
            Text(
                text = bed.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")),
                color = Ink.text,
                style = Type.headline,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(90.dp)
            )
            Stepper("+") { onBed(bed.plusMinutes(15)) }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("Sunset")
        Spacer(Modifier.height(8.dp))
        Text(
            text = when {
                sunset != null -> "Today it sets at ${sunset.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))}, worked out on this phone from its last known location."
                hasSunset -> "No sunset for today yet, so the afternoon light follows your wake time instead."
                else -> "The afternoon light follows your wake time. Let the app read this phone's location and it will use the real sunset instead. Only the sunset time is kept, and nothing leaves the phone."
            },
            color = Ink.muted,
            style = Type.label,
            lineHeight = 18.sp
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Forgetting the sunset is the one destructive control here and it used to be
            // drawn in the accent colour, which made it the most prominent thing on a screen
            // about weight, sleep and training hours. It is quiet now, and it says what it does.
            if (hasSunset) Choice("Forget the sunset time", false) { onForgetSunset() }
            else Choice("Use this phone's location", false) { onUseLocation() }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("When you train")
        Spacer(Modifier.height(8.dp))
        // Eight fixed hours, so they wrap rather than scroll. A scrolling row is right for a
        // list of unknown length; here it hides two options behind a gesture and leaves the
        // last one visibly cut off at the edge, which reads as a layout that broke.
        WrappingChoices(
            labels = listOf(6, 7, 8, 12, 17, 18, 19, 20).map { "$it:00" },
            selected = { it == "$trainingHour:00" },
            onClick = { label -> label.substringBefore(":").toIntOrNull()?.let { onTrainingHour(it) } }
        )
        Spacer(Modifier.height(8.dp))
        Choice(
            if (lateTraining) "Late training costs me sleep" else "Late training is fine",
            lateTraining
        ) { onLateTraining(!lateTraining) }
        Text(
            "If it costs you sleep, a hard session is kept out of the three hours before bed.",
            color = Ink.muted,
            style = Type.micro
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("Session length")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(10, 15, 20, 30, 45, 60).forEach { option ->
                Choice("$option", option == minutes) { minutes = option }
            }
        }
        Text(
            "Minutes for a generated session. Programs set their own length.",
            color = Ink.muted,
            style = Type.micro,
            modifier = Modifier.padding(top = 6.dp)
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("Level")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Difficulty.entries.forEach { option ->
                Choice(option.name, option == difficulty) { difficulty = option }
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("What you have")
        Spacer(Modifier.height(4.dp))
        Text("Bodyweight is always available.", color = Ink.muted, style = Type.micro)
        Spacer(Modifier.height(8.dp))
        equipmentOptions.chunked(3).forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                row.forEach { item ->
                    Choice(item, item in kit) {
                        kit = if (item in kit) kit - item else kit + item
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("Data and credits")
        Spacer(Modifier.height(6.dp))
        Text(
            "Exercise records: Free Exercise DB, released under the Unlicense. " +
                "MET values and movement patterns: MoveKit, CC BY 4.0. " +
                "Start and end drawings: Everkinetic by Greg Priday, CC BY-SA 4.0, " +
                "recoloured and cropped by Cadence. Pictograms are Cadence's own. " +
                "No images from Free Exercise DB are shipped. Full notices are in the " +
                "repository at library/NOTICE.md.",
            color = Ink.muted,
            style = Type.micro
        )

        Spacer(Modifier.height(24.dp))
        PrimaryButton("Save") { commit() }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Stepper(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(56.dp)
            .height(44.dp)
            .background(Ink.surfaceHigh, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Ink.text, fontSize = 20.sp)
    }
}
