package dev.chessfriend.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.app.BoardArrow
import dev.chessfriend.core.Color
import dev.chessfriend.core.Piece
import dev.chessfriend.core.PieceType
import dev.chessfriend.core.Position
import dev.chessfriend.core.Square
import kotlin.math.roundToInt

/** Loads a piece set from `resources/pieces/<name>/<code>.svg`. */
@Composable
fun rememberPieceSet(name: String = "mpchess"): Map<String, Painter> {
    val density = LocalDensity.current
    return remember(name, density) {
        val codes = listOf("w", "b").flatMap { c -> "KQRBNP".map { "$c$it" } }
        codes.associateWith { code ->
            loadResourceSvg("pieces/$name/$code.svg", density)
        }
    }
}

/**
 * The board. Click-click or drag to move. Purely presentational: legality
 * comes from [Position], moves go out through [onMove].
 */
@Composable
fun ChessBoard(
    fen: String,
    flipped: Boolean,
    lastMove: Pair<Square, Square>?,
    interactive: Boolean,
    showCoordinates: Boolean,
    showLegalMoves: Boolean,
    onMove: (Square, Square) -> Unit,
    modifier: Modifier = Modifier,
    arrows: List<BoardArrow> = emptyList(),
) {
    val pieces = rememberPieceSet()
    val position = remember(fen) { Position(fen) }
    val pieceMap = remember(fen) { position.pieces() }
    val legal = remember(fen) { position.legalMoves() }
    var selected by remember(fen) { mutableStateOf<Square?>(null) }
    var dragFrom by remember(fen) { mutableStateOf<Square?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }

    BoxWithConstraints(modifier) {
        val boardDp = minOf(maxWidth, maxHeight)
        val boardPx = with(LocalDensity.current) { boardDp.toPx() }
        val sq = boardPx / 8f

        // Hit testing uses the board's live size (the gesture handlers outlive a resize).
        fun squareAt(o: Offset, cell: Float): Square? {
            if (cell <= 0f) return null
            val col = (o.x / cell).toInt()
            val row = (o.y / cell).toInt()
            if (o.x < 0f || o.y < 0f) return null
            if (col !in 0..7 || row !in 0..7) return null
            return if (!flipped) Square(col, 7 - row) else Square(7 - col, row)
        }

        fun topLeft(s: Square): Offset =
            if (!flipped) Offset(s.file * sq, (7 - s.rank) * sq) else Offset((7 - s.file) * sq, s.rank * sq)

        fun ownPiece(s: Square) = interactive && pieceMap[s]?.color == position.sideToMove

        val targets = (dragFrom ?: selected)?.let { from -> legal.filter { it.from == from }.map { it.to }.toSet() }.orEmpty()
        val checkSquare = if (position.isCheck) pieceMap.entries.firstOrNull { it.value == Piece(position.sideToMove, PieceType.KING) }?.key else null

        Box(
            Modifier.size(boardDp)
                .pointerInput(fen, flipped, interactive, boardPx) {
                    detectTapGestures { o ->
                        val s = squareAt(o, size.width / 8f) ?: return@detectTapGestures
                        val from = selected
                        if (from != null && legal.any { it.from == from && it.to == s }) {
                            selected = null
                            onMove(from, s)
                        } else {
                            selected = if (ownPiece(s) && s != from) s else null
                        }
                    }
                }
                .pointerInput(fen, flipped, interactive, boardPx) {
                    detectDragGestures(
                        onDragStart = { o ->
                            val s = squareAt(o, size.width / 8f)
                            if (s != null && ownPiece(s)) { dragFrom = s; selected = s; dragPos = o }
                        },
                        onDrag = { change, amount -> if (dragFrom != null) { change.consume(); dragPos += amount } },
                        onDragEnd = {
                            val from = dragFrom
                            val to = squareAt(dragPos, size.width / 8f)
                            dragFrom = null
                            if (from != null && to != null && legal.any { it.from == from && it.to == to }) {
                                selected = null
                                onMove(from, to)
                            }
                        },
                        onDragCancel = { dragFrom = null },
                    )
                }
        ) {
            Canvas(Modifier.size(boardDp)) {
                for (s in Square.all) {
                    val tl = topLeft(s)
                    drawRect(if (s.isLight) Palette.lightSquare else Palette.darkSquare, tl, Size(sq, sq))
                    if (lastMove != null && (s == lastMove.first || s == lastMove.second)) drawRect(Palette.lastMove, tl, Size(sq, sq))
                    if (s == selected) drawRect(Palette.selected, tl, Size(sq, sq))
                    if (s == checkSquare) {
                        drawCircle(
                            brush = androidx.compose.ui.graphics.Brush.radialGradient(
                                listOf(Palette.check, Palette.check.copy(alpha = 0f)), center = tl + Offset(sq / 2, sq / 2), radius = sq * 0.6f,
                            ),
                            radius = sq * 0.6f, center = tl + Offset(sq / 2, sq / 2),
                        )
                    }
                    if (showLegalMoves && s in targets) {
                        val c = tl + Offset(sq / 2, sq / 2)
                        if (pieceMap[s] != null) drawCircle(Palette.legalDot, sq * 0.46f, c, style = Stroke(sq * 0.08f))
                        else drawCircle(Palette.legalDot, sq * 0.15f, c)
                    }
                }
            }

            if (showCoordinates) {
                val coordSize = (sq / 5.5f / LocalDensity.current.density).sp
                for (i in 0..7) {
                    val fileSq = if (!flipped) Square(i, 0) else Square(7 - i, 7)
                    val rankSq = if (!flipped) Square(0, 7 - i) else Square(7, i)
                    CoordLabel(('a' + fileSq.file).toString(), topLeft(fileSq) + Offset(sq * 0.80f, sq * 0.74f), fileSq.isLight, coordSize)
                    CoordLabel((rankSq.rank + 1).toString(), topLeft(rankSq) + Offset(sq * 0.05f, sq * 0.02f), rankSq.isLight, coordSize)
                }
            }

            val pieceDp = boardDp / 8
            for ((s, p) in pieceMap) {
                if (s == dragFrom) continue
                val tl = topLeft(s)
                Image(
                    pieces.getValue(p.code), p.toString(),
                    Modifier.offset { IntOffset(tl.x.roundToInt(), tl.y.roundToInt()) }.size(pieceDp),
                )
            }
            if (arrows.isNotEmpty()) Canvas(Modifier.size(boardDp)) {
                val half = Offset(sq / 2, sq / 2)
                for (arrow in arrows) drawArrow(topLeft(arrow.from) + half, topLeft(arrow.to) + half, sq, Palette.forArrow(arrow.kind))
            }
            dragFrom?.let { s ->
                val p = pieceMap[s] ?: return@let
                Image(
                    pieces.getValue(p.code), null,
                    Modifier.offset { IntOffset((dragPos.x - sq / 2).roundToInt(), (dragPos.y - sq / 2).roundToInt()) }.size(pieceDp),
                )
            }
        }
    }
}

