package dev.chessfriend.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.config.Opponent

/** How tight a [ShrinkRow] had to pack its buttons: padding and text size per step. */
private class Step(val padding: Dp, val font: TextUnit, val gap: Dp)

private val steps = listOf(
    Step(18.dp, 14.sp, 8.dp),
    Step(14.dp, 13.sp, 6.dp),
    Step(10.dp, 12.sp, 6.dp),
    Step(6.dp, 11.sp, 4.dp),
)

private val LocalStep = compositionLocalOf { steps.first() }

/**
 * A single line of buttons that never wraps. When they don't fit it first
 * tightens padding and text size (the same for every button, so the row stays
 * even), and only when the tightest step still overflows does it cap the
 * widest buttons, whose labels then end in an ellipsis.
 */
@Composable
fun ShrinkRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    SubcomposeLayout(modifier) { constraints ->
        val maxWidth = constraints.maxWidth
        var children = emptyList<androidx.compose.ui.layout.Measurable>()
        var gap = 0
        var natural = emptyList<Int>()
        for ((i, step) in steps.withIndex()) {
            children = subcompose(i) { CompositionLocalProvider(LocalStep provides step, content = content) }
            gap = step.gap.roundToPx()
            natural = children.map { it.maxIntrinsicWidth(Constraints.Infinity) }
            if (natural.sum() + gap * (children.size - 1).coerceAtLeast(0) <= maxWidth) break
        }
        val widths = fitWidths(natural, (maxWidth - gap * (children.size - 1)).coerceAtLeast(0))
        val placeables = children.mapIndexed { i, m -> m.measure(Constraints(maxWidth = widths[i], maxHeight = constraints.maxHeight)) }
        val height = placeables.maxOfOrNull { it.height } ?: 0
        val width = (placeables.sumOf { it.width } + gap * (placeables.size - 1).coerceAtLeast(0)).coerceAtMost(maxWidth)
        layout(width.coerceAtLeast(constraints.minWidth), height) {
            var x = 0
            placeables.forEach { p ->
                p.placeRelative(x, (height - p.height) / 2)
                x += p.width + gap
            }
        }
    }
}

/** Caps the widest items at one shared limit so the total fits; narrow items keep their width. */
private fun fitWidths(natural: List<Int>, available: Int): List<Int> {
    if (natural.sum() <= available) return natural
    val sorted = natural.sorted()
    var remaining = available
    var cap = 0
    for ((i, w) in sorted.withIndex()) {
        val share = remaining / (sorted.size - i)
        if (w > share) { cap = share; break }
        remaining -= w
        cap = w
    }
    return natural.map { minOf(it, cap) }
}

/** The three opponents side by side, the current one filled. */
@Composable
fun OpponentPicker(value: Opponent, onChange: (Opponent) -> Unit) {
    ShrinkRow {
        for (opponent in Opponent.entries) RowButton(
            opponent.displayName, { onChange(opponent) },
            style = if (opponent == value) RowButtonStyle.Tonal else RowButtonStyle.Outlined,
            leading = { OpponentIcon(opponent, 20.dp) },
        )
    }
}

/** A thin track with a round thumb, in place of Material's thick bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlimSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val state = remember(valueRange) { SliderState(value = value, trackRange = valueRange) }
    // The caller owns the value; the state only mirrors it.
    state.value = value
    Slider(
        state = state, onValueChange = onValueChange, modifier = modifier, enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        thumb = { Box(Modifier.size(16.dp).background(if (enabled) scheme.primary else scheme.outline, CircleShape)) },
        track = {
            SliderDefaults.Track(
                it, Modifier.height(4.dp), enabled = enabled,
                colors = SliderDefaults.colors(
                    inactiveTrackColor = scheme.surfaceContainerHighest,
                    disabledActiveTrackColor = scheme.outline, disabledInactiveTrackColor = scheme.surfaceContainerHighest,
                ),
                drawStopIndicator = null, thumbTrackGapSize = 0.dp,
            )
        },
    )
}

enum class RowButtonStyle { Outlined, Tonal, Text }

/** A button sized by the enclosing [ShrinkRow]: one label line, ellipsized when squeezed hard. */
@Composable
fun RowButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: RowButtonStyle = RowButtonStyle.Outlined,
    /** An icon before the label. */
    leading: (@Composable () -> Unit)? = null,
) {
    val step = LocalStep.current
    val padding = PaddingValues(horizontal = step.padding, vertical = 8.dp)
    val mod = modifier.heightIn(min = 40.dp)
    val label: @Composable () -> Unit = {
        leading?.let { it(); Spacer(Modifier.width(6.dp)) }
        Text(text, fontSize = step.font, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
    }
    when (style) {
        RowButtonStyle.Outlined -> OutlinedButton(
            onClick, mod, enabled, shape = ButtonShape, contentPadding = padding,
            // Material's disabled outline is nearly invisible on this dark theme; keep the shape readable.
            border = BorderStroke(1.dp, if (enabled) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant),
        ) { label() }
        RowButtonStyle.Tonal -> FilledTonalButton(onClick, mod, enabled, shape = ButtonShape, contentPadding = padding) { label() }
        RowButtonStyle.Text -> TextButton(onClick, mod, enabled, shape = ButtonShape, contentPadding = padding) { label() }
    }
}
