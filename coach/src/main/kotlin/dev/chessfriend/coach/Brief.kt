package dev.chessfriend.coach

import dev.chessfriend.analysis.KeyMoment
import dev.chessfriend.analysis.MomentKind
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.analysis.MoveInsight
import dev.chessfriend.analysis.PositionInsight
import dev.chessfriend.core.Color
import dev.chessfriend.core.GameStatus
import dev.chessfriend.core.MoveRecord
import dev.chessfriend.core.OpeningMatch
import dev.chessfriend.core.Position
import dev.chessfriend.core.Threat
import kotlin.math.roundToInt

/** What goes into the text the LLM sees. Defaults favour a complete picture. */
data class BriefSettings(
    /** Positions shown as boards: the current one plus this many before it. */
    val historyPositions: Int = 3,
    val includeEngineLines: Boolean = true,
    val includeBoards: Boolean = true,
    val includeFen: Boolean = true,
    /** Moves of the game shown as movetext (most recent). 0 = whole game. */
    val movetextPlies: Int = 0,
)

/** What the brief is about. */
data class BriefInput(
    val player: Color,
    val moves: List<MoveRecord>,
    val startFen: String,
    /** The position the board shows now. */
    val current: PositionInsight,
    /** Insight on the move being reviewed (usually the player's last move), if any. */
    val reviewedMove: MoveInsight? = null,
    /** Insight on the opponent's reply to the reviewed move, if it has been played. */
    val reply: MoveInsight? = null,
    /** Who the opponent is and how it plays, completing "The opponent is ...". Null in free play. */
    val opponent: String? = null,
    /**
     * Every move since the coach's last review, oldest first, both sides.
     * When set, it replaces [reviewedMove] and [reply] as the subject.
     */
    val batch: List<MoveInsight> = emptyList(),
    /**
     * False leaves out the engine's lines for the current position, so the
     * coach can't give away what the student should play next.
     */
    val showCurrentLines: Boolean = true,
    /** The named opening the game has reached, from the opening list. */
    val opening: OpeningMatch? = null,
    /**
     * The game's status, when known. Unlike [current]'s, which comes from the
     * FEN alone, it can see the move history (threefold repetition).
     */
    val gameStatus: GameStatus? = null,
    /** Who played a pasted game, as a sentence of its own. Null for a game played in the app. */
    val players: String? = null,
)

/** What a whole-game review is about. */
data class GameBriefInput(
    /** Null when the student moved both sides. */
    val student: Color?,
    /** One per move, from the start of the game. */
    val insights: List<MoveInsight>,
    val moments: List<KeyMoment>,
    val status: GameStatus,
    /** Completes "The opponent is ...". */
    val opponent: String? = null,
    val opening: OpeningMatch? = null,
    /** Who played a pasted game, as a sentence of its own. Null for a game played in the app. */
    val players: String? = null,
)

/**
 * Renders the facts the LLM needs as Markdown. Everything here is computed,
 * never guessed, so the model can be told to trust it over its own reading
 * of the board.
 */
