package dev.chessfriend.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The app's few line icons, drawn on a 24-unit grid; tint them with `Icon`. */
object AppIcons {
    val Undo = line("Undo", "M9 7 4 12l5 5M4 12h11a5 5 0 0 1 0 10h-2")
    val Review = line("Review", "M11 5a6 6 0 1 0 0 12a6 6 0 1 0 0-12M20 20l-4.5-4.5")
    val New = line("New game", "M12 5v14M5 12h14")
    val More = line("More", "M5 12h.01M12 12h.01M19 12h.01", width = 3.2f)
    val Settings = line("Settings", gearPath())
    val Back = line("Back", "m15 5-7 7 7 7")
    val Previous = line("Previous move", "m15 5-7 7 7 7", width = 3f)
    val Next = line("Next move", "m9 5 7 7-7 7", width = 3f)
    val Send = line("Send", "M12 19V5M6 11l6-6 6 6", width = 2.2f)
    val Stop = line("Stop", "M8.5 8.5h7v7h-7Z", width = 7f)
    val SwapAcross = line("Switch sides", "M4 8h15M15 4l4 4-4 4M20 16H5M9 12l-4 4 4 4")
    val Document = line("PGN", "M7 3h7l4 4v14H7ZM14 3v4h4M10 12h5M10 16h5")
    val Paste = line("Paste", "M9 5H6v16h12V5h-3M9 3h6v4H9ZM12 10v7M9 14l3 3 3-3")
    val Copy = line("Copy", "M9 9h11v11H9ZM15 9V4H4v11h5")
    val Edit = line("Edit", "M4 20l1-4.5L16 4.5l3.5 3.5L8.5 19ZM13.5 7l3.5 3.5")
    val Folder = line("Folder", "M3 6h6l2 2.5h10V19H3Z")
    val Assess = line("Assess", "M4 18a8 8 0 1 1 16 0M12 18l4-6")
    val Clear = line("Clear chat", "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5")
    val ReviewGame = line("Review game", "M6 21V4M6 4.5h12l-2.5 4 2.5 4H6")
    val Resign = line("Resign", "M5 21V4c4.5-2.5 9.5 2.5 14 0v10c-4.5 2.5-9.5-2.5-14 0")
    val Play = line("Play", "M8 5.5v13l10-6.5Z", width = 2.5f)
    val Pause = line("Pause", "M8.5 6v12M15.5 6v12", width = 3.2f)
    val First = line("Previous moment", "m18 5-7 7 7 7M6 5v14", width = 2.4f)
    val Last = line("Next moment", "m6 5 7 7-7 7M18 5v14", width = 2.4f)
    val Close = line("Close", "M6 6l12 12M18 6 6 18", width = 2f)
    val Down = line("Open", "m7 10 5 5 5-5")

    /** A cog: eight flat-topped teeth around a ring, with a hole in the middle. */
    private fun gearPath(teeth: Int = 8, outer: Double = 10.0, inner: Double = 7.6, hole: Double = 3.0): String {
        fun at(r: Double, degrees: Double): String {
            val a = Math.toRadians(degrees - 90)
            return "%.2f %.2f".format(java.util.Locale.ROOT, 12 + r * kotlin.math.cos(a), 12 + r * kotlin.math.sin(a))
        }
        val step = 360.0 / teeth
        val outline = (0 until teeth).joinToString("") { k ->
            val c = k * step
            (if (k == 0) "M" else "L") + at(inner, c - step * 0.36) +
                "L" + at(outer, c - step * 0.2) + "L" + at(outer, c + step * 0.2) + "L" + at(inner, c + step * 0.36)
        } + "Z"
        return outline + "M${12 - hole} 12a$hole $hole 0 1 0 ${2 * hole} 0a$hole $hole 0 1 0 ${-2 * hole} 0Z"
    }

    private fun line(name: String, path: String, width: Float = 1.8f) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}
