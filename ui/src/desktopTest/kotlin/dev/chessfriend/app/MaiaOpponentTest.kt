package dev.chessfriend.app

import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.BoardSettings
import dev.chessfriend.config.Opponent
import dev.chessfriend.config.PlaySettings
import dev.chessfriend.config.SettingsStore
import dev.chessfriend.core.Color
import dev.chessfriend.core.Square
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real controller with the real Maia, and no Stockfish: Maia has to manage without it. */
@OptIn(ExperimentalCoroutinesApi::class)
class MaiaOpponentTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() { Dispatchers.resetMain(); main.close() }

    private fun play(settings: PlaySettings, test: suspend (AppController) -> Unit) = runBlocking {
        val home = Files.createTempDirectory("cf-maia").toFile()
        val store = SettingsStore(home, codec = null)
        store.save(AppSettings(play = settings, board = BoardSettings(moveSound = false)))
        val controller = withContext(main) { AppController(homeDir = home, store = store, findEngine = { null }) }
        try { test(controller) } finally { withContext(main) { controller.shutdown() }; home.deleteRecursively() }
    }

    private suspend fun AppController.on(action: AppController.() -> Unit) = withContext(main) { action() }

    private suspend fun AppController.waitForMoves(count: Int) {
        val end = System.currentTimeMillis() + 30_000
        while (withContext(main) { board.moves.size < count || engineThinking }) {
            check(System.currentTimeMillis() < end) { "Still ${board.moves.size} moves; $engineProblem" }
            Thread.sleep(20)
        }
    }

    @Test
    fun `maia opens as White and answers each move`() = play(PlaySettings(opponent = Opponent.MAIA, playerColor = Color.BLACK)) { c ->
        c.waitForMoves(1)
        c.on {
            assertTrue(humanToMove)
            val move = dev.chessfriend.core.Position(board.fen).legalMoves().first { it.promotion == null }
            onUserMove(move.from, move.to)
        }
        c.waitForMoves(3)
        c.on {
            assertContains(pgn(), "[White \"Maia\"]")
            assertContains(pgn(), "[WhiteElo \"1500\"]")
            assertTrue(newGameLosesWork)
            newGame()
        }
        c.waitForMoves(1)
        // Only Maia has moved: nothing of the player's to lose.
        c.on { assertEquals(false, newGameLosesWork) }
    }

    @Test
    fun `switching from free play to maia gets it moving, and back leaves both sides to the player`() = play(PlaySettings(opponent = Opponent.FREE_PLAY)) { c ->
        c.on { onUserMove(Square.parse("e2"), Square.parse("e4")) }
        c.on {
            assertEquals(1, board.moves.size)
            assertTrue(humanToMove)
            saveSettings(settings.copy(play = settings.play.copy(opponent = Opponent.MAIA)))
        }
        c.waitForMoves(2)
        c.on {
            saveSettings(settings.copy(play = settings.play.copy(opponent = Opponent.FREE_PLAY)))
            onUserMove(Square.parse("a2"), Square.parse("a3"))
            assertEquals(3, board.moves.size)
            assertTrue(humanToMove)
        }
    }
}
