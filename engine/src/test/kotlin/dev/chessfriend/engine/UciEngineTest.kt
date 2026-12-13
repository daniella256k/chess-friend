package dev.chessfriend.engine

import dev.chessfriend.core.START_FEN
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UciEngineTest {
    /** A script that runs [HangingEngine], as an engine is started from a file without arguments. */
    private fun script(dir: File): File {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val classes = File(HangingEngine::class.java.protectionDomain.codeSource.location.toURI()).path
        val command = "\"$java\" -cp \"$classes\" ${HangingEngine::class.java.name}"
        val windows = System.getProperty("os.name").lowercase().contains("win")
        return File(dir, if (windows) "engine.cmd" else "engine.sh").apply {
            writeText(if (windows) "@$command\r\n" else "#!/bin/sh\nexec $command\n")
            setExecutable(true)
        }
    }

    @Test
    fun `a silent search is waited for while the engine answers, and given up on when it doesn't`() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("cf-uci").toFile()
        val engine = UciEngine.start(script(dir).path, silenceMs = 500)
        try {
            assertEquals("e2e4", engine.bestMove(START_FEN, SearchLimits())?.uci)
            val e = withTimeout(4_000) { assertFailsWith<EngineException> { engine.bestMove("8/8/8/8/8/8/k7/7K w - - 0 1", SearchLimits()) } }
            assertContains(e.message!!, "stopped responding")
            assertContains(withTimeout(1_000) { engine.awaitExit() }, "stopped responding")
        } finally {
            engine.close()
            dir.deleteRecursively()
        }
    }
}
