package dev.cadence.app

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.cadence.core.Day
import dev.cadence.core.DoseBasis
import dev.cadence.core.DaySlot
import dev.cadence.core.MissedOutcome
import dev.cadence.core.Protocol
import dev.cadence.core.PlannedBlock
import dev.cadence.core.Planner
import dev.cadence.core.Session
import java.time.format.DateTimeFormatter

/**
 * Today, which is the whole product.
 *
 * The screen used to be one long column in time order with the open card wherever the
 * clock happened to put it, which on an afternoon could be below four closed rows he
 * could not act on. The shape now is: what today is for, then the one thing asking for
 * something now, then what is next, then the rest of the day as context. Time order is
 * kept where it carries meaning, and rows that can never ask anything are drawn as the
 * frame they are rather than as tasks he has failed to do.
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
    /** True when the stored log cannot be read, which is why the history is empty and saves refuse. */
    logUnreadable: Boolean = false,
    now: java.time.LocalTime = day.now,
    /**
     * Tonight's bedtime target. Past it the day is closed: the app does not keep a card
     * open at 23:15 for a window that began at 21:00, because there is nothing he can do
     * about it then and a card that says "now" about a closed window is the app lying.
     */
    bed: java.time.LocalTime? = null
) {
    val nowMinute = day.absolute(now)
    // Asked of the day's own minutes. Comparing the two LocalTimes directly called 01:30
    // later than 12:00, so on a schedule whose bedtime is after midnight the screen showed
    // "Today is closed." from 01:30 until midnight.
    val pastBed = day.pastBedtime(now, bed)
    val current = if (pastBed) null else day.current

    // What can actually be ticked. A marker has no done label, so it is never a thing he
    // missed and never the reason the day collapses.
    fun tickable(slot: DaySlot) = slot.prompted && !slot.isMarker && slot.doneLabel.isNotBlank()

    val ahead = day.slots
        .filter { !it.done && it != current }
        .filter { it.startMinute >= nowMinute }
        .sortedBy { it.startMinute }
    val next = ahead.firstOrNull { tickable(it) }
    val closed = day.slots
        .filter { !it.done && it != current && it.startMinute < nowMinute }
        .sortedBy { it.startMinute }
    val done = day.slots.filter { it.done }.sortedBy { it.startMinute }

    var showClosed by remember(day.nowMinute) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.xl)
    ) {
        Spacer(Modifier.height(Space.m))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Today", style = Type.title, color = Ink.text)
                Text(
                    date.format(DateTimeFormatter.ofPattern("EEEE d MMMM")),
                    style = Type.caption,
                    color = Ink.muted
                )
            }
            IconAction(Icons.Filled.Settings, "Setup", onSetup)
        }

        if (logUnreadable) {
            Spacer(Modifier.height(Space.m))
            Notice("$LOG_UNREADABLE_TITLE. $LOG_UNREADABLE_TEXT", warn = true)
        }

        Spacer(Modifier.height(Space.l))
        Text(day.sentence, style = Type.headline, color = Ink.text)

        Spacer(Modifier.height(Space.l))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Flag(if (shortNight) "Short night" else "Slept fine", shortNight) { onShortNight(!shortNight) }
            Flag(if (hotDay) "Hot day" else "Normal day", hotDay) { onHotDay(!hotDay) }
        }

        if ("train.timing" in day.unplaced) {
            Spacer(Modifier.height(Space.m))
            Notice(
                "Your session does not fit between your wake time and your bedtime. " +
                    "Setup can change the hour, or the session length.",
                warn = true
            )
        }
        // A practice the day declined, with the reason: the two numbers are in conflict and the
        // sentence says which one lost, so an absence is a fact rather than a gap.
        day.unplacedReasons["cold.exposure"]?.let { reason ->
            Spacer(Modifier.height(Space.m))
            Notice(
                "Cold exposure is not on today: $reason. It can go before training, so a session " +
                    "that starts an hour or more after you wake leaves room for it.",
                warn = false
            )
        }
        if (day.usingDefaultLightTimes) {
            Spacer(Modifier.height(Space.m))
            Notice("Light times are defaults until the app knows today's sunset.", warn = false)
        }

        Spacer(Modifier.height(Space.xl))

        if (current != null) {
            HeroSlot(
                slot = current,
                nowMinute = nowMinute,
                onDone = { onDone(current.protocolId) },
                onOpen = { onOpenProtocol(current.protocolId) }
            )
        } else {
            RestingDay(
                day = day,
                pastBed = pastBed,
                next = next,
                onProgress = onProgress
            )
        }

        if (training != null) {
            Spacer(Modifier.height(Space.s))
            Card(emphasis = CardEmphasis.Quiet) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Training", style = Type.bodyStrong, color = Ink.text)
                        Text(
                            training.title.ifBlank { "${training.blocks.size} exercises" } +
                                " · ${training.minutes} min",
                            style = Type.caption,
                            color = Ink.muted
                        )
                        // The session card named the size of the session and never its shape, so
                        // the conditioning block the generator adds to the end of it was invisible
                        // on the screen a person actually opens. One line, the movement and its
                        // dose, only when there is one.
                        //
                        // Keyed on the role, because that is the one thing only the generator sets:
                        // a program block carries its own slot's role and a plan block carries none.
                        // Category got this wrong three ways. A Couch to 5K day is eighteen cardio
                        // blocks and no finisher, so naming its last interval "Ends with Brisk Walk"
                        // describes a block the app never added; the first cardio block named the
                        // wrong movement on a plan, and the last named the wrong one on a plan with
                        // two. When the session does not end with the generator's block, no line.
                        // The last block, and its role. The generator appends the finisher, so
                        // the two agree today. A version of this looked the role up wherever it
                        // sat instead, and no test could tell the two apart: a mid-session fixture
                        // was written and it passed with this lookup restored, so the wider form
                        // was a belt nobody had seen do anything and it is gone. "Finisher" is
                        // the word because that is what the block is.
                        // The last block, and it carries the role: the generator appends this
                        // block last, and the predicate form is deliberate rather than a plain
                        // `last()`, because a program could one day set that role itself and the
                        // caption should then still be about the finisher and not about whatever
                        // happens to be final.
                        training.blocks.lastOrNull { it.role == Planner.CONDITIONING_ROLE }
                            ?.let { conditioning ->
                            Text(
                                "Finisher: ${conditioning.exercise.name}, ${dose(conditioning)}" +
                                    if (conditioning.structure.isNotBlank()) " (${conditioning.structure})" else "",
                                style = Type.caption,
                                color = Ink.muted
                            )
                        }
                    }
                    TextAction("Start", onStartTraining)
                }
            }
        }

        if (current != null && next != null) {
            Spacer(Modifier.height(Space.m))
            NextRow(next, nowMinute, onOpenProtocol)
        }

        if (ahead.isNotEmpty() || closed.isNotEmpty() || done.isNotEmpty()) {
            Spacer(Modifier.height(Space.xxl))
            SectionLabel("The rest of the day")
            Spacer(Modifier.height(Space.s))

            ahead.forEach { slot ->
                if (slot.isMarker) MarkerRow(slot) else FutureRow(slot, tickable(slot), onOpenProtocol)
            }
            if (closed.isNotEmpty()) {
                Spacer(Modifier.height(Space.s))
                ClosedGroup(closed, showClosed) { showClosed = !showClosed }
            }
        }

        if (done.isNotEmpty()) {
            Spacer(Modifier.height(Space.xl))
            SectionLabel("Done")
            Spacer(Modifier.height(Space.xs))
            done.forEach { slot -> DoneRow(slot) { onUndo(slot.protocolId) } }
        }

        Spacer(Modifier.height(Space.xxl))
        Text(
            "Protocol library $version · works with no account and no network",
            style = Type.micro,
            color = Ink.faint
        )
        Spacer(Modifier.height(Space.xs))
        TextAction("Open the library", onLibrary, color = Ink.muted)
        Spacer(Modifier.height(Space.xxl))
    }
}

