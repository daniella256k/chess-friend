package dev.chessfriend.analysis

import dev.chessfriend.core.Color
import dev.chessfriend.core.Game
import dev.chessfriend.core.UciMove
import dev.chessfriend.engine.ChessEngine
import dev.chessfriend.engine.EngineAnalysis
import dev.chessfriend.engine.EngineLine
import dev.chessfriend.engine.Score
import dev.chessfriend.engine.SearchLimits
import dev.chessfriend.engine.Strength
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Scripted engine: returns canned lines per FEN prefix (board part only). */
private class FakeEngine(private val script: Map<String, List<Pair<Score, List<String>>>>) : ChessEngine {
    override val name = "fake"
    var calls = 0
    override suspend fun analyse(fen: String, limits: SearchLimits, multiPv: Int): EngineAnalysis {
        calls++
        val board = fen.substringBefore(' ')
        val lines = script[board].orEmpty().mapIndexed { i, (score, pv) ->
            EngineLine(i + 1, 20, score, pv.map(UciMove::parse))
        }
        return EngineAnalysis(fen, 20, lines, lines.firstOrNull()?.firstMove)
    }
    override suspend fun bestMove(fen: String, limits: SearchLimits, strength: Strength?) = null
    override suspend fun newGame() {}
    override fun close() {}
}

class AnalyzerTest {
    @Test
    fun `classifies a blunder and reports the best move in SAN`() = runTest {
        val game = Game()
        val record = game.play("f2f3")!!
        val engine = FakeEngine(
            mapOf(
                // start position, White to move: e4 best at +0.30
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR" to listOf(
                    Score(cp = 30) to listOf("e2e4", "e7e5"),
                    Score(cp = 25) to listOf("d2d4"),
                ),
                // after f3, Black to move: pretend Black is now winning (+4.00 for Black)
                record.fenAfter.substringBefore(' ') to listOf(Score(cp = 400) to listOf("e7e5")),
            )
        )
        val insight = Analyzer(engine).move(record)
        assertEquals(MoveClass.BLUNDER, insight.classification)
        assertEquals("e4", insight.bestMoveSan)
        assertEquals(null, insight.playedRank)
        assertEquals(430, insight.centipawnLoss)
        assertEquals("-4.00", insight.after.eval!!.display())
        assertEquals(listOf("e4", "e5"), insight.before.lines.first().san)
    }

    @Test
    fun `best move is best`() = runTest {
        val game = Game()
        val record = game.play("e2e4")!!
        val engine = FakeEngine(
            mapOf(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR" to listOf(Score(cp = 30) to listOf("e2e4")),
                record.fenAfter.substringBefore(' ') to listOf(Score(cp = -30) to listOf("e7e5")),
            )
        )
        val insight = Analyzer(engine).move(record)
        assertEquals(MoveClass.BEST, insight.classification)
        assertEquals(1, insight.playedRank)
    }

    @Test
    fun `checkmate counts as won for the mover`() = runTest {
        val game = Game()
        listOf("f2f3", "e7e5", "g2g4").forEach { game.play(it) }
        val mate = game.play("d8h4")!!
        val insight = Analyzer(FakeEngine(emptyMap())).move(mate)
        assertEquals(Color.BLACK, insight.after.eval!!.matedBy)
        assertEquals(100.0, insight.winAfter)
        assertTrue(insight.after.status.isOver)
    }

    @Test
    fun `positions are cached`() = runTest {
        val engine = FakeEngine(emptyMap())
        val analyzer = Analyzer(engine)
        analyzer.position(Game().position.fen)
        analyzer.position(Game().position.fen)
        assertEquals(1, engine.calls)
    }

    @Test
    fun `win chance is symmetric`() {
        assertEquals(50.0, WinChance.of(Score(cp = 0)), 0.001)
        assertEquals(100.0, WinChance.of(Score(cp = 300)) + WinChance.of(Score(cp = -300)), 0.001)
    }
}
