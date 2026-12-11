package dev.chessfriend.app

import dev.chessfriend.analysis.MoveInsight
import dev.chessfriend.core.MoveRecord

/**
 * Move insights by ply. [invalidate] bumps [generation]: an analysis that
 * started before it was computed with the old analyzer or settings, so its
 * result is handed back to its caller but never cached.
 *
 * Not thread-safe: the controller only touches it on the main thread.
 */
internal class MoveInsightCache {
    private val insights = mutableMapOf<Int, MoveInsight>()

    var generation = 0
        private set

    /** The cached insight for [record], else [compute]'s, cached only if no invalidation came in between. */
    suspend fun get(record: MoveRecord, compute: suspend (MoveRecord) -> MoveInsight): MoveInsight {
        insights[record.ply]?.takeIf { it.move == record }?.let { return it }
        val started = generation
        return compute(record).also { if (started == generation) insights[record.ply] = it }
    }

    fun remove(ply: Int) {
        insights.remove(ply)
    }

    fun invalidate() {
        generation++
        insights.clear()
    }
}
