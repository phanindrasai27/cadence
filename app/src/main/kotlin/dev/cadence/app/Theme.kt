package dev.cadence.app

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's colour. Dark only, because that is how he reads, and because a protocol app
 * opened at 06:40 and again at 22:30 has no business flashing white at either.
 *
 * Four text levels, and they are a promise: [text] is what he reads, [dim] is a sentence
 * that supports it, [muted] is a label or a time, [faint] is a row that has already
 * happened. Nothing is drawn at 55% alpha to make it quiet; quiet is a colour here, so
 * contrast never drops below what the palette says it is.
 */
object Ink {
    val background = Color(0xFF0B0C0E)
    val surface = Color(0xFF15171A)
    val surfaceHigh = Color(0xFF1E2126)
    val line = Color(0xFF2A2E34)
    val text = Color(0xFFF2F4F3)
    /** Secondary prose: readable, not shouting. */
    val dim = Color(0xFFC2C8CD)
    /** Times, labels, captions. */
    val muted = Color(0xFF8B9299)
    /** Rows that are behind him. */
    val faint = Color(0xFF666D74)
    val accent = Color(0xFFC8F169)
    val warn = Color(0xFFFFB74D)
    val danger = Color(0xFFFF8A7A)
}

/**
 * One type scale for the whole app. Before this there were thirteen font sizes with no
 * rule about which meant what, so a section label, a caption and a time all sat within a
 * point of each other and nothing told the eye where to start.
 *
 * Times are monospaced: a column of 07:00 / 07:10 / 08:30 lines up when the digits are
 * the same width, and it does not when they are not.
 */
object Type {
    val display = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
    val title = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    val headline = TextStyle(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal)
    val bodyStrong = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    val label = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal)
    val micro = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp)
    val section = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp)
    val time = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Monospace)
    val timeSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, fontFamily = FontFamily.Monospace)
    /** A number that is the point of the row, such as reps mid-set. */
    val number = TextStyle(fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
}

/** One spacing scale, so 14dp and 18dp stop appearing next to each other. */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
}

object Radius {
    val chip = 10.dp
    val control = 14.dp
    val card = 18.dp
    val hero = 22.dp
    val sheet = 26.dp
}

/**
 * Motion, in one place. Nothing moves for longer than a third of a second: this app is
 * opened to answer a question, and an animation that makes him wait is a bug with good
 * manners.
 */
object Motion {
    const val quick = 140
    const val standard = 220
    const val slow = 320
    val ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    /** How far a screen slides in. Small: this is a step, not a page turn. */
    val slide = 14
}

private val CadenceColors = darkColorScheme(
    primary = Ink.accent,
    onPrimary = Ink.background,
    primaryContainer = Color(0xFF2A331A),
    onPrimaryContainer = Ink.accent,
    secondary = Ink.dim,
    onSecondary = Ink.background,
    background = Ink.background,
    onBackground = Ink.text,
    surface = Ink.surface,
    onSurface = Ink.text,
    surfaceVariant = Ink.surfaceHigh,
    onSurfaceVariant = Ink.dim,
    outline = Ink.line,
    outlineVariant = Ink.line,
    error = Ink.danger,
    onError = Ink.background
)

private val CadenceShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.chip),
    small = RoundedCornerShape(Radius.control),
    medium = RoundedCornerShape(Radius.card),
    large = RoundedCornerShape(Radius.hero),
    extraLarge = RoundedCornerShape(Radius.sheet)
)

private val CadenceType = Typography(
    displaySmall = Type.display,
    titleLarge = Type.title,
    titleMedium = Type.headline,
    bodyLarge = Type.body,
    bodyMedium = Type.body,
    bodySmall = Type.caption,
    labelLarge = Type.label,
    labelMedium = Type.micro,
    labelSmall = Type.micro
)

@Composable
fun CadenceTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = CadenceColors, typography = CadenceType, shapes = CadenceShapes, content = content)
}
