package dev.chessfriend.coach

import dev.chessfriend.llm.ChatMessage
import dev.chessfriend.llm.ChatRequest
import dev.chessfriend.llm.GenerationOptions
import dev.chessfriend.llm.LlmEvent
import dev.chessfriend.llm.LlmProvider
import dev.chessfriend.llm.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach

/** `{{name}}` substitution. Unknown placeholders are left as written, so typos are visible. */
object PromptTemplate {
    private val pattern = Regex("""\{\{\s*([a-zA-Z0-9_]+)\s*\}\}""") // braces escaped: Android's regex engine requires it

    fun render(template: String, vars: Map<String, String>): String =
        pattern.replace(template) { m -> vars[m.groupValues[1]] ?: m.value }
}

/** The text files that shape the coach. Loaded from disk by the config module. */
data class CoachPrompts(
    /** The selected system prompt (persona). */
    val system: String,
    /** User message for a move review. Placeholders: {{brief}}, {{move}}, {{player}}. */
    val moveReview: String,
    /** User message for a move plus the opponent's reply. Placeholders: {{brief}}, {{move}}, {{reply}}, {{player}}. */
    val moveAndReplyReview: String,
    /** User message for a whole-position look. Placeholders: {{brief}}, {{player}}. */
    val positionReview: String,
    /** User message for a follow-up question. Placeholders: {{brief}}, {{question}}, {{player}}. */
    val question: String,
    /** User message for the automatic live review of the moves since the last one. Placeholders: {{brief}}, {{moves}}, {{player}}. */
    val batchReview: String,
    /** User message for a review of the whole game. Placeholders: {{brief}}, {{span}}, {{outline}}, {{player}}. */
    val gameReview: String,
)

data class CoachSettings(
    val model: String,
    val generation: GenerationOptions = GenerationOptions(),
    /** Prior user/assistant messages sent with each request (oldest dropped first). */
    val historyMessages: Int = 8,
)

/**
 * The conversation with the coach. Each turn's user message embeds a fresh
 * brief, so the model always has the current facts; earlier turns are kept
 * (trimmed) for continuity, and only their text is resent.
 */
class CoachSession(
    var provider: LlmProvider,
    var prompts: CoachPrompts,
    var settings: CoachSettings,
) {
    /** Each message with the tag of the turn that produced it, so [forget] can drop a turn. */
    private val history = mutableListOf<Pair<Long?, ChatMessage>>()

    val messages: List<ChatMessage> get() = history.map { it.second }

    fun clear() = history.clear()

    /** The history with each message's tag, for saving a chat between runs. */
    val taggedHistory: List<Pair<Long?, ChatMessage>> get() = history.toList()

    /** Replaces the history with a saved one (see [taggedHistory]). */
    fun restore(saved: List<Pair<Long?, ChatMessage>>) {
        history.clear()
        history += saved
    }

    /** Drops the exchanges sent with any of [tags], e.g. reviews of moves that were taken back. */
    fun forget(tags: Set<Long>) {
        history.removeAll { (tag, _) -> tag != null && tag in tags }
    }

    /** Reviews the student's move, and the opponent's reply when [replySan] is given. */
    fun reviewMove(brief: String, moveSan: String, player: String, replySan: String? = null, tag: Long? = null): Flow<LlmEvent> {
        val template = if (replySan != null) prompts.moveAndReplyReview else prompts.moveReview
        val vars = mapOf("brief" to brief, "move" to moveSan, "player" to player, "reply" to (replySan ?: ""))
        return ask(PromptTemplate.render(template, vars), tag)
    }

    /** The live review: every move since the last review, given as movetext in [moves]. */
    fun reviewBatch(brief: String, moves: String, player: String, tag: Long? = null): Flow<LlmEvent> =
        ask(PromptTemplate.render(prompts.batchReview, mapOf("brief" to brief, "moves" to moves, "player" to player)), tag)

    fun reviewPosition(brief: String, player: String): Flow<LlmEvent> =
        ask(PromptTemplate.render(prompts.positionReview, mapOf("brief" to brief, "player" to player)))

    fun question(brief: String, question: String, player: String): Flow<LlmEvent> =
        ask(PromptTemplate.render(prompts.question, mapOf("brief" to brief, "question" to question, "player" to player)))

    /**
     * Reviews the game up to [span] under the headings of [outline] (see [ReviewText]).
     * It's sent without the conversation so far: the brief covers the whole game already.
     */
    fun reviewGame(brief: String, span: String, outline: String, player: String, tag: Long? = null): Flow<LlmEvent> {
        val vars = mapOf("brief" to brief, "span" to span, "outline" to outline, "player" to player)
        return ask(PromptTemplate.render(prompts.gameReview, vars), tag, withHistory = false)
    }

    /** Builds the request that [ask] would send, for inspection ("show prompt" in the UI, tests). */
    fun requestFor(userMessage: String, withHistory: Boolean = true): ChatRequest {
        val trimmed = messages.takeLast(if (withHistory) settings.historyMessages.coerceAtLeast(0) else 0)
            // never start on an assistant message
            .dropWhile { it.role == Role.ASSISTANT }
        return ChatRequest(
            model = settings.model,
            messages = listOf(ChatMessage.system(prompts.system)) + trimmed + ChatMessage.user(userMessage),
            options = settings.generation,
        )
    }

    /**
     * Sends [userMessage]. The exchange joins the history only when the reply
     * finishes: a failed, stopped or interrupted reply leaves nothing behind
     * (an interrupted review's moves are covered by the next one instead).
     * Nor does an empty one: some providers reject requests with empty messages.
     */
    private fun ask(userMessage: String, tag: Long? = null, withHistory: Boolean = true): Flow<LlmEvent> {
        val request = requestFor(userMessage, withHistory)
        val reply = StringBuilder()
        return provider.stream(request)
            .onEach { if (it is LlmEvent.Text) reply.append(it.delta) }
            .onCompletion { error ->
                if (error == null && reply.isNotBlank()) {
                    history += tag to ChatMessage.user(compactForHistory(userMessage))
                    history += tag to ChatMessage.assistant(reply.toString())
                }
            }
    }

    /**
     * Old briefs are large and stale; history keeps only the part of a user
     * message outside the brief section. The template marks it with
     * `<brief>...</brief>` tags when it wants this.
     */
    private fun compactForHistory(message: String): String =
        message.replace(Regex("<brief>.*?</brief>", RegexOption.DOT_MATCHES_ALL), "<brief>(earlier position, omitted)</brief>")
}
