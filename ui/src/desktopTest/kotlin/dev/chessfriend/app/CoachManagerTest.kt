package dev.chessfriend.app

import dev.chessfriend.app.ui.CoachManager
import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.BoardSettings
import dev.chessfriend.config.Opponent
import dev.chessfriend.config.PlaySettings
import dev.chessfriend.config.SettingsStore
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Writing, renaming and deleting coaches in the app. The real controller, without Stockfish. */
@OptIn(ExperimentalCoroutinesApi::class)
class CoachManagerTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() { Dispatchers.resetMain(); main.close() }

    private fun run(test: (AppController, CoachManager) -> Unit) = runBlocking {
        val home = Files.createTempDirectory("cf-coaches").toFile()
        val store = SettingsStore(home, codec = null)
        store.save(AppSettings(play = PlaySettings(opponent = Opponent.FREE_PLAY), board = BoardSettings(moveSound = false)))
        withContext(main) {
            val controller = AppController(homeDir = home, store = store, findEngine = { null })
            try { test(controller, CoachManager(controller).apply { open() }) } finally { controller.shutdown() }
        }
        home.deleteRecursively()
        Unit
    }

    private val AppController.inUse get() = settings.coach.systemPrompt

    @Test
    fun `a new coach is selected, follows a rename, and falls back when deleted`() = run { c, m ->
        m.create()
        assertEquals(c.newCoachText, m.draft!!.text)
        m.draft!!.name = "Pete "
        m.save()
        assertNull(m.draft)
        assertEquals("Pete", c.inUse)

        m.edit(c.coaches.single { it.name == "Pete" })
        m.draft!!.name = "Captain"
        m.save()
        assertEquals("Captain", c.inUse)
        assertFalse("Pete" in c.personas)

        m.delete("Captain")
        assertEquals("coach", c.inUse)
        assertFalse("Captain" in c.personas)
    }

    @Test
    fun `editing another coach leaves the one in use alone`() = run { c, m ->
        m.edit(c.coaches.single { it.name == "beginner" })
        m.draft!!.text = "Mine"
        m.save()
        assertEquals("coach", c.inUse)
        assertTrue(c.coaches.single { it.name == "beginner" }.edited)
        m.reset("beginner")
        assertFalse(c.coaches.single { it.name == "beginner" }.edited)
    }

    @Test
    fun `a refused save keeps the editor open`() = run { c, m ->
        m.create()
        m.draft!!.name = "Coach"
        m.save()
        assertNotNull(m.problem)
        m.draft!!.name = "Fine"
        m.draft!!.text = " "
        m.save()
        assertNotNull(m.problem)
        assertEquals("Fine", m.draft!!.name)
        assertEquals(3, c.coaches.size)
    }

    @Test
    fun `leaving asks only when something was typed`() = run { c, m ->
        m.copy(c.coaches.single { it.name == "coach" })
        assertEquals("coach copy", m.draft!!.name)
        m.back()
        assertNull(m.draft)
        assertTrue(m.isOpen)

        m.create()
        m.draft!!.text += " more"
        m.close()
        assertTrue(m.isOpen)
        m.stay()
        assertNotNull(m.draft)
        m.close()
        m.leaving!!()
        assertFalse(m.isOpen)
        assertNull(m.draft)
    }
}
