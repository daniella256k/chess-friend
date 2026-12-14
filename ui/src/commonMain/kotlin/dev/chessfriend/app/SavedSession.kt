package dev.chessfriend.app

import dev.chessfriend.analysis.MoveClass
import dev.chessfriend.core.Color
import dev.chessfriend.core.EndReason
import dev.chessfriend.core.Game
import dev.chessfriend.core.GameSource
import dev.chessfriend.core.GameStatus
import dev.chessfriend.llm.ChatMessage
import dev.chessfriend.llm.Role
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The game and the chat, saved between runs: Android may kill the app
 * whenever it's in the background, and it should come back as it was.
 * Settings are saved on their own (settings.json); engine analysis is
 * not saved, as it's cheap to redo.
 */
@Serializable
data class SavedSession(
    val version: Int = 1,
    val startFen: String,
    /** The moves in UCI notation (e2e4), replayed on restore. */
    val moves: List<String>,
    /** How many plies the coach has reviewed; the next live review starts here. */
    val reviewedPlies: Int = 0,
    val entries: List<SavedEntry> = emptyList(),
    /** The coach's memory of the conversation, as sent with later requests. */
    val history: List<SavedMessage> = emptyList(),
    /** Set when the players ended the game, such as by resigning. */
    val ending: SavedEnding? = null,
    /** Set when the game was pasted in. */
    val source: SavedSource? = null,
)

@Serializable
data class SavedEnding(val winner: Color? = null, val how: EndReason? = null)

/** See [GameSource]. */
@Serializable
data class SavedSource(
    val plies: Int,
    val white: String? = null,
    val black: String? = null,
    val whiteElo: Int? = null,
    val blackElo: Int? = null,
    val event: String? = null,
    val site: String? = null,
    val date: String? = null,
    val round: String? = null,
)

@Serializable
data class SavedEntry(
    val id: Long,
    val kind: EntryKind,
    val title: String,
    val text: String = "",
    val reasoning: String = "",
    /** True when the reply was still streaming at save time. */
    val streaming: Boolean = false,
    val error: String? = null,
    val notices: List<String> = emptyList(),
    val classification: MoveClass? = null,
    val prompt: String? = null,
    val usage: String? = null,
    val timing: String? = null,
    val coversPlies: Int? = null,
    val retryable: Boolean = false,
    val review: GameReview? = null,
)

@Serializable
data class SavedMessage(val tag: Long? = null, val role: Role, val content: String)

/** Shown on a reply that was still arriving when the app was closed. */
const val CUT_OFF_NOTICE = "Cut off when the app closed."

object SessionStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun encode(game: Game, reviewedPlies: Int, entries: List<CoachEntry>, history: List<Pair<Long?, ChatMessage>>): String =
        json.encodeToString(
            SavedSession.serializer(),
            SavedSession(
                startFen = game.startFen,
                moves = game.moves.map { it.move.uci },
                reviewedPlies = reviewedPlies,
                entries = entries.map {
                    SavedEntry(
                        it.id, it.kind, it.title, it.text, it.reasoning, it.streaming, it.error, it.notices,
                        it.classification, it.prompt, it.usage, it.timing, it.coversPlies, it.retryable, it.review,
                    )
                },
                history = history.map { (tag, m) -> SavedMessage(tag, m.role, m.content) },
                ending = game.ending?.let { SavedEnding(it.winner, it.how) },
                source = game.source?.let { SavedSource(it.plies, it.white, it.black, it.whiteElo, it.blackElo, it.event, it.site, it.date, it.round) },
            ),
        )

    /** The saved session, or null when [text] isn't one (missing, corrupt, from a newer version). */
    fun decode(text: String): SavedSession? = runCatching { json.decodeFromString(SavedSession.serializer(), text) }.getOrNull()

    /**
     * Replays the saved moves. Stops at the first one that doesn't apply,
     * so a damaged file still gives back the game up to that point.
     */
    fun game(saved: SavedSession): Game {
        val game = runCatching { Game(saved.startFen) }.getOrElse { Game() }
        for (uci in saved.moves) if (game.play(uci) == null) break
        game.source = saved.source?.let {
            GameSource(minOf(it.plies, game.moves.size), it.white, it.black, it.whiteElo, it.blackElo, it.event, it.site, it.date, it.round)
        }
        // Cut short by a damaged file, the game hasn't reached its end.
        if (game.moves.size == saved.moves.size) game.ending = saved.ending?.let { GameStatus.Decided(it.winner, it.how) }
        return game
    }

    /**
     * The chat as it was. A reply that was still arriving is marked as cut
     * off and can be retried; nothing is left looking as if it's in progress.
     */
    fun entries(saved: SavedSession): List<CoachEntry> = saved.entries.map {
        CoachEntry(
            id = it.id, kind = it.kind, title = it.title, text = it.text, reasoning = it.reasoning,
            streaming = false, error = it.error,
            notices = if (it.streaming) it.notices + CUT_OFF_NOTICE else it.notices,
            classification = it.classification, prompt = it.prompt, usage = it.usage, timing = it.timing,
            coversPlies = it.coversPlies,
            retryable = it.retryable || it.streaming,
            review = it.review,
        )
    }

    fun history(saved: SavedSession): List<Pair<Long?, ChatMessage>> = saved.history.map { it.tag to ChatMessage(it.role, it.content) }

    /**
     * Writes [text] to [file] in one step, so a kill mid-write never leaves half a file.
     * One write at a time: the autosave and the save on leaving share the temporary file.
     */
    @Synchronized
    fun write(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
