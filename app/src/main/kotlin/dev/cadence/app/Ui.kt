package dev.cadence.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * The app's components. Every one of them takes its size, colour and shape from
 * Theme.kt, so a screen cannot invent a fourth card radius or a fifth grey.
 */

/** Press feedback: a card that gives a little under the finger, and a ripple. */
@Composable
fun Modifier.pressable(onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.984f else 1f,
        animationSpec = tween(durationMillis = Motion.quick, easing = Motion.ease),
        label = "press"
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            onClick = onClick
        )
}

/** A section marker with an optional action on the right. */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    // Only fills the width when it has something to push to the right. A label that always
    // claims the full width cannot be used inside a row, which is how "Add day" ended up
    // laid out past the edge of the screen.
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = Type.section, color = Ink.muted)
        if (action != null) {
            Spacer(Modifier.weight(1f))
            action()
        }
    }
}

/** A small label in a rounded box, used for muscles, equipment and categories. */
@Composable
fun Chip(text: String, highlight: Boolean = false, onClick: (() -> Unit)? = null) {
    val base = Modifier
        .clip(RoundedCornerShape(Radius.chip))
        .background(if (highlight) Ink.accent.copy(alpha = 0.16f) else Ink.surfaceHigh)
    Box(
        modifier = (if (onClick != null) base.pressable(onClick) else base)
            .padding(horizontal = Space.s, vertical = Space.xs)
    ) {
        Text(
            text = text,
            style = Type.caption,
            color = if (highlight) Ink.accent else Ink.dim
        )
    }
}

/** A number with a label under it. */
@Composable
fun Stat(value: String, label: String) {
    Column {
        Text(value, style = Type.headline, color = Ink.text)
        Text(label, style = Type.caption, color = Ink.muted)
    }
}

enum class CardEmphasis { Quiet, Normal, Hero }

/**
 * A rounded card. [CardEmphasis.Hero] is the one card on a screen that is asking for
 * something now: it carries an accent hairline so it reads as live before you have read
 * a word of it.
 */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    emphasis: CardEmphasis = CardEmphasis.Normal,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(if (emphasis == CardEmphasis.Hero) Radius.hero else Radius.card)
    val fill = when (emphasis) {
        CardEmphasis.Quiet -> Ink.surface.copy(alpha = 0.55f)
        else -> Ink.surface
    }
    val stroke = when (emphasis) {
        CardEmphasis.Hero -> Ink.accent.copy(alpha = 0.28f)
        CardEmphasis.Quiet -> Ink.line.copy(alpha = 0.6f)
        else -> Ink.line
    }
    val base = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(fill)
        .border(1.dp, stroke, shape)
    Box(modifier = if (onClick != null) base.pressable(onClick) else base) {
        Column(Modifier.padding(if (emphasis == CardEmphasis.Hero) Space.xl else Space.l), content = content)
    }
}

/** The app's one big action button. */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp),
        shape = RoundedCornerShape(Radius.control),
        colors = ButtonDefaults.buttonColors(
            containerColor = Ink.accent,
            contentColor = Ink.background,
            disabledContainerColor = Ink.surfaceHigh,
            disabledContentColor = Ink.muted
        )
    ) {
        Text(text, style = Type.bodyStrong, color = if (enabled) Ink.background else Ink.muted)
    }
}

/** A quieter action, for the second choice on a screen. */
@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            // A minimum rather than a fixed height: at 360dp "Skip exercise" wrapped to two
            // lines inside a 50dp box and the second line was cut off by the button's own edge.
            // A fixed height and a label that can wrap cannot both be right, and the label is
            // the part that varies.
            .heightIn(min = 50.dp),
        shape = RoundedCornerShape(Radius.control),
        colors = ButtonDefaults.buttonColors(containerColor = Ink.surfaceHigh, contentColor = Ink.text)
    ) {
        Text(text, style = Type.body, color = Ink.text, textAlign = TextAlign.Center)
    }
}

/**
 * An inline action: the way into a sheet, a "show more", a quiet way out. It is a text
 * with a chevron rather than a button, because it must not compete with the one button
 * that matters on the screen.
 */
@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    chevron: Boolean = false,
    color: Color = Ink.accent
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.chip))
            .pressable(onClick)
            .padding(vertical = Space.s, horizontal = Space.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = Type.label, color = color)
        if (chevron) {
            Spacer(Modifier.width(Space.xs))
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** A selectable pill, used for lengths, levels and filters. */
@Composable
fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(Radius.control))
            .background(if (selected) Ink.accent else Ink.surfaceHigh)
            .pressable(onClick)
            .padding(horizontal = Space.l),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = Type.label,
            color = if (selected) Ink.background else Ink.text
        )
    }
}

