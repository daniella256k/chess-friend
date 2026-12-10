package dev.chessfriend.engine

import dev.chessfriend.core.UciMove
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UciParserTest {
    @Test
    fun `parses a multipv info line`() {
        val info = UciParser.parseInfo(
            "info depth 20 seldepth 28 multipv 2 score cp -35 nodes 123 nps 1000 hashfull 10 tbhits 0 time 50 pv e7e5 g1f3 b8c6"
        )!!
        assertEquals(20, info.depth)
        assertEquals(2, info.multiPv)
        assertEquals(Score(cp = -35), info.score)
        assertEquals(listOf("e7e5", "g1f3", "b8c6").map(UciMove::parse), info.pv)
        assertEquals(false, info.isBound)
    }

    @Test
    fun `parses mate and bounds`() {
        val info = UciParser.parseInfo("info depth 5 score mate -3 lowerbound pv e1e2")!!
        assertEquals(Score(mate = -3), info.score)
        assertTrue(info.isBound)
    }

    @Test
    fun `mated position has no pv`() {
        val info = UciParser.parseInfo("info depth 0 score mate 0")!!
        assertEquals(Score(mate = 0), info.score)
        assertTrue(info.pv.isEmpty())
    }

    @Test
    fun `ignores lines without score`() {
        assertNull(UciParser.parseInfo("info depth 10 currmove e2e4 currmovenumber 1"))
        assertNull(UciParser.parseInfo("info string NNUE evaluation using nn-xyz.nnue"))
    }

    @Test
    fun `bestmove`() {
        assertEquals(UciMove.parse("e2e4"), UciParser.parseBestMove("bestmove e2e4 ponder e7e5"))
        assertNull(UciParser.parseBestMove("bestmove (none)"))
    }

    @Test
    fun `score ordering treats mate as extreme`() {
        assertTrue(Score(mate = 3).toCentipawns() > Score(cp = 2000).toCentipawns())
        assertTrue(Score(mate = 1).toCentipawns() > Score(mate = 5).toCentipawns())
        assertTrue(Score(mate = -1).toCentipawns() < Score(mate = -5).toCentipawns())
        assertEquals(Score(mate = -2), -Score(mate = 2))
    }
}
