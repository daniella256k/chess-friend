package dev.chessfriend.engine

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EngineLocatorTest {
    private val name = if (System.getProperty("os.name").lowercase().contains("win")) "stockfish.exe" else "stockfish"

    private fun dirWithEngine(): File = Files.createTempDirectory("cf-engine").toFile().also { dir ->
        File(dir, name).apply { writeText("x"); setExecutable(true) }
    }

    private fun engineIn(dir: File) = File(dir, name)

    @Test
    fun `looks in the configured path, engines folder, PATH, then the fallback folders`() {
        val (configured, engines, onPath, fallback) = List(4) { dirWithEngine() }
        val set = engineIn(configured).path
        assertEquals(engineIn(configured), EngineLocator.find(set, listOf(engines), onPath.path, listOf(fallback)))
        assertEquals(engineIn(engines), EngineLocator.find("", listOf(engines), onPath.path, listOf(fallback)))
        assertEquals(engineIn(onPath), EngineLocator.find(null, emptyList(), onPath.path, listOf(fallback)))
        assertEquals(engineIn(fallback), EngineLocator.find(null, emptyList(), "", listOf(fallback)))
        assertEquals(engineIn(fallback), EngineLocator.find(null, emptyList(), null, listOf(fallback)))
        assertNull(EngineLocator.find(null, emptyList(), null, emptyList()))
    }
}
