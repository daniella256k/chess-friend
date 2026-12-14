package dev.chessfriend.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import dev.chessfriend.app.ui.App
import dev.chessfriend.app.ui.CoachManager
import dev.chessfriend.app.ui.CoachManagerPage
import dev.chessfriend.app.ui.SettingsContent
import dev.chessfriend.app.ui.SettingsPage
import dev.chessfriend.app.ui.ChessFriendTheme
import dev.chessfriend.core.Square
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Renders the main screen headlessly to a PNG, for checking layout without
 * a display: `./gradlew :app:snapshot -Pout=path.png`.
 *
 * Plays a few moves first (waiting for the engine when one is configured) so
 * the board, move list, eval bar and engine lines have something to show.
 */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "build/snapshot.png")
    val controller = AppController()

    waitFor(15_000) { controller.engineStatus !is EngineStatus.Starting }
    val withEngine = controller.engineStatus is EngineStatus.Ready

    // 1. e4, then a knight blunder later (Ng5 into ...Qxg5 territory) to show the classification marks.
    for ((from, to) in listOf("e2" to "e4", "g1" to "f3", "f3" to "g5")) {
        waitFor(15_000) { controller.humanToMove }
        controller.onUserMove(Square.parse(from), Square.parse(to))
    }
    if (withEngine) {
        waitFor(20_000) { controller.humanToMove && controller.currentInsight?.lines?.isNotEmpty() == true }
        waitFor(5_000) { controller.moveClasses.size >= controller.board.moves.size }
    }

    // A chat history: two older turns (should collapse) and a long latest one.
    val long = (1..6).joinToString("\n\n") { "**Point $it.** The knight on g5 is loose: after ...Qxg5 White has lost a piece for a pawn, and the queen now eyes d2 and g2. Look for checks, captures and threats before every move." }
    controller.coachEntries += CoachEntry(1, EntryKind.MOVE_REVIEW, "Review of 1. e4 c5", text = "**Solid start.** 1. e4 claims the center.\n\nStockfish answered with the Sicilian.")
    controller.coachEntries += CoachEntry(2, EntryKind.QUESTION, "You", text = "Why not 2. Bc4?")
    controller.coachEntries += CoachEntry(3, EntryKind.ANSWER, "Coach", text = "It's playable, but against the Sicilian the bishop bites on granite after ...e6.")
    controller.coachEntries += CoachEntry(
        4, EntryKind.MOVE_REVIEW, "Review of 3. Ng5 Qxg5, a much longer title to test truncation",
        text = long, classification = dev.chessfriend.analysis.MoveClass.BLUNDER, usage = "2461 tokens in, 1848 out", prompt = "brief",
    )

    val sizes = listOf(1440 to 900, 1280 to 720, 1100 to 700, 900 to 600)
    for ((w, h) in sizes) {
        ImageComposeScene(w, h, Density(1f)) { App(controller) }.use { scene ->
            var t = 0L
            repeat(30) { scene.render(t); t += 100_000_000L }
            val image = scene.render(t)
            out.parentFile?.mkdirs()
            val file = if (w == sizes.first().first) out else File(out.parentFile, out.nameWithoutExtension + "-${w}x$h.png")
            file.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }
    // Each settings tab, next to the main screenshot: name-settings-N.png
    for (tab in 0..4) {
        ImageComposeScene(720, 680, Density(1f)) { SettingsContent(controller, onClose = {}, initialTab = tab) }.use { scene ->
            var t = 0L
            repeat(10) { scene.render(t); t += 100_000_000L }
            File(out.parentFile, out.nameWithoutExtension + "-settings-$tab.png")
                .writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }
    // Phone and tablet layouts, sizes in dp: name-phone.png is a large phone in portrait (about an S21 Ultra).
    fun shot(suffix: String, w: Int, h: Int, content: @Composable () -> Unit) {
        ImageComposeScene(w, h, Density(1f), content = content).use { scene ->
            var t = 0L
            repeat(30) { scene.render(t); t += 100_000_000L }
            File(out.parentFile, out.nameWithoutExtension + "-$suffix.png")
                .writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }
    shot("phone", 412, 915) { App(controller) }
    shot("phone-coach", 412, 915) { App(controller, phoneCoachOpen = true) }
    shot("phone-settings", 412, 915) { ChessFriendTheme { SettingsPage(controller, onClose = {}) } }
    shot("phone-about", 412, 915) { ChessFriendTheme { SettingsPage(controller, onClose = {}, initialTab = 4) } }
    val coaches = CoachManager(controller).apply { open() }
    shot("phone-coaches", 412, 915) { ChessFriendTheme { CoachManagerPage(controller, coaches) } }
    // With the keyboard up, as that's the room the editor really gets.
    coaches.edit(controller.coaches.first { it.builtIn })
    shot("phone-coach-editor", 412, 560) { ChessFriendTheme { CoachManagerPage(controller, coaches) } }
    shot("phone-small", 360, 740) { App(controller) }
    shot("phone-landscape", 915, 412) { App(controller) }
    shot("tablet", 800, 1280) { App(controller) }

    // The window icons, side by side at each size: name-logo.png
    run {
        val icons = dev.chessfriend.app.ui.logoIconImages()
        val sheet = java.awt.image.BufferedImage(icons.sumOf { it.getWidth(null) + 8 } + 8, 264, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val g = sheet.createGraphics()
        g.color = java.awt.Color(0xE8E8E8); g.fillRect(0, 0, sheet.width, sheet.height)
        var x = 8
        for (icon in icons) { g.drawImage(icon, x, 8, null); x += icon.getWidth(null) + 8 }
        g.dispose()
        javax.imageio.ImageIO.write(sheet, "png", File(out.parentFile, out.nameWithoutExtension + "-logo.png"))
    }
    println("Engine: ${controller.engineStatus}")
    println("Moves: ${controller.board.moves.joinToString(" ") { it.san }}")
    println("Classes: ${controller.moveClasses}")
    controller.shutdown()
    println("Wrote ${out.absolutePath}")
    kotlin.system.exitProcess(0)
}

private fun waitFor(timeoutMs: Long, condition: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    while (!condition() && System.currentTimeMillis() < end) Thread.sleep(50)
}