/**
 * A flag he sets about today: short night, hot day. It is a switch with a name, not a
 * filter, so it says what it is and shows both states instead of only the chosen one.
 */
@Composable
fun Flag(label: String, on: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(Radius.control))
            .background(if (on) Ink.accent.copy(alpha = 0.14f) else Ink.surface)
            .border(
                1.dp,
                if (on) Ink.accent.copy(alpha = 0.5f) else Ink.line,
                RoundedCornerShape(Radius.control)
            )
            .pressable(onToggle)
            .padding(horizontal = Space.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (on) Ink.accent else Ink.faint)
        )
        Spacer(Modifier.width(Space.s))
        Text(label, style = Type.label, color = if (on) Ink.accent else Ink.muted)
    }
}

/** A thin bar, used for weekly volume against a band. */
@Composable
fun Bar(fraction: Float, color: Color, height: Int = 6) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(height.dp / 2))
            .background(Ink.surfaceHigh)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(height.dp)
                .clip(RoundedCornerShape(height.dp / 2))
                .background(color)
        )
    }
}

/**
 * A screen's title row. Back is a real button on the left where a back belongs, the
 * action is on the right, and the title is the only thing in display weight.
 */
@Composable
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (onBack != null) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .pressable(onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Ink.text,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(Space.s))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.title, color = Ink.text)
            if (subtitle != null) Text(subtitle, style = Type.caption, color = Ink.muted)
        }
        if (action != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(action, style = Type.label, color = Ink.accent)
            }
        }
    }
}

/** A quiet divider. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Ink.line)
    )
}

/** A horizontal row of small chips that wraps onto as many lines as it needs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipRow(labels: List<String>, highlightFirst: Boolean = true) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Space.xs + 2.dp),
        verticalArrangement = Arrangement.spacedBy(Space.xs + 2.dp)
    ) {
        labels.forEachIndexed { index, label ->
            Chip(label, highlight = highlightFirst && index == 0)
        }
    }
}

/**
 * Chips that wrap. Used wherever a fixed set of options is wider than the screen: a row
 * that clips its last chip is the one outcome that is always wrong.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrappingChoices(labels: List<String>, selected: (String) -> Boolean, onClick: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Space.s),
        verticalArrangement = Arrangement.spacedBy(Space.s)
    ) {
        labels.forEach { label ->
            Choice(label, selected(label)) { onClick(label) }
        }
    }
}

/** A dot used for the training calendar strip. */
@Composable
fun Dot(filled: Boolean, size: Int = 10) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(if (filled) Ink.accent else Ink.surfaceHigh)
    )
}

/** A shape that stands in for content that has not arrived yet. */
@Composable
fun Skeleton(height: Int, modifier: Modifier = Modifier, fraction: Float = 1f) {
    Box(
        modifier
            .fillMaxWidth(fraction)
            .height(height.dp)
            .clip(RoundedCornerShape(Radius.chip))
            .background(Ink.surfaceHigh.copy(alpha = 0.7f))
    )
}

/** What a screen says when it has nothing to show, and the one thing to do about it. */
@Composable
fun EmptyState(title: String, line: String, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = Space.xxl)) {
        Text(title, style = Type.headline, color = Ink.text)
        Spacer(Modifier.height(Space.xs))
        Text(line, style = Type.body, color = Ink.muted)
        if (action != null) {
            Spacer(Modifier.height(Space.m))
            action()
        }
    }
}

/** A labelled row with a value on the right, for settings. */
@Composable
fun SettingRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.pressable(onClick) else it }
            .padding(vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = Type.body, color = Ink.text)
        Spacer(Modifier.weight(1f))
        Text(value, style = Type.timeSmall, color = Ink.muted)
        trailing?.let {
            Spacer(Modifier.width(Space.s))
            it()
        }
    }
}

/** An icon button, for the one action in a header. */
@Composable
fun IconAction(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .pressable(onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Ink.muted, modifier = Modifier.size(21.dp))
    }
}

/** A struck-through line for something already done. */
@Composable
fun DoneText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = Type.label,
        color = Ink.faint,
        textDecoration = TextDecoration.LineThrough
    )
}
