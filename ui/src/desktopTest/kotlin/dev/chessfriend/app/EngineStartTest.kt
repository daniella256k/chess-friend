package dev.chessfriend.app

import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.BoardSettings
import dev.chessfriend.config.SettingsStore
import dev.chessfriend.engine.EngineLocator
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real controller with a real Stockfish when one can be found; otherwise the test returns early. */
@OptIn(ExperimentalCoroutinesApi::class)
class EngineStartTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() { Dispatchers.resetMain(); main.close() }

    private fun processes(): List<ProcessHandle> = ProcessHandle.current().children()
        .filter { it.isAlive && it.info().command().orElse("").contains("stockfish", ignoreCase = true) }.toList()
    private fun engines() = processes().size

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!withContext(main) { condition() }) {
            check(System.currentTimeMillis() < end) { "Timed out: $what" }
            Thread.sleep(50)
        }
    }

    @Test
    fun `a crashed engine is noticed while idle, and restarting brings it back`() = runBlocking {
        val stockfish = EngineLocator.find(System.getenv("STOCKFISH_PATH"), listOf(File(System.getProperty("user.home"), ".chess-friend/engines")))
            ?: return@runBlocking println("Stockfish not found, skipping")
        val home = Files.createTempDirectory("cf-crash").toFile()
        val store = SettingsStore(home, codec = null)
        store.save(AppSettings(board = BoardSettings(moveSound = false)))
        val others = processes().map { it.pid() }.toSet()
        val c = withContext(main) { AppController(homeDir = home, store = store, findEngine = { stockfish }) }
        try {
            waitUntil("first start") { c.engineStatus is EngineStatus.Ready && c.currentInsight?.eval != null }
            assertEquals(false, withContext(main) { c.canRestartEngine })

            processes().first { it.pid() !in others }.destroyForcibly()
            waitUntil("crash noticed") { c.canRestartEngine }
            assertTrue("crashed" in withContext(main) { c.engineProblem }!!)
            waitUntil("the other process is closed too") { processes().none { it.pid() !in others } }

            withContext(main) { c.restartEngine() }
            waitUntil("restart") { c.engineStatus is EngineStatus.Ready && c.currentInsight?.eval != null }
            assertEquals(null, withContext(main) { c.engineProblem })
        } finally {
            withContext(main) { c.shutdown() }
            home.deleteRecursively()
        }
    }

    @Test
    fun `settings saved while the engines start don't leave extra ones running`() = runBlocking {
        val stockfish = EngineLocator.find(System.getenv("STOCKFISH_PATH"), listOf(File(System.getProperty("user.home"), ".chess-friend/engines")))
            ?: return@runBlocking println("Stockfish not found, skipping")
        val home = Files.createTempDirectory("cf-engines").toFile()
        val store = SettingsStore(home, codec = null)
        store.save(AppSettings(board = BoardSettings(moveSound = false)))
        val before = engines()
        val c = withContext(main) { AppController(homeDir = home, store = store, findEngine = { stockfish }) }
        try {
            withContext(main) { c.saveSettings(c.settings.copy(engine = c.settings.engine.copy(hashMb = 64))) }
            val end = System.currentTimeMillis() + 30_000
            // Both starts have to finish, and the overtaken one's engines to quit.
            Thread.sleep(3_000)
            while (engines() != before + 2 && System.currentTimeMillis() < end) Thread.sleep(50)
            assertEquals(before + 2, engines())
            assertTrue(withContext(main) { c.engineStatus } is EngineStatus.Ready)
        } finally {
            withContext(main) { c.shutdown() }
            home.deleteRecursively()
        }
    }
}