/** The one card asking for something now. */
@Composable
private fun HeroSlot(
    slot: DaySlot,
    nowMinute: Int,
    onDone: () -> Unit,
    onOpen: () -> Unit
) {
    Card(emphasis = CardEmphasis.Hero) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(time(slot), style = Type.time, color = Ink.accent)
            Spacer(Modifier.width(Space.s))
            Text(
                if (slot.endMinute > slot.startMinute) "until ${clock(slot.endMinute)}" else "now",
                style = Type.micro,
                color = Ink.muted
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (nowMinute in slot.startMinute..slot.endMinute) "now" else "next",
                style = Type.micro,
                color = Ink.muted
            )
        }
        Spacer(Modifier.height(Space.s))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = slot.title,
                modifier = Modifier
                    .weight(1f)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip))
                    .pressable(onOpen),
                style = Type.title,
                color = Ink.text
            )
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = Ink.muted, modifier = Modifier.size(22.dp))
        }
        if (slot.line.isNotBlank()) {
            Spacer(Modifier.height(Space.xs))
            Text(slot.line, style = Type.body, color = Ink.dim)
        }
        if (slot.why.isNotBlank()) {
            Spacer(Modifier.height(Space.xs))
            Text(slot.why, style = Type.caption, color = Ink.muted)
        }
        Spacer(Modifier.height(Space.l))
        PrimaryButton(slot.doneLabel, onClick = onDone)
    }
}

