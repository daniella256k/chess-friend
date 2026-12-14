package dev.chessfriend.app

import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.core.Color
import dev.chessfriend.core.EndReason
import dev.chessfriend.core.Game
import dev.chessfriend.core.GameSource
import dev.chessfriend.core.GameStatus
import dev.chessfriend.llm.ChatMessage
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionStoreTest {
    private fun game(vararg uci: String) = Game().apply { uci.forEach { play(it) } }

    @Test
    fun `game, chat and coach memory survive a round trip`() {
        val game = game("e2e4", "e7e5", "g1f3")
        val entries = listOf(
            CoachEntry(3, EntryKind.MOVE_REVIEW, "Review of 1. e4 e5", text = "Solid.", classification = MoveClass.GOOD, coversPlies = 2),
            CoachEntry(4, EntryKind.QUESTION, "You", text = "Why Nf3?"),
            CoachEntry(5, EntryKind.ANSWER, "Coach", text = "It develops.", error = null),
        )
        val history = listOf(3L to ChatMessage.user("review"), 3L to ChatMessage.assistant("Solid."), null to ChatMessage.user("q"))

        val saved = SessionStore.decode(SessionStore.encode(game, 2, entries, history))!!

        assertEquals(game.position.fen, SessionStore.game(saved).position.fen)
        assertEquals(2, saved.reviewedPlies)
        assertEquals(entries, SessionStore.entries(saved))
        assertEquals(history, SessionStore.history(saved))
    }

    @Test
    fun `a reply still arriving at save time comes back cut off and retryable`() {
        val entries = listOf(CoachEntry(7, EntryKind.ANSWER, "Coach", text = "Half a sent", streaming = true, status = "Thinking"))
        val restored = SessionStore.entries(SessionStore.decode(SessionStore.encode(Game(), 0, entries, emptyList()))!!).single()

        assertFalse(restored.streaming)
        assertNull(restored.status)
        assertTrue(restored.retryable)
        assertEquals("Half a sent", restored.text)
        assertEquals(listOf(CUT_OFF_NOTICE), restored.notices)
    }

    @Test
    fun `replay stops at the first move that doesn't apply`() {
        val saved = SavedSession(startFen = Game().startFen, moves = listOf("e2e4", "e7e5", "e1e8", "g1f3"))
        assertEquals(game("e2e4", "e7e5").position.fen, SessionStore.game(saved).position.fen)
    }

    @Test
    fun `a pasted game keeps its players and result`() {
        val game = game("e2e4", "e7e5").apply {
            source = GameSource(2, "Alice", "Bob", 1700, 1650, date = "2026.11.02")
            ending = GameStatus.Decided(Color.WHITE, EndReason.TIME)
        }
        val saved = SessionStore.decode(SessionStore.encode(game, 0, emptyList(), emptyList()))!!
        val restored = SessionStore.game(saved)
        assertEquals(game.source, restored.source)
        assertEquals(game.status, restored.status)
        assertEquals(GameStatus.Ongoing, SessionStore.game(saved.copy(moves = listOf("e2e4", "e2e4"))).status)
    }

    @Test
    fun `a corrupt file is no session`() {
        assertNull(SessionStore.decode("{not json"))
        assertNull(SessionStore.decode(""))
    }

    @Test
    fun `write replaces the file whole`() {
        val dir = createTempDirectory("session").toFile()
        val file = java.io.File(dir, "session.json")
        SessionStore.write(file, "first")
        SessionStore.write(file, "second")
        assertEquals("second", file.readText())
        assertEquals(listOf("session.json"), dir.list()!!.toList())
        dir.deleteRecursively()
    }
}
