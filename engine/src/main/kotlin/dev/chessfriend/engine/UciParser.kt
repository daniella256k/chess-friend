package dev.chessfriend.engine

import dev.chessfriend.core.UciMove

/** Parsing of the UCI lines we care about. Pure functions; unit tested without an engine. */
object UciParser {
    data class Info(val depth: Int, val multiPv: Int, val score: Score, val pv: List<UciMove>, val isBound: Boolean)

    /**
     * Parses an `info ... score ... pv ...` line. Lines without a score or pv
     * (currmove updates, strings) return null. Lowerbound/upperbound scores
     * are flagged so callers can prefer exact ones.
     */
    fun parseInfo(line: String): Info? {
        if (!line.startsWith("info ")) return null
        val tokens = line.split(' ').filter { it.isNotEmpty() }
        var depth = 0
        var multiPv = 1
        var score: Score? = null
        var bound = false
        var pv: List<UciMove> = emptyList()
        var i = 1
        while (i < tokens.size) {
            when (tokens[i]) {
                "depth" -> { depth = tokens.getOrNull(i + 1)?.toIntOrNull() ?: 0; i += 2 }
                "multipv" -> { multiPv = tokens.getOrNull(i + 1)?.toIntOrNull() ?: 1; i += 2 }
                "score" -> {
                    val kind = tokens.getOrNull(i + 1)
                    val value = tokens.getOrNull(i + 2)?.toIntOrNull()
                    if (value != null) {
                        score = when (kind) {
                            "cp" -> Score(cp = value)
                            "mate" -> Score(mate = value)
                            else -> null
                        }
                    }
                    i += 3
                    if (tokens.getOrNull(i) == "lowerbound" || tokens.getOrNull(i) == "upperbound") { bound = true; i++ }
                }
                "pv" -> {
                    pv = tokens.drop(i + 1).mapNotNull { runCatching { UciMove.parse(it) }.getOrNull() }
                    i = tokens.size
                }
                "string" -> i = tokens.size
                else -> i++
            }
        }
        if (score == null || pv.isEmpty() && score.mate != 0) return null
        return Info(depth, multiPv, score, pv, bound)
    }

    /** `bestmove e2e4 ponder e7e5` gives e2e4, `bestmove (none)` gives null. */
    fun parseBestMove(line: String): UciMove? {
        val token = line.split(' ').getOrNull(1) ?: return null
        return runCatching { UciMove.parse(token) }.getOrNull()
    }

    /** `id name Stockfish 17` gives `Stockfish 17`. */
    fun parseIdName(line: String): String? =
        if (line.startsWith("id name ")) line.removePrefix("id name ").trim() else null
}
