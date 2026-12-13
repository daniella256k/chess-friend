package dev.chessfriend.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.res.loadSvgPainter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import java.io.File

@Composable
actual fun PlatformDialog(
    title: String,
    width: Dp,
    height: Dp,
    onClose: () -> Unit,
    resizable: Boolean,
    content: @Composable () -> Unit,
) {
    DialogWindow(
        onCloseRequest = onClose,
        title = title,
        state = rememberDialogState(width = width, height = height),
        resizable = resizable,
    ) { content() }
}

@Composable
actual fun VerticalScrollbar(state: ScrollState, modifier: Modifier) =
    androidx.compose.foundation.VerticalScrollbar(rememberScrollbarAdapter(state), modifier)

@Composable
actual fun VerticalScrollbar(state: LazyListState, modifier: Modifier) =
    androidx.compose.foundation.VerticalScrollbar(rememberScrollbarAdapter(state), modifier)

actual fun loadResourceSvg(path: String, density: Density): Painter {
    val stream = Thread.currentThread().contextClassLoader.getResourceAsStream(path) ?: error("Missing resource $path")
    return stream.use { loadSvgPainter(it, density) }
}

@OptIn(ExperimentalComposeUiApi::class)
actual fun plainTextClip(text: String): ClipEntry = ClipEntry(java.awt.datatransfer.StringSelection(text))

@OptIn(ExperimentalComposeUiApi::class)
actual fun ClipEntry.plainText(): String? = runCatching {
    (nativeClipEntry as? java.awt.datatransfer.Transferable)?.getTransferData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String
}.getOrNull()

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {}

actual fun loadLogo(density: Density): Painter = loadResourceSvg("logo/logo.svg", density)

actual val environmentKeys: Boolean = true

actual val secretStorageName: String = "Windows DPAPI"

actual val openFolder: ((File) -> Unit)? = { dir ->
    runCatching { dir.mkdirs(); java.awt.Desktop.getDesktop().open(dir) }
}

actual object MoveSound {
    private var clip: javax.sound.sampled.Clip? = null
    private var failed = false

    @Synchronized
    actual fun prepare() {
        if (clip != null || failed) return
        clip = runCatching {
            val bytes = MoveSound::class.java.classLoader.getResourceAsStream("sounds/piece_pop.wav")!!.use { it.readBytes() }
            val stream = javax.sound.sampled.AudioSystem.getAudioInputStream(bytes.inputStream())
            javax.sound.sampled.AudioSystem.getClip().apply { open(stream) }
        }.getOrNull()
        failed = clip == null
    }

    @Synchronized
    actual fun play() {
        prepare()
        val c = clip ?: return
        runCatching {
            c.stop()
            c.framePosition = 0
            c.start()
        }
    }
}

actual val pickEngineFile: (() -> String?)? = {
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Choose Stockfish", java.awt.FileDialog.LOAD)
    dialog.isVisible = true
    dialog.file?.let { File(dialog.directory, it).absolutePath }
}
