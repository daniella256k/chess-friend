package dev.chessfriend.analysis

import dev.chessfriend.core.GameStatus
import dev.chessfriend.core.MoveRecord
import dev.chessfriend.core.PieceType
import dev.chessfriend.core.Position
import dev.chessfriend.engine.ChessEngine
import dev.chessfriend.engine.Score
import dev.chessfriend.engine.SearchLimits
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AnalysisSettings(
    val limits: SearchLimits = SearchLimits(depth = 16),
    /** Engine lines to keep per position. */
    val multiPv: Int = 3,
    val thresholds: ClassificationThresholds = ClassificationThresholds(),
)

/**
 * Turns raw engine output into facts: evals, lines in SAN, move classes,
 * material and threats. Deterministic given the engine output, which is what
 * keeps the LLM honest: it explains these facts instead of inventing them.
 *
 * [engine] may be null (no Stockfish configured): insights then carry
 * material and threats only, and moves are not classified.
 */
class Analyzer(
    private val engine: ChessEngine?,
    var settings: AnalysisSettings = AnalysisSettings(),
) {
    private val cache = object : LinkedHashMap<String, PositionInsight>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PositionInsight>) = size > 256
    }

    val hasEngine: Boolean get() = engine != null

    /**
     * Searches run one at a time (the engine is single-threaded per process
     * anyway); checking the cache inside the lock means two callers asking
     * for the same position share one search instead of running two.
     */
    private val searchLock = Mutex()

    private fun key(fen: String) = "${settings.limits}|${settings.multiPv}|$fen"

    /** The insight for [fen] if it's already known; never searches. */
    fun cached(fen: String): PositionInsight? = synchronized(cache) { cache[key(fen)] }

    suspend fun position(fen: String): PositionInsight {
        val key = key(fen)
        synchronized(cache) { cache[key] }?.let { return it }
        return searchLock.withLock {
            synchronized(cache) { cache[key] }?.let { return@withLock it }
            computePosition(fen).also { insight -> synchronized(cache) { cache[key] = insight } }
        }
    }

    suspend fun move(record: MoveRecord): MoveInsight {
        val before = position(record.fenBefore)
        val after = position(record.fenAfter)
        val mover = record.color

        val bestLine = before.lines.firstOrNull()
        val playedRank = before.lines.firstOrNull { it.firstMove == record.move }?.rank

        val scoreBefore: Score? = bestLine?.eval?.forColor(mover)
        val scoreAfter: Score? = after.eval?.forColor(mover)

        val winBefore = scoreBefore?.let(WinChance::of) ?: 50.0
        val winAfter = scoreAfter?.let(WinChance::of) ?: winBefore
        val drop = (winBefore - winAfter).coerceAtLeast(0.0)

        val cpLoss = if (scoreBefore != null && scoreAfter != null) {
            (clampCp(scoreBefore) - clampCp(scoreAfter)).coerceAtLeast(0)
        } else 0

        val t = settings.thresholds
        val classification = when {
            scoreBefore == null || scoreAfter == null -> MoveClass.GOOD
            playedRank == 1 || drop < 0.5 -> MoveClass.BEST
            drop >= t.blunder -> MoveClass.BLUNDER
            drop >= t.mistake -> MoveClass.MISTAKE
            drop >= t.inaccuracy -> MoveClass.INACCURACY
            drop < t.excellent -> MoveClass.EXCELLENT
            else -> MoveClass.GOOD
        }

        return MoveInsight(
            move = record,
            before = before,
            after = after,
            winBefore = winBefore,
            winAfter = winAfter,
            classification = classification,
            bestMoveSan = bestLine?.san?.firstOrNull(),
            playedRank = playedRank,
            centipawnLoss = cpLoss,
        )
    }

    fun clearCache() = synchronized(cache) { cache.clear() }

    private suspend fun computePosition(fen: String): PositionInsight {
        val position = Position(fen)
        val side = position.sideToMove
        val status = position.status

        var eval: Eval? = null
        var lines: List<LineInsight> = emptyList()
        var depth = 0

        when (status) {
            is GameStatus.Checkmate -> eval = Eval(Score(mate = 0), matedBy = status.winner)
            GameStatus.Stalemate, is GameStatus.Draw -> eval = Eval(Score(cp = 0))
            // A position alone is never Decided: that is up to the game.
            GameStatus.Ongoing, is GameStatus.Decided -> if (engine != null) {
                val analysis = engine.analyse(fen, settings.limits, settings.multiPv)
                depth = analysis.depth
                lines = analysis.lines.filter { it.pv.isNotEmpty() }.map { line ->
                    LineInsight(
                        rank = line.rank,
                        firstMove = line.firstMove,
                        san = position.sanLine(line.pv.take(MAX_LINE_PLIES)),
                        eval = Eval.fromEngine(line.score, side),
                        depth = line.depth,
                        moves = line.pv.take(MAX_LINE_PLIES),
                    )
                }
                eval = lines.firstOrNull()?.eval
                    ?: analysis.lines.firstOrNull()?.let { Eval.fromEngine(it.score, side) }
            }
        }

        val material = position.material()
        return PositionInsight(
            fen = fen,
            sideToMove = side,
            eval = eval,
            lines = lines,
            material = material,
            phase = phaseOf(position),
            inCheck = position.isCheck,
            status = status,
            threatsToMover = position.threatsAgainst(side),
            threatsToOpponent = position.threatsAgainst(side.opposite),
            depth = depth,
        )
    }

    private fun phaseOf(position: Position): GamePhase {
        val nonPawn = position.pieces().values
            .filter { it.type != PieceType.PAWN && it.type != PieceType.KING }
            .sumOf { it.type.value }
        return when {
            nonPawn <= 26 -> GamePhase.ENDGAME
            position.fullMoveNumber <= 10 -> GamePhase.OPENING
            else -> GamePhase.MIDDLEGAME
        }
    }

    private fun clampCp(score: Score): Int = score.toCentipawns().coerceIn(-2000, 2000)

    companion object {
        /** Long PVs are noise for a learner and cost tokens. */
        const val MAX_LINE_PLIES = 8
    }
}