class BriefBuilder(var settings: BriefSettings = BriefSettings()) {
    fun build(input: BriefInput): String = buildString {
        val s = settings
        appendLine("## Game")
        appendLine("The student plays ${input.player.displayName}.")
        input.players?.let { appendLine(it) }
        val movetext = movetext(input.moves, s.movetextPlies)
        appendLine(if (movetext.isBlank()) "No moves played yet." else "Moves: $movetext")
        input.opening?.let { appendLine(opening(it, input.moves)) }
        appendLine()

        input.opponent?.let {
            appendLine("The opponent is $it.")
            appendLine()
        }

        if (input.batch.isNotEmpty()) batchSections(input, s.includeEngineLines)

        input.reviewedMove?.takeIf { input.batch.isEmpty() }?.let { mi ->
            val who = if (mi.move.color == input.player) "the student" else "the opponent"
            moveSection("Move under review", mi, who, s.includeEngineLines)
            // What the engine expected next, and whether the opponent did that.
            val expected = mi.after.lines.firstOrNull()
            if (expected != null && expected.san.isNotEmpty()) {
                val next = mi.move.color.opposite
                val nextNumber = if (mi.move.color == Color.WHITE) mi.move.moveNumber else mi.move.moveNumber + 1
                appendLine("- Best reply for ${next.displayName} according to the engine: ${line(next, nextNumber, expected.san.take(1))}")
            }
            appendLine()
        }

        input.reply?.takeIf { input.batch.isEmpty() }?.let { ri ->
            moveSection("Opponent's reply", ri, "the opponent", s.includeEngineLines, title = "${ri.move.numberedSan}")
            val expectedSan = ri.before.lines.firstOrNull()?.san?.firstOrNull()
            if (expectedSan != null) {
                appendLine(if (ri.isBest) "- This matched the engine's own top choice." else "- A full-strength engine would have played $expectedSan instead.")
            }
            appendLine()
        }

        val cur = input.current
        appendLine("## Current position (${cur.sideToMove.displayName} to move)")
        if (s.includeFen) appendLine("FEN: `${cur.fen}`")
        appendLine("Status: ${(input.gameStatus ?: cur.status).describe()}${if (cur.inCheck) ", ${cur.sideToMove.displayName} is in check" else ""}")
        appendLine("Phase: ${cur.phase.name.lowercase()}")
        appendLine("Material: White ${cur.material.white}, Black ${cur.material.black} (${balance(cur.material.balance)})")
        cur.eval?.let { appendLine("Eval: ${it.display()} (${it.verdict()}), depth ${cur.depth}") }
        if (cur.threatsToMover.isNotEmpty()) appendLine("${cur.sideToMove.displayName}'s attacked pieces $STATIC_CHECK: ${threats(cur.threatsToMover)}")
        if (s.includeEngineLines && cur.lines.isNotEmpty() && !input.showCurrentLines) {
            appendLine("Engine lines for this position are withheld on purpose: the student should find their own move.")
        } else if (s.includeEngineLines && cur.lines.isNotEmpty()) {
            val number = Position(cur.fen).fullMoveNumber
            val whose = if (cur.sideToMove == input.player) "the student's best options, each with the expected replies" else "the opponent's best options"
            appendLine("Engine lines (${cur.sideToMove.displayName} to play, $whose):")
            cur.lines.forEach { appendLine("${it.rank}. ${line(cur.sideToMove, number, it.san)}  [${it.eval.display()}]") }
        }
        appendLine()
        appendLine("Pieces:")
        appendLine(Position(cur.fen).pieceList())

        if (s.includeBoards) {
            appendLine()
            val boards = boards(input, s.historyPositions)
            appendLine("## Boards (oldest first, White at the bottom)")
            for ((label, pos) in boards) {
                appendLine("$label:")
                appendLine("```")
                appendLine(pos.ascii())
                appendLine("```")
            }
        }
    }.trimEnd()

    /** The whole game: every move in a line, then full detail and a board for each key moment. */
    fun buildGame(input: GameBriefInput): String = buildString {
        val s = settings
        val moves = input.insights.map { it.move }
        val hasEvals = input.insights.any { it.before.eval != null }
        fun who(mi: MoveInsight) = if (input.student == null || mi.move.color == input.student) "the student" else "the opponent"
        appendLine("## Game")
        appendLine(input.student?.let { "The student plays ${it.displayName}." } ?: if (input.players != null) "The student is studying both sides." else "The student moved both sides.")
        input.players?.let { appendLine(it) }
        appendLine("Moves: ${movetext(moves, 0)}")
        input.opening?.let { appendLine(opening(it, moves)) }
        input.opponent?.let { appendLine("The opponent is $it.") }
        if (input.status.isOver) appendLine("Result: ${input.status.describe()}.")
        else appendLine("The game is still in progress, so anything about the current position is withheld on purpose: the student should find their own move.")
        appendLine()

        if (hasEvals) {
            val pov = input.student ?: Color.WHITE
            appendLine("## Every move")
            appendLine("Verdict, then ${pov.displayName}'s win chance after the move.")
            input.insights.forEachIndexed { i, mi ->
                // A verdict on the opponent's latest move would hint at the student's next one.
                val withheld = !input.status.isOver && i == input.insights.lastIndex && mi.move.color != input.student
                val chance = if (mi.move.color == pov) mi.winAfter else 100 - mi.winAfter
                appendLine(if (withheld) "- ${mi.move.numberedSan}" else "- ${mi.move.numberedSan}: ${mi.classification.label}, ${pct(chance)}")
            }
        } else {
            appendLine("No engine evaluation available: don't guess who was better.")
        }

        input.moments.forEachIndexed { i, moment ->
            val mi = moment.insight
            appendLine()
            moveSection("Key moment ${i + 1}", mi, who(mi), s.includeEngineLines, title = mi.move.numberedSan)
            appendLine("- Why it was picked: ${reason(moment)}")
            val next = input.insights.drop(mi.move.ply + 1).take(MAX_CONTINUATION).map { it.move }
            if (next.isNotEmpty()) appendLine("- The game went on: ${movetext(next, 0)}")
            if (s.includeFen) appendLine("- FEN before the move: `${mi.move.fenBefore}`")
            if (s.includeBoards) {
                appendLine("Board before the move (White at the bottom):")
                appendLine("```")
                appendLine(Position(mi.move.fenBefore).ascii())
                appendLine("```")
            }
        }
    }.trimEnd()

