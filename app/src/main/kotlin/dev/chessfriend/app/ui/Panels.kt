package dev.chessfriend.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.analysis.PositionInsight
import dev.chessfriend.analysis.WinChance
import dev.chessfriend.core.Color
import dev.chessfriend.core.MoveRecord
import dev.chessfriend.core.OpeningMatch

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

@Composable
fun MoveList(moves: List<MoveRecord>, classes: Map<Int, MoveClass>, modifier: Modifier = Modifier) {
    val rows = moves.chunked(2).let { chunks ->
        // A game starting with Black to move would need a "..." first cell; we always start from the initial position.
        chunks
    }
    val listState = rememberLazyListState()
    LaunchedEffect(rows.size) { if (rows.isNotEmpty()) listState.animateScrollToItem(rows.lastIndex) }
    LazyColumn(modifier, state = listState) {
        itemsIndexed(rows) { index, pair ->
            Row(
                Modifier.fillMaxWidth()
                    .background(if (index % 2 == 0) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${index + 1}.", Modifier.width(34.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                pair.forEach { m -> MoveCell(m, classes[m.ply], Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MoveCell(m: MoveRecord, c: MoveClass?, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(m.san, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        if (c != null && c.symbol.isNotEmpty()) {
            Text(" ${c.symbol}", color = Palette.forClass(c), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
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


/** How long the opening name stays up after the game leaves known theory: three full moves. */
const val OPENING_SHOWN_PLIES_OUT_OF_BOOK = 6

/** The opening, while the game is in it or just out of it. */
private fun OpeningMatch?.shown(): OpeningMatch? = this?.takeIf { it.pliesOutOfBook <= OPENING_SHOWN_PLIES_OUT_OF_BOOK }

/**
 * The opening's name and ECO code on one line, its variation on the next.
 * Always two lines tall, even with nothing to show, so the moves below never
 * move. Once the game leaves book the name fades and a small "out of book"
 * tag takes the end of the second line; a few moves later the name goes.
 */
@Composable
fun OpeningLabel(match: OpeningMatch?, modifier: Modifier = Modifier) {
    val m = match.shown()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val fade = if (m == null || m.inBook) 1f else 0.6f
    Column(modifier) {
        Row(Modifier.graphicsLayer { alpha = fade }, verticalAlignment = Alignment.CenterVertically) {
            Text(m?.opening?.eco.orEmpty(), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = muted)
            Spacer(Modifier.width(6.dp))
            Text(m?.opening?.family.orEmpty(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                m?.opening?.variation.orEmpty(),
                Modifier.weight(1f, fill = false).graphicsLayer { alpha = fade },
                fontSize = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (m != null && !m.inBook) {
                if (m.opening.variation != null) Spacer(Modifier.width(6.dp))
                OutOfBookTag()
            }
        }
    }
}

/** A small outlined tag, sized to sit inside a 12sp line without making it taller. */
@Composable
private fun OutOfBookTag() {
    val colors = MaterialTheme.colorScheme
    Text(
        "out of book",
        Modifier
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(50))
            .padding(horizontal = 6.dp),
        fontSize = 10.sp, lineHeight = 14.sp, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false,
    )
}

/** The opening as one line, for the narrow layout; an empty line when there is none, so the moves stay put. */
@Composable
private fun OpeningLine(match: OpeningMatch?) {
    val m = match.shown()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            m?.let { "${it.opening.eco}  ${it.opening.name}" }.orEmpty(),
            Modifier.weight(1f, fill = false).graphicsLayer { alpha = if (m == null || m.inBook) 1f else 0.6f },
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (m != null && !m.inBook) {
            Spacer(Modifier.width(6.dp))
            OutOfBookTag()
        }
    }
}

/** Moves and the engine's best line in two single lines, for narrow windows. */
@Composable
fun MoveStrip(moves: List<MoveRecord>, classes: Map<Int, MoveClass>, insight: PositionInsight?, opening: OpeningMatch?, engineShown: Boolean, onToggleEngine: () -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(moves.size) { scroll.scrollTo(scroll.maxValue) }
    Column(Modifier.fillMaxWidth()) {
        OpeningLine(opening)
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            if (moves.isEmpty()) Text("No moves yet", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            moves.forEach { m ->
                if (m.color == Color.WHITE) Text("${m.moveNumber}. ", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(m.san, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                classes[m.ply]?.takeIf { it.symbol.isNotEmpty() }?.let { c ->
                    Text(c.symbol, color = Palette.forClass(c), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Spacer(Modifier.width(8.dp))
            }
        }
        val line = insight?.lines?.firstOrNull()
        if (line != null || !engineShown) {
            val text = if (engineShown && line != null) "▾ ${line.eval.display()}  ${line.san.take(6).joinToString(" ")}" else "▸ Engine line"
            Text(
                text,
                Modifier.clickable(onClick = onToggleEngine),
                fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}
