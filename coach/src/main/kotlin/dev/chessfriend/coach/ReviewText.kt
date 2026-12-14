package dev.chessfriend.coach

/** A game review split into its parts; parts not written (yet) are empty. */
data class ReviewChapters(val story: String, val moments: List<String>, val takeaways: String)

/**
 * The shape of a game review: one reply, with a Markdown heading per part. Plain
 * headings rather than JSON, so every model manages it, it can be shown while it
 * streams in, and a reply that ignores them is still readable (all of it becomes the story).
 */
object ReviewText {
    const val STORY = "The Story"
    const val TAKEAWAYS = "Takeaways"

    /** The headings to ask for, one per line, given each moment's move (`6... Nf6`). */
    fun outline(moments: List<String>): String = (listOf(STORY) + moments + TAKEAWAYS).joinToString("\n") { "## $it" }

    fun parse(text: String, moments: List<String>): ReviewChapters {
        val keys = moments.map(::normal)
        val parts = List(moments.size + 2) { StringBuilder() }
        var current = 0
        for (line in text.lineSequence()) {
            val heading = HEADING.matchEntire(line.trim())?.groupValues?.get(1)
            val found = heading?.let { target(normal(it), keys) }
            when {
                found != null -> current = found
                // A heading of the model's own: part of the text it's in.
                heading != null -> parts[current].append("**").append(heading.replace("*", "").trim()).append("**\n")
                else -> parts[current].append(line).append('\n')
            }
        }
        val done = parts.map { it.toString().trim() }
        return ReviewChapters(done.first(), done.subList(1, done.size - 1), done.last())
    }

    private fun target(heading: String, keys: List<String>): Int? = when {
        heading.endsWith(normal(STORY)) -> 0
        heading.endsWith(normal(TAKEAWAYS)) -> keys.size + 1
        // The whole move must match: 1.e4 isn't 11.e4.
        else -> keys.indexOfFirst { key ->
            val at = heading.indexOf(key)
            at >= 0 && heading.getOrNull(at - 1)?.isDigit() != true && heading.getOrNull(at + key.length)?.isLetterOrDigit() != true
        }.takeIf { it >= 0 }?.plus(1)
    }

    /** Models vary the spacing, add `?!`, bold the move or write `…`. */
    private fun normal(heading: String) = heading.replace("…", "...").filterNot { it.isWhitespace() || it in "*`?!+#:" }.lowercase()

    private val HEADING = Regex("#{1,6}\\s+(.+?)\\s*#*")
}
