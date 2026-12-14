package dev.chessfriend.core

/**
 * The chess vocabulary the rest of the app speaks. chesslib stays an
 * implementation detail of this module: nothing outside `core` imports it,
 * so the rules library could be swapped without touching the engine, coach
 * or UI code.
 */
enum class Color {
    WHITE, BLACK;

    val opposite: Color get() = if (this == WHITE) BLACK else WHITE
    val displayName: String get() = if (this == WHITE) "White" else "Black"
}

enum class PieceType(val letter: Char, val value: Int, val displayName: String) {
    PAWN('P', 1, "pawn"),
    KNIGHT('N', 3, "knight"),
    BISHOP('B', 3, "bishop"),
    ROOK('R', 5, "rook"),
    QUEEN('Q', 9, "queen"),
    KING('K', 0, "king");
}

data class Piece(val color: Color, val type: PieceType) {
    /** Short code used for assets and debugging, e.g. `wK`, `bP`. */
    val code: String get() = "${if (color == Color.WHITE) 'w' else 'b'}${type.letter}"

    /** FEN letter: uppercase for White. */
    val fenChar: Char get() = if (color == Color.WHITE) type.letter else type.letter.lowercaseChar()

    override fun toString(): String = "${color.displayName} ${type.displayName}"
}

/** Board square, `file` 0..7 (a..h) and `rank` 0..7 (1..8). */
data class Square(val file: Int, val rank: Int) {
    init {
        require(file in 0..7 && rank in 0..7) { "Square out of range: $file,$rank" }
    }

    val name: String get() = "${'a' + file}${rank + 1}"
    val isLight: Boolean get() = (file + rank) % 2 == 1

    override fun toString(): String = name

    companion object {
        val all: List<Square> = (0..7).flatMap { rank -> (0..7).map { file -> Square(file, rank) } }

        fun parse(name: String): Square {
            require(name.length == 2) { "Bad square: $name" }
            return Square(name[0].lowercaseChar() - 'a', name[1] - '1')
        }
    }
}

/** A move in UCI notation (`e2e4`, `e7e8q`). */
data class UciMove(val from: Square, val to: Square, val promotion: PieceType? = null) {
    val uci: String get() = from.name + to.name + (promotion?.letter?.lowercaseChar() ?: "")

    override fun toString(): String = uci

    companion object {
        fun parse(uci: String): UciMove {
            require(uci.length == 4 || uci.length == 5) { "Bad UCI move: $uci" }
            val promo = if (uci.length == 5) {
                PieceType.entries.firstOrNull { it.letter == uci[4].uppercaseChar() }
                    ?: throw IllegalArgumentException("Bad promotion in $uci")
            } else null
            return UciMove(Square.parse(uci.substring(0, 2)), Square.parse(uci.substring(2, 4)), promo)
        }
    }
}

sealed interface GameStatus {
    data object Ongoing : GameStatus
    data class Checkmate(val winner: Color) : GameStatus
    data object Stalemate : GameStatus
    data class Draw(val reason: String) : GameStatus
    /** Ended by the players, not by the position: resigned, out of time, agreed. A draw when [winner] is null. */
    data class Decided(val winner: Color?, val how: EndReason? = null) : GameStatus

    val isOver: Boolean get() = this != Ongoing

    fun describe(): String = when (this) {
        Ongoing -> "in progress"
        is Checkmate -> "checkmate, ${winner.displayName} wins"
        Stalemate -> "stalemate (draw)"
        is Draw -> "draw by $reason"
        is Decided -> listOfNotNull(winner?.let { "${it.displayName} wins" } ?: "draw", how?.phrase).joinToString(" ")
    }
}

/** How a game ended when the position doesn't show it. */
enum class EndReason(val phrase: String) {
    RESIGNATION("by resignation"),
    TIME("on time"),
    ABANDONMENT("by abandonment"),
    AGREEMENT("by agreement"),
}

/** Where a pasted game came from, as its PGN tags say. Null is for what they don't. */
data class GameSource(
    /** How many of the game's first moves were pasted; any after that were played in the app. */
    val plies: Int,
    val white: String? = null,
    val black: String? = null,
    val whiteElo: Int? = null,
    val blackElo: Int? = null,
    val event: String? = null,
    val site: String? = null,
    val date: String? = null,
    val round: String? = null,
) {
    fun name(color: Color): String? = if (color == Color.WHITE) white else black
    fun elo(color: Color): Int? = if (color == Color.WHITE) whiteElo else blackElo
}

/** One played move, with everything later layers need to explain it. */
data class MoveRecord(
    /** 0-based half-move index in the game. */
    val ply: Int,
    val color: Color,
    val move: UciMove,
    val san: String,
    val fenBefore: String,
    val fenAfter: String,
    val piece: Piece,
    val captured: Piece?,
) {
    /** Full move number as written in PGN (1. e4 e5 2. Nf3 ...), counted from the start position's own. */
    val moveNumber: Int get() = fenBefore.split(' ').getOrNull(5)?.toIntOrNull() ?: (ply / 2 + 1)

    /** `14. Bxf7+` or `14... Kxf7`. */
    val numberedSan: String get() = if (color == Color.WHITE) "$moveNumber. $san" else "$moveNumber... $san"
}

const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
