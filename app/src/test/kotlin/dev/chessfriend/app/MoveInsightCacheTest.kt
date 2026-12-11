package dev.chessfriend.app

import dev.chessfriend.analysis.Analyzer
import dev.chessfriend.analysis.MoveInsight
import dev.chessfriend.core.Game
import dev.chessfriend.core.MoveRecord
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class MoveInsightCacheTest {
    private val analyzer = Analyzer(null)

    @Test
    fun `caches per ply until invalidated`() = runTest {
        val record = Game().play("e2e4")!!
        val cache = MoveInsightCache()
        var computed = 0
        val compute: suspend (MoveRecord) -> MoveInsight = { computed++; analyzer.move(it) }

        val first = cache.get(record, compute)
        assertSame(first, cache.get(record, compute))
        assertEquals(1, computed)

        cache.invalidate()
        cache.get(record, compute)
        assertEquals(2, computed)
    }

    @Test
    fun `an analysis started before an invalidation is not cached after it`() = runTest {
        val record = Game().play("e2e4")!!
        val cache = MoveInsightCache()
        val gate = CompletableDeferred<Unit>()
        var computed = 0

        // Stands in for analyse() on the old analyzer: suspended mid-search.
        val stale = async { cache.get(record) { computed++; gate.await(); analyzer.move(it) } }
        yield()
        cache.invalidate()
        gate.complete(Unit)
        stale.await()

        // The stale result went back to its caller only: the next lookup computes afresh, and caches that.
        cache.get(record) { computed++; analyzer.move(it) }
        cache.get(record) { computed++; analyzer.move(it) }
        assertEquals(2, computed)
    }
}
