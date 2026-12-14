package dev.chessfriend.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.analysis.PositionInsight
import dev.chessfriend.analysis.WinChance
import dev.chessfriend.app.AppController
import dev.chessfriend.core.Color
import dev.chessfriend.core.MoveRecord
import dev.chessfriend.core.OpeningMatch
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.graphics.Color as UiColor

/** Vertical eval bar: White's share is White's win chance. */
@Composable
fun EvalBar(insight: PositionInsight?, flipped: Boolean, modifier: Modifier = Modifier) {
    val eval = insight?.eval
    val white = eval?.let { WinChance.of(it.forColor(Color.WHITE)).toFloat() / 100f } ?: 0.5f
    val share by animateFloatAsState(white)
    Box(modifier.width(22.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(androidx.compose.ui.graphics.Color(0xFF3A3633))) {
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(share)
                .align(if (flipped) Alignment.TopCenter else Alignment.BottomCenter)
                .background(androidx.compose.ui.graphics.Color(0xFFF1EDE6))
        )
        if (eval != null) {
            val whiteAhead = white >= 0.5f
            // Unsigned, one decimal: the fill already shows who is ahead.
            val text = eval.forColor(Color.WHITE).let { sc ->
                when {
                    eval.matedBy != null -> "#"
                    sc.mate != null -> "M${kotlin.math.abs(sc.mate!!)}"
                    else -> "%.1f".format(java.util.Locale.ROOT, kotlin.math.abs(sc.cp!!) / 100.0)
                }
            }
            Text(
                text,
                Modifier.align(if (whiteAhead != flipped) Alignment.BottomCenter else Alignment.TopCenter).padding(vertical = 4.dp),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = if (whiteAhead) androidx.compose.ui.graphics.Color(0xFF3A3633) else androidx.compose.ui.graphics.Color(0xFFF1EDE6),
            )
        }
    }
}

/**
 * The moves, two to a row. The one that led to the position on screen is
 * marked ([shownPlies] counts the moves up to it) and kept in view; a click
 * on any move calls [onView] with the count up to that one.
 */
