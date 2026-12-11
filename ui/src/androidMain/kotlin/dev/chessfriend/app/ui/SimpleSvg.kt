package dev.chessfriend.app.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser

/**
 * A painter for simple SVG files, as Android has no SVG support. It handles
 * what the piece sets use: `<path>` elements with a solid fill and/or
 * stroke (from attributes or `style`), each with an optional `matrix`,
 * `scale` or `translate` transform, inside a `viewBox`. Transforms are
 * applied to the canvas, so strokes scale exactly as in a browser.
 */
internal class SimpleSvgPainter(private val viewBox: Size, private val shapes: List<Shape>) : Painter() {
    internal class Shape(val path: Path, val fill: Color?, val stroke: Color?, val strokeWidth: Float, val transform: Matrix?)

    override val intrinsicSize: Size get() = Size.Unspecified

    override fun DrawScope.onDraw() {
        withTransform({ scale(size.width / viewBox.width, size.height / viewBox.height, pivot = androidx.compose.ui.geometry.Offset.Zero) }) {
            for (s in shapes) {
                withTransform({ s.transform?.let { transform(it) } }) {
                    s.fill?.let { drawPath(s.path, it) }
                    s.stroke?.let { drawPath(s.path, it, style = Stroke(width = s.strokeWidth)) }
                }
            }
        }
    }

    companion object {
        private val attr = Regex("""([\w:-]+)\s*=\s*"([^"]*)"""")

        fun parse(svg: String): SimpleSvgPainter {
            val root = Regex("""<svg\b[^>]*>""").find(svg)?.value ?: error("Not an SVG")
            val box = attrs(root)["viewBox"]?.trim()?.split(Regex("[\\s,]+"))?.map { it.toFloat() }
                ?: error("SVG without a viewBox")
            val shapes = Regex("""<path\b([^>]*)>""").findAll(svg).mapNotNull { m ->
                val a = attrs(m.groupValues[1])
                val d = a["d"] ?: return@mapNotNull null
                val style = a["style"].orEmpty().split(';').mapNotNull { kv ->
                    kv.split(':', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
                }.toMap()
                fun prop(name: String) = style[name] ?: a[name]
                Shape(
                    path = PathParser().parsePathString(d).toPath(),
                    fill = color(prop("fill") ?: "#000"),
                    stroke = color(prop("stroke") ?: "none"),
                    strokeWidth = prop("stroke-width")?.toFloatOrNull() ?: 1f,
                    transform = a["transform"]?.let(::transform),
                )
            }.toList()
            return SimpleSvgPainter(Size(box[2], box[3]), shapes)
        }

        private fun attrs(tag: String) = attr.findAll(tag).associate { it.groupValues[1] to it.groupValues[2] }

        private fun color(value: String): Color? {
            val v = value.trim()
            if (!v.startsWith("#")) return null // "none" (and anything fancier, which the piece sets don't use)
            val hex = v.drop(1).let { if (it.length == 3) it.map { c -> "$c$c" }.joinToString("") else it }
            return Color(0xFF000000 or hex.toLong(16))
        }

        private fun transform(value: String): Matrix {
            val name = value.substringBefore('(').trim()
            val n = value.substringAfter('(').substringBefore(')').trim().split(Regex("[\\s,]+")).map { it.toFloat() }
            // SVG's matrix(a b c d e f) maps (x, y) to (a·x + c·y + e, b·x + d·y + f).
            val (a, b, c, d, e, f) = when (name) {
                "matrix" -> n
                "scale" -> listOf(n[0], 0f, 0f, n.getOrElse(1) { n[0] }, 0f, 0f)
                "translate" -> listOf(1f, 0f, 0f, 1f, n[0], n.getOrElse(1) { 0f })
                else -> error("Unsupported SVG transform: $value")
            }
            return Matrix().apply {
                this[0, 0] = a; this[0, 1] = b
                this[1, 0] = c; this[1, 1] = d
                this[3, 0] = e; this[3, 1] = f
            }
        }

        private operator fun List<Float>.component6() = this[5]
    }
}
