package dev.chessfriend.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The few line icons the phone layout needs, drawn on a 24-unit grid; tint them with `Icon`. */
object AppIcons {
    val Undo = line("Undo", "M9 7 4 12l5 5M4 12h11a5 5 0 0 1 0 10h-2")
    val Review = line("Review", "M11 5a6 6 0 1 0 0 12a6 6 0 1 0 0-12M20 20l-4.5-4.5")
    val Swap = line("Swap side", "M7 4v14M3 14l4 4 4-4M17 20V6M13 10l4-4 4 4")
    val New = line("New game", "M12 5v14M5 12h14")
    val More = line("More", "M5 12h.01M12 12h.01M19 12h.01", width = 3.2f)
    val Settings = line("Settings", gearPath())
    val Back = line("Back", "m15 5-7 7 7 7")
    val Previous = line("Previous move", "m15 5-7 7 7 7", width = 3f)
    val Next = line("Next move", "m9 5 7 7-7 7", width = 3f)
    val Send = line("Send", "M4 12h14M13 6l6 6-6 6")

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
