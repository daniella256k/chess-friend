package dev.chessfriend.app

import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.BoardSettings
import dev.chessfriend.config.Opponent
import dev.chessfriend.config.PlaySettings
import dev.chessfriend.config.ProviderProfile
import dev.chessfriend.config.ProviderSettings
import dev.chessfriend.config.SettingsStore
import dev.chessfriend.core.Color
import dev.chessfriend.core.Game
import dev.chessfriend.core.Pgn
import dev.chessfriend.core.PgnResult
import dev.chessfriend.core.START_FEN
import dev.chessfriend.core.Square
import dev.chessfriend.llm.ProviderKind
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Stepping through a game without changing it. The real controller, without Stockfish. */
@OptIn(ExperimentalCoroutinesApi::class)
class LookingBackTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() { Dispatchers.resetMain(); main.close() }

    private fun run(opponent: Opponent = Opponent.FREE_PLAY, test: suspend (AppController) -> Unit) = runBlocking {
        val home = Files.createTempDirectory("cf-back").toFile()
        val store = SettingsStore(home, codec = null)
        // A model at an address where nothing listens: the request is made up in full, then fails.
        val provider = ProviderSettings(active = ProviderKind.CUSTOM)
            .withProfile(ProviderKind.CUSTOM, ProviderProfile("http://127.0.0.1:1/v1", model = "none"))
        val settings = AppSettings(provider = provider, play = PlaySettings(opponent = opponent), board = BoardSettings(moveSound = false))
        store.save(settings.copy(coach = settings.coach.copy(autoReview = false)))
        val controller = withContext(main) { AppController(homeDir = home, store = store, findEngine = { null }) }
        try { test(controller) } finally { withContext(main) { controller.shutdown() }; home.deleteRecursively() }
    }

    private suspend fun AppController.on(action: AppController.() -> Unit) = withContext(main) { action() }

    private suspend fun AppController.waitUntil(condition: AppController.() -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!withContext(main) { condition() }) {
            check(System.currentTimeMillis() < end) { "Timed out" }
            Thread.sleep(20)
        }
    }

    private fun game(pgn: String): Game = (Pgn.parse(pgn) as PgnResult.Loaded).game

    @Test
    fun `steps through a pasted game and leaves it alone`() = run { c ->
        c.on {
            loadGame(game("1. e4 e5 2. Nf3 Nc6"), Color.WHITE)
            assertEquals(4, shown.moves.size)
            assertFalse(canStepForward)
            stepForward()
            assertEquals(4, shown.moves.size)

            stepBack()
            assertTrue(lookingBack && canStepForward)
            assertEquals("Nf3", shown.lastMove?.san)
            assertEquals(Color.BLACK, shown.sideToMove)

            view(0)
            assertEquals(START_FEN, shown.fen)
            assertNull(shown.lastMove)
            assertFalse(canStepBack)
            stepBack()
            assertEquals(0, shown.moves.size)

            assertEquals(4, board.moves.size)
            assertContains(pgn(), "2. Nf3 Nc6")

            view(4)
            assertFalse(lookingBack)
            assertEquals(board, shown)
        }
    }

    @Test
    fun `no moves and no undo while looking back`() = run { c ->
        c.on {
            loadGame(game("1. e4 e5"), Color.WHITE)
            view(0)
            assertFalse(humanToMove || canUndo)
            onUserMove(Square.parse("d2"), Square.parse("d4"))
            undo()
            assertEquals(listOf("e4", "e5"), board.moves.map { it.san })

            view(2)
            onUserMove(Square.parse("d2"), Square.parse("d4"))
            assertEquals(3, board.moves.size)
            assertEquals(board, shown)
            undo()
            assertEquals(2, shown.moves.size)
        }
    }

    @Test
    fun `a new game shows its own position`() = run { c ->
        c.on {
            loadGame(game("1. e4 e5"), Color.WHITE)
            view(1)
            newGame()
            assertFalse(lookingBack)
            assertEquals(board, shown)
        }
    }

    @Test
    fun `the opponent's reply doesn't move the view`() = run(Opponent.MAIA) { c ->
        c.on {
            onUserMove(Square.parse("e2"), Square.parse("e4"))
            view(0)
        }
        c.waitUntil { board.moves.size == 2 && !engineThinking }
        c.on {
            assertEquals(0, shown.moves.size)
            view(2)
            assertTrue(humanToMove)
        }
    }

    @Test
    fun `the coach is asked about the position on screen`() = run { c ->
        c.on {
            loadGame(game("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6"), Color.WHITE)
            view(3)
            reviewLastMove()
            // Stepping on while the coach prepares must not change what it was asked.
            view(6)
        }
        c.waitUntil { !coachBusy }
        c.on {
            val entry = coachEntries.last()
            assertEquals("Review of 2. Nf3", entry.title)
            val prompt = checkNotNull(entry.prompt)
            assertContains(prompt, "Moves: 1. e4 e5 2. Nf3\n")
            assertFalse("Bb5" in prompt)
            view(1)
            ask("What now?")
        }
        c.waitUntil { !coachBusy }
        c.on {
            assertContains(checkNotNull(coachEntries.last().prompt), "Moves: 1. e4\n")
            view(0)
            assertFalse(canReview)
        }
    }

    @Test
    fun `retry keeps a failed review when there's no move to review`() = run { c ->
        c.on {
            loadGame(game("1. e4 e5"), Color.WHITE)
            reviewLastMove()
        }
        c.waitUntil { !coachBusy }
        c.on {
            view(0)
            val failed = coachEntries.single()
            assertTrue(failed.retryable)
            retry(failed.id)
            assertEquals(listOf(failed), coachEntries.toList())
        }
    }

    @Test
    fun `stopping the coach before it starts frees it`() = run { c ->
        c.on {
            ask("What now?")
            stopCoach()
        }
        c.waitUntil { !coachBusy }
        c.on { assertFalse(coachEntries.last().streaming) }
    }
}
