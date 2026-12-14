package dev.chessfriend.core

/** What [Pgn.parse] made of some text. */
sealed interface PgnResult {
    /** The whole game, played out to its last move. */
    data class Loaded(val game: Game) : PgnResult

    /** Why it can't be loaded, worded for the player. */
    data class Problem(val message: String) : PgnResult
}

/**
 * Reads PGN as people paste it: bare moves are enough, and tags, move numbers,
 * comments, variations, glyphs (`$1`, `!?`) and clock times are all optional.
 * Only the main line is kept, and only the first game when there are several.
 *
 * All or nothing: one move that can't be played is a [PgnResult.Problem]
 * naming it, never a game cut short without saying so.
 */
object Pgn {
    private val TAG = Regex("""\[\s*(\w+)\s+"((?:\\.|[^"\\])*)"\s*\]""")
    private val RESULTS = setOf("1-0", "0-1", "1/2-1/2", "½-½", "*")
    private val MOVE_NUMBER = Regex("""^\d*[.…]+|^\d+$""")
    /** Judgements standing apart from their move, such as `!?` or `+-`. Not `--`, which is a null move. */
    private val GLYPH = Regex("""^(?!--)[!?+\-=/±∓⩲⩱∞□]+$""")
    private val FIGURINES = mapOf(
        '♔' to "K", '♕' to "Q", '♖' to "R", '♗' to "B", '♘' to "N", '♙' to "",
        '♚' to "K", '♛' to "Q", '♜' to "R", '♝' to "B", '♞' to "N", '♟' to "",
    )
    private val STANDARD_VARIANTS = setOf("", "standard", "chess", "normal", "from position")

    fun parse(text: String): PgnResult {
        val (tags, moves, finalResult) = firstGame(text.removePrefix("\uFEFF"))

        val variant = tags["variant"].orEmpty()
        if (variant.lowercase() !in STANDARD_VARIANTS) return PgnResult.Problem("$variant games aren't supported.")

        val fen = tags["fen"]?.takeIf { it.isNotBlank() }
        val start = if (fen == null) START_FEN else cleanFen(fen) ?: return PgnResult.Problem("The start position (FEN tag) isn't valid.")
        if (moves.isEmpty() && fen == null) return PgnResult.Problem("No moves found.")

        val game = Game(start)
        for (san in moves) {
            if (!Position.looksLikeSan(san)) return PgnResult.Problem("Couldn't read “${san.take(20)}” as a move.")
            if (game.playSan(san) == null) {
                val number = game.position.fullMoveNumber.toString() + if (game.sideToMove == Color.WHITE) "." else "..."
                return PgnResult.Problem("$number $san isn't a legal move.")
            }
        }
        fun tag(name: String) = tags[name]?.replace(Regex("\\s+"), " ")?.trim()?.take(100)?.takeIf { it.isNotEmpty() && it.any { c -> c !in "?-." } }
        fun elo(name: String) = tag(name)?.toIntOrNull()?.takeIf { it > 0 }
        game.source = GameSource(
            game.moves.size, tag("white"), tag("black"), elo("whiteelo"), elo("blackelo"),
            tag("event"), tag("site"), tag("date"), tag("round"),
        )
        game.ending = ending(game, finalResult ?: tags["result"]?.trim(), tags["termination"].orEmpty())
        return PgnResult.Loaded(game)
    }

    /** How [game] ended by its [result], when the final position doesn't already say so. */
    private fun ending(game: Game, result: String?, termination: String): GameStatus.Decided? {
        if (game.moves.isEmpty()) return null
        val status = game.status
        val how = when {
            Regex("resign", RegexOption.IGNORE_CASE) in termination -> EndReason.RESIGNATION
            Regex("\\btime", RegexOption.IGNORE_CASE) in termination -> EndReason.TIME
            Regex("abandon", RegexOption.IGNORE_CASE) in termination -> EndReason.ABANDONMENT
            Regex("agree", RegexOption.IGNORE_CASE) in termination -> EndReason.AGREEMENT
            else -> null
        }
        return when (result) {
            "1-0", "0-1" ->
                if (status is GameStatus.Checkmate || status == GameStatus.Stalemate) null
                else GameStatus.Decided(if (result == "1-0") Color.WHITE else Color.BLACK, how)
            "1/2-1/2", "½-½" -> if (status.isOver) null else GameStatus.Decided(null, how)
            else -> null
        }
    }