@Composable
fun MoveList(moves: List<MoveRecord>, classes: Map<Int, MoveClass>, shownPlies: Int, onView: (Int) -> Unit, modifier: Modifier = Modifier) {
    val rows = remember(moves) { moves.groupBy { it.moveNumber }.toList() }
    val listState = rememberLazyListState()
    LaunchedEffect(shownPlies) {
        if (rows.isEmpty()) return@LaunchedEffect
        val row = rows.indexOfFirst { (_, pair) -> pair.any { it.ply == shownPlies - 1 } }.coerceAtLeast(0)
        val layout = listState.layoutInfo
        val visible = layout.visibleItemsInfo.filter { it.offset >= layout.viewportStartOffset && it.offset + it.size <= layout.viewportEndOffset }
        when {
            visible.any { it.index == row } -> {}
            // Below the visible rows: bring it to the bottom edge, so stepping forward moves one row at a time.
            visible.isNotEmpty() && row > visible.last().index ->
                listState.animateScrollToItem(row, visible.last().size - (layout.viewportEndOffset - layout.viewportStartOffset))
            else -> listState.animateScrollToItem(row)
        }
    }
    LazyColumn(modifier, state = listState) {
        itemsIndexed(rows) { index, (number, pair) ->
            Row(
                Modifier.fillMaxWidth()
                    .background(if (index % 2 == 0) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 8.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("$number.", Modifier.width(34.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                // A pasted game can start with Black to move.
                if (pair.first().color == Color.BLACK) Text("...", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                pair.forEach { m -> Box(Modifier.weight(1f)) { MoveCell(m, classes[m.ply], shown = m.ply == shownPlies - 1, onView) } }
                if (pair.last().color == Color.WHITE) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MoveCell(m: MoveRecord, c: MoveClass?, shown: Boolean, onView: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.clip(RoundedCornerShape(5.dp))
            .background(if (shown) scheme.primaryContainer else UiColor.Transparent)
            .clickable { onView(m.ply + 1) }
            .semantics { selected = shown }
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            m.san, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            color = if (shown) scheme.onPrimaryContainer else scheme.onSurface,
        )
        if (c != null && c.symbol.isNotEmpty()) {
            Text(" ${c.symbol}", color = Palette.forClass(c), fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
        }
    }
}

/** Steps to the previous or next move. The whole of [modifier]'s area takes the press; [bias] shifts the arrow inside it. */
@Composable
private fun StepArrow(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier, bias: Float = 0f) {
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = BiasAlignment(bias, 0f),
    ) {
        Icon(icon, label, Modifier.size(26.dp), tint = if (enabled) MaterialTheme.colorScheme.primary else Palette.stepDisabled)
    }
}

/** The arrows under the move list, each taking half the width and set a little towards its side. */
@Composable
fun StepArrows(canBack: Boolean, canForward: Boolean, onBack: () -> Unit, onForward: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.height(36.dp)) {
        StepArrow(AppIcons.Previous, "Previous Move", canBack, onBack, Modifier.weight(1f).fillMaxHeight(), bias = -0.35f)
        StepArrow(AppIcons.Next, "Next Move", canForward, onForward, Modifier.weight(1f).fillMaxHeight(), bias = 0.35f)
    }
}

@Composable
fun EngineLines(insight: PositionInsight?, modifier: Modifier = Modifier) {
    Column(modifier) {
        if (insight == null || insight.lines.isEmpty()) {
            Text(
                if (insight?.status?.isOver == true) insight.status.describe().replaceFirstChar { it.uppercase() } else "No engine lines yet",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
            )
            return@Column
        }
        insight.lines.forEach { line ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(
                    line.eval.display(), Modifier.width(52.dp),
                    fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(line.san.take(6).joinToString(" "), fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(2.dp))
        Text("depth ${insight.depth}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, expanded: Boolean = true, onToggle: (() -> Unit)? = null) {
    Column(modifier) {
        // With onToggle the title becomes a caret header that opens and closes its section.
        val label = if (onToggle == null) text.uppercase() else "${if (expanded) "▾" else "▸"} ${text.uppercase()}"
        Text(
            label,
            if (onToggle == null) Modifier else Modifier.fillMaxWidth().clickable(onClick = onToggle),
            fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(4.dp))
    }
}


/**
 * The opening's name and ECO code on one line, its variation on the next.
 * Always two lines tall, even with nothing to show, so the moves below never
 * move. Once the game leaves book the label simply stops changing and keeps
 * showing the last opening reached.
 */
@Composable
fun OpeningLabel(match: OpeningMatch?, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(match?.opening?.eco.orEmpty(), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = muted)
            Spacer(Modifier.width(6.dp))
            Text(match?.opening?.family.orEmpty(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            match?.opening?.variation.orEmpty(),
            fontSize = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The opening as one line, for the narrow layout; an empty line when there is none, so the moves stay put. */
@Composable
private fun OpeningLine(match: OpeningMatch?, modifier: Modifier = Modifier, lineHeight: TextUnit = TextUnit.Unspecified) {
    Text(
        match?.let { "${it.opening.eco}  ${it.opening.name}" }.orEmpty(), modifier,
        fontSize = 12.sp, lineHeight = lineHeight, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Moves and the engine's best line in two single lines, for phones and narrow
 * windows. The moves swipe sideways between two fixed arrows; swiping only
 * looks through them, a tap on one shows its position.
 *
 * [tight] is the phone's version, which leaves more height to the board: a lower
 * moves row, and the engine toggle beside the opening instead of on its own line.
 */
@Composable
fun MoveStrip(controller: AppController, engineShown: Boolean, onToggleEngine: () -> Unit, tight: Boolean = false) {
    val moves = controller.board.moves
    val classes = controller.moveClasses
    val shownPlies = controller.shown.moves.size
    Column(Modifier.fillMaxWidth()) {
        if (tight) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OpeningLine(controller.shown.opening, Modifier.weight(1f), lineHeight = 16.sp)
                EngineToggle(engineShown, onToggleEngine, Modifier.padding(start = 12.dp), lineHeight = 16.sp)
            }
        } else {
            OpeningLine(controller.shown.opening)
        }
        Row(Modifier.fillMaxWidth().height(if (tight) 32.dp else 40.dp), verticalAlignment = Alignment.CenterVertically) {
            StepArrow(AppIcons.Previous, "Previous Move", controller.canStepBack, controller::stepBack, Modifier.width(44.dp).fillMaxHeight(), bias = -0.6f)
            MoveRow(moves, classes, shownPlies, controller::view, Modifier.weight(1f).fillMaxHeight())
            StepArrow(AppIcons.Next, "Next Move", controller.canStepForward, controller::stepForward, Modifier.width(44.dp).fillMaxHeight(), bias = 0.6f)
        }
        if (!tight) EngineToggle(engineShown, onToggleEngine, contentPadding = PaddingValues(top = 6.dp, bottom = 4.dp, end = 24.dp))
        if (engineShown) EngineLines(controller.currentInsight, Modifier.fillMaxWidth())
    }
}

/** The moves in a line that swipes sideways, with the one on screen ([shownPlies] counts the moves up to it) kept in the middle. */
@Composable
internal fun MoveRow(
    moves: List<MoveRecord>,
    classes: Map<Int, MoveClass>,
    shownPlies: Int,
    onView: (Int) -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
) {
    // Where each move sits in the row, so the one on screen can be scrolled to the middle.
    val spans = remember { mutableStateMapOf<Int, IntRange>() }
    // Once someone scrolls the row themselves, it stays where they left it until the next step.
    var browsing by remember { mutableStateOf(false) }
    LaunchedEffect(shownPlies) {
        browsing = false
        // Not just once: marks arrive after their moves and widen the row, pushing the move out of view.
        snapshotFlow { Triple(spans[shownPlies - 1], scroll.viewportSize, scroll.maxValue) }.collectLatest { (span, viewport, max) ->
            if (browsing) return@collectLatest
            // A move just played has no place until it's been laid out.
            val target = if (shownPlies == 0) 0 else if (span == null) return@collectLatest else (span.first + span.last - viewport) / 2
            scroll.animateScrollTo(target.coerceIn(0, max))
        }
    }
    val noticeScrolling = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val type = awaitPointerEvent(PointerEventPass.Initial).type
                if (type == PointerEventType.Press || type == PointerEventType.Scroll) browsing = true
            }
        }
    }
    Row(modifier.then(noticeScrolling).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        if (moves.isEmpty()) Text("No moves yet", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        moves.forEach { m ->
            if (m.color == Color.WHITE || m.ply == 0) {
                Text(
                    if (m.color == Color.WHITE) "${m.moveNumber}." else "${m.moveNumber}...", Modifier.padding(start = 6.dp),
                    fontSize = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MoveCell(
                m, classes[m.ply], shown = m.ply == shownPlies - 1, onView,
                Modifier.onPlaced { val x = it.positionInParent().x.toInt(); spans[m.ply] = x..x + it.size.width },
            )
        }
    }
}

/** A caret header like the desktop sidebar's: it stays put, so it can always close what it opened. */
@Composable
private fun EngineToggle(
    shown: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    lineHeight: TextUnit = TextUnit.Unspecified,
) {
    Text(
        "${if (shown) "▾" else "▸"} ENGINE",
        modifier.clickable(onClick = onToggle).padding(contentPadding),
        fontSize = 11.sp, lineHeight = lineHeight, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
        maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