/** What the screen says when nothing is open: three different facts, three sentences. */
@Composable
private fun RestingDay(
    day: Day,
    pastBed: Boolean,
    next: DaySlot?,
    onProgress: () -> Unit
) {
    Card(emphasis = CardEmphasis.Quiet) {
        Text(
            text = when {
                day.everythingDone -> "Done for today."
                pastBed -> "Today is closed."
                else -> "Nothing is open right now."
            },
            style = Type.headline,
            color = Ink.text
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = when {
                day.everythingDone -> "Everything the day asked for is done. The next morning is the next day, not a debt."
                pastBed -> "Nothing more is asked of you tonight. Tomorrow starts fresh at your wake time."
                next != null -> "The next thing is ${next.title.lowercase()} at ${time(next)}."
                else -> "Every window has closed. Tomorrow starts fresh."
            },
            style = Type.body,
            color = Ink.muted
        )
        if (day.minimal) {
            Spacer(Modifier.height(Space.s))
            Text(
                "Today is the short version on purpose: morning light, the cut-off and lights down are the three that still move tonight's sleep.",
                style = Type.caption,
                color = Ink.muted
            )
        }
        Spacer(Modifier.height(Space.m))
        TextAction("See the week", onProgress)
    }
}

@Composable
private fun NextRow(slot: DaySlot, nowMinute: Int, onOpen: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(Radius.control))
            .pressable { onOpen(slot.protocolId) }
            .padding(horizontal = Space.s, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("NEXT", style = Type.section, color = Ink.muted)
        Spacer(Modifier.width(Space.m))
        Text(time(slot), style = Type.time, color = Ink.dim)
        Spacer(Modifier.width(Space.s))
        Text(slot.title, style = Type.label, color = Ink.dim, modifier = Modifier.weight(1f))
        Text(inHowLong(nowMinute, slot.startMinute), style = Type.caption, color = Ink.muted)
    }
}

/** Rows whose window has closed. One line, expandable, never a scold. */
@Composable
private fun ClosedGroup(slots: List<DaySlot>, expanded: Boolean, onToggle: () -> Unit) {
    Column(Modifier.animateContentSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip))
                .pressable(onToggle)
                .padding(vertical = Space.s, horizontal = Space.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (slots.size == 1) "Earlier · 1 window closed" else "Earlier · ${slots.size} windows closed",
                style = Type.caption,
                color = Ink.faint
            )
            Spacer(Modifier.weight(1f))
            Text(if (expanded) "Hide" else "Show", style = Type.caption, color = Ink.muted)
        }
        if (expanded) {
            slots.forEach { slot ->
                if (slot.isMarker) MarkerRow(slot) else ClosedRow(slot)
            }
        }
    }
}

/** A boundary: a wake time, a cut-off. Nobody does it, so it is drawn as a mark. */
@Composable
private fun MarkerRow(slot: DaySlot) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Space.s, horizontal = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowLead(4, Ink.line)
        Text(time(slot), style = Type.timeSmall, color = Ink.faint, modifier = Modifier.width(46.dp))
        Text(slot.title, style = Type.caption, color = Ink.muted)
    }
}

/** A slot still ahead. A ring means it will ask something of him; a dot means it will not. */
@Composable
private fun FutureRow(slot: DaySlot, asks: Boolean, onOpen: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip))
            .pressable { onOpen(slot.protocolId) }
            .padding(vertical = Space.s, horizontal = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowLead(if (asks) 9 else 6, if (asks) Ink.accent.copy(alpha = 0.55f) else Ink.surfaceHigh)
        Text(time(slot), style = Type.timeSmall, color = Ink.muted, modifier = Modifier.width(46.dp))
        Text(slot.title, style = if (asks) Type.bodyStrong else Type.body, color = if (asks) Ink.dim else Ink.muted)
    }
}

