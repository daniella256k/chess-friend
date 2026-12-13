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

actual fun ClipEntry.plainText(): String? = clipData.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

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

/**
 * A static AudioTrack holding the WAV's samples: needs no Context (unlike SoundPool,
 * which can't read a Java resource) and starts with very little delay.
 */
actual object MoveSound {
    private var track: android.media.AudioTrack? = null
    private var failed = false

    @Synchronized
    actual fun prepare() {
        if (track != null || failed) return
        track = runCatching { load() }.getOrNull()
        failed = track == null
    }

    @Synchronized
    actual fun play() {
        prepare()
        val t = track ?: return
        runCatching {
            if (t.playState != android.media.AudioTrack.PLAYSTATE_STOPPED) t.stop()
            t.reloadStaticData()
            t.play()
        }
    }

    private fun load(): android.media.AudioTrack {
        val bytes = MoveSound::class.java.classLoader!!.getResourceAsStream("sounds/piece_pop.wav")!!.use { it.readBytes() }
        val wav = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "Not a WAV file" }
        var channels = 0
        var rate = 0
        var bits = 0
        var pcm: ByteArray? = null
        var at = 12
        // Walk the chunks: "fmt " says how the samples are laid out, "data" holds them.
        while (at + 8 <= bytes.size && pcm == null) {
            val id = String(bytes, at, 4)
            val size = wav.getInt(at + 4)
            when (id) {
                "fmt " -> {
                    require(wav.getShort(at + 8).toInt() == 1) { "WAV is not plain PCM" }
                    channels = wav.getShort(at + 10).toInt()
                    rate = wav.getInt(at + 12)
                    bits = wav.getShort(at + 22).toInt()
                }
                "data" -> pcm = bytes.copyOfRange(at + 8, minOf(at + 8 + size, bytes.size))
            }
            at += 8 + size + (size and 1)
        }
        val samples = requireNotNull(pcm) { "WAV has no data" }
        require(bits == 16 && channels in 1..2) { "WAV must be 16-bit mono or stereo" }
        val format = android.media.AudioFormat.Builder()
            .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate)
            .setChannelMask(if (channels == 1) android.media.AudioFormat.CHANNEL_OUT_MONO else android.media.AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val attributes = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_GAME)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        return android.media.AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setTransferMode(android.media.AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size)
            .build()
            .also { it.write(samples, 0, samples.size) }
    }
}
