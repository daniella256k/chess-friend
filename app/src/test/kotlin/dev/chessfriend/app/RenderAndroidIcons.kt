package dev.chessfriend.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import dev.chessfriend.app.ui.loadLogoPainter
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Renders the logo into the Android launcher icon's foreground layer, one PNG
 * per screen density, and the logo PNG the Android About page shows: `./gradlew :app:androidIcons`. Android has no SVG
 * support, so logo.svg stays the one source and these are regenerated from it.
 *
 * An adaptive icon is 108 dp square, and launchers may crop it to a 66 dp circle;
 * the logo sits inside that circle.
 */
fun main(args: Array<String>) {
    val res = File(args.firstOrNull() ?: "androidApp/src/main/res")
    val logo = loadLogoPainter()
    val densities = mapOf("mdpi" to 1f, "hdpi" to 1.5f, "xhdpi" to 2f, "xxhdpi" to 3f, "xxxhdpi" to 4f)
    for ((name, scale) in densities) {
        val canvas = (108 * scale).toInt()
        ImageComposeScene(canvas, canvas, Density(scale)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Image(logo, null, Modifier.size((108 * 0.56).dp))
            }
        }.use { scene ->
            val file = File(res, "mipmap-$name/ic_launcher_foreground.png")
            file.parentFile.mkdirs()
            file.writeBytes(scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes)
            println("Wrote $file")
        }
    }
    // The logo for the About page on Android, which can't draw the SVG: 64 dp at up to 4x density.
    args.getOrNull(1)?.let { path ->
        ImageComposeScene(256, 256, Density(1f)) { Image(logo, null, Modifier.fillMaxSize()) }.use { scene ->
            val file = File(path)
            file.parentFile.mkdirs()
            file.writeBytes(scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes)
            println("Wrote $file")
        }
    }
    kotlin.system.exitProcess(0)
}
