package dev.chessfriend.engine

import dev.chessfriend.core.UciMove

/**
 * Engine score from the point of view of the side to move, as UCI reports it.
 * Exactly one of [cp] and [mate] is set. `mate = 0` means the side to move is
 * already mated.
 */
data class Score(val cp: Int? = null, val mate: Int? = null) {
    init {
        require((cp == null) != (mate == null)) { "Score needs exactly one of cp or mate" }
    }

    operator fun unaryMinus(): Score = if (mate != null) Score(mate = -mate) else Score(cp = -cp!!)

    /** Collapses mate scores into a large centipawn value, for sorting and win%. */
    fun toCentipawns(): Int = when {
        cp != null -> cp
        mate!! > 0 -> MATE_CP - mate * 10
        mate < 0 -> -MATE_CP - mate * 10
        else -> -MATE_CP
    }

    companion object {
        const val MATE_CP = 100_000
    }
}

/** One principal variation from a search. */
data class EngineLine(
    /** 1-based MultiPV index. */
    val rank: Int,
    val depth: Int,
    val score: Score,
    val pv: List<UciMove>,
) {
    val firstMove: UciMove? get() = pv.firstOrNull()
}

data class EngineAnalysis(
    val fen: String,
    val depth: Int,
    /** Best first; empty when the side to move has no legal moves. */
    val lines: List<EngineLine>,
    val bestMove: UciMove?,
)

data class SearchLimits(
    val depth: Int? = 18,
    val movetimeMs: Long? = null,
    val nodes: Long? = null,
) {
    fun toGoCommand(): String = buildString {
        append("go")
        depth?.let { append(" depth ").append(it) }
        movetimeMs?.let { append(" movetime ").append(it) }
        nodes?.let { append(" nodes ").append(it) }
        if (depth == null && movetimeMs == null && nodes == null) append(" depth 18")
    }
}

/** Playing strength for an opponent engine; null means full strength. */
data class Strength(val elo: Int)

data class EngineOptions(
    val threads: Int = 2,
    val hashMb: Int = 128,
)

/**
 * What the rest of the app needs from a chess engine. The UCI implementation
 * is [UciEngine]; tests use fakes.
 */
interface ChessEngine : AutoCloseable {
    val name: String

    suspend fun analyse(fen: String, limits: SearchLimits, multiPv: Int = 1): EngineAnalysis

    /** A move to play, optionally at reduced [strength]. */
    suspend fun bestMove(fen: String, limits: SearchLimits, strength: Strength? = null): UciMove?

    /** Clears hash tables between unrelated games. */
    suspend fun newGame()
}

class EngineException(message: String, cause: Throwable? = null) : Exception(message, cause)
