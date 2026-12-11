package dev.chessfriend.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpeningsTest {
    private fun game(vararg san: String) = Game().apply { san.forEach { assertNotNull(playSan(it), "illegal: $it") } }

    @Test
    fun `loads the whole list`() {
        assertTrue(Openings.size > 3000, "only ${Openings.size} openings")
    }

    @Test
    fun `names common openings`() {
        assertEquals("French Defense", Openings.classify(game("e4", "e6"))?.opening?.family)
        assertEquals("Queen's Gambit", Openings.classify(game("d4", "d5", "c4"))?.opening?.family)
        assertEquals("Nimzo-Indian Defense", Openings.classify(game("d4", "Nf6", "c4", "e6", "Nc3", "Bb4"))?.opening?.family)
        val london = Openings.classify(game("d4", "d5", "Bf4"))?.opening?.name.orEmpty()
        assertTrue("London System" in london, london)
    }

    @Test
    fun `finds transpositions`() {
        val viaC4 = Openings.classify(game("c4", "e6", "Nc3", "Nf6", "d4", "Bb4"))
        assertEquals("Nimzo-Indian Defense", viaC4?.opening?.family)
    }

    @Test
    fun `keeps the last named position once the game leaves book`() {
        val g = game("e4", "e6", "d4", "d5", "Nc3", "Nf6", "a4", "a5", "h4")
        val match = Openings.classify(g)
        assertNotNull(match)
        assertEquals("French Defense", match.opening.family)
        assertTrue(!match.inBook)
        assertEquals(9, match.plies)
        assertTrue(match.pliesOutOfBook in 1..3, "out of book for ${match.pliesOutOfBook}")
    }

    @Test
    fun `no opening before the first move`() {
        assertNull(Openings.classify(Game()))
    }

    @Test
    fun `splits family and variation`() {
        val o = Opening("C11", "French Defense: Steinitz Variation", "1. e4 e6 2. d4 d5 3. Nc3 Nf6 4. e5")
        assertEquals("French Defense", o.family)
        assertEquals("Steinitz Variation", o.variation)
        assertEquals(7, o.plies)
    }
}
