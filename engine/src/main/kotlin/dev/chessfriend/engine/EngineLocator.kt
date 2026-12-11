package dev.chessfriend.engine

import java.io.File

/** Finds a Stockfish binary when the user hasn't configured one. */
object EngineLocator {
    private val isWindows = System.getProperty("os.name").lowercase().contains("win")

    /**
     * Where package managers put Stockfish on macOS (Homebrew) and Linux (Debian's
     * games folder). Apps opened from Finder or a launcher often don't get these on PATH.
     */
    private val commonDirs = if (isWindows) emptyList() else listOf("/opt/homebrew/bin", "/usr/local/bin", "/usr/games", "/usr/bin").map(::File)

    /**
     * The configured path when it exists; otherwise a `stockfish*` binary in
     * [extraDirs] (e.g. the app's `engines` folder), on PATH, or in [fallbackDirs].
     */
    fun find(
        configured: String?,
        extraDirs: List<File> = emptyList(),
        path: String? = System.getenv("PATH"),
        fallbackDirs: List<File> = commonDirs,
    ): File? {
        configured?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }?.let { return it }
        for (dir in extraDirs) {
            dir.walkTopDown().maxDepth(3).firstOrNull { it.isFile && looksLikeStockfish(it) }?.let { return it }
        }
        val name = if (isWindows) "stockfish.exe" else "stockfish"
        val pathDirs = path.orEmpty().split(File.pathSeparatorChar).filter { it.isNotEmpty() }.map(::File)
        return (pathDirs + fallbackDirs).map { File(it, name) }.firstOrNull { it.isFile }
    }

    private fun looksLikeStockfish(file: File): Boolean {
        val n = file.name.lowercase()
        if (!n.startsWith("stockfish")) return false
        return if (isWindows) n.endsWith(".exe") else file.canExecute()
    }
}