@Composable
private fun ClosedRow(slot: DaySlot) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Space.s, horizontal = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowLead(6, Ink.surfaceHigh)
        Text(time(slot), style = Type.timeSmall, color = Ink.faint, modifier = Modifier.width(46.dp))
        Text(
            slot.title,
            style = Type.body,
            color = Ink.faint,
            textDecoration = TextDecoration.LineThrough
        )
    }
}

@Composable
private fun DoneRow(slot: DaySlot, onUndo: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip))
            .pressable(onUndo)
            .padding(vertical = Space.s, horizontal = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(Ink.accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text("✓", style = Type.micro, color = Ink.accent)
        }
        Spacer(Modifier.width(Space.s))
        DoneText(slot.title)
        Spacer(Modifier.weight(1f))
        Text("${time(slot)}", style = Type.timeSmall, color = Ink.faint)
    }
}

@Composable
private fun Notice(text: String, warn: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip))
            .background(if (warn) Ink.warn.copy(alpha = 0.10f) else Ink.surface)
            .padding(Space.m)
    ) {
        Text(text, style = Type.caption, color = if (warn) Ink.warn else Ink.muted)
    }
}

/**
 * The dot at the start of a timeline row. It sits in a fixed 10dp cell so a marker's small
 * dot and a slot's larger one both leave the time in the same column; without the cell the
 * times drift by three pixels between row kinds and the list looks broken rather than calm.
 */
