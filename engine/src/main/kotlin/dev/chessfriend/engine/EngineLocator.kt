package dev.chessfriend.engine

import java.io.File

/** Finds a Stockfish binary when the user hasn't configured one. */
object EngineLocator {
    private val isWindows = System.getProperty("os.name").lowercase().contains("win")

    /**
     * The configured path when it exists; otherwise a `stockfish*` binary in
     * [extraDirs] (e.g. the app's `engines` folder) or on PATH.
     */
    fun find(configured: String?, extraDirs: List<File> = emptyList()): File? {
        configured?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }?.let { return it }
        for (dir in extraDirs) {
            dir.walkTopDown().maxDepth(3).firstOrNull { it.isFile && looksLikeStockfish(it) }?.let { return it }
        }
        val path = System.getenv("PATH") ?: return null
        val names = if (isWindows) listOf("stockfish.exe") else listOf("stockfish")
        for (entry in path.split(File.pathSeparatorChar)) {
            for (n in names) {
                val f = File(entry, n)
                if (f.isFile) return f
            }
        }
        return null
    }

    private fun looksLikeStockfish(file: File): Boolean {
        val n = file.name.lowercase()
        if (!n.startsWith("stockfish")) return false
        return if (isWindows) n.endsWith(".exe") else file.canExecute()
    }
}
