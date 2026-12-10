package dev.chessfriend.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameTest {
    @Test
    fun `plays legal moves and records SAN`() {
        val game = Game()
        assertNotNull(game.play("e2e4"))
        assertNotNull(game.play("e7e5"))
        assertNotNull(game.play("g1f3"))
        assertEquals(listOf("e4", "e5", "Nf3"), game.moves.map { it.san })
        assertEquals("1. e4 e5 2. Nf3", game.movetext())
        assertEquals(Color.BLACK, game.sideToMove)
    }

    @Test
    fun `rejects illegal moves`() {
        val game = Game()
        assertNull(game.play("e2e5"))
        assertNull(game.play("e7e5")) // not Black's turn
        assertTrue(game.moves.isEmpty())
    }

    @Test
    fun `detects scholars mate`() {
        val game = Game()
        listOf("e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6", "h5f7").forEach { assertNotNull(game.play(it), it) }
        assertEquals("Qxf7#", game.lastMove!!.san)
        assertEquals(GameStatus.Checkmate(Color.WHITE), game.status)
        assertEquals(Piece(Color.BLACK, PieceType.PAWN), game.lastMove!!.captured)
    }

    @Test
    fun `undo restores the position`() {
        val game = Game()
        game.play("e2e4")
        game.undo()
        assertEquals(START_FEN, game.position.fen)
    }

    @Test
    fun `promotion and SAN line conversion`() {
        val pos = Position("8/P7/8/8/8/8/k7/4K3 w - - 0 1")
        assertEquals("a8=Q+", pos.san(UciMove.parse("a7a8q")))
        val line = Position().sanLine(listOf("e2e4", "e7e5", "g1f3", "e1e8").map(UciMove::parse))
        assertEquals(listOf("e4", "e5", "Nf3"), line) // stops at the illegal move
    }

    @Test
    fun `finds a hanging piece`() {
        // Undefended white queen on d4, attacked by the knight on c6
        val pos = Position("4k3/8/2n5/8/3Q4/8/8/4K3 w - - 0 1")
        val threats = pos.threatsAgainst(Color.WHITE)
        assertEquals(1, threats.size)
        assertEquals(Square.parse("d4"), threats[0].square)
        assertTrue(threats[0].isHanging)
    }

    @Test
    fun `ascii board has white at the bottom`() {
        val lines = Position().ascii().lines()
        assertEquals("8 | r n b q k b n r", lines.first())
        assertEquals("1 | R N B Q K B N R", lines[7])
    }
}
