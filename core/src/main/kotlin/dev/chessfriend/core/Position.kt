package dev.chessfriend.core

import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.move.Move
import com.github.bhlangonijr.chesslib.move.MoveList
import com.github.bhlangonijr.chesslib.PieceType as CPieceType
import com.github.bhlangonijr.chesslib.Piece as CPiece
import com.github.bhlangonijr.chesslib.Square as CSquare

/** A piece under attack, as seen from its owner's side. */
data class Threat(
    val square: Square,
    val piece: Piece,
    /** Value of the cheapest attacker. */
    val cheapestAttacker: Int,
    val defended: Boolean,
) {
    /** Undefended, or attacked by something worth less than itself. */
    val isHanging: Boolean get() = !defended || cheapestAttacker < piece.type.value
}

data class Material(val white: Int, val black: Int) {
    /** Positive when White is ahead, in pawns. */
    val balance: Int get() = white - black
}

/**
 * An immutable snapshot of one position, built from FEN. Cheap enough to
 * create freely; all queries run on a private chesslib board.
 */
class Position(val fen: String = START_FEN) {
    private val board: Board = Board().also { it.loadFromFen(fen) }

    val sideToMove: Color get() = board.sideToMove.toColor()
    val isCheck: Boolean get() = board.isKingAttacked

    /** Mate/stalemate/insufficient material/50-move. Repetition needs history: see [Game.status]. */
    val status: GameStatus
        get() = when {
            board.isMated -> GameStatus.Checkmate(sideToMove.opposite)
            board.isStaleMate -> GameStatus.Stalemate
            board.isInsufficientMaterial -> GameStatus.Draw("insufficient material")
            halfMoveClock >= 100 -> GameStatus.Draw("the fifty-move rule")
            else -> GameStatus.Ongoing
        }

    val halfMoveClock: Int get() = fen.split(' ').getOrNull(4)?.toIntOrNull() ?: 0
    val fullMoveNumber: Int get() = fen.split(' ').getOrNull(5)?.toIntOrNull() ?: 1

    fun pieceAt(square: Square): Piece? = board.getPiece(square.toC()).toPiece()

    fun pieces(): Map<Square, Piece> =
        Square.all.mapNotNull { sq -> pieceAt(sq)?.let { sq to it } }.toMap()

    fun legalMoves(): List<UciMove> = board.legalMoves().map { it.toUci() }

    fun legalMovesFrom(square: Square): List<UciMove> = legalMoves().filter { it.from == square }

    fun isLegal(move: UciMove): Boolean = legalMoves().contains(move)

    /** SAN for a single legal move from this position. */
    fun san(move: UciMove): String = sanLine(listOf(move)).first()

    /**
     * The legal move [san] stands for, or null when there is none or it could
     * be several. Forgiving about style: `0-0`, `e8Q`, `Ng1f3` and `e2-e4` are
     * fine too, and check marks and `!?` are ignored.
     */
    fun parseSan(san: String): UciMove? {
        val text = san.trimEnd(*SAN_SUFFIXES)
        if (CASTLING.matches(text)) {
            val toFile = if (text.length == 3) 6 else 2
            return legalMoves().singleOrNull { it.from.file == 4 && it.to.file == toFile && pieceAt(it.from)?.type == PieceType.KING }
        }
        val (piece, file, rank, to, promotion) = SAN.matchEntire(text)?.destructured ?: return null
        val type = PieceType.entries.first { it.letter == (piece.firstOrNull() ?: 'P') }
        val target = Square.parse(to)
        return legalMoves().singleOrNull {
            it.to == target && it.promotion?.letter == promotion.firstOrNull() &&
                (file.isEmpty() || it.from.file == file[0] - 'a') &&
                (rank.isEmpty() || it.from.rank == rank[0] - '1') &&
                pieceAt(it.from)?.type == type
        }
    }

    /**
     * Converts a line of UCI moves (an engine PV) to SAN, stopping at the
     * first move that is not legal, so a truncated or garbled PV never throws.
     */
    fun sanLine(moves: List<UciMove>): List<String> {
        if (moves.isEmpty()) return emptyList()
        val list = MoveList(fen)
        val probe = Board().also { it.loadFromFen(fen) }
        for (m in moves) {
            val cm = m.toC(probe.sideToMove)
            if (!probe.legalMoves().contains(cm)) break
            probe.doMove(cm)
            list.add(cm)
        }
        return if (list.isEmpty()) emptyList() else list.toSanArray().toList()
    }

    /** Position after a legal move. */
    fun after(move: UciMove): Position {
        val probe = Board().also { it.loadFromFen(fen) }
        val cm = move.toC(probe.sideToMove)
        require(probe.legalMoves().contains(cm)) { "Illegal move $move in $fen" }
        probe.doMove(cm)
        return Position(probe.fen)
    }

    fun material(): Material {
        var white = 0
        var black = 0
        for ((_, piece) in pieces()) {
            if (piece.color == Color.WHITE) white += piece.type.value else black += piece.type.value
        }
        return Material(white, black)
    }

