package dev.chessfriend.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.chessfriend.app.ui.App
import dev.chessfriend.app.ui.loadLogoPainter
import dev.chessfriend.app.ui.logoIconImages
import dev.chessfriend.app.ui.onStepKey
import dev.chessfriend.config.WindowSettings

fun main() {
    // The game and chat are kept between runs, as on Android.
    val controller = AppController(sessionFile = java.io.File(dev.chessfriend.config.AppPaths.home, "session.json"))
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
        val logo = remember { loadLogoPainter() }
        Window(
            onCloseRequest = {
                controller.saveSession()
                controller.shutdown()
                exitApplication()
            },
            title = "Chess Friend",
            icon = logo,
            state = state,
            onKeyEvent = controller::onStepKey,
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = java.awt.Dimension(WindowSettings.MIN_WIDTH, WindowSettings.MIN_HEIGHT)
                // The logo at every icon size, so the title bar and taskbar each get a sharp render.
                window.iconImages = logoIconImages(logo)
            }
            App(controller)
        }
    }
}
