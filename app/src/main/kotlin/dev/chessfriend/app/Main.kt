package dev.chessfriend.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.chessfriend.app.ui.App

fun main() {
    val controller = AppController()
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { controller.shutdown() } })
    application {
        // Fit the screen we open on: 1440x900 is the ideal, never more than ~92% of the usable area.
        val usable = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        val state = rememberWindowState(
            width = minOf(1440, (usable.width * 0.92).toInt()).dp,
            height = minOf(900, (usable.height * 0.92).toInt()).dp,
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
            LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(900, 600) }
            App(controller)
        }
    }
}