    /**
     * Pieces of [color] that the opponent attacks, with whether they are
     * defended and the value of the cheapest attacker. Kings are left out
     * (that's check).
     *
     * Partly pin-aware: when the attacking side is the side to move, an
     * attacker counts only if it has a legal capture onto the target, so a
     * pinned attacker (or any capture that would leave its king in check) is
     * dropped. When the attacked side is to move, attackers are counted
     * statically, pins included. Defenders are always counted statically,
     * and x-rays are ignored in both directions. Fine for "you left your
     * knight hanging" style hints, not a substitute for the engine.
     */
    fun threatsAgainst(color: Color): List<Threat> {
        val result = mutableListOf<Threat>()
        val attackerToMove = sideToMove == color.opposite
        val legalCaptures = if (attackerToMove) legalMoves() else emptyList()
        for ((square, piece) in pieces()) {
            if (piece.color != color || piece.type == PieceType.KING) continue
            val csq = square.toC()
            val attackers = squaresIn(board.squareAttackedBy(csq, color.opposite.toSide()))
                .filter { from -> !attackerToMove || legalCaptures.any { it.from == from && it.to == square } }
            if (attackers.isEmpty()) continue
            val cheapest = attackers.minOf { pieceAt(it)?.type?.value ?: 0 }
            val defended = board.squareAttackedBy(csq, color.toSide()) != 0L
            result += Threat(square, piece, cheapest, defended)
        }
        return result.sortedByDescending { it.piece.type.value }
    }

    /** Text diagram, White at the bottom, with coordinates. LLMs read this better than FEN. */
    fun ascii(): String = buildString {
        for (rank in 7 downTo 0) {
            append(rank + 1).append(" |")
            for (file in 0..7) {
                append(' ').append(pieceAt(Square(file, rank))?.fenChar ?: '.')
            }
            append('\n')
        }
        append("    a b c d e f g h")
    }

    /** One line per side: `White: Kg1, Qd1, Ra1, ...`. */
    fun pieceList(): String = Color.entries.joinToString("\n") { color ->
        val own = pieces().filterValues { it.color == color }
            .entries.sortedWith(compareBy({ order(it.value.type) }, { it.key.file }, { it.key.rank }))
            .joinToString(", ") { (sq, p) -> (if (p.type == PieceType.PAWN) "" else p.type.letter.toString()) + sq.name }
        "${color.displayName}: $own"
    }

    companion object {
        private val SAN_SUFFIXES = charArrayOf('+', '#', '!', '?')
        private val CASTLING = Regex("[O0]-[O0](-[O0])?")
        private val SAN = Regex("([KQRBN]?)([a-h]?)([1-8]?)[x:-]?([a-h][1-8])=?([QRBN]?)")

        /** Whether [text] is written like a move, legal or not. */
        fun looksLikeSan(text: String): Boolean = text.trimEnd(*SAN_SUFFIXES).let { CASTLING.matches(it) || SAN.matches(it) }
    }

    override fun equals(other: Any?): Boolean = other is Position && other.fen == fen
    override fun hashCode(): Int = fen.hashCode()
    override fun toString(): String = fen

    private fun order(type: PieceType) = listOf(PieceType.KING, PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT, PieceType.PAWN).indexOf(type)
}

// chesslib conversions (internal to core)

internal fun Side.toColor(): Color = if (this == Side.WHITE) Color.WHITE else Color.BLACK
internal fun Color.toSide(): Side = if (this == Color.WHITE) Side.WHITE else Side.BLACK

internal fun Square.toC(): CSquare = CSquare.valueOf(name.uppercase())

internal fun CSquare.toSquare(): Square = Square.parse(name.lowercase())

internal fun CPiece.toPiece(): Piece? {
    if (this == CPiece.NONE) return null
    val type = when (pieceType) {
        CPieceType.PAWN -> PieceType.PAWN
        CPieceType.KNIGHT -> PieceType.KNIGHT
        CPieceType.BISHOP -> PieceType.BISHOP
        CPieceType.ROOK -> PieceType.ROOK
        CPieceType.QUEEN -> PieceType.QUEEN
        CPieceType.KING -> PieceType.KING
        else -> return null
    }
    return Piece(pieceSide.toColor(), type)
}

internal fun PieceType.toC(): CPieceType = when (this) {
    PieceType.PAWN -> CPieceType.PAWN
    PieceType.KNIGHT -> CPieceType.KNIGHT
    PieceType.BISHOP -> CPieceType.BISHOP
    PieceType.ROOK -> CPieceType.ROOK
    PieceType.QUEEN -> CPieceType.QUEEN
    PieceType.KING -> CPieceType.KING
}

internal fun UciMove.toC(side: Side): Move =
    Move(from.toC(), to.toC(), promotion?.let { CPiece.make(side, it.toC()) } ?: CPiece.NONE)

internal fun Move.toUci(): UciMove = UciMove(
    from.toSquare(),
    to.toSquare(),
    promotion.takeIf { it != CPiece.NONE }?.toPiece()?.type,
)

private fun squaresIn(bitboard: Long): List<Square> {
    val out = ArrayList<Square>(4)
    var bb = bitboard
    while (bb != 0L) {
        val index = java.lang.Long.numberOfTrailingZeros(bb)
        out += Square(index % 8, index / 8)
        bb = bb and (bb - 1)
    }
    return out
}
