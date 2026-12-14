package dev.chessfriend.analysis

import dev.chessfriend.core.Color
import dev.chessfriend.core.GameStatus
import kotlin.math.abs

/** Why a move is worth stopping at in a game review. */
enum class MomentKind {
    /** The student's inaccuracy or worse. */
    MISTAKE,
    /** The opponent had just slipped, and the student's move let them off. */
    MISSED_CHANCE,
    /** No label, yet the student's chances took a real step down here. */
    TURNING_POINT,
    /** The opponent's inaccuracy or worse, which the student didn't let slip. */
    OPPONENT_SLIP,
    /** The one good move in the position, and it was found (by either side). */
    ONLY_MOVE,
    /** Where the forced mate that ended the game began. */
    FINISH,
}

data class KeyMoment(val insight: MoveInsight, val kind: MomentKind) {
    val ply: Int get() = insight.move.ply

    /** The verdict in a few words, for a chip. */
    val label: String
        get() = when (kind) {
            MomentKind.MISTAKE -> insight.classification.label
            MomentKind.MISSED_CHANCE -> "missed chance"
            MomentKind.TURNING_POINT -> "turning point"
            MomentKind.OPPONENT_SLIP -> "their ${insight.classification.label}"
            MomentKind.ONLY_MOVE -> "only move"
            MomentKind.FINISH -> mateIn(insight)?.let { "mate in $it" } ?: "checkmate"
        }
}

/**
 * Picks the moves a game review stops at. Labels alone aren't enough: a game can
 * be lost in small steps, none of them an inaccuracy. So moves are ranked by how
 * far the win chance swung, and the best few are kept, in game order.
 */
object KeyMoments {
    /** The smallest drop in win chance that counts as a turning point. */
    const val TURNING_DROP = 5.0
    /** How far behind the second-best move must be for the best one to be the "only" move. */
    const val ONLY_MOVE_GAP = 15.0
    /** Above this the game is decided: finding the best move no longer matters much. */
    private const val DECIDED = 90.0

    /**
     * The moments among [insights], one per move from the start of the game.
     * [student] is null when the student moved both sides. Unless the game
     * [isOver], the opponent's latest move is left out: calling it a slip would
     * tell the student there's something to find right now.
     */
    fun pick(insights: List<MoveInsight>, student: Color?, isOver: Boolean): List<KeyMoment> {
        val finish = finish(insights)
        val scored = insights.mapIndexedNotNull { i, mi ->
            val mine = student == null || mi.move.color == student
            if (!mine && !isOver && i == insights.lastIndex) return@mapIndexedNotNull null
            score(mi, mine, insights.getOrNull(i - 1), insights.getOrNull(i + 1), student)
        }.filter { it.first.ply != finish?.ply }.sortedByDescending { it.second }

        val room = limit(insights.size) - if (finish != null) 1 else 0
        val chosen = mutableListOf<KeyMoment>()
        for ((moment, _) in scored) {
            if (chosen.size >= room) break
            // Small steps right next to a bigger moment belong to the same story.
            if (moment.kind == MomentKind.TURNING_POINT && chosen.any { abs(it.ply - moment.ply) <= 2 }) continue
            chosen += moment
        }
        return (chosen + listOfNotNull(finish)).sortedBy { it.ply }
    }

    /** 3 moments for a short game, up to 7 for a long one. */
    private fun limit(plies: Int) = (plies / 8 + 1).coerceIn(3, 7)

    private fun score(mi: MoveInsight, mine: Boolean, previous: MoveInsight?, next: MoveInsight?, student: Color?): Pair<KeyMoment, Double>? {
        val labelled = mi.classification >= MoveClass.INACCURACY
        if (mine) {
            val slipBefore = previous?.takeIf { student != null && it.classification >= MoveClass.INACCURACY }?.winDrop
            if (slipBefore != null && mi.winDrop >= TURNING_DROP && mi.winDrop >= slipBefore / 2) return KeyMoment(mi, MomentKind.MISSED_CHANCE) to mi.winDrop
            if (labelled) return KeyMoment(mi, MomentKind.MISTAKE) to mi.winDrop
            if (mi.winDrop >= TURNING_DROP) return KeyMoment(mi, MomentKind.TURNING_POINT) to mi.winDrop
        } else if (labelled) {
            // Given straight back: the student's next move tells that story.
            val givenBack = next != null && next.winDrop >= TURNING_DROP && next.winDrop >= mi.winDrop / 2
            return if (givenBack) null else KeyMoment(mi, MomentKind.OPPONENT_SLIP) to mi.winDrop * 0.6
        }
        val gap = onlyMoveGap(mi, previous) ?: return null
        return KeyMoment(mi, MomentKind.ONLY_MOVE) to gap * 0.5
    }

    /** How much win chance the second-best move would have cost, if this was the only good one and not simply taking back. */
    private fun onlyMoveGap(mi: MoveInsight, previous: MoveInsight?): Double? {
        if (!mi.isBest || mi.winBefore >= DECIDED) return null
        val second = mi.before.lines.getOrNull(1) ?: return null
        if (mi.move.captured != null && previous?.move?.captured != null && previous.move.move.to == mi.move.move.to) return null
        return (mi.winBefore - WinChance.of(second.eval.forColor(mi.move.color))).takeIf { it >= ONLY_MOVE_GAP }
    }

    /** The winner's first move of the unbroken run of forced mates that ended the game. */
    private fun finish(insights: List<MoveInsight>): KeyMoment? {
        val last = insights.lastOrNull()?.takeIf { it.after.status is GameStatus.Checkmate } ?: return null
        val start = insights.asReversed().filter { it.move.color == last.move.color }
            .takeWhile { it === last || mateIn(it) != null }.last()
        return KeyMoment(start, MomentKind.FINISH)
    }
}

/** The mover's forced mate before the move, in moves; null when there was none. */
private fun mateIn(mi: MoveInsight): Int? = mi.before.eval?.forColor(mi.move.color)?.mate?.takeIf { it > 0 }
