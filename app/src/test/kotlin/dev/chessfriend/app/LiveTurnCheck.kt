package dev.chessfriend.app

import dev.chessfriend.core.Position
import java.io.File

/**
 * End-to-end check against the real config (engine + LLM): plays [turns]
 * moves, and for each one verifies the board stays locked until the coach's
 * review (which must cover Stockfish's reply) has finished.
 *
 * `./gradlew :app:liveCheck -Pturns=2 -Pout=report.md`. Costs real tokens.
 */
fun main(args: Array<String>) {
    val turns = args.getOrNull(0)?.toIntOrNull() ?: 2
    val out = File(args.getOrNull(1) ?: "build/live-check.md")
    val controller = AppController()
    val report = StringBuilder()
    var failures = 0
    fun check(ok: Boolean, what: String) {
        report.appendLine("- [${if (ok) "x" else " "}] $what")
        if (!ok) failures++
    }

    waitFor(20_000) { controller.engineStatus !is EngineStatus.Starting }
    report.appendLine("# Live turn check\n")
    report.appendLine("Engine: ${controller.engineStatus}")
    report.appendLine("Model: ${controller.settings.provider.active.displayName}, ${controller.settings.activeProfile.model}")
    report.appendLine("Config problem: ${controller.configProblem() ?: "none"}\n")
    if (controller.configProblem() != null) {
        out.writeText(report.toString()); println(report); controller.shutdown(); kotlin.system.exitProcess(1)
    }
    controller.newGame()

    repeat(turns) { turn ->
        waitFor(30_000) { controller.humanToMove }
        val position = Position(controller.board.fen)
        // Turn 1: the engine's best move. Later turns: a deliberately loose move (a flank pawn) to give the coach something to say.
        val insight = controller.currentInsight?.takeIf { it.fen == position.fen }
        val move = if (turn == 0) insight?.lines?.firstOrNull()?.firstMove ?: position.legalMoves().first()
        else position.legalMoves().firstOrNull { it.from.file == 7 || it.from.file == 0 } ?: position.legalMoves().last()
        val plies = controller.board.moves.size
        controller.onUserMove(move.from, move.to)
        report.appendLine("## Turn ${turn + 1}: ${position.san(move)}\n")
        check(!controller.humanToMove, "board locked right after the move")

        // Sample the lock while the coach works.
        var unlockedEarly = false
        val end = System.currentTimeMillis() + 180_000
        while (System.currentTimeMillis() < end) {
            val entry = controller.coachEntries.lastOrNull()
            val done = entry != null && !entry.streaming && controller.board.moves.size >= plies + 2
            if (done) break
            if (controller.humanToMove) unlockedEarly = true
            Thread.sleep(100)
        }
        val entry = controller.coachEntries.last()
        check(!unlockedEarly, "board stayed locked until the coach finished")
        check(controller.board.moves.size >= plies + 2, "Stockfish replied (${controller.board.moves.lastOrNull()?.numberedSan})")
        check(entry.error == null, "no error${entry.error?.let { ": $it" } ?: ""}")
        check("Opponent's reply" in (entry.prompt ?: ""), "brief includes Stockfish's reply")
        check(entry.title.contains(" and "), "entry title covers both moves: ${entry.title}")
        waitFor(2_000) { controller.humanToMove }
        check(controller.humanToMove, "board unlocked afterwards")
        report.appendLine("\nUsage: ${entry.usage}  ")
        report.appendLine("Notices: ${entry.notices}\n")
        report.appendLine("### Coach said\n")
        report.appendLine(entry.text.trim())
        report.appendLine()
        if (turn == turns - 1) {
            report.appendLine("### Brief sent\n\n```\n${entry.prompt}\n```\n")
        }
    }

    out.parentFile?.mkdirs()
    out.writeText(report.toString())
    println("Failures: $failures")
    println("Wrote ${out.absolutePath}")
    controller.shutdown()
    kotlin.system.exitProcess(if (failures == 0) 0 else 1)
}

private fun waitFor(timeoutMs: Long, condition: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    while (!condition() && System.currentTimeMillis() < end) Thread.sleep(50)
}
