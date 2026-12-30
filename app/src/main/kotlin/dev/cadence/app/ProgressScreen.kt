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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cadence.core.ActiveProgram
import dev.cadence.core.Balance
import dev.cadence.core.BalanceStatus
import dev.cadence.core.LoggedSession
import dev.cadence.core.Muscle
import dev.cadence.core.Program
import dev.cadence.core.Progress
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Is he training, is he following the plan, and is the week balanced. Three
 * questions, three answers, and no chart that needs explaining.
 */
@Composable
fun ProgressScreen(
    sessions: List<LoggedSession>,
    today: LocalDate,
    active: ActiveProgram?,
    program: Program?,
    mornings: Int,
    /**
     * False until he sets a weight, which is when an energy figure stops being a guess. No
     * default: a default of true re-enables the number for any call site that forgets, which is
     * the failure this parameter exists to prevent.
     */
    hasWeight: Boolean,
    onBack: () -> Unit
) {
    val weekly = Balance.weekly(sessions, today)
    val inWeek = sessions.count {
        !it.day.isBefore(Balance.weekStart(today)) && it.day.isBefore(Balance.weekStart(today).plusDays(7))
    }
    val adherence = if (active != null && program != null) {
        Progress.adherence(active, program, sessions, today)
    } else null
    val trained = Progress.trainedDays(sessions, today, weeks = 8)
    // Only strength work he actually did counts as training a muscle. A conditioning block credits
    // no volume - a run names quadriceps as its primary muscle, and counting it read a cardio day
    // as a leg day - and a block with no sets done is not training either. Built from every block's
    // primary, the list named a muscle, gave it zero sets, and called it short of a band the bands
    // had just decided not to fill.
    val trainedMuscles = sessions
        .flatMap { it.blocks }
        .filter { !it.cardio && it.creditedSets > 0 }
        .flatMap { block -> block.primary }
        .toSet()
    val muscles = Muscle.entries
        .filter { it in trainedMuscles || (weekly[it] ?: 0.0) > 0 }
        .sortedWith(
            compareBy<Muscle> { Balance.status(it, weekly[it] ?: 0.0).ordinal }
                .thenByDescending { Balance.targets.getValue(it).first - (weekly[it] ?: 0.0) }
        )

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Progress", action = "Today", onAction = onBack)

        // Two counts of the same thing, side by side, because they are comparable. Minutes
        // are a different unit and used to sit in the same row as a third period under the
        // label "minutes", which made 14 read as a time period rather than as a total.
        Row(horizontalArrangement = Arrangement.spacedBy(Space.xxl)) {
            Figure("$inWeek", "sessions this week")
            Figure("${sessions.size}", "sessions all time")
        }
        Spacer(Modifier.height(Space.s))
        Text(
            when (val mins = Progress.totalMinutes(sessions)) {
                0 -> "No minutes trained yet"
                1 -> "1 minute trained in total"
                else -> "$mins minutes trained in total"
            },
            color = Ink.muted,
            style = Type.caption
        )

        Spacer(Modifier.height(12.dp))
        Card {
            Text(
                text = dev.cadence.core.DayPlanner.morningsInWords(mornings),
                color = Ink.text,
                style = Type.body
            )
            if (adherence != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "${adherence.done} of ${adherence.planned} planned sessions done in ${program?.name ?: "the program"}",
                    color = Ink.muted,
                    style = Type.caption
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel("Sessions per week, last eight weeks")
        Spacer(Modifier.height(8.dp))
        val weeks = (7 downTo 0).map { back ->
            val week = Balance.weekStart(today).minusWeeks(back.toLong())
            Progress.sessionsInWeek(sessions, week) to week
        }
        val most = (weeks.maxOfOrNull { it.first } ?: 0).coerceAtLeast(1)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            weeks.forEach { (count, week) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(
                        if (count == 0) "" else "$count",
                        color = if (week == Balance.weekStart(today)) Ink.accent else Ink.muted,
                        style = Type.micro
                    )
                    Spacer(Modifier.height(2.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height((6 + 40 * (count.toFloat() / most)).dp)
                            .background(
                                if (week == Balance.weekStart(today)) Ink.accent else Ink.surfaceHigh,
                                androidx.compose.foundation.shape.RoundedCornerShape(4.dp)
                            )
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        week.format(DateTimeFormatter.ofPattern("d/M")),
                        color = Ink.muted,
                        fontSize = 8.sp
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            when (trained.size) {
                0 -> "No days trained in the last eight weeks"
                1 -> "1 day trained in the last eight weeks"
                else -> "${trained.size} days trained in the last eight weeks"
            },
            color = Ink.muted,
            style = Type.micro
        )

        Spacer(Modifier.height(18.dp))
        SectionLabel("This week, sets per muscle")
        Spacer(Modifier.height(8.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(muscles) { muscle -> BalanceRow(muscle, weekly[muscle] ?: 0.0) }
            item {
                Spacer(Modifier.height(6.dp))
                Text(
                    "A set counts fully for the muscle that drives it and half for the one that helps. " +
                        "The bands are ordinary volume guidance, not data from the exercise library.",
                    color = Ink.muted,
                    style = Type.micro
                )
            }
            if (sessions.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    SectionLabel("Recent sessions")
                    Spacer(Modifier.height(8.dp))
                    sessions.sortedByDescending { it.date }.take(8).forEach { session ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                session.day.format(DateTimeFormatter.ofPattern("EEE d MMM")),
                                color = Ink.text,
                                style = Type.label,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                if (hasWeight) {
                                    "${session.sets} sets · ${session.kcal.roundToInt()} kcal"
                                } else {
                                    // Store says the app never shows energy from a weight he never
                                    // gave. Until there is a weight there is no honest number here,
                                    // so the row shows what was actually done instead.
                                    "${session.sets} sets · ${session.workSeconds / 60} work min"
                                },
                                color = Ink.muted,
                                style = Type.caption
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A figure with its label above it, so a row of three never reads as a list. */
@Composable
private fun Figure(value: String, label: String) {
    Column {
        Text(label.uppercase(), color = Ink.muted, fontSize = 9.sp, letterSpacing = 1.sp)
        Text(value, color = Ink.text, style = Type.headline)
    }
}

@Composable
private fun BalanceRow(muscle: Muscle, sets: Double) {
    val band = Balance.targets.getValue(muscle)
    val status = Balance.status(muscle, sets)
    val fraction = (sets.toFloat() / band.last).coerceIn(0f, 1f)
    val color = when (status) {
        BalanceStatus.Short -> Ink.warn
        BalanceStatus.OnTrack -> Ink.accent
        BalanceStatus.High -> Ink.muted
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(muscle.label, color = Ink.text, style = Type.body, modifier = Modifier.weight(1f))
            Text(
                // "2 / 16-30" was a fraction with no units and no verb. The bar beside it is
                // already showing the same fact, so the words only have to say the band.
                // The bar carries a colour and nothing said what it meant, so a reader saw
                // orange and green and guessed. The state is named where the colour is.
                bandInWords(sets.roundToInt(), band.first, band.last) + " · " + statusInWords(status),
                color = if (status == BalanceStatus.Short) Ink.warn else Ink.muted,
                style = Type.caption
            )
        }
        Spacer(Modifier.height(6.dp))
        Bar(fraction, color)
    }
}

/**
 * Sets against the weekly band, in words. A pair of numbers with no unit reads as a score;
 * this says what it is, and the bar next to it does the comparing.
 */
private fun bandInWords(sets: Int, low: Int, high: Int): String =
    if (sets == 1) "1 set, band $low–$high" else "$sets sets, band $low–$high"

/** What the bar's colour means, in words, because a colour with no key is a guess. */
private fun statusInWords(status: BalanceStatus): String = when (status) {
    BalanceStatus.Short -> "short of the band"
    BalanceStatus.OnTrack -> "in the band"
    BalanceStatus.High -> "over the band"
}
