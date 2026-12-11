package dev.chessfriend.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import dev.chessfriend.app.ui.loadLogoPainter
import org.jetbrains.skia.EncodedImageFormat
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Renders the logo into the packaged app's icons, `icon.icns` (macOS) and
 * `icon.png` (Linux): `./gradlew :app:desktopIcons`. logo.svg stays the one source.
 */
fun main(args: Array<String>) {
    val dir = File(args.firstOrNull() ?: "app")
    val logo = loadLogoPainter()
    fun png(px: Int): ByteArray = ImageComposeScene(px, px, Density(1f)) { Image(logo, null, Modifier.fillMaxSize()) }.use { it.render().encodeToData(EncodedImageFormat.PNG)!!.bytes }

    File(dir, "icon.png").writeBytes(png(512))

    // An .icns file is a header, then one PNG per size, each with a type code and its length.
    val sizes = listOf("ic11" to 32, "ic12" to 64, "ic07" to 128, "ic13" to 256, "ic08" to 256, "ic14" to 512, "ic09" to 512, "ic10" to 1024)
    val body = ByteArrayOutputStream()
    DataOutputStream(body).use { out ->
        for ((type, px) in sizes) {
            val image = png(px)
            out.writeBytes(type)
            out.writeInt(image.size + 8)
            out.write(image)
        }
    }
    DataOutputStream(File(dir, "icon.icns").outputStream()).use { out ->
        out.writeBytes("icns")
        out.writeInt(body.size() + 8)
        body.writeTo(out)
    }
    println("Wrote icon.png and icon.icns in $dir")
    kotlin.system.exitProcess(0)
}
