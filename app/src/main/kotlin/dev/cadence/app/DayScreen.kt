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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cadence.core.Day
import dev.cadence.core.DaySlot
import dev.cadence.core.MissedOutcome
import dev.cadence.core.Protocol
import dev.cadence.core.Session
import java.time.format.DateTimeFormatter

/**
 * Today, which is the whole product: one sentence naming what the day is for, then
 * the day itself in time order, with only the current slot open.
 *
 * Training is one slot inside it. There is no ring, no chart and no score, and the
 * only number the app keeps is a count of mornings, in the weekly view.
 */
@Composable
fun DayScreen(
    day: Day,
    date: java.time.LocalDate,
    training: Session?,
    version: String,
    shortNight: Boolean,
    hotDay: Boolean,
    onShortNight: (Boolean) -> Unit,
    onHotDay: (Boolean) -> Unit,
    onDone: (String) -> Unit,
    onUndo: (String) -> Unit,
    onOpenProtocol: (String) -> Unit,
    onStartTraining: () -> Unit,
    onPlans: () -> Unit,
    onProgress: () -> Unit,
    onLibrary: () -> Unit,
    onSetup: () -> Unit,
    /** Where the clock is now, so the open card can say "now" only when it is now. */
    now: java.time.LocalTime = java.time.LocalTime.NOON
) {
    val current = day.current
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
            TextButton(onClick = onProgress) { Text("Progress", color = Ink.accent) }
            TextButton(onClick = onPlans) { Text("Plans", color = Ink.muted) }
            TextButton(onClick = onSetup) { Text("Setup", color = Ink.muted) }
        }
        Text(
            text = date.format(DateTimeFormatter.ofPattern("EEEE d MMMM")),
            color = Ink.muted,
            fontSize = 14.sp
        )

        Spacer(Modifier.height(14.dp))
        Text(
            text = day.sentence,
            color = Ink.text,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 28.sp
        )

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(if (shortNight) "Short night" else "Slept fine", shortNight) { onShortNight(!shortNight) }
            Choice(if (hotDay) "Hot day" else "Normal day", hotDay) { onHotDay(!hotDay) }
        }

        // Only one thing is worth saying here: the session he set does not fit the day he
        // set. A marker that moved is the app's arithmetic, not his problem.
        if ("train.timing" in day.unplaced) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Your session does not fit between your wake time and your bedtime. " +
                    "Setup can change the hour, or the session length.",
                color = Ink.warn,
                fontSize = 13.sp
            )
        }

        if (day.usingDefaultLightTimes) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Light times are defaults until the app knows today's sunset. Setup can read your location.",
                color = Ink.muted,
                fontSize = 12.sp
            )
        }

        // Stated up front, where he will see it, not after thirteen closed rows. Two
        // different facts, so two different sentences: a day he finished, and a day whose
        // windows closed under him. Telling a man who did nothing that the day is done is
        // the app lying kindly.
        if (current == null && !day.minimal) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (day.everythingDone) {
                    "Done for today. Everything the day asked for is done."
                } else {
                    "The windows have closed for today. Nothing more is asked of you; tomorrow starts fresh."
                },
                color = Ink.muted,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(14.dp))

        day.slots.forEach { slot ->
            when {
                slot.done -> DoneLine(slot) { onUndo(slot.protocolId) }
                slot == current -> OpenSlot(slot, now, training, onDone, onStartTraining, onOpenProtocol)
                else -> ClosedSlot(slot)
            }
            Spacer(Modifier.height(8.dp))
        }

        if (day.minimal) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Today is the short version on purpose. These three still move tonight's sleep; nothing else is owed.",
                color = Ink.muted,
                fontSize = 12.sp
            )
        }

        Spacer(Modifier.height(18.dp))
        Text(
            text = "Library of protocols and exercises · data $version",
            color = Ink.muted,
            fontSize = 10.sp
        )
        TextButton(onClick = onLibrary) { Text("Open the library", color = Ink.muted, fontSize = 12.sp) }
    }
}

