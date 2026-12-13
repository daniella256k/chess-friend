package dev.chessfriend.maia

import dev.chessfriend.core.Color
import dev.chessfriend.core.Game
import dev.chessfriend.core.Position
import dev.chessfriend.core.UciMove
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MaiaPlayerTest {
    /** Both colours, castling, en passant and promotions, at three ratings. */
    @Test
    fun `predictions match the official model`() = runTest {
        val lines = javaClass.getResource("/official-maia3-5m.txt")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(27, lines.size)
        MaiaPlayer.load().use { maia ->
            for (line in lines) {
                val (fen, elo, expected) = line.split(" | ")
                val ours = maia.predict(Position(fen), elo.toInt()).associate { it.move.uci to it.probability }
                for (entry in expected.trim().split(" ")) {
                    val (move, probability) = entry.split("=")
                    assertEquals(probability.toDouble(), assertNotNull(ours[move], "$move in $fen"), 0.001, "$move at $elo in $fen")
                }
            }
        }
    }

    @Test
    fun `plays a legal game against itself`() = runTest {
        MaiaPlayer.load(Random(7)).use { maia ->
            val game = Game()
            while (!game.status.isOver && game.moves.size < 120) {
                assertNotNull(game.play(maia.chooseMove(game.position, 600)!!))
            }
            assertTrue(game.moves.size > 10)
        }
    }

    @Test
    fun `no move when the game is over, and closing twice is fine`() = runTest {
        val maia = MaiaPlayer.load()
        assertNull(maia.chooseMove(Position("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1"), 1500))
        maia.close()
        maia.close()
    }

    @Test
    fun `picks by likelihood and never from the tail`() {
        val moves = listOf("e2e4" to 0.6, "d2d4" to 0.36, "a2a3" to 0.04).map { (m, p) -> HumanMove(UciMove.parse(m), p) }
        val random = Random(1)
        val counts = (1..2000).groupingBy { MaiaPlayer.pick(moves, random)!!.uci }.eachCount()
        assertEquals(setOf("e2e4", "d2d4"), counts.keys)
        assertTrue(counts.getValue("e2e4") in 1150..1350, "$counts")
    }

    @Test
    fun `every move of both colours has its own place`() {
        val white = UciMove.parse("e7e8q")
        assertEquals(MaiaEncoding.moveIndex(white, Color.WHITE), MaiaEncoding.moveIndex(UciMove.parse("e2e1q"), Color.BLACK))
        assertNotEquals(MaiaEncoding.moveIndex(white, Color.WHITE), MaiaEncoding.moveIndex(UciMove.parse("e7e8n"), Color.WHITE))
        assertEquals(MaiaEncoding.MOVES - 1, MaiaEncoding.moveIndex(UciMove.parse("h7h8n"), Color.WHITE))
    }
}
