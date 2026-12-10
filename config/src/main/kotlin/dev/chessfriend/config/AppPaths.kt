package dev.chessfriend.config

import java.io.File

/**
 * Where the app keeps its files:
 *
 * ```
 * ~/.chess-friend/          (C:\Users\<you>\.chess-friend on Windows)
 *   settings.json           tunables (hand-editable)
 *   api-keys.json           encrypted keys
 *   prompts/system/         coach personas (.md), pick one in the app
 *   prompts/                message templates (.md)
 *   engines/                drop a stockfish binary here (found automatically)
 * ```
 *
 * The home folder rather than %APPDATA%: packaged (MSIX) apps on Windows,
 * and every process they launch, get a private redirected copy of AppData,
 * so a run started from one of them and a run started from a terminal would
 * see different files. The home folder is never redirected.
 *
 * Override with `-Dchessfriend.home=...` or `CHESS_FRIEND_HOME`.
 */
object AppPaths {
    val home: File by lazy {
        val override = System.getProperty("chessfriend.home") ?: System.getenv("CHESS_FRIEND_HOME")
        if (!override.isNullOrBlank()) return@lazy File(override).apply { mkdirs() }
        val dir = File(System.getProperty("user.home"), ".chess-friend")
        if (!dir.exists()) migrateLegacy(dir)
        dir.apply { mkdirs() }
    }

    val prompts: File get() = File(home, "prompts")
    val engines: File get() = File(home, "engines").apply { mkdirs() }

    /** Earlier versions used %APPDATA%\chess-friend; copy it over once. */
    private fun migrateLegacy(target: File) {
        val legacy = System.getenv("APPDATA")?.let { File(it, "chess-friend") } ?: return
        if (!legacy.isDirectory) return
        runCatching { legacy.copyRecursively(target, overwrite = false) }
    }
}
