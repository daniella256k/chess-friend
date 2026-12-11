package dev.chessfriend.app

import dev.chessfriend.core.Position
import java.io.File

/**
 * End-to-end check against the real config (engine + LLM) of the live review:
 *
 * 1. Two quick moves inside the review delay: the board never locks, no
 *    review starts in between, and one review then covers both turns.
 * 2. A move while a review is still coming in: it interrupts that review,
 *    and the next one covers the interrupted moves too.
 *
 * `./gradlew :app:liveCheck -Pout=report.md`. Costs real tokens.
 */
fun main(args: Array<String>) {
    val out = File(args.getOrNull(1) ?: "build/live-check.md")
    val controller = AppController()
    val report = StringBuilder()
    var failures = 0
    fun check(ok: Boolean, what: String) {
        report.appendLine("- [${if (ok) "x" else " "}] $what")
        if (!ok) failures++
    }

    waitFor(20_000) { controller.engineStatus !is EngineStatus.Starting }
    report.appendLine("# Live review check\n")
    report.appendLine("Engine: ${controller.engineStatus}")
    report.appendLine("Model: ${controller.settings.provider.active.displayName}, ${controller.settings.activeProfile.model}")
    report.appendLine("Reasoning effort: ${controller.settings.generation.reasoningEffort}, review delay: ${controller.settings.coach.reviewDelaySeconds}s")
    report.appendLine("Config problem: ${controller.configProblem() ?: "none"}\n")
    if (controller.configProblem() != null) {
        out.writeText(report.toString()); println(report); controller.shutdown(); kotlin.system.exitProcess(1)
    }
    val delayMs = (controller.settings.coach.reviewDelaySeconds * 1000).toLong()
    controller.newGame()

    /** Plays a move and waits for Stockfish's reply. Returns the SAN played. */
    fun playTurn(): String {
        waitFor(30_000) { controller.humanToMove }
        val position = Position(controller.board.fen)
        val move = position.legalMoves().firstOrNull { it.from.file == 7 || it.from.file == 0 } ?: position.legalMoves().first()
        val plies = controller.board.moves.size
        controller.onUserMove(move.from, move.to)
        waitFor(10_000) { controller.board.moves.size >= plies + 2 && controller.humanToMove }
        return position.san(move)
    }

    fun reviews() = controller.coachEntries.filter { it.kind == EntryKind.MOVE_REVIEW }

    fun waitForFinishedReview(after: Int): CoachEntry? {
        waitFor(180_000) { reviews().size > after && !reviews().last().streaming }
        return reviews().getOrNull(after)?.takeIf { !it.streaming }
    }

    fun describe(entry: CoachEntry) {
        report.appendLine("\nUsage: ${entry.usage}  ")
        report.appendLine("Timing: ${entry.timing}  ")
        report.appendLine("Notices: ${entry.notices}\n")
        report.appendLine("### Coach said\n")
        report.appendLine(entry.text.trim())
        report.appendLine()
    }

    // 1. Two quick turns inside the delay.
    report.appendLine("## Quick moves are reviewed together\n")
    val first = playTurn()
    check(controller.humanToMove, "board free right after Stockfish's reply to $first")
    val second = playTurn()
    check(reviews().isEmpty(), "no review started between the quick moves")
    var unlocked = true
    val sampleEnd = System.currentTimeMillis() + delayMs + 3_000
    while (System.currentTimeMillis() < sampleEnd) { if (!controller.humanToMove) unlocked = false; Thread.sleep(100) }
    check(unlocked, "board stayed free through the delay and the start of the review")
    val batch = waitForFinishedReview(0)
    check(batch != null && batch.error == null, "review finished${batch?.error?.let { ": $it" } ?: ""}")
    if (batch != null) {
        val brief = batch.prompt.orEmpty()
        check("Moves since the last review" in brief, "brief has the batch section")
        check(first in brief && second in brief, "brief covers both moves ($first, $second)")
        check(controller.board.moves.first().numberedSan in batch.title, "title covers both turns: ${batch.title}")
        check("withheld on purpose" in brief || "Engine lines (" !in brief, "current engine lines withheld")
        describe(batch)
    }

    // 2. A move while the review is coming in interrupts it.
    report.appendLine("## A move interrupts the review in progress\n")
    val before = reviews().size
    val third = playTurn()
    waitFor(delayMs + 20_000) { reviews().size > before }
    val interruptedId = reviews().getOrNull(before)?.id
    val fourth = playTurn()
    val gone = controller.coachEntries.firstOrNull { it.id == interruptedId }
    check(interruptedId != null && (gone == null || gone.notices.any { "Interrupted" in it }), "review of $third was interrupted (card ${if (gone == null) "removed" else "marked"})")
    val next = waitForFinishedReview(reviews().size - (if (reviews().lastOrNull()?.streaming == true) 1 else 0))
    check(next != null && next.error == null, "next review finished${next?.error?.let { ": $it" } ?: ""}")
    if (next != null) {
        check(third in next.prompt.orEmpty() && fourth in next.prompt.orEmpty(), "next review covers the interrupted move too ($third, $fourth)")
        describe(next)
        report.appendLine("### Brief sent\n\n```\n${next.prompt}\n```\n")
    }

    out.parentFile?.mkdirs()
    out.writeText(report.toString())
    println(report)
    println("Failures: $failures")
    println("Wrote ${out.absolutePath}")
    controller.shutdown()
    kotlin.system.exitProcess(if (failures == 0) 0 else 1)
}

private fun waitFor(timeoutMs: Long, condition: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    while (!condition() && System.currentTimeMillis() < end) Thread.sleep(50)
}