@Composable
private fun DoneLine(slot: DaySlot, onUndo: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onUndo)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(Ink.surfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Text("✓", color = Ink.muted, fontSize = 9.sp)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = slot.title,
            color = Ink.muted.copy(alpha = 0.55f),
            fontSize = 13.sp,
            textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough
        )
        Spacer(Modifier.weight(1f))
        Text("done · ${time(slot)}", color = Ink.muted.copy(alpha = 0.55f), fontSize = 11.sp)
    }
}

@Composable
private fun ClosedSlot(slot: DaySlot) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(time(slot), color = Ink.muted, fontSize = 12.sp, modifier = Modifier.width(64.dp))
        Text(slot.title, color = Ink.muted, fontSize = 14.sp)
    }
}

@Composable
private fun OpenSlot(
    slot: DaySlot,
    now: java.time.LocalTime,
    training: Session?,
    onDone: (String) -> Unit,
    onStartTraining: () -> Unit,
    onOpenProtocol: (String) -> Unit
) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(time(slot), color = Ink.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            // "now" only while the window is open; otherwise the card is what comes next.
            Text(
                text = if (!now.isBefore(slot.start) && !now.isAfter(slot.end)) "now" else "next",
                color = Ink.muted,
                fontSize = 11.sp
            )
        }
        Spacer(Modifier.height(6.dp))
        // The title opens what he actually says; the button is what you did.
        Text(
            text = slot.title,
            color = Ink.text,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable { onOpenProtocol(slot.protocolId) }
        )
        if (slot.line.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(slot.line, color = Ink.text, fontSize = 14.sp)
        }
        if (slot.why.isNotBlank()) {
            Text(slot.why, color = Ink.muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(14.dp))
        PrimaryButton(slot.doneLabel) { onDone(slot.protocolId) }
    }

    if (training != null) {
        Spacer(Modifier.height(8.dp))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Training", color = Ink.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = training.title.ifBlank { "${training.blocks.size} exercises" } +
                            " · ${training.minutes} min",
                        color = Ink.muted,
                        fontSize = 12.sp
                    )
                }
                TextButton(onClick = onStartTraining) { Text("Start", color = Ink.accent) }
            }
        }
    }
}