/** An arrow from the piece at [from] to the middle of the square at [to]. */
private fun DrawScope.drawArrow(from: Offset, to: Offset, cell: Float, color: androidx.compose.ui.graphics.Color) {
    val length = (to - from).getDistance()
    if (length == 0f) return
    val along = (to - from) / length
    val across = Offset(-along.y, along.x)
    fun at(distance: Float, side: Float) = from + along * distance + across * side
    val shaft = cell * 0.085f
    val head = cell * 0.25f
    val start = cell * 0.3f
    val neck = length - cell * 0.42f
    val path = Path().apply {
        listOf(at(start, shaft), at(neck, shaft), at(neck, head), at(length, 0f), at(neck, -head), at(neck, -shaft), at(start, -shaft))
            .forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        close()
    }
    drawPath(path, color.copy(alpha = 0.9f))
    drawPath(path, androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f), style = Stroke(cell * 0.02f))
}

@Composable
private fun CoordLabel(text: String, at: Offset, onLight: Boolean, size: androidx.compose.ui.unit.TextUnit) {
    Text(
        text,
        Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) },
        color = if (onLight) Palette.darkSquare else Palette.lightSquare,
        fontSize = size,
        // Line height = font size: the theme's taller default line put the bottom-row letters below the board on Android.
        lineHeight = size,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
