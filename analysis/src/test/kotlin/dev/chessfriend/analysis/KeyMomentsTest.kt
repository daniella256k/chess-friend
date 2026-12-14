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

/** Morphy's Opera Game (Paris 1858), with what Stockfish says about it at depth 16. */
class KeyMomentsTest {
    /** The two best lines before each move, scored for White: `cp:move` or `#mate:move`. */
    private val lines = listOf(
        "35:e2e4 21:g1f3",
        "30:e7e5 30:c7c5",
        "30:g1f3 11:b1c3",
        "27:b8c6 37:g8f6",
        "51:d2d4 41:f1c4",
        "48:b8d7 49:g8f6",
        "105:d4e5 104:b1c3",
        "109:b8c6 125:b8d7",
        "183:d1f3 118:g2f3",
        "180:d6e5 191:b8d7",
        "188:f3b3 131:f1c4",
        "125:d8f6 155:d8d7",
        "300:f3b3 134:c1e3",
        "312:d8e7 341:f8c5",
        "302:b3b7 276:b1c3",
        "271:c7c6 354:e7b4",
        "270:c1g5 246:c1e3",
        "266:e8d8 306:b8a6",
        "532:c3b5 130:g5f6",
        "531:e7b4 679:b8a6",
        "782:c4b5 53:b3b5",
        "827:b8d7 879:e8d8",
        "839:e1c1 487:g5f6",
        "824:a8b8 878:e7c5",
        "894:d1d7 642:d1d5",
        "883:f6d7 916:d8d7",
        "873:h1d1 352:b3c3",
        "862:e7b4 897:e7d6",
        "1023:b5d7 841:g5f6",
        "994:e6d7 #4:e8e7",
        "#2:b3b8 521:b3b7",
        "#1:d7b8",
        "#1:d1d8 -886:d1d3",
    )
    private val game = Game().apply {
        "e2e4 e7e5 g1f3 d7d6 d2d4 c8g4 d4e5 g4f3 d1f3 d6e5 f1c4 g8f6 f3b3 d8e7 b1c3 c7c6 c1g5 b7b5 c3b5 c6b5 c4b5 b8d7 e1c1 a8d8 d1d7 d8d7 h1d1 e7e6 b5d7 f6d7 b3b8 d7b8 d1d8"
            .split(" ").forEach { checkNotNull(play(it)) }
    }

    private val engine = object : ChessEngine {
        override val name = "recorded"
        override suspend fun analyse(fen: String, limits: SearchLimits, multiPv: Int): EngineAnalysis {
            val ply = game.moves.indexOfFirst { it.fenBefore == fen }
            val sign = if (ply % 2 == 0) 1 else -1
            val found = lines[ply].split(" ").mapIndexed { i, line ->
                val (score, move) = line.split(":")
                val value = score.removePrefix("#").toInt() * sign
                EngineLine(i + 1, 16, if (score.startsWith("#")) Score(mate = value) else Score(cp = value), listOf(UciMove.parse(move)))
            }
            return EngineAnalysis(fen, 16, found, found.first().firstMove)
        }
        override suspend fun bestMove(fen: String, limits: SearchLimits, strength: Strength?) = null
        override suspend fun newGame() {}
        override fun close() {}
    }

    private suspend fun insights(plies: Int = game.moves.size, engine: ChessEngine? = this.engine) =
        Analyzer(engine).let { a -> game.moves.take(plies).map { a.move(it) } }

    private fun List<KeyMoment>.text() = map { "${it.insight.move.numberedSan}: ${it.label}" }

    @Test
    fun `tells the story from the loser's side, beyond the labelled mistakes`() = runTest {
        assertEquals(
            listOf("4... Bxf3: turning point", "6... Nf6: inaccuracy", "9... b5: inaccuracy", "10. Nxb5: only move", "16. Qb8+: mate in 2"),
            KeyMoments.pick(insights(), Color.BLACK, isOver = true).text(),
        )
    }

    @Test
    fun `and from the winner's side`() = runTest {
        val moments = KeyMoments.pick(insights(), Color.WHITE, isOver = true)
        assertTrue("9... b5: their inaccuracy" in moments.text(), moments.text().toString())
        assertEquals(MomentKind.FINISH, moments.last().kind)
        assertTrue(moments.size <= 5)
    }

    @Test
    fun `says nothing about the opponent's latest move while the game goes on`() = runTest {
        // After 9... b5, White to find 10. Nxb5.
        val moments = KeyMoments.pick(insights(18), Color.WHITE, isOver = false)
        assertTrue(moments.none { it.ply == 17 }, moments.text().toString())
        assertTrue(moments.none { it.kind == MomentKind.FINISH })
    }

    @Test
    fun `without an engine only the mate stands out`() = runTest {
        assertEquals(listOf("17. Rd8#: checkmate"), KeyMoments.pick(insights(engine = null), Color.BLACK, isOver = true).text())
        assertEquals(emptyList(), KeyMoments.pick(emptyList(), Color.WHITE, isOver = false))
    }
}
