package dev.chessfriend.app.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.res.loadSvgPainter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.awt.Image

/** The app logo, `resources/logo/logo.svg`: the one source for the window icons and the README. */
fun loadLogoPainter(): Painter =
    Thread.currentThread().contextClassLoader.getResourceAsStream("logo/logo.svg")!!.use { loadSvgPainter(it, Density(1f)) }

/**
 * The logo rendered at every size Windows asks for (title bar at 100–200% scaling,
 * taskbar, Alt-Tab), so the OS picks a close match instead of resampling one image.
 */
fun logoIconImages(painter: Painter = loadLogoPainter()): List<Image> =
    listOf(16, 20, 24, 32, 40, 48, 64, 128, 256).map { px ->
        painter.toAwtImage(Density(1f), LayoutDirection.Ltr, Size(px.toFloat(), px.toFloat()))
    }
