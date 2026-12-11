package dev.chessfriend.android

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import dev.chessfriend.app.ui.App

class MainActivity : ComponentActivity() {
    private val controller get() = (application as ChessFriendApp).controller

    override fun onCreate(savedInstanceState: Bundle?) {
        // Draw behind the status and navigation bars, with light icons on the dark background.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            // Keep the app clear of the bars, the camera cutout and the keyboard.
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF1C1A18)).safeDrawingPadding()) {
                App(controller)
            }
        }
    }

    // The activity isn't recreated on rotation (see the manifest), so these mean the app
    // really left or came back to the screen.
    override fun onStart() {
        super.onStart()
        controller.onForeground()
    }

    override fun onStop() {
        controller.onBackground()
        super.onStop()
    }
}