    private fun reason(moment: KeyMoment): String {
        val mi = moment.insight
        return when (moment.kind) {
            MomentKind.MISTAKE -> "the student's ${mi.classification.label}."
            MomentKind.MISSED_CHANCE -> "the opponent had just slipped, and this move let them off."
            MomentKind.TURNING_POINT -> "a small step, but one of the larger drops in the student's chances."
            MomentKind.OPPONENT_SLIP -> "the opponent's ${mi.classification.label}, a chance the student got."
            MomentKind.ONLY_MOVE -> "the only good move here. The second best was ${mi.before.lines.getOrNull(1)?.let { "${it.san.firstOrNull()} [${it.eval.display()}]" }}."
            MomentKind.FINISH -> "${moment.label}: the forced finish starts here."
        }
    }

    /**
     * The moves since the last review: one line each, then full detail for
     * the student's inaccuracies or worse, the student's latest move and the
     * opponent's latest reply.
     */
    private fun StringBuilder.batchSections(input: BriefInput, includeLines: Boolean) {
        val batch = input.batch
        fun isStudent(mi: MoveInsight) = input.opponent == null || mi.move.color == input.player
        fun who(mi: MoveInsight) = if (isStudent(mi)) "the student" else "the opponent"

        appendLine("## Moves since the last review")
        val listed = batch.takeLast(MAX_BATCH_LIST)
        if (batch.size > listed.size) appendLine("(${batch.size - listed.size} earlier moves omitted)")
        for (mi in listed) {
            val eval = mi.before.eval?.let { before -> " (eval ${before.display()} to ${mi.after.eval?.display() ?: "n/a"})" } ?: ""
            appendLine("- ${mi.move.numberedSan} by ${who(mi)}: ${mi.classification.label}$eval")
        }
        appendLine()

        val lastStudent = batch.lastOrNull { isStudent(it) }
        val lastOpponent = batch.lastOrNull { !isStudent(it) }?.takeIf { lastStudent == null || it.move.ply > lastStudent.move.ply }
        val flagged = batch.filter { isStudent(it) && it.classification >= MoveClass.INACCURACY }
            .sortedByDescending { it.classification }.take(MAX_BATCH_DETAIL).toSet()
        val detailed = batch.filter { it in flagged || it == lastStudent || it == lastOpponent }
        for (mi in detailed) {
            val heading = when {
                !isStudent(mi) -> "Opponent's reply"
                mi in flagged -> "Student's ${mi.classification.label}"
                else -> "Student's latest move"
            }
            moveSection(heading, mi, who(mi), includeLines, title = mi.move.numberedSan)
            if (!isStudent(mi)) {
                val expectedSan = mi.before.lines.firstOrNull()?.san?.firstOrNull()
                if (expectedSan != null) {
                    appendLine(if (mi.isBest) "- This matched the engine's own top choice." else "- A full-strength engine would have played $expectedSan instead.")
                }
            }
            appendLine()
        }
    }

    /** The opening and how far the game follows known theory. */
    private fun opening(match: OpeningMatch, moves: List<MoveRecord>): String {
        val name = "Opening: ${match.opening.name} (ECO ${match.opening.eco})"
        val lastBookMove = moves.getOrNull(match.ply - 1)
        return when {
            match.inBook -> "$name. The game is still in known opening theory."
            lastBookMove != null -> "$name. The game left known opening theory after ${lastBookMove.numberedSan}."
            else -> "$name."
        }
    }

    private fun boards(input: BriefInput, history: Int): List<Pair<String, Position>> {
        val out = ArrayList<Pair<String, Position>>()
        val moves = input.moves
        val count = history.coerceAtLeast(0).coerceAtMost(moves.size)
        for (i in moves.size - count until moves.size) {
            val before = moves[i]
            out += "Before ${before.numberedSan}" to Position(before.fenBefore)
        }
        out += "Now" to Position(input.current.fen)
        return out
    }

