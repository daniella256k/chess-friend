package dev.chessfriend.android

import android.app.Application
import dev.chessfriend.app.AppController
import dev.chessfriend.config.SettingsStore
import java.io.File

/**
 * Holds the one [AppController] for the app's lifetime, so turning the phone
 * (which recreates the Activity) keeps the game, the chat and any reply in flight.
 */
class ChessFriendApp : Application() {
    val controller: AppController by lazy {
        val home = File(filesDir, "chess-friend")
        val store = SettingsStore(home, codec = KeystoreCodec())
        if (!File(home, "settings.json").isFile) store.save(phoneDefaults(store.load()))
        AppController(
            homeDir = home,
            store = store,
            // Stockfish is bundled as a native library (see androidApp/build.gradle.kts); the path setting doesn't apply.
            findEngine = { File(applicationInfo.nativeLibraryDir, "libstockfish.so").takeIf { it.isFile } },
            engineMissingMessage = "Stockfish is missing from this install. Reinstall the app.",
            // Android may end the app whenever it's in the background: keep the game and chat.
            sessionFile = File(home, "session.json"),
            bundledEngine = true,
        )
    }

    /** First-run settings for a phone: a lighter engine budget, to spare the battery. */
    private fun phoneDefaults(s: dev.chessfriend.config.AppSettings) = s.copy(
        engine = s.engine.copy(threads = 1, hashMb = 64, depth = 14),
    )
}
