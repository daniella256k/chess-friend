package dev.chessfriend.app

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.app.ui.ChessFriendTheme
import dev.chessfriend.app.ui.MoveRow
import dev.chessfriend.core.Game
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The phone's one-line move list keeps the move on screen in view, but leaves a swipe alone. */
@OptIn(ExperimentalComposeUiApi::class)
class MoveRowTest {
    private val game = Game().apply { repeat(10) { for (m in listOf("g1f3", "g8f6", "f3g1", "f6g8")) checkNotNull(play(m)) } }
    private val marks = game.moves.associate { it.ply to MoveClass.BLUNDER }

    private var classes by mutableStateOf(emptyMap<Int, MoveClass>())
    private var shownPlies by mutableStateOf(game.moves.size)
    private val scroll = ScrollState(0)
    private var time = 0L
    private val scene = ImageComposeScene(300, 40, Density(1f)) {
        ChessFriendTheme { MoveRow(game.moves, classes, shownPlies, onView = {}, Modifier.fillMaxSize(), scroll) }
    }

    @AfterTest fun tearDown() = scene.close()

    private fun settle() = repeat(60) { scene.render(time); time += 16_000_000L }

    private fun touch(type: PointerEventType, x: Float) {
        scene.sendPointerEvent(type, Offset(x, 20f), timeMillis = time / 1_000_000, type = PointerType.Touch)
        scene.render(time)
        time += 16_000_000L
    }

    private fun swipeRight() {
        touch(PointerEventType.Press, 50f)
        for (x in 70..250 step 20) touch(PointerEventType.Move, x.toFloat())
        touch(PointerEventType.Release, 250f)
        settle()
    }

    @Test
    fun `the last move stays in view when marks widen the row`() {
        settle()
        val before = scroll.maxValue
        assertEquals(before, scroll.value)
        classes = marks
        settle()
        assertTrue(scroll.maxValue > before, "The marks should widen the row")
        assertEquals(scroll.maxValue, scroll.value)
    }

    @Test
    fun `marks don't undo a swipe, the next step does`() {
        settle()
        swipeRight()
        val swiped = scroll.value
        assertTrue(swiped < scroll.maxValue, "The swipe should have scrolled the row")
        classes = marks
        settle()
        assertEquals(swiped, scroll.value)
        shownPlies = 1
        settle()
        assertEquals(0, scroll.value)
    }
}
