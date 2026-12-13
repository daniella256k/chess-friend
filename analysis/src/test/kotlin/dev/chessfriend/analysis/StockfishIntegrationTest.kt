package dev.chessfriend.analysis

import kotlin.random.Random
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import dev.chessfriend.core.START_FEN
import dev.chessfriend.core.Game
import dev.chessfriend.core.UciMove
import dev.chessfriend.engine.EngineLocator
import dev.chessfriend.engine.SearchLimits
import dev.chessfriend.engine.Strength
import dev.chessfriend.engine.UciEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Runs against a real Stockfish when one can be found (STOCKFISH_PATH, the
 * app's engines folder, or PATH); otherwise every test returns early.
 */
class StockfishIntegrationTest {
    private val path: String? = EngineLocator.find(
        System.getenv("STOCKFISH_PATH"),
        listOf(File(System.getProperty("user.home"), ".chess-friend/engines")),
    )?.absolutePath

    private fun withEngine(block: suspend kotlinx.coroutines.CoroutineScope.(UciEngine) -> Unit) {
        val p = path ?: return println("Stockfish not found, skipping")
        runBlocking {
            val engine = UciEngine.start(p)
            try { block(engine) } finally { engine.close() }
        }
    }

    @Test
    fun `handshake and multipv analysis`() = withEngine { engine ->
        assertTrue(engine.name.startsWith("Stockfish"), engine.name)
        val analysis = engine.analyse(Game().position.fen, SearchLimits(depth = 12), multiPv = 3)
        assertEquals(3, analysis.lines.size)
        assertTrue(analysis.lines.all { it.pv.isNotEmpty() && it.depth >= 11 })
        assertNotNull(analysis.bestMove)
    }

    @Test
    fun `finds mate in one`() = withEngine { engine ->
        // Scholar's mate setup: Qxf7# is the only mate.
        val game = Game()
        listOf("e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6").forEach { game.play(it) }
        val analysis = engine.analyse(game.position.fen, SearchLimits(depth = 10), multiPv = 1)
        assertEquals(UciMove.parse("h5f7"), analysis.bestMove)
        assertEquals(1, analysis.lines.first().score.mate)
    }

    @Test
    fun `classifies a real blunder`() = withEngine { engine ->
        val game = Game()
        listOf("e2e4", "e7e5", "g1f3", "b8c6").forEach { game.play(it) }
        val blunder = game.play("f3g5")!! // ...Qxg5 wins the knight
        val insight = Analyzer(engine, AnalysisSettings(SearchLimits(depth = 14))).move(blunder)
        println("Ng5: ${insight.classification}, ${insight.before.eval?.display()} to ${insight.after.eval?.display()}, best ${insight.bestMoveSan}")
        assertTrue(insight.classification >= MoveClass.MISTAKE, insight.classification.toString())
        assertTrue(insight.after.threatsToOpponent.any { it.square.name == "g5" && it.isHanging })
    }

    @Test
    fun `limited strength move and cancellation leave the engine usable`() = withEngine { engine ->
        val fen = Game().position.fen
        assertNotNull(engine.bestMove(fen, SearchLimits(depth = null, movetimeMs = 200), Strength(1400)))

        // Cancel an infinite-ish search, then the engine must answer again.
        val job = async { engine.analyse(fen, SearchLimits(depth = 60), multiPv = 1) }
        delay(300)
        job.cancel()
        val after = engine.analyse(fen, SearchLimits(depth = 8), multiPv = 1)
        assertTrue(after.lines.isNotEmpty())
    }

    @Test
    fun `a search cancelled at any moment leaves the next one its own answer`() = withEngine { engine ->
        val game = Game().apply { play("e2e4") }
        val random = Random(1)
        repeat(500) {
            val search = launch(Dispatchers.Default) { engine.analyse(START_FEN, SearchLimits(depth = 10)) }
            // Up to 1.5 ms, so that some cancellations land while the search is being started.
            val until = System.nanoTime() + random.nextLong(1_500_000)
            while (System.nanoTime() < until) Thread.onSpinWait()
            search.cancelAndJoin()
            val best = assertNotNull(engine.analyse(game.position.fen, SearchLimits(depth = 2)).bestMove)
            assertTrue(game.position.isLegal(best), "$best answers the cancelled search")
        }
    }
}
