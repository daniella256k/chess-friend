package dev.chessfriend.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PgnTest {
    private fun load(text: String): Game = when (val r = Pgn.parse(text)) {
        is PgnResult.Loaded -> r.game
        is PgnResult.Problem -> error(r.message)
    }

    private fun problem(text: String): String = assertIs<PgnResult.Problem>(Pgn.parse(text)).message

    @Test
    fun `bare moves are enough`() {
        val expected = "1. e4 e5 2. Nf3 Nc6"
        assertEquals(expected, load("1. e4 e5 2. Nf3 Nc6").movetext())
        assertEquals(expected, load("1.e4 e5 2.Nf3 Nc6 *").movetext())
        assertEquals(expected, load("e4 e5 Nf3 Nc6").movetext())
        assertEquals(expected, load("1. e4\ne5\n2. Nf3\nNc6\n").movetext())
    }

    @Test
    fun `reads tags, comments, variations, glyphs and clocks`() {
        val game = load(
            """
            [Event "Test \"quoted\" [odd]"]
            [White "A"]
            [Result "1-0"]

            1. e4 {[%clk 0:03:00] best (by test)} e5 $1 2.Nf3 (2. f4 exf4 (2... d5 {a ) here}) 3. Nf3) 2... Nc6!? ; a line comment 3. h4
            % escaped 3. h4
            3. Bb5 ?! a6 1-0
            """.trimIndent(),
        )
        assertEquals("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6", game.movetext())
    }

    @Test
    fun `reads what the app copies`() {
        val game = Game()
        listOf("e4", "e5", "Nf3", "Nc6", "Bb5").forEach { game.playSan(it) }
        assertEquals(game.moves, load(game.pgn()).moves)
        game.undo()
        val fromFen = Game(game.position.fen).apply { playSan("d4") }
        assertEquals(fromFen.moves, load(fromFen.pgn()).moves)
    }

    @Test
    fun `takes loose notation`() {
        assertEquals("1. e4 e5 2. Nf3 Nc6 3. Bc4 Bc5 4. O-O", load("1.e2-e4 e7e5 2.Ng1f3 ♞c6 3.Bf1-c4 Bc5 4.0-0").movetext())
        assertEquals("a8=Q+", load("[FEN \"8/P7/8/8/8/8/k7/4K3 w - - 0 1\"]\n1. a8Q").moves.single().san)
    }

    @Test
    fun `stops at the end of the first game`() {
        assertEquals("1. e4 e5", load("1. e4 e5 *\n\n[White \"B\"]\n\n1. d4 d5 *").movetext())
        assertEquals("1. e4 e5", load("1. e4 e5\n\n[White \"B\"]\n\n1. d4 d5").movetext())
    }

    @Test
    fun `numbers moves from a start position with Black to move`() {
        val game = load("[SetUp \"1\"]\n[FEN \"4k3/8/8/8/8/8/4P3/4K3 b - - 3 30\"]\n\n30... Kd7 31. e4 Kd6 *")
        assertEquals("30... Kd7 31. e4 Kd6", game.movetext())
        assertEquals(listOf(30, 31, 31), game.moves.map { it.moveNumber })
    }

    @Test
    fun `a start position alone is enough`() {
        assertTrue(load("[FEN \"4k3/8/8/8/8/8/4P3/4K3 w\"]").moves.isEmpty())
    }

    @Test
    fun `goes on past a repetition nobody claimed`() {
        assertEquals(13, load("Nf3 Nf6 Ng1 Ng8 ".repeat(3) + "e4").moves.size)
    }

    @Test
    fun `names the move that doesn't work`() {
        assertEquals("2... Nd4 isn't a legal move.", problem("1. e4 e5 2. Nf3 Nd4"))
        assertEquals("Couldn't read “hello” as a move.", problem("hello there"))
        assertEquals("Couldn't read “--” as a move.", problem("1. e4 --"))
        assertEquals("No moves found.", problem("[White \"A\"]"))
        assertEquals("Chess960 games aren't supported.", problem("[Variant \"Chess960\"]\n1. e4"))
    }

    @Test
    fun `rejects impossible start positions`() {
        for (fen in listOf(
            "nonsense",
            "8/8/8/8/8/8/8/8 w - - 0 1", // no kings
            "4k3/8/8/8/8/8/8/4K2P w - - 0 1", // pawn on the first rank
            "4k3/8/8/8/8/8/4R3/4K3 w - - 0 1", // Black in check with White to move
        )) assertEquals("The start position (FEN tag) isn't valid.", problem("[FEN \"$fen\"]\n1. e4"), fen)
    }

    @Test
    fun `drops castling rights and en passant squares the position can't have`() {
        assertEquals("4k3/8/8/8/8/8/8/4K2R w K - 0 1", load("[FEN \"4k3/8/8/8/8/8/8/4K2R w KQkq e6 0 1\"]").startFen)
    }

    @Test
    fun `reads a long game quickly`() {
        val started = System.currentTimeMillis()
        assertEquals(400, load("Nf3 Nf6 Ng1 Ng8 ".repeat(100)).moves.size)
        assertTrue(System.currentTimeMillis() - started < 10_000)
    }
}
