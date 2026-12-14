package dev.chessfriend.app

import dev.chessfriend.analysis.MomentKind
import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.BoardSettings
import dev.chessfriend.config.Opponent
import dev.chessfriend.config.PlaySettings
import dev.chessfriend.config.ProviderProfile
import dev.chessfriend.config.ProviderSettings
import dev.chessfriend.config.SettingsStore
import dev.chessfriend.core.Color
import dev.chessfriend.core.EndReason
import dev.chessfriend.core.Game
import dev.chessfriend.core.GameStatus
import dev.chessfriend.core.Pgn
import dev.chessfriend.core.PgnResult
import dev.chessfriend.llm.ProviderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Going through a game review. The real controller, without Stockfish or a model. */
@OptIn(ExperimentalCoroutinesApi::class)
class GameReviewTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() { Dispatchers.resetMain(); main.close() }

    private val mate = (Pgn.parse("1. e4 e5 2. Bc4 Nc6 3. Qh5 Nf6 4. Qxf7#") as PgnResult.Loaded).game
    private val slip = ReviewMoment(5, "3... Nf6", MomentKind.MISTAKE, "blunder", better = listOf("g7g6", "h5f3", "g8f6"), betterTitle = "3... g6")
    private val review = GameReview(7, Color.BLACK, listOf(slip), emptyList())
    private val written = CoachEntry(
        1, EntryKind.GAME_REVIEW, "Game Review", coversPlies = 7, review = review,
        text = "## The Story\nShort.\n\n## 3... Nf6\nMissed the threat.\n\n## Takeaways\nLook at f7.",
    )

    private fun run(entries: List<CoachEntry> = emptyList(), game: Game = mate, model: String = "none", opponent: Opponent = Opponent.FREE_PLAY, test: suspend (AppController, File) -> Unit) = runBlocking {
        val home = Files.createTempDirectory("cf-review").toFile()
        val store = SettingsStore(home, codec = null)
        val provider = ProviderSettings(active = ProviderKind.CUSTOM)
            .withProfile(ProviderKind.CUSTOM, ProviderProfile("http://127.0.0.1:1/v1", model = model))
        val settings = AppSettings(provider = provider, play = PlaySettings(opponent = opponent, playerColor = Color.BLACK), board = BoardSettings(moveSound = false))
        store.save(settings.copy(coach = settings.coach.copy(autoReview = false)))
        val session = File(home, "session.json")
        SessionStore.write(session, SessionStore.encode(game, game.moves.size, entries, emptyList()))
        val controller = withContext(main) { AppController(homeDir = home, store = store, findEngine = { null }, sessionFile = session) }
        try { test(controller, session) } finally { withContext(main) { controller.shutdown() }; home.deleteRecursively() }
    }

    private suspend fun AppController.on(action: AppController.() -> Unit) = withContext(main) { action() }

    private suspend fun AppController.waitUntil(condition: AppController.() -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!withContext(main) { condition() }) {
            check(System.currentTimeMillis() < end) { "Timed out" }
            Thread.sleep(20)
        }
    }

    @Test
    fun `finds its moments even when the model can't be reached, and can be tried again`() = run { c, _ ->
        c.on { reviewGame(); assertNotNull(openReview) }
        c.waitUntil { !coachBusy }
        c.on {
            val entry = checkNotNull(openReview)
            assertTrue(entry.retryable)
            assertNotNull(entry.error)
            assertContains(checkNotNull(entry.prompt), "Qxf7#")
            val found = checkNotNull(entry.review)
            assertEquals(7, found.plies)
            assertEquals(6, found.moments.last().ply)
            assertNull(currentReview)
            retry(entry.id)
            assertTrue(openReview?.id != entry.id && coachEntries.size == 1)
        }
        c.waitUntil { !coachBusy }
    }

    @Test
    fun `without a model it still opens with the moments`() = run(model = "") { c, _ ->
        c.on { reviewGame() }
        c.waitUntil { !coachBusy }
        c.on {
            assertNotNull(openReview?.error)
            assertTrue(checkNotNull(openReview?.review).moments.isNotEmpty())
        }
    }

    @Test
    fun `a pasted game that was resigned is reviewed as finished, against its own player`() {
        val pasted = (Pgn.parse("[White \"Alice\"]\n[Black \"Bob\"]\n[WhiteElo \"1700\"]\n1. e4 e5 2. Bc4 Nc6 3. Qh5 Nf6 1-0") as PgnResult.Loaded).game
        run(game = pasted, opponent = Opponent.STOCKFISH) { c, _ ->
            c.on { assertFalse(humanToMove || canResign); reviewGame() }
            c.waitUntil { !coachBusy }
            c.on {
                assertEquals("Game Review", openReview?.title)
                val brief = checkNotNull(openReview?.prompt)
                assertContains(brief, "The opponent is Alice (1700).")
                assertContains(brief, "White: Alice (1700). Black: Bob.")
                assertContains(brief, "Result: White wins.")
                assertFalse("Stockfish" in brief || "still in progress" in brief)
                assertContains(pgn(), "[White \"Alice\"]")
                closeReview()
                // Playing on takes back the result, not a move.
                undo()
                assertEquals(6, board.moves.size)
                assertFalse(board.status.isOver)
            }
        }
    }

    @Test
    fun `resigning ends the game, can be taken back, and calls for a new review`() {
        val going = Game().apply { listOf("e2e4", "e7e5").forEach { play(it) } }
        val early = written.copy(title = "Review up to 1... e5", coversPlies = 2, review = review.copy(plies = 2, moments = emptyList(), finished = false))
        run(listOf(early), going, opponent = Opponent.STOCKFISH) { c, file ->
            c.on {
                assertNotNull(currentReview)
                resign()
                assertEquals(GameStatus.Decided(Color.WHITE, EndReason.RESIGNATION), board.status)
                assertFalse(humanToMove || canResign)
                assertNull(currentReview)
                assertContains(pgn(), "[Result \"1-0\"]")
                saveSession()
                assertEquals(board.status, SessionStore.game(SessionStore.decode(file.readText())!!).status)
                undo()
                assertEquals(GameStatus.Ongoing, board.status)
                assertEquals(2, board.moves.size)
                assertTrue(canResign)
            }
        }
    }

    @Test
    fun `chapters move the board, and closing returns to the game`() = run(listOf(written)) { c, _ ->
        c.on {
            reviewGame()
            assertEquals(1L, openReview?.id)
            assertEquals(1, coachEntries.size)
            assertEquals(0, shown.moves.size)
            assertEquals("Missed the threat.", review.chapters(openReview!!.text).moments.single().trim())

            showChapter(1)
            assertEquals(5, shown.moves.size)
            assertEquals(listOf(BoardArrow.Kind.PLAYED, BoardArrow.Kind.BETTER), boardArrows.map { it.kind })
            stepForward()
            assertTrue(boardArrows.isEmpty())
            showChapter(9)
            assertEquals(2, reviewChapter)
            assertEquals(7, shown.moves.size)
            // Stepping onto a moment opens it.
            stepBack(); stepBack()
            assertEquals(1, reviewChapter)
            assertFalse(canUndo || humanToMove)

            closeReview()
            assertEquals(board, shown)
            assertTrue(canUndo)
            undo()
            assertTrue(coachEntries.isEmpty())
        }
    }

    @Test
    fun `the better line plays on the board without touching the game`() = run(listOf(written)) { c, _ ->
        c.on {
            reviewGame(); showChapter(1); toggleBetterLine()
            assertTrue(showingLine && replaying)
            assertEquals("3... g6", shown.lastMove?.numberedSan)
            assertEquals(5, shownPlies)
        }
        c.waitUntil { !replaying }
        c.on {
            assertEquals(listOf("g6", "Qf3", "Nf6"), shown.moves.drop(5).map { it.san })
            assertFalse(canStepForward)
            stepBack()
            assertEquals("4. Qf3", shown.lastMove?.numberedSan)
            toggleBetterLine()
            assertFalse(showingLine)
            assertEquals(5, shown.moves.size)
            assertEquals(1, reviewChapter)
            assertEquals(7, board.moves.size)
        }
    }

    @Test
    fun `replay stops at a moment, then runs to the end`() = run(listOf(written)) { c, _ ->
        c.on { reviewGame(); toggleReplay() }
        c.waitUntil { !replaying }
        c.on { assertEquals(5, shown.moves.size); assertEquals(1, reviewChapter); toggleReplay() }
        c.waitUntil { !replaying }
        c.on {
            assertEquals(7, shown.moves.size)
            assertEquals(2, reviewChapter)
            toggleReplay()
            assertEquals(0, shown.moves.size)
            closeReview()
            assertFalse(replaying)
        }
    }

    @Test
    fun `a question at a moment is about that move`() = run(listOf(written)) { c, _ ->
        c.on { reviewGame(); showChapter(1); ask("Why?") }
        c.waitUntil { !coachBusy }
        c.on {
            assertContains(checkNotNull(coachEntries.last().prompt), "Moves: 1. e4 e5 2. Bc4 Nc6 3. Qh5 Nf6\n")
            assertNotNull(openReview)
            newGame()
            assertNull(openReview)
        }
    }

    @Test
    fun `an older review ends where it was written`() {
        val early = written.copy(title = "Review up to 3... Nf6", coversPlies = 6, review = review.copy(plies = 6))
        run(listOf(early)) { c, _ ->
            c.on {
                openReview(1)
                showChapter(2)
                assertEquals(6, shown.moves.size)
                assertFalse(canStepForward)
                stepForward()
                assertEquals(6, shown.moves.size)
            }
        }
    }

    @Test
    fun `a review is saved with its moments`() {
        val saved = checkNotNull(SessionStore.decode(SessionStore.encode(mate, 7, listOf(written), emptyList())))
        assertEquals(listOf(written), SessionStore.entries(saved))
    }
}
