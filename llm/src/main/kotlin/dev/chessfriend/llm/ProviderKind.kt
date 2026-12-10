package dev.chessfriend.llm

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The providers we know how to talk to. All speak OpenAI's
 * `/chat/completions`; they differ only in small request details, which live
 * here so [OpenAiCompatibleProvider] stays one implementation.
 *
 * Adding a provider = one enum entry.
 */
enum class ProviderKind(
    val displayName: String,
    val defaultBaseUrl: String,
    /** OpenAI's own API wants max_completion_tokens (its reasoning models reject max_tokens). */
    val maxTokensField: String = "max_tokens",
    val apiKeyRequired: Boolean = true,
) {
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1") {
        override fun reasoningFields(effort: ReasoningEffort): JsonObject = buildJsonObject {
            // Off is `enabled: false`, which every model takes (some reject effort "none").
            put("reasoning", if (effort == ReasoningEffort.NONE) buildJsonObject { put("enabled", false) }
            else buildJsonObject { put("effort", effort.wire) })
        }

        override fun extraHeaders(): Map<String, String> = mapOf("X-Title" to "Chess Friend")
    },
    OPENAI("OpenAI", "https://api.openai.com/v1", maxTokensField = "max_completion_tokens"),
    CUSTOM("Custom (OpenAI-compatible)", "http://localhost:8080/v1", apiKeyRequired = false);

    /** Request fields that set reasoning effort. */
    open fun reasoningFields(effort: ReasoningEffort): JsonObject = buildJsonObject {
        put("reasoning_effort", effort.wire)
    }

    open fun extraHeaders(): Map<String, String> = emptyMap()
}

/** Everything needed to reach one provider. */
data class ProviderConfig(
    val kind: ProviderKind,
    val baseUrl: String = kind.defaultBaseUrl,
    val apiKey: String = "",
    /** How long a stream may go silent before we give up. */
    val streamTimeoutMs: Long = if (kind == ProviderKind.CUSTOM) 300_000 else 120_000,
)