    /** The first game's tags (lowercase names), main-line moves as written, without numbers or glyphs, and the result after them (null for `*`). */
    private fun firstGame(text: String): Triple<Map<String, String>, List<String>, String?> {
        val tags = mutableMapOf<String, String>()
        val moves = mutableListOf<String>()
        var result: String? = null
        var depth = 0 // inside this many variations
        var i = 0
        fun skipPast(end: Char) { i = text.indexOf(end, i).let { if (it < 0) text.length else it + 1 } }

        while (i < text.length) {
            val c = text[i]
            when {
                c == '{' -> skipPast('}')
                c == ';' -> skipPast('\n')
                // A line starting with % is an escape for other programs.
                c == '%' && (i == 0 || text[i - 1] == '\n') -> skipPast('\n')
                c == '(' -> { depth++; i++ }
                c == ')' -> { depth = (depth - 1).coerceAtLeast(0); i++ }
                c == '[' -> {
                    // Tags after moves belong to the next game.
                    if (moves.isNotEmpty()) break
                    val tag = TAG.matchAt(text, i)
                    if (tag == null) skipPast(']')
                    else {
                        tags.putIfAbsent(tag.groupValues[1].lowercase(), tag.groupValues[2].replace(Regex("""\\(.)"""), "$1"))
                        i = tag.range.last + 1
                    }
                }
                c.isWhitespace() || c in "}]" -> i++
                else -> {
                    val from = i
                    while (i < text.length && !text[i].isWhitespace() && text[i] !in "{}()[];") i++
                    if (depth > 0) continue
                    val token = text.substring(from, i)
                    if (token in RESULTS) {
                        result = token.takeIf { it != "*" }
                        break
                    }
                    val move = token.replace(MOVE_NUMBER, "").substringBefore('$')
                    if (move.isEmpty() || GLYPH.matches(move) || move == "e.p.") continue
                    moves += move.map { FIGURINES[it] ?: it.toString() }.joinToString("")
                }
            }
        }
        return Triple(tags, moves, result)
    }

    /**
     * [fen] made complete and safe for the engine, or null when it isn't a
     * usable position: Stockfish may crash on those.
     */
    private fun cleanFen(fen: String): String? {
        val parts = fen.trim().split(Regex("\\s+"))
        val rows = parts[0].split('/')
        if (rows.size != 8) return null
        // Eight rows of eight, a space for each empty square; board[0] is the eighth rank.
        val board = rows.map { row -> row.map { if (it in '1'..'8') " ".repeat(it - '0') else it.toString() }.joinToString("") }
        if (board.any { it.length != 8 }) return null
        val all = board.joinToString("")
        if (all.any { it !in " KQRBNPkqrbnp" }) return null
        if (all.count { it == 'K' } != 1 || all.count { it == 'k' } != 1) return null
        if (all.count { it in "KQRBNP" } > 16 || all.count { it in "kqrbnp" } > 16) return null
        if ((board[0] + board[7]).any { it == 'P' || it == 'p' }) return null

        val side = parts.getOrElse(1) { "w" }
        if (side != "w" && side != "b") return null
        val castling = parts.getOrElse(2) { "-" }.filter {
            when (it) {
                'K' -> board[7][4] == 'K' && board[7][7] == 'R'
                'Q' -> board[7][4] == 'K' && board[7][0] == 'R'
                'k' -> board[0][4] == 'k' && board[0][7] == 'r'
                'q' -> board[0][4] == 'k' && board[0][0] == 'r'
                else -> false
            }
        }.ifEmpty { "-" }
        // Only a square that a pawn has just passed over.
        val enPassant = parts.getOrElse(3) { "-" }.takeIf { sq ->
            if (side == "w") sq.matches(Regex("[a-h]6")) && board[3][sq[0] - 'a'] == 'p'
            else sq.matches(Regex("[a-h]3")) && board[4][sq[0] - 'a'] == 'P'
        } ?: "-"
        val halfMoves = parts.getOrNull(4)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val number = parts.getOrNull(5)?.toIntOrNull()?.coerceAtLeast(1) ?: 1

        // The side that just moved can't have left its king in check.
        val otherSide = if (side == "w") "b" else "w"
        if (runCatching { Position("${parts[0]} $otherSide - - 0 1").isCheck }.getOrDefault(true)) return null
        return "${parts[0]} $side $castling $enPassant $halfMoves $number"
    }
}
