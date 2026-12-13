package dev.chessfriend.app

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import dev.chessfriend.app.ui.PromotionOverlay
import dev.chessfriend.core.Color
import dev.chessfriend.core.PieceType
import kotlin.test.Test
import kotlin.test.assertEquals

/** The phone's promotion picker: only the pieces and the backdrop answer a tap. */
@OptIn(ExperimentalComposeUiApi::class)
class PromotionOverlayTest {
    private fun tap(at: Offset): List<PieceType?> {
        val picks = mutableListOf<PieceType?>()
        ImageComposeScene(400, 800, Density(1f)) { PromotionOverlay(Color.WHITE) { picks += it } }.use { scene ->
            scene.render(0)
            scene.sendPointerEvent(PointerEventType.Press, at)
            scene.render(50_000_000)
            scene.sendPointerEvent(PointerEventType.Release, at)
            scene.render(100_000_000)
        }
        return picks
    }

    @Test
    fun `a tap on the card's empty space does nothing`() = assertEquals(emptyList(), tap(Offset(200f, 348f)))

    @Test
    fun `a tap on a piece picks it`() = assertEquals(listOf<PieceType?>(PieceType.ROOK), tap(Offset(160f, 410f)))

    @Test
    fun `a tap outside the card cancels`() = assertEquals(listOf<PieceType?>(null), tap(Offset(200f, 50f)))
}
