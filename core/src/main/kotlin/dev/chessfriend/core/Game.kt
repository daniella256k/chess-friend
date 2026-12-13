package dev.chessfriend.core

import com.github.bhlangonijr.chesslib.Board
import java.time.LocalDate
import java.util.Locale

/**
 * A game in progress: a start position plus the moves played. Not thread
 * safe; the UI owns one and mutates it on its own thread.
 *
 * Kept deliberately small: everything about a single position lives in
 * [Position], everything about evaluation lives in the analysis module.
 */
class Game(val startFen: String = START_FEN) {
    private val board = Board().also { it.loadFromFen(startFen) }
    private val _moves = mutableListOf<MoveRecord>()

    val moves: List<MoveRecord> get() = _moves
    val position: Position get() = Position(board.fen)
    val sideToMove: Color get() = board.sideToMove.toColor()
    val lastMove: MoveRecord? get() = _moves.lastOrNull()

    /** Positions from the start to now: `positions[0]` is the start, `positions[n]` follows move n. */
    val positions: List<Position>
        get() = listOf(Position(startFen)) + _moves.map { Position(it.fenAfter) }

    val status: GameStatus
        get() {
            val base = position.status
            if (base != GameStatus.Ongoing) return base
            return if (board.isRepetition(3)) GameStatus.Draw("threefold repetition") else GameStatus.Ongoing
        }

    /**
     * Plays a move if it is legal; returns its record, or null when illegal.
     * Draws don't stop it: real games often go on past a repetition nobody
     * claimed. Callers check [status] before letting anyone move.
     */
    fun play(move: UciMove): MoveRecord? {
        val side = board.sideToMove
        val cm = move.toC(side)
        if (!board.legalMoves().contains(cm)) return null
        val before = Position(board.fen)
        val piece = before.pieceAt(move.from) ?: return null
        val captured = before.pieceAt(move.to)
            ?: if (piece.type == PieceType.PAWN && move.from.file != move.to.file) {
                // en passant: the captured pawn is beside the destination
                Piece(piece.color.opposite, PieceType.PAWN)
            } else null
        val san = before.san(move)
        board.doMove(cm)
        val record = MoveRecord(
            ply = _moves.size,
            color = side.toColor(),
            move = move,
            san = san,
            fenBefore = before.fen,
            fenAfter = board.fen,
            piece = piece,
            captured = captured,
        )
        _moves += record
        return record
    }

    fun play(uci: String): MoveRecord? = runCatching { UciMove.parse(uci) }.getOrNull()?.let { play(it) }

    /** Plays a move given in SAN (`Nf3`, `exd5`, `O-O`). */
    fun playSan(san: String): MoveRecord? = position.parseSan(san)?.let { play(it) }

    fun undo(): MoveRecord? {
        val last = _moves.removeLastOrNull() ?: return null
        board.undoMove()
        return last
    }

    /** Movetext only, e.g. `1. e4 e5 2. Nf3 Nc6`. */
    fun movetext(): String = buildString {
        for (record in _moves) {
            if (record.color == Color.WHITE) append(record.moveNumber).append(". ")
            else if (record.ply == 0) append(record.moveNumber).append("... ")
            append(record.san).append(' ')
        }
    }.trim()

    /** The whole game as PGN. Ratings are left out when not given; an unknown [date] becomes question marks, as PGN wants. */
    fun pgn(
        white: String = "Player",
        black: String = "Opponent",
        date: LocalDate? = null,
        whiteElo: Int? = null,
        blackElo: Int? = null,
    ): String {
        val result = when (val s = status) {
            is GameStatus.Checkmate -> if (s.winner == Color.WHITE) "1-0" else "0-1"
            GameStatus.Stalemate, is GameStatus.Draw -> "1/2-1/2"
            GameStatus.Ongoing -> "*"
        }
        val day = date?.let { "%04d.%02d.%02d".format(Locale.ROOT, it.year, it.monthValue, it.dayOfMonth) } ?: "????.??.??"
        return buildString {
            append("[Event \"Chess Friend game\"]\n[Site \"?\"]\n[Date \"$day\"]\n[Round \"?\"]\n")
            append("[White \"$white\"]\n[Black \"$black\"]\n[Result \"$result\"]\n")
            whiteElo?.let { append("[WhiteElo \"$it\"]\n") }
            blackElo?.let { append("[BlackElo \"$it\"]\n") }
            if (startFen != START_FEN) append("[SetUp \"1\"]\n[FEN \"$startFen\"]\n")
            append('\n').append(movetext()).append(' ').append(result).append('\n')
        }
    }
}
