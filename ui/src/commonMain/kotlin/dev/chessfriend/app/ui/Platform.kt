package dev.chessfriend.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import java.io.File

// What the shared UI needs from the platform it runs on. Each is implemented
// in desktopMain and androidMain; nothing else in the shared code is platform-specific.

/** A dialog: its own window on desktop, an overlay on Android. */
@Composable
expect fun PlatformDialog(
    title: String,
    width: Dp,
    height: Dp,
    onClose: () -> Unit,
    resizable: Boolean = true,
    content: @Composable () -> Unit,
)

/** A draggable scrollbar on desktop; nothing on touch screens, where you scroll the content itself. */
@Composable
expect fun VerticalScrollbar(state: ScrollState, modifier: Modifier = Modifier)

@Composable
expect fun VerticalScrollbar(state: LazyListState, modifier: Modifier = Modifier)

/** An SVG from the app's resources, such as `pieces/mpchess/wK.svg`. */
expect fun loadResourceSvg(path: String, density: Density): Painter

/** A clipboard entry holding plain text, for `LocalClipboard.current.setClipEntry`. */
expect fun plainTextClip(text: String): ClipEntry

/** The plain text in a clipboard entry, or null when it holds none. */
expect fun ClipEntry.plainText(): String?

/** Calls [onBack] for the system back gesture while [enabled]; desktop has none. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)

/** The app logo (logo/logo.svg). Android can't draw that SVG, so it gets a PNG rendered from it (`:app:androidIcons`). */
expect fun loadLogo(density: Density): Painter

/** True where an API key can be read from an environment variable (desktop; a phone app has none to set). */
expect val environmentKeys: Boolean

/** What encrypts saved API keys, for the settings hint ("Windows DPAPI"). */
expect val secretStorageName: String

/** Opens a folder in the file manager; null where there's none to open, and the UI hides the button. */
expect val openFolder: ((File) -> Unit)?

/** Asks for an engine binary and returns its path, or null if cancelled; null where the engine is built in. */
expect val pickEngineFile: (() -> String?)?

/** The move sound, `sounds/piece_pop.wav` (16-bit PCM WAV). Best effort: without audio output, nothing plays. */
expect object MoveSound {
    /** Loads the sound ahead of the first move. Slow-ish: call it off the UI thread. */
    fun prepare()

    /** Plays the sound from the start, cutting off a play still sounding. */
    fun play()
}
