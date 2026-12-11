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
            // Stockfish isn't bundled yet: free play and the coach work without it.
            findEngine = { null },
            engineMissingMessage = "No Stockfish in this build yet: free play only.",
        )
    }

    /** First-run settings for a phone: free play until Stockfish ships, and a lighter engine budget for later. */
    private fun phoneDefaults(s: dev.chessfriend.config.AppSettings) = s.copy(
        play = s.play.copy(vsEngine = false),
        engine = s.engine.copy(threads = 1, hashMb = 64, depth = 14),
    )
}