/** What he actually says, how strong the evidence is, and where it came from. */
@Composable
fun ProtocolSheet(protocol: Protocol, version: String, doseSummary: String = "", onClose: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        ScreenHeader(protocol.card?.title?.takeIf { it.isNotBlank() } ?: protocol.name, action = "Close", onAction = onClose)
        Text(protocol.oneLiner, color = Ink.muted, fontSize = 13.sp)

        if (protocol.safety.isNotEmpty()) {
            // Above the fold and never behind a control: the library carries 23 of these across
            // 13 protocols, and until now none of them reached the screen.
            Spacer(Modifier.height(14.dp))
            SectionLabel("Before you do this")
            Spacer(Modifier.height(6.dp))
            protocol.safety.forEach { line ->
                Text("· $line", color = Ink.text, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel("What he says")
        Spacer(Modifier.height(6.dp))
        Text("Huberman: “${protocol.hisClaim}”", color = Ink.text, fontSize = 14.sp)
        if (protocol.claimTiers.isNotEmpty()) {
            // Each part at its own strength. The line here used to say every part was
            // "more weakly" said than the whole, which is false for the part that carries
            // the entry's own tier: the direction is not a weaker claim than the entry.
            Spacer(Modifier.height(10.dp))
            Text("The claim in parts:", color = Ink.muted, fontSize = 12.sp)
            protocol.claimTiers.forEach { tier ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${plainTier(tier.tier)}: “${tier.claim}”",
                    color = Ink.muted,
                    fontSize = 13.sp
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel("How strong the evidence is")
        Spacer(Modifier.height(6.dp))
        Text(plainTier(protocol.evidence.tier), color = Ink.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        // One sentence, then the argument if he asks for it: a sheet nobody finishes
        // is clutter with good citations.
        Text(firstSentence(protocol.evidence.summary), color = Ink.text, fontSize = 13.sp)
        if (protocol.evidence.summary.length > firstSentence(protocol.evidence.summary).length) {
            var why by remember { mutableStateOf(false) }
            TextButton(onClick = { why = !why }) {
                Text(if (why) "Less" else "Why", color = Ink.muted, fontSize = 12.sp)
            }
            if (why) Text(protocol.evidence.summary, color = Ink.muted, fontSize = 12.sp)
        }

        protocol.evidence.papers.forEach { paper ->
            Spacer(Modifier.height(10.dp))
            Text("· ${paper.citation}", color = Ink.muted, fontSize = 12.sp)
            paper.url?.let { url -> Text(url, color = Ink.muted, fontSize = 10.sp) }
            protocol.evidence.disclosuresFor(paper.id).forEach { disclosure ->
                Spacer(Modifier.height(4.dp))
                Text(disclosure.text, color = Ink.warn, fontSize = 11.sp)
            }
        }

        val source = protocol.evidence.source
        if (source != null) {
            Spacer(Modifier.height(14.dp))
            SectionLabel("Where it came from")
            Spacer(Modifier.height(6.dp))
            Text(
                text = source.episode + if (source.timestamp.isNotBlank()) " · ${source.timestamp}" else "",
                color = Ink.text,
                fontSize = 13.sp
            )
            source.url?.let { Text(it, color = Ink.muted, fontSize = 10.sp) }
        }

        protocol.deviationFromSource?.let { note ->
            Spacer(Modifier.height(14.dp))
            Card {
                Text("Where this app differs from him", color = Ink.warn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(note, color = Ink.text, fontSize = 12.sp)
            }
        }

        protocol.ifMissed?.let { missed ->
            Spacer(Modifier.height(14.dp))
            SectionLabel("If it does not happen")
            Spacer(Modifier.height(6.dp))
            Text(
                text = when (missed.outcome) {
                    MissedOutcome.Nothing -> "Nothing to do. The next morning is the next day, not a debt."
                    MissedOutcome.Guidance -> missed.message
                    MissedOutcome.Substitute -> missed.message
                },
                color = Ink.text,
                fontSize = 13.sp
            )
            missed.sourceNote?.let { Text(it, color = Ink.muted, fontSize = 11.sp) }
        }

        protocol.practice?.let { practice ->
            val graded = practice.graded()
            if (graded.isNotEmpty()) {
                // The contract: a dose basis never appears without its label, and the label is
                // two lines in the app's voice, never a grade.
                Spacer(Modifier.height(14.dp))
                SectionLabel("Where the number comes from")
                Spacer(Modifier.height(6.dp))
                // One block per distinct basis: the same number twice is noise, and the
                // contract asks for where the number came from, not how many fields carry it.
                graded.distinctBy { it.basis to it.verified }.forEach { basis ->
                    Text(basis.label, color = Ink.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(basis.secondLine, color = Ink.muted, fontSize = 12.sp)
                    basis.effectSizeNote?.let { Text(it, color = Ink.muted, fontSize = 12.sp) }
                    Spacer(Modifier.height(6.dp))
                }
                if (!practice.windowIsDose) {
                    practice.windowNote?.let { Text(it, color = Ink.muted, fontSize = 12.sp) }
                }
            }
        }

        if (protocol.whatItIs.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            SectionLabel("What it is")
            Spacer(Modifier.height(6.dp))
            Text(protocol.whatItIs, color = Ink.text, fontSize = 13.sp)
        }

        if (doseSummary.isNotBlank()) {
            // Generated by the library's build.py and checked by its validator: shown as written.
            Spacer(Modifier.height(16.dp))
            Text(doseSummary, color = Ink.muted, fontSize = 12.sp)
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "Not medical advice. Protocol library $version.",
            color = Ink.muted,
            fontSize = 10.sp
        )
        Spacer(Modifier.height(24.dp))
    }
}

/** The first sentence of a paragraph, which is the part a person actually reads. */
private fun firstSentence(text: String): String {
    val end = text.indexOf(". ")
    return if (end <= 0) text else text.substring(0, end + 1)
}

private fun plainTier(tier: String): String = when (tier) {
    "established" -> "Well established"
    "plausible" -> "Plausible"
    "thin" -> "Thin"
    "opinion" -> "His opinion"
    else -> tier
}

private fun time(slot: DaySlot): String = slot.start.format(DateTimeFormatter.ofPattern("HH:mm"))