fun PromotionDialog(color: Color, onPick: (PieceType?) -> Unit) {
    PlatformDialog(title = "Promote to", width = 380.dp, height = 150.dp, onClose = { onPick(null) }, resizable = false) {
        PromotionChoices(color, onPick)
    }
}

/** The promotion choice inside the app, for phones: the four pieces over a dimmed board. */
@Composable
fun PromotionOverlay(color: Color, onPick: (PieceType?) -> Unit) {
    PlatformBackHandler { onPick(null) }
    Scrim(onDismiss = { onPick(null) }) {
        Surface(Modifier.align(Alignment.Center).keepTaps(), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Promote to", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                PromotionChoices(color, onPick)
            }
        }
    }
}

@Composable
private fun PromotionChoices(color: Color, onPick: (PieceType?) -> Unit) {
    val pieces = rememberPieceSet()
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(12.dp)) {
            for (t in listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)) {
                Box(
                    Modifier.padding(4.dp).size(76.dp)
                        .background(Palette.lightSquare, RoundedCornerShape(6.dp))
                        .clickable { onPick(t) }
                ) {
                    Image(pieces.getValue(Piece(color, t).code), t.displayName, Modifier.size(76.dp))
                }
            }
        }
    }
}

/** Pieces taken from [victim] over [moves], en passant included, in display order (pawns first). */
fun capturedPieces(moves: List<dev.chessfriend.core.MoveRecord>, victim: Color): List<PieceType> =
    moves.mapNotNull { m ->
        m.captured ?: if (m.piece.type == PieceType.PAWN && m.move.from.file != m.move.to.file) Piece(m.color.opposite, PieceType.PAWN) else null
    }
        .filter { it.color == victim }
        .map { it.type }
        .sortedBy { listOf(PieceType.PAWN, PieceType.KNIGHT, PieceType.BISHOP, PieceType.ROOK, PieceType.QUEEN, PieceType.KING).indexOf(it) }

/**
 * [board] between two wooden edges, [rim] tall each, that hold the pieces each player has
 * taken: [topColor]'s above, the other's below. Nothing is clipped, so a dragged piece can leave the board.
 */
@Composable
fun RimmedBoard(
    moves: List<dev.chessfriend.core.MoveRecord>,
    topColor: Color,
    rim: Dp,
    modifier: Modifier = Modifier,
    board: @Composable () -> Unit,
) {
    Column(modifier.boardRim(rim)) {
        val captured = Modifier.fillMaxWidth().height(rim).padding(horizontal = 5.dp, vertical = 2.dp)
        CapturedStrip(moves, topColor, captured)
        board()
        CapturedStrip(moves, topColor.opposite, captured)
    }
}

/**
 * The two edges, rounded on the outside. They reach a little under the board: the phone
 * rounds its position to whole pixels, and a gap would show between them.
 */
private fun Modifier.boardRim(height: Dp): Modifier = drawBehind {
    val band = height.toPx() + 1.dp.toPx()
    val corner = CornerRadius(5.dp.toPx())
    val edges = Path().apply {
        addRoundRect(RoundRect(Rect(0f, 0f, size.width, band), topLeft = corner, topRight = corner))
        addRoundRect(RoundRect(Rect(0f, size.height - band, size.width, size.height), bottomLeft = corner, bottomRight = corner))
    }
    drawPath(edges, Palette.boardRim)
}

/** A strip of small pieces [captor] has taken, grouped by type (pieces of a group overlap). */
@Composable
fun CapturedStrip(moves: List<dev.chessfriend.core.MoveRecord>, captor: Color, modifier: Modifier = Modifier) {
    val pieces = rememberPieceSet()
    val taken = remember(moves) { capturedPieces(moves, captor.opposite) }
    BoxWithConstraints(modifier) {
        val pieceSize = maxHeight
        val step = pieceSize * 0.5f       // next piece of the same type
        val groupStep = pieceSize * 1.05f // first piece of a new type
        var x = 0.dp
        taken.forEachIndexed { i, type ->
            if (i > 0) x += if (taken[i - 1] == type) step else groupStep
            Image(
                pieces.getValue(Piece(captor.opposite, type).code), type.displayName,
                Modifier.offset(x = x).size(pieceSize),
            )
        }
    }
}