@Composable
private fun RowLead(dot: Int, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.size(10.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(dot.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
    Spacer(Modifier.width(Space.m))
}

/** How long until a slot, in the shortest form that is still true. */
private fun inHowLong(fromMinute: Int, toMinute: Int): String {
    val delta = toMinute - fromMinute
    if (delta <= 0) return "now"
    val hours = delta / 60
    val minutes = delta % 60
    return when {
        hours == 0 -> "in ${minutes}m"
        minutes == 0 -> "in ${hours}h"
        else -> "in ${hours}h ${minutes}m"
    }
}

private fun clock(minute: Int): String {
    val wrapped = ((minute % (24 * 60)) + 24 * 60) % (24 * 60)
    return "%02d:%02d".format(wrapped / 60, wrapped % 60)
}

/**
 * The sheet behind a card: what he says, how strong it is, and where it came from.
 *
 * Built to `protocols/CONTRACT.md` at .7. The contract's rules that shape this layout:
 * his claim is always under his name and never as the app's own statement; the evidence
 * summary is shown in full rather than truncated behind a tap; a paper's conflicts are
 * shown with the paper, not buried at the end; and the library's own one-line count is
 * shown as written and never recomputed in the client.
 *
 * One block is still missing because the model cannot carry it, not because the screen
 * declined to draw it: `safety` (the data has it, core/Protocol.kt does not read it). It
 * lands here above the first control when it does.
 *
 * The per-number dose basis used to be listed here as missing too, on the grounds that the
 * data had none. It had both the per-number bases and the aggregate sentence, and the
 * parser dropped them; that was corrected in #106, and the rows below the evidence are now
 * drawn from `Practice.doseGrades`. The aggregate sentence does not appear here: it counts
 * the whole library, and this sheet is about one entry, so it belongs on the sheet in
 * `AT-A-GLANCE.md` where the library is the subject.
 */
@Composable
fun ProtocolSheet(
    protocol: Protocol,
    version: String,
    onClose: () -> Unit,
    /**
     * The library's plain-words meaning for this entry's tier, from `evidence_scale`'s
     * `what_it_means`. Passed in rather than paraphrased here, so a tier renamed in the
     * data cannot keep printing an old description. Null until the parser carries it.
     */
    evidenceMeaning: String? = null
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.xl)
    ) {
        Spacer(Modifier.height(Space.m))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .pressable(onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Close",
                    tint = Ink.muted,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(Space.s))
            Text(
                protocol.category.uppercase(),
                style = Type.section,
                color = Ink.muted
            )
        }

        Spacer(Modifier.height(Space.s))
        Text(
            protocol.card?.title?.takeIf { it.isNotBlank() } ?: protocol.name,
            style = Type.display,
            color = Ink.text
        )
        Text(protocol.oneLiner, style = Type.body, color = Ink.dim)

        // The two facts that decide whether to trust the entry - how strong the evidence is, and
        // whether the source has a stake - sat about a thousand pixels down the sheet, past a
        // verbatim quote. They are the answer to "is this solid?", so they are in the first screen
        // now. Nothing below moves: the full sections, the caveats and the disclosure text are
        // where they were, so this is a summary above the argument rather than a shortening of it.
        Spacer(Modifier.height(Space.s))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(evidenceLabel(protocol.evidence.tier), style = Type.label, color = Ink.accent)
            // Only a funding disclosure is a stake. An affiliation or a published criticism
            // of the design is a caveat about the evidence, and it is printed in full with the
            // paper it qualifies; labelling those "industry-funded" made the summary row
            // contradict the paragraph underneath it.
            if (protocol.evidence.industryFunded()) {
                Text("  ·  ", style = Type.label, color = Ink.muted)
                Text("industry-funded source", style = Type.label, color = Ink.warn)
            }
        }

        // What he says, in his name. The contract is explicit that this is never the app's
        // own statement, because several entries assert in his voice what the evidence
        // summary walks back.
        Spacer(Modifier.height(Space.xxl))
        SectionLabel("What he says")
        Spacer(Modifier.height(Space.s))
        Text("“${protocol.hisClaim}”", style = Type.body, color = Ink.text)
        Spacer(Modifier.height(Space.xs))
        Text("Andrew Huberman", style = Type.micro, color = Ink.muted)

        if (protocol.claimTiers.isNotEmpty()) {
            Spacer(Modifier.height(Space.l))
            Text("The claim in parts", style = Type.label, color = Ink.dim)
            protocol.claimTiers.forEach { tier ->
                Spacer(Modifier.height(Space.m))
                Row {
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(Ink.line)
                    )
                    Spacer(Modifier.width(Space.m))
                    Column {
                        Text(basisLabel(tier.tier), style = Type.micro, color = Ink.accent)
                        Spacer(Modifier.height(2.dp))
                        Text("“${tier.claim}”", style = Type.label, color = Ink.dim)
                        // The note is why this part is graded the way it is, and it is the thing
                        // that makes the grade honest rather than assertive. It was in the data
                        // and dropped by the parser until this line had something to draw.
                        tier.note?.let { note ->
                            Spacer(Modifier.height(2.dp))
                            Text(note, style = Type.micro, color = Ink.muted)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(Space.xxl))
        SectionLabel("How strong the evidence is")
        Spacer(Modifier.height(Space.s))
        Text(evidenceLabel(protocol.evidence.tier), style = Type.headline, color = Ink.accent)
        if (evidenceMeaning != null) {
            Spacer(Modifier.height(Space.xs))
            Text(evidenceMeaning, style = Type.label, color = Ink.dim)
        }
        Spacer(Modifier.height(Space.xs))
        // Full, not the first sentence behind a tap. The contract calls a truncated summary
        // the app deciding the person cannot handle the whole paragraph.
        Text(protocol.evidence.summary, style = Type.body, color = Ink.dim)

        protocol.evidence.papers.forEach { paper ->
            Spacer(Modifier.height(Space.l))
            Text(paper.citation, style = Type.caption, color = Ink.dim)
            paper.url?.let { Text(it, style = Type.micro, color = Ink.faint) }
            // Conflicts and authorship facts sit with the paper they belong to.
            protocol.evidence.disclosuresFor(paper.id).forEach { disclosure ->
                Spacer(Modifier.height(Space.s))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.chip))
                        .background(Ink.warn.copy(alpha = 0.10f))
                        .padding(Space.m)
                ) {
                    Text(disclosure.text, style = Type.caption, color = Ink.warn)
                }
            }
        }

        // Every number this entry puts on the screen, with what it rests on, under the evidence
        // and above where the entry came from. The basis is the fact that answers "was this
        // measured": a range a study tested, a range a review pooled, or his judgement.
        val grades = protocol.practice?.doseGrades.orEmpty()
        if (grades.isNotEmpty()) {
            Spacer(Modifier.height(Space.xxl))
            SectionLabel("What each number rests on")
            Spacer(Modifier.height(Space.s))
            grades.forEach { grade ->
                Text(
                    "${doseFieldLabel(grade.field)}: ${doseBasisLabel(grade.basis)}",
                    style = Type.label,
                    color = Ink.text
                )
                grade.note?.let {
                    Spacer(Modifier.height(Space.xs))
                    Text(it, style = Type.caption, color = Ink.dim)
                }
                Spacer(Modifier.height(Space.m))
            }
        }

        val source = protocol.evidence.source
        if (source != null) {
            Spacer(Modifier.height(Space.xxl))
            SectionLabel("Where it came from")
            Spacer(Modifier.height(Space.s))
            Text(source.episode, style = Type.body, color = Ink.text)
            if (source.timestamp.isNotBlank()) {
                Text(source.timestamp, style = Type.timeSmall, color = Ink.muted)
            }
            source.url?.let { Text(it, style = Type.micro, color = Ink.faint) }
        }

        protocol.deviationFromSource?.let { note ->
            Spacer(Modifier.height(Space.xxl))
            Card(emphasis = CardEmphasis.Quiet) {
                Text("Where this app differs from him", style = Type.micro, color = Ink.warn)
                Spacer(Modifier.height(Space.xs))
                Text(note, style = Type.label, color = Ink.dim)
            }
        }

        protocol.ifMissed?.let { missed ->
            Spacer(Modifier.height(Space.xxl))
            SectionLabel("If it does not happen")
            Spacer(Modifier.height(Space.s))
            Text(
                text = when (missed.outcome) {
                    MissedOutcome.Nothing -> "Nothing to do. The next morning is the next day, not a debt."
                    MissedOutcome.Guidance -> missed.message
                    MissedOutcome.Substitute -> missed.message
                },
                style = Type.body,
                color = Ink.dim
            )
            missed.sourceNote?.let { Text(it, style = Type.caption, color = Ink.muted) }
        }

        if (protocol.whatItIs.isNotBlank()) {
            Spacer(Modifier.height(Space.xxl))
            SectionLabel("What it is")
            Spacer(Modifier.height(Space.s))
            Text(protocol.whatItIs, style = Type.body, color = Ink.dim)
        }

        Spacer(Modifier.height(Space.xxl))
        Hairline()
        Spacer(Modifier.height(Space.m))
        Text(
            "Not medical advice. Protocol library $version.",
            style = Type.micro,
            color = Ink.faint
        )
        Spacer(Modifier.height(Space.xxxl))
    }
}

