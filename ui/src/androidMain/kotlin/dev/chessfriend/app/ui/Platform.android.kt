package dev.chessfriend.app.ui

import android.content.ClipData
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import java.io.File

// On phones, settings and promotion open in-app (PhoneApp); PlatformDialog is only used by the wide layout.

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

/** Android can't draw SVG files itself; [SimpleSvgPainter] covers what the piece sets use. */
actual fun loadResourceSvg(path: String, density: Density): Painter {
    val stream = SimpleSvgPainter::class.java.classLoader?.getResourceAsStream(path) ?: error("Missing resource $path")
    return SimpleSvgPainter.parse(stream.bufferedReader().use { it.readText() })
}

actual fun plainTextClip(text: String): ClipEntry = ClipEntry(ClipData.newPlainText("chess-friend", text))

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

actual fun loadLogo(density: Density): Painter {
    val stream = SimpleSvgPainter::class.java.classLoader?.getResourceAsStream("logo/logo.png") ?: error("Missing logo/logo.png")
    val bitmap = stream.use { android.graphics.BitmapFactory.decodeStream(it) }
    return androidx.compose.ui.graphics.painter.BitmapPainter(bitmap.asImageBitmap())
}

actual val environmentKeys: Boolean = false

actual val secretStorageName: String = "Android Keystore"

/** Android has no folder to show; prompts get an in-app editor instead. */
actual val openFolder: ((File) -> Unit)? = null

/** The Android app ships its own Stockfish. */
actual val pickEngineFile: (() -> String?)? = null
