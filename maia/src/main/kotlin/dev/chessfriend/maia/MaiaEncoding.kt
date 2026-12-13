package dev.chessfriend.maia

import dev.chessfriend.core.Color
import dev.chessfriend.core.PieceType
import dev.chessfriend.core.Position
import dev.chessfriend.core.Square
import dev.chessfriend.core.UciMove

/**
 * How Maia-3 sees a board and numbers its moves, as in the official code
 * (CSSLab/maia3, dataset.py and utils.py). It always looks from the side to
 * move: with Black to move the board is mirrored top to bottom and the colours
 * swapped, so its own pawns always go up the board.
 */
internal object MaiaEncoding {
    const val SQUARES = 64
    const val CHANNELS = 12
    /** 64 x 64 from-to pairs, then 8 x 8 x 4 promotions. */
    const val MOVES = SQUARES * SQUARES + 8 * 8 * 4

    private val pieces = listOf(PieceType.PAWN, PieceType.KNIGHT, PieceType.BISHOP, PieceType.ROOK, PieceType.QUEEN, PieceType.KING)
    private val promotions = listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)

    /** One-hot pieces per square (a1, b1, ... h8): the mover's six types, then the opponent's. */
    fun board(position: Position): FloatArray {
        val mover = position.sideToMove
        val out = FloatArray(SQUARES * CHANNELS)
        for ((square, piece) in position.pieces()) {
            val channel = pieces.indexOf(piece.type) + if (piece.color == mover) 0 else pieces.size
            out[index(square, mover) * CHANNELS + channel] = 1f
        }
        return out
    }

    /** Where [move] by [mover] sits in the network's output. */
    fun moveIndex(move: UciMove, mover: Color): Int {
        val promotion = move.promotion ?: return index(move.from, mover) * SQUARES + index(move.to, mover)
        return SQUARES * SQUARES + (move.from.file * 8 + move.to.file) * promotions.size + promotions.indexOf(promotion)
    }

    private fun index(square: Square, mover: Color): Int =
        (if (mover == Color.WHITE) square.rank else 7 - square.rank) * 8 + square.file
}