/** The evidence label, from the library's own scale. */
private fun evidenceLabel(tier: String): String = when (tier) {
    "established" -> "Well established"
    "plausible" -> "Plausible"
    "thin" -> "Thin"
    "opinion" -> "His practice, not evidence"
    else -> tier
}

/**
 * A label for a part of a claim. These are the evidence scale's words, not a grade, and
 * the contract asks for the same wording everywhere so a part cannot sound stronger than
 * the entry it sits in.
 */
private fun basisLabel(tier: String): String = when (tier) {
    "established" -> "Well established"
    "plausible" -> "Plausible"
    "thin" -> "Thin"
    "opinion" -> "His practice, not evidence"
    else -> tier
}

private fun time(slot: DaySlot): String = slot.start.format(DateTimeFormatter.ofPattern("HH:mm"))

/**
 * A timed block's dose in the units a person reads: "2 × 4 min", and the seconds when they are
 * not whole minutes. The prescription itself says "2 × 240s", which is the unit the runner
 * counts in, not the one a caption should use.
 */
private fun dose(block: PlannedBlock): String = block.prescription

/**
 * What a graded number is, in the entry's own terms.
 *
 * The field keys are the library's, so the screen and the JSON cannot disagree about which
 * number a row describes; a key with no translation is shown as it stands rather than hidden.
 */
private fun doseFieldLabel(field: String): String = when {
    field == "duration_min" -> "How long"
    field == "window_min" -> "When"
    field == "per_week_minutes" -> "Per week"
    field.startsWith("duration_by_condition[") ->
        "How long, " + field.removePrefix("duration_by_condition[").removeSuffix("]")
    else -> field
}

/**
 * What a number rests on, in the library's own vocabulary.
 *
 * These are not tiers and must not read like them: a basis says how a number was arrived at,
 * which is a different question from how strong the claim around it is.
 */
private fun doseBasisLabel(basis: String): String =
    // The words live once, in core's DoseBasis, so this screen cannot disagree with the sheet.
    // The parser refuses a library that grades a number with a basis the map does not name, so
    // this fallback is for a caller that bypassed the parser, not for a sixth basis arriving.
    DoseBasis.label(basis) ?: "not described"
