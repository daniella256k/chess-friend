package dev.chessfriend.app.ui

import android.content.ClipData
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import java.io.File

// Phase 2 replaces these dialogs with in-app pages; Phase 3 adds the piece images.

@Composable
actual fun PlatformDialog(
    title: String,
    width: Dp,
    height: Dp,
    onClose: () -> Unit,
    resizable: Boolean,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onClose) { content() }
}

@Composable
actual fun VerticalScrollbar(state: ScrollState, modifier: Modifier) {}

@Composable
actual fun VerticalScrollbar(state: LazyListState, modifier: Modifier) {}

actual fun loadResourceSvg(path: String, density: Density): Painter =
    // Android can't draw SVG files: the pieces will ship as vector drawables.
    TODO("Piece and logo images on Android (phase 3): $path")

actual fun plainTextClip(text: String): ClipEntry = ClipEntry(ClipData.newPlainText("chess-friend", text))

/** Android has no folder to show; prompts get an in-app editor instead. */
actual val openFolder: ((File) -> Unit)? = null

/** The Android app ships its own Stockfish. */
actual val pickEngineFile: (() -> String?)? = null