    private fun movetext(moves: List<MoveRecord>, plies: Int): String {
        val shown = if (plies > 0) moves.takeLast(plies) else moves
        return buildString {
            shown.forEachIndexed { i, m ->
                if (m.color == Color.WHITE) append(m.moveNumber).append(". ")
                else if (i == 0) append(m.moveNumber).append("... ")
                append(m.san).append(' ')
            }
        }.trim().let { if (plies > 0 && moves.size > plies) "(earlier moves omitted) $it" else it }
    }

    /** One move's facts as a section. */
    private fun StringBuilder.moveSection(heading: String, mi: MoveInsight, who: String, includeLines: Boolean, title: String? = null) {
        appendLine("## $heading${title?.let { ": $it" } ?: ""}")
        appendLine("${mi.move.numberedSan} by $who (${mi.move.piece} from ${mi.move.move.from} to ${mi.move.move.to}" +
            (mi.move.captured?.let { ", capturing a ${it.type.displayName}" } ?: "") + ").")
        val evalBefore = mi.before.eval
        if (evalBefore == null) {
            appendLine("- No engine evaluation available.")
        } else {
            appendLine("- Classification: **${mi.classification.label}**")
            appendLine("- Win chance for ${mi.move.color.displayName}: ${pct(mi.winBefore)} before, ${pct(mi.winAfter)} after")
            appendLine("- Eval before: ${evalBefore.display()} (${evalBefore.verdict()}); after: ${mi.after.eval?.display() ?: "n/a"} (${mi.after.eval?.verdict() ?: "n/a"})")
            if (mi.centipawnLoss > 0) appendLine("- Centipawn loss: ${mi.centipawnLoss}")
            when {
                mi.isBest -> appendLine("- This was the engine's top choice.")
                mi.playedRank != null -> appendLine("- This was the engine's #${mi.playedRank} choice; best was ${mi.bestMoveSan}.")
                mi.bestMoveSan != null -> appendLine("- Engine's best instead: ${mi.bestMoveSan}.")
            }
            if (includeLines && mi.before.lines.isNotEmpty()) {
                appendLine("- Engine lines before the move (${mi.move.color.displayName} to play):")
                mi.before.lines.forEach { appendLine("  ${it.rank}. ${line(mi.move.color, mi.move.moveNumber, it.san)}  [${it.eval.display()}]") }
            }
        }
        val hanging = mi.after.threatsToOpponent.filter { it.isHanging }
        if (hanging.isNotEmpty()) appendLine("- After this move, ${mi.move.color.displayName} has pieces en prise $STATIC_CHECK: ${threats(hanging)}")
        val newThreats = mi.after.threatsToMover.filter { it.isHanging }
        if (newThreats.isNotEmpty()) appendLine("- After this move, ${mi.move.color.opposite.displayName}'s pieces under attack and loose $STATIC_CHECK: ${threats(newThreats)}")
    }

    /** A PV with move numbers, e.g. `14. Nxe5 dxe5 15. Qh5` or `14... Kxf7 15. Ng5+`. */
    private fun line(first: Color, firstNumber: Int, san: List<String>): String = buildString {
        var color = first
        var number = firstNumber
        san.forEachIndexed { i, mv ->
            if (color == Color.WHITE) append(number).append(". ") else if (i == 0) append(number).append("... ")
            append(mv).append(' ')
            if (color == Color.BLACK) number++
            color = color.opposite
        }
    }.trim()

    private fun threats(list: List<Threat>) = list.joinToString(", ") {
        "${it.piece.type.displayName} on ${it.square}" + if (it.defended) " (defended, attacked by a ${valueName(it.cheapestAttacker)})" else " (undefended)"
    }

    companion object {
        /** Moves listed one per line in a batch; older ones are summarised as a count. */
        const val MAX_BATCH_LIST = 16
        /** Student mistakes given full detail in one batch (the worst first). */
        const val MAX_BATCH_DETAIL = 3
        /** Moves shown after a key moment, so the coach sees what it led to. */
        const val MAX_CONTINUATION = 4
        /** Tags every line built from Threat data: a heuristic, not engine-verified. */
        const val STATIC_CHECK = "(quick static check, can miss pins)"
    }

    private fun valueName(v: Int) = when (v) { 1 -> "pawn"; 3 -> "minor piece"; 5 -> "rook"; 9 -> "queen"; else -> "king" }
    private fun pct(v: Double) = "${v.roundToInt()}%"
    private fun balance(b: Int) = when {
        b == 0 -> "even"
        b > 0 -> "White +$b"
        else -> "Black +${-b}"
    }
}
