package dev.chessfriend.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.chessfriend.app.ui.App
import dev.chessfriend.config.WindowSettings

fun main() {
    val controller = AppController()
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { controller.shutdown() } })
    application {
        // Open at the size in settings.json ("window"), never more than ~92% of the usable screen area.
        val start = controller.settings.window
        val usable = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        val state = rememberWindowState(
            width = minOf(start.startWidth, (usable.width * 0.92).toInt()).dp,
            height = minOf(start.startHeight, (usable.height * 0.92).toInt()).dp,
            position = WindowPosition.Aligned(androidx.compose.ui.Alignment.Center),
        )
        Window(
            onCloseRequest = {
                controller.shutdown()
                exitApplication()
            },
            title = "Chess Friend",
            state = state,
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = java.awt.Dimension(WindowSettings.MIN_WIDTH, WindowSettings.MIN_HEIGHT)
                // Pixel-art logo in two hand-drawn sizes: Windows picks the 16px one for the title bar
                // and the 36px one for the taskbar / Alt-Tab, so neither gets blurrily resampled.
                window.iconImages = listOf("logo/logo-16.png", "logo/logo.png").map { path ->
                    Thread.currentThread().contextClassLoader.getResourceAsStream(path)!!.use(javax.imageio.ImageIO::read)
                }
            }
            App(controller)
        }
    }
}
