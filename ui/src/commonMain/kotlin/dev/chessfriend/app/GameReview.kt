package dev.chessfriend.app

import dev.chessfriend.analysis.Eval
import dev.chessfriend.analysis.KeyMoment
import dev.chessfriend.analysis.MomentKind
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.analysis.MoveInsight
import dev.chessfriend.analysis.WinChance
import dev.chessfriend.coach.ReviewChapters
import dev.chessfriend.coach.ReviewText
import dev.chessfriend.core.Color
import dev.chessfriend.core.MoveRecord
import dev.chessfriend.core.Square
import dev.chessfriend.core.UciMove
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** A stop in a game review, with everything needed to show it again without the engine. */
@Serializable
data class ReviewMoment(
    /** Moves played before this one: the position it was played in. */
    val ply: Int,
    /** `6... Nf6` */
    val title: String,
    val kind: MomentKind,
    val label: String,
    /** Set when [label] is a move class, so it gets that class's colour. */
    val classification: MoveClass? = null,
    /** The student's win chance in percent; null without an engine. */
    val chanceBefore: Int? = null,
    val chanceAfter: Int? = null,
    /** The engine's better line in UCI notation; empty when the move was fine. */
    val better: List<String> = emptyList(),
    /** `6... Qf6` */
    val betterTitle: String? = null,
)

/** What the app worked out for a game review; the coach's words are the chat entry's text. */
@Serializable
data class GameReview(
    /** How many moves it covers. */
    val plies: Int,
    val side: Color,
    val moments: List<ReviewMoment>,
    /** [side]'s win chance (0 to 100) at the start and after each move; empty without an engine. */
    val chances: List<Float>,
    /** Whether the game was over when it was written. Null in reviews saved before this was kept. */
    val finished: Boolean? = null,
) {
    /** The story, each moment, the takeaways. */
    val chapterCount: Int get() = moments.size + 2

    /** The moment of a chapter; null for the story and the takeaways. */
    fun momentOf(chapter: Int): ReviewMoment? = moments.getOrNull(chapter - 1)

    /** The position a chapter is about. */
    fun plyOf(chapter: Int): Int = when {
        chapter <= 0 -> 0
        else -> momentOf(chapter)?.ply ?: plies
    }

    fun chapters(text: String): ReviewChapters = ReviewText.parse(text, moments.map { it.title })

    companion object {
        /** Moves shown of a better line: enough to see the point, before the engine's guesses drift. */
        private const val MAX_BETTER = 6

        fun of(insights: List<MoveInsight>, moments: List<KeyMoment>, side: Color, finished: Boolean): GameReview {
            fun chance(eval: Eval) = WinChance.of(eval.forColor(side)).toFloat()
            val evals = listOfNotNull(insights.firstOrNull()?.before?.eval) + insights.mapNotNull { it.after.eval }
            return GameReview(
                plies = insights.size,
                side = side,
                moments = moments.map { of(it, side) },
                // All or nothing: without an engine only the final mate has one.
                chances = evals.map(::chance).takeIf { it.size == insights.size + 1 }.orEmpty(),
                finished = finished,
            )
        }

        private fun of(moment: KeyMoment, side: Color): ReviewMoment {
            val mi = moment.insight
            val hasEval = mi.before.eval != null && mi.after.eval != null
            fun forSide(mover: Double) = (if (mi.move.color == side) mover else 100 - mover).roundToInt().takeIf { hasEval }
            val labelled = moment.kind == MomentKind.MISTAKE || moment.kind == MomentKind.OPPONENT_SLIP
            val better = mi.before.lines.firstOrNull()
                ?.takeIf { !mi.isBest && moment.kind != MomentKind.FINISH && moment.kind != MomentKind.ONLY_MOVE && it.moves.isNotEmpty() }
            return ReviewMoment(
                ply = mi.move.ply, title = mi.move.numberedSan, kind = moment.kind, label = moment.label,
                classification = mi.classification.takeIf { labelled },
                chanceBefore = forSide(mi.winBefore), chanceAfter = forSide(mi.winAfter),
                better = better?.moves.orEmpty().take(MAX_BETTER).map { it.uci },
                betterTitle = better?.san?.firstOrNull()?.let { mi.move.copy(san = it).numberedSan },
            )
        }
    }
}

/** An arrow on the board, from one square to another. */
data class BoardArrow(val from: Square, val to: Square, val kind: Kind) {
    enum class Kind { PLAYED, BETTER }

    constructor(move: UciMove, kind: Kind) : this(move.from, move.to, kind)
}

/** A better line being shown on the board: the moves that could have been played, up to [step] (at least 1). */
internal data class LineView(val start: Int, val moves: List<MoveRecord>, val step: Int)
