package dev.chessfriend.llm

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject

enum class Role(val wire: String) { SYSTEM("system"), USER("user"), ASSISTANT("assistant") }

data class ChatMessage(val role: Role, val content: String) {
    companion object {
        fun system(text: String) = ChatMessage(Role.SYSTEM, text)
        fun user(text: String) = ChatMessage(Role.USER, text)
        fun assistant(text: String) = ChatMessage(Role.ASSISTANT, text)
    }
}

enum class ReasoningEffort(val wire: String) {
    NONE("none"), MINIMAL("minimal"), LOW("low"), MEDIUM("medium"), HIGH("high");
}

/**
 * Optional request settings. Null means "leave it out of the request" so the
 * model's own default applies: the same rule as red-ledger's
 * temperatureEnabled / maxTokensEnabled switches.
 */
data class GenerationOptions(
    val temperature: Double? = null,
    val maxTokens: Int? = null,
    val reasoningEffort: ReasoningEffort? = null,
    /** Extra top-level JSON fields, merged last (escape hatch for provider-specific knobs). */
    val extraBody: JsonObject? = null,
)

data class ChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val options: GenerationOptions = GenerationOptions(),
)

data class Usage(val promptTokens: Int, val completionTokens: Int, val cachedTokens: Int? = null)

/** What a streaming reply emits, in order: deltas, then at most one [Usage], then exactly one [Finished]. */
sealed interface LlmEvent {
    data class Text(val delta: String) : LlmEvent
    data class Reasoning(val delta: String) : LlmEvent
    data class UsageReport(val usage: Usage) : LlmEvent
    /** Something worth telling the user that isn't an error (a setting was dropped, a retry happened). */
    data class Notice(val message: String) : LlmEvent
    data class Finished(val finishReason: String?) : LlmEvent {
        val truncated: Boolean get() = finishReason == "length"
    }
}

data class ModelInfo(val id: String, val contextLength: Int? = null)

interface LlmProvider {
    val kind: ProviderKind

    /** Streams a reply. Errors are thrown as [LlmException] from the flow. */
    fun stream(request: ChatRequest): Flow<LlmEvent>

    suspend fun listModels(): List<ModelInfo>
}

class LlmException(message: String, val status: Int? = null, cause: Throwable? = null) : Exception(message, cause)

const val TRUNCATED_REPLY_NOTICE =
    "The reply was cut off because it reached the max tokens limit. Raise or turn off Max Tokens in Settings for longer replies."
