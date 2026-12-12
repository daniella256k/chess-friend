package dev.chessfriend.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.app.ui.App
import dev.chessfriend.config.AppPaths
import dev.chessfriend.config.AppSettings
import dev.chessfriend.config.BoardSettings
import dev.chessfriend.config.EngineSettings
import dev.chessfriend.config.ProviderProfile
import dev.chessfriend.config.ProviderSettings
import dev.chessfriend.config.SettingsStore
import dev.chessfriend.core.Game
import dev.chessfriend.engine.EngineLocator
import dev.chessfriend.llm.ProviderKind
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files

/**
 * Renders the README's screenshots, desktop and phone: `./gradlew :app:readmeScreenshot`.
 *
 * The app, the evaluations and the move marks are real (it needs Stockfish);
 * the chat is written by hand and no LLM is called. It runs from a temporary
 * config folder, so nobody's settings, keys or saved game are read or changed.
 *
 * The game is Sämisch - Nimzowitsch, Copenhagen 1923, the "Immortal Zugzwang
 * Game", up to 12... Nc6.
 */
fun main(args: Array<String>) {
    val outDir = File(args.first())
    val engine = EngineLocator.find("", listOf(AppPaths.engines)) ?: error("The screenshots need Stockfish.")

    val home = Files.createTempDirectory("chess-friend-readme").toFile()
    val store = SettingsStore(home)
    store.save(
        AppSettings(
            provider = ProviderSettings(active = ProviderKind.CUSTOM)
                .withProfile(ProviderKind.CUSTOM, ProviderProfile(ProviderKind.CUSTOM.defaultBaseUrl, model = "your-model-here")),
            // One thread, so every run gives the same evaluations.
            engine = EngineSettings(threads = 1, depth = 20),
            board = BoardSettings(moveSound = false),
        ),
    )
    val game = Game()
    for (uci in MOVES.split(" ")) checkNotNull(game.play(uci)) { "Illegal move $uci" }
    val session = File(home, "session.json")
    SessionStore.write(session, SessionStore.encode(game, game.moves.size, CHAT, emptyList()))

    val controller = AppController(homeDir = home, store = store, findEngine = { engine }, sessionFile = session)
    val end = System.currentTimeMillis() + 180_000
    while (controller.moveClasses.size < game.moves.size || controller.currentInsight?.eval == null) {
        check(System.currentTimeMillis() < end) { "Analysis didn't finish: ${controller.engineStatus}" }
        Thread.sleep(50)
    }

    // Twice the size in dp, so they stay sharp on high-density screens.
    val scale = 2
    fun shot(name: String, width: Int, height: Int) {
        ImageComposeScene(width * scale, height * scale, Density(scale.toFloat())) { App(controller) }.use { scene ->
            var t = 0L
            repeat(30) { scene.render(t); t += 100_000_000L }
            File(outDir, name).writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }
    outDir.mkdirs()
    shot("screenshot.png", 1340, 800)
    // A large phone in portrait, about an S21 Ultra.
    shot("screenshot-phone.png", 412, 915)
    println("Eval: ${controller.currentInsight?.eval?.display()}")
    println("Moves: " + controller.board.moves.joinToString(" ") { "${it.san} (${controller.moveClasses[it.ply]?.label})" })
    controller.shutdown()
    home.deleteRecursively()
    println("Wrote screenshots to ${outDir.absolutePath}")
    kotlin.system.exitProcess(0)
}

private const val MOVES = "d2d4 g8f6 c2c4 e7e6 g1f3 b7b6 g2g3 c8b7 f1g2 f8e7 b1c3 e8g8 e1g1 d7d5 f3e5 c7c6 " +
    "c4d5 c6d5 c1f4 a7a6 a1c1 b6b5 d1b3 b8c6"

/** The last review is the open card; the earlier ones collapse to a line each. */
private val CHAT = listOf(
    CoachEntry(1, EntryKind.QUESTION, "You", text = "Why would Black spend a move on ...a6?"),
    CoachEntry(
        2, EntryKind.ANSWER, "Coach",
        text = "It prepares ...b5. From there the pawn controls c4, a good square for a black knight later on.",
    ),
    CoachEntry(
        3, EntryKind.MOVE_REVIEW, "Review of 11. Rc1 b5", classification = MoveClass.BEST, coversPlies = 22,
        text = "Right on time. The c-file is the only open file, and your rook got there first.",
    ),
    CoachEntry(
        4, EntryKind.MOVE_REVIEW, "Review of 12. Qb3 Nc6", classification = MoveClass.EXCELLENT, coversPlies = 24,
        prompt = "(the brief)",
        text = """
            **A good, active move, and the game is still balanced.** Your queen connects the rooks and eyes b5 and d5.

            **12... Nc6** looks quiet, but it has two points:

            - **It hits d4 right away.** That pawn used to have two guards: the knight on f3 and the queen on d1. Both have moved on, so ...Nxd4 is now a threat, and it would attack your queen too.
            - **It's tiptoeing toward c4.** Black's ...a6 and ...b5 claimed that square, and the knight can get there through a5. With your queen on b3, your b-pawn can't step up to b3 to keep it out.

            **Keep in mind:** when a piece moves to a better square, check what it was guarding on the old one.
        """.trimIndent(),
    ),
)
