package dev.chessfriend.core

import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.move.MoveList

/** A named opening line, e.g. `C11 French Defense: Steinitz Variation`. */
data class Opening(val eco: String, val name: String, val pgn: String) {
    /** The opening without its variation: `French Defense`. */
    val family: String get() = name.substringBefore(':').trim()

    /** The variation after the colon, if any: `Steinitz Variation`. */
    val variation: String? get() = name.substringAfter(':', "").trim().ifEmpty { null }

    /** Plies in the defining line. */
    val plies: Int get() = pgn.split(' ').count { it.isNotBlank() && !it.endsWith('.') }

    override fun toString(): String = "$eco $name"
}

/** The opening a game has reached, and where it stands against known theory. */
data class OpeningMatch(
    val opening: Opening,
    /** Plies played when the game last stood in a named position. */
    val ply: Int,
    /** Plies played in the game now. */
    val plies: Int,
) {
    /** Plies played since the last named position: 0 while the game is still in book. */
    val pliesOutOfBook: Int get() = plies - ply
    val inBook: Boolean get() = pliesOutOfBook == 0
}

/**
 * The Lichess opening list (see `openings-README.md`), looked up by
 * position, so transpositions find the same name: `1. d4 Nf6 2. c4 e6 3. Nc3 Bb4`
 * and `1. c4 e6 2. Nc3 Nf6 3. d4 Bb4` are both the Nimzo-Indian.
 *
 * The list is loaded on first use (a few hundred milliseconds); call [preload]
 * from a background thread to keep that off the UI.
 */
object Openings {
    private val byPosition: Map<String, Opening> by lazy { load() }

    /** Number of distinct named positions. */
    val size: Int get() = byPosition.size

    fun preload() {
        byPosition.size
    }

    /** The opening named for exactly this position, if any. */
    fun at(fen: String): Opening? = byPosition[key(fen)]

    /**
     * The deepest named position the game has passed through. Positions are
     * `positions[0]` (the start) to `positions[n]` (after move n), as
     * [Game.positions] gives them. Null when the game never reached one.
     */
    fun classify(fens: List<String>): OpeningMatch? {
        for (i in fens.indices.reversed()) {
            val opening = at(fens[i]) ?: continue
            return OpeningMatch(opening, ply = i, plies = fens.size - 1)
        }
        return null
    }

    fun classify(game: Game): OpeningMatch? =
        classify(listOf(game.startFen) + game.moves.map { it.fenAfter })

    /**
     * Placement, side to move and castling rights. The en passant square and
     * the move counters are left out, so transpositions match.
     */
    private fun key(fen: String): String = fen.split(' ').take(3).joinToString(" ")

    private fun load(): Map<String, Opening> {
        val stream = Openings::class.java.getResourceAsStream("/openings.tsv")
            ?: error("openings.tsv is missing from the classpath")
        val openings = stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.drop(1).mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 3) null else Opening(parts[0], parts[1], parts[2].trim())
            }.toList()
        }
        val map = HashMap<String, Opening>(openings.size * 2)
        for (opening in openings) {
            val fen = runCatching { fenAfter(opening.pgn) }.getOrNull() ?: continue
            val k = key(fen)
            // Several lines can reach one position; the shortest names it, as Lichess does.
            val existing = map[k]
            if (existing == null || opening.plies < existing.plies) map[k] = opening
        }
        return map
    }

    private fun fenAfter(pgn: String): String {
        val san = pgn.split(' ').filter { it.isNotBlank() && !it.endsWith('.') }.joinToString(" ")
        val moves = MoveList().apply { loadFromSan(san) }
        val board = Board()
        for (move in moves) board.doMove(move)
        return board.fen
    }
}
