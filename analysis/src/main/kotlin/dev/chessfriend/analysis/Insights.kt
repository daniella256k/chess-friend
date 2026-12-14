package dev.chessfriend.analysis

import dev.chessfriend.core.Color
import dev.chessfriend.core.GameStatus
import dev.chessfriend.core.Material
import dev.chessfriend.core.MoveRecord
import dev.chessfriend.core.Threat
import dev.chessfriend.core.UciMove
import dev.chessfriend.engine.Score
import kotlin.math.abs
import kotlin.math.exp

/**
 * An evaluation from White's point of view, the way chess players write it:
 * `+0.85` is good for White, `-2.40` good for Black, `#3` White mates in 3.
 */
data class Eval(
    val score: Score,
    /** Set when the position is checkmate: the side that delivered it. */
    val matedBy: Color? = null,
) {
    val centipawns: Int get() = forColor(Color.WHITE).toCentipawns()

    /**
     * The score from [color]'s point of view. A finished mate is reported as
     * mate-in-1 for the winner, so win% and centipawn math treat it as decided.
     */
    fun forColor(color: Color): Score {
        if (matedBy != null) return Score(mate = if (color == matedBy) 1 else -1)
        return if (color == Color.WHITE) score else -score
    }

    fun display(): String {
        val mate = score.mate
        return when {
            matedBy != null -> if (matedBy == Color.WHITE) "1-0" else "0-1"
            mate == 0 -> "#"
            mate != null -> if (mate > 0) "#$mate" else "#-${abs(mate)}"
            else -> {
            val pawns = score.cp!! / 100.0
            (if (pawns >= 0) "+" else "") + "%.2f".format(java.util.Locale.ROOT, pawns)
            }
        }
    }

    /** Plain-words verdict, useful for beginners and for the LLM. */
    fun verdict(): String {
        if (matedBy != null) return "checkmate, ${matedBy.displayName} wins"
        score.mate?.let { m ->
            return when {
                m > 0 -> "White has a forced mate in $m"
                m < 0 -> "Black has a forced mate in ${abs(m)}"
                else -> "checkmate"
            }
        }
        val cp = score.cp!!
        val side = if (cp >= 0) "White" else "Black"
        return when (abs(cp)) {
            in 0..30 -> "roughly equal"
            in 31..90 -> "$side is slightly better"
            in 91..200 -> "$side is clearly better"
            in 201..500 -> "$side is winning"
            else -> "$side is completely winning"
        }
    }

    companion object {
        /** From a UCI score, which is relative to the side to move. */
        fun fromEngine(score: Score, sideToMove: Color): Eval = Eval(if (sideToMove == Color.WHITE) score else -score)
    }
}

object WinChance {
    /**
     * Lichess's centipawn to win% model (0..100, for the side the score
     * favours). Classifying by win% drop instead of raw centipawns means a
     * 200cp slip at +8 (still winning) isn't called a blunder.
     */
    fun of(score: Score): Double {
        score.mate?.let { return if (it > 0) 100.0 else if (it < 0) 0.0 else 0.0 }
        val cp = score.cp!!.coerceIn(-1000, 1000)
        return 50 + 50 * (2 / (1 + exp(-0.00368208 * cp)) - 1)
    }
}

enum class MoveClass(val label: String, val symbol: String) {
    BEST("best move", ""),
    EXCELLENT("excellent", ""),
    GOOD("good", ""),
    INACCURACY("inaccuracy", "?!"),
    MISTAKE("mistake", "?"),
    BLUNDER("blunder", "??"),
}

/** Win% drops (from the mover's side) at which a move earns each label. */
data class ClassificationThresholds(
    val excellent: Double = 2.0,
    val inaccuracy: Double = 10.0,
    val mistake: Double = 20.0,
    val blunder: Double = 30.0,
)

enum class GamePhase { OPENING, MIDDLEGAME, ENDGAME }

/** One engine line, ready to show a human: SAN moves and a White-POV eval. */
data class LineInsight(
    val rank: Int,
    val firstMove: UciMove?,
    val san: List<String>,
    val eval: Eval,
    val depth: Int,
    /** The moves behind [san], to play the line on a board. */
    val moves: List<UciMove> = emptyList(),
)

/** Everything we know about a position before any LLM gets involved. */
data class PositionInsight(
    val fen: String,
    val sideToMove: Color,
    /** Null when the engine is unavailable or the game is over without a score. */
    val eval: Eval?,
    val lines: List<LineInsight>,
    val material: Material,
    val phase: GamePhase,
    val inCheck: Boolean,
    val status: GameStatus,
    /** Pieces of the side to move that are attacked (opponent threats). */
    val threatsToMover: List<Threat>,
    /** Pieces of the side that just moved that are attacked by the side to move. */
    val threatsToOpponent: List<Threat>,
    val depth: Int,
)

/** The verdict on one move, computed by comparing the positions around it. */
data class MoveInsight(
    val move: MoveRecord,
    val before: PositionInsight,
    val after: PositionInsight,
    /** Win% for the mover before and after the move. */
    val winBefore: Double,
    val winAfter: Double,
    val classification: MoveClass,
    /** The engine's top choice in the position before the move, in SAN. */
    val bestMoveSan: String?,
    /** 1-based rank of the played move among the engine's lines, if it was one of them. */
    val playedRank: Int?,
    /** Mover-POV centipawn loss vs the best line (0 when best). Mate scores are clamped. */
    val centipawnLoss: Int,
) {
    val winDrop: Double get() = (winBefore - winAfter).coerceAtLeast(0.0)
    val isBest: Boolean get() = playedRank == 1
}
