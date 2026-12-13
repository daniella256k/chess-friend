package dev.chessfriend.llm

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * Streaming client for any OpenAI-compatible `/chat/completions` server:
 * OpenRouter, OpenAI, or a custom base URL (llama.cpp, vLLM, LM Studio...).
 *
 * Borrowed from red-ledger's provider:
 *  - Optional request fields come in groups. When a server rejects a request
 *    with a 400, the group the error names (else the first present) is left
 *    out and the request retried; once a retry is accepted, what was left
 *    out is remembered for the session, so later requests skip it at once.
 *  - 429s are retried with Retry-After or exponential backoff, waiting 30
 *    seconds in all at most before the error is shown.
 *  - Usage is requested via stream_options so we can show token counts.
 */
class OpenAiCompatibleProvider(
    private val config: ProviderConfig,
    private val client: HttpClient = defaultClient(),
    /** The most time one request spends waiting out rate limits, all its retries together. */
    private val maxRateLimitWaitMs: Long = 30_000,
) : LlmProvider {
    override val kind: ProviderKind get() = config.kind
    private val baseUrl = config.baseUrl.trimEnd('/')

    override fun stream(request: ChatRequest): Flow<LlmEvent> = channelFlow {
        val rejectKey = "$baseUrl|${request.model}"
        var body = buildBody(request)
        rejected[rejectKey]?.let { known -> body = known.fold(body) { b, group -> group.without(b) } }

        // Left out of this request so far; remembered only if that gets it accepted.
        val dropped = mutableSetOf<OptionalGroup>()
        var rateLimitRetries = 0
        var rateLimitWaitLeft = maxRateLimitWaitMs
        while (true) {
            val failure = client.preparePost("$baseUrl/chat/completions") {
                headers(this)
                contentType(ContentType.Application.Json)
                setBody(body.toString())
                timeout { socketTimeoutMillis = config.streamTimeoutMs }
            }.execute { response ->
                if (!response.status.isSuccess()) {
                    return@execute Failure(response.status.value, response.bodyAsText(), response.headers[HttpHeaders.RetryAfter])
                }
                if (dropped.isNotEmpty()) rejected.getOrPut(rejectKey) { ConcurrentHashMap.newKeySet() }.addAll(dropped)
                val channel = response.bodyAsChannel()
                var finished = false
                while (true) {
                    val line = try {
                        withTimeout(config.streamTimeoutMs) { channel.readUTF8Line() }
                    } catch (e: TimeoutCancellationException) {
                        // As it is, this would pass for the user stopping the reply.
                        throw LlmException("The model stopped responding: nothing arrived for ${config.streamTimeoutMs / 1000} seconds.", cause = e)
                    } ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    for (event in parseChunk(data)) {
                        if (event is LlmEvent.Finished) {
                            if (finished) continue
                            finished = true
                        }
                        send(event)
                    }
                }
                if (!finished) send(LlmEvent.Finished(null))
                null
            } ?: return@channelFlow

            when {
                failure.status == 429 && rateLimitRetries < MAX_429_RETRIES && rateLimitWaitLeft > 0 -> {
                    val waitMs = (parseRetryAfterMs(failure.retryAfter) ?: (1000L shl rateLimitRetries)).coerceAtMost(rateLimitWaitLeft)
                    rateLimitRetries++
                    rateLimitWaitLeft -= waitMs
                    send(LlmEvent.Notice("Rate limited; retrying in ${waitMs / 1000.0}s"))
                    delay(waitMs)
                }
                failure.status == 400 -> {
                    val message = errorMessage(failure.body)
                    val group = OptionalGroup.nextToDrop(body, message)
                        ?: throw LlmException("Request rejected: $message", 400)
                    body = group.without(body)
                    dropped += group
                    send(LlmEvent.Notice("The model rejected the ${group.label} setting, so it was left out."))
                }
                else -> throw LlmException(describeFailure(failure), failure.status)
            }
        }
    }

    override suspend fun listModels(): List<ModelInfo> {
        val response = client.get("$baseUrl/models") { headers(this) }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw LlmException("Could not list models (${response.status.value}): ${errorMessage(text)}", response.status.value)
        }
        val data = runCatching { json.parseToJsonElement(text).jsonObject["data"]?.jsonArray }.getOrNull()
            ?: throw LlmException("Unexpected /models response")
        return data.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val ctx = listOf("context_length", "max_model_len", "context_window")
                .firstNotNullOfOrNull { (obj[it] as? JsonPrimitive)?.intOrNull }
            ModelInfo(id, ctx)
        }.sortedBy { it.id }
    }

    // request building

    internal fun buildBody(request: ChatRequest): JsonObject {
        val o = request.options
        val fields = LinkedHashMap<String, JsonElement>()
        fields["model"] = JsonPrimitive(request.model)
        fields["messages"] = buildJsonArray {
            for (m in request.messages) add(buildJsonObject { put("role", m.role.wire); put("content", m.content) })
        }
        fields["stream"] = JsonPrimitive(true)
        fields["stream_options"] = buildJsonObject { put("include_usage", true) }
        o.temperature?.let { fields["temperature"] = JsonPrimitive(it) }
        o.maxTokens?.let { fields[config.kind.maxTokensField] = JsonPrimitive(it) }
        o.reasoningEffort?.let { fields.putAll(config.kind.reasoningFields(it)) }
        o.extraBody?.let { fields.putAll(it) }
        return JsonObject(fields)
    }

    private fun headers(builder: io.ktor.client.request.HttpRequestBuilder) {
        if (config.apiKey.isNotBlank()) builder.header(HttpHeaders.Authorization, "Bearer ${config.apiKey}")
        config.kind.extraHeaders().forEach { (k, v) -> builder.header(k, v) }
    }

    // response parsing

    internal fun parseChunk(data: String): List<LlmEvent> {
        val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return emptyList()
        (obj["error"] as? JsonObject)?.let { err ->
            throw LlmException(err["message"]?.jsonPrimitive?.contentOrNull ?: err.toString())
        }
        val events = mutableListOf<LlmEvent>()
        val choice = (obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
        val delta = choice?.get("delta") as? JsonObject
        if (delta != null) {
            reasoningText(delta)?.takeIf { it.isNotEmpty() }?.let { events += LlmEvent.Reasoning(it) }
            (delta["content"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { events += LlmEvent.Text(it) }
        }
        (obj["usage"] as? JsonObject)?.let { usage ->
            val prompt = (usage["prompt_tokens"] as? JsonPrimitive)?.intOrNull
            val completion = (usage["completion_tokens"] as? JsonPrimitive)?.intOrNull ?: 0
            val cached = ((usage["prompt_tokens_details"] as? JsonObject)?.get("cached_tokens") as? JsonPrimitive)?.intOrNull
            if (prompt != null && prompt > 0) events += LlmEvent.UsageReport(Usage(prompt, completion, cached))
        }
        (choice?.get("finish_reason") as? JsonPrimitive)?.contentOrNull?.let { events += LlmEvent.Finished(it) }
        return events
    }

    private fun reasoningText(delta: JsonObject): String? {
        for (field in listOf("reasoning_content", "reasoning")) {
            (delta[field] as? JsonPrimitive)?.contentOrNull?.let { return it }
        }
        return null
    }

    private data class Failure(val status: Int, val body: String, val retryAfter: String?)

    private fun describeFailure(f: Failure): String = when (f.status) {
        401, 403 -> "Authentication failed (${f.status}). Check the API key in Settings."
        404 -> "Not found (404). Check the base URL and model name. ${errorMessage(f.body)}"
        429 -> "Rate limited (429). ${errorMessage(f.body)}"
        else -> "Request failed (${f.status}): ${errorMessage(f.body)}"
    }

    /**
     * Optional request fields some servers or models reject, in the groups
     * they are left out in. Order matters: when the error names nothing, the
     * first present group goes first.
     */
    internal enum class OptionalGroup(val label: String, val fields: List<String>, val hints: Regex) {
        REASONING("reasoning", listOf("reasoning_effort", "reasoning"), Regex("reasoning|thinking|effort", RegexOption.IGNORE_CASE)),
        TEMPERATURE("temperature", listOf("temperature"), Regex("temperature", RegexOption.IGNORE_CASE)),
        USAGE("usage reporting", listOf("stream_options"), Regex("stream_options|include_usage", RegexOption.IGNORE_CASE)),
        MAX_TOKENS("max tokens", listOf("max_tokens", "max_completion_tokens"), Regex("max_tokens|max_completion_tokens", RegexOption.IGNORE_CASE));

        fun present(body: JsonObject) = fields.any { it in body }
        fun without(body: JsonObject) = JsonObject(body.filterKeys { it !in fields })

        companion object {
            fun nextToDrop(body: JsonObject, message: String?): OptionalGroup? {
                val present = entries.filter { it.present(body) }
                return present.firstOrNull { message != null && it.hints.containsMatchIn(message) } ?: present.firstOrNull()
            }
        }
    }

    companion object {
        private const val MAX_429_RETRIES = 3
        private val json = Json { ignoreUnknownKeys = true }

        /** What each server+model rejected this session. */
        private val rejected = ConcurrentHashMap<String, MutableSet<OptionalGroup>>()

        fun defaultClient(): HttpClient = HttpClient(OkHttp) {
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = null
            }
        }

        internal fun forgetRejections() = rejected.clear()

        internal fun errorMessage(body: String): String {
            val parsed = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            val err = parsed?.get("error")
            val msg = when (err) {
                is JsonObject -> err["message"]?.jsonPrimitive?.contentOrNull
                is JsonPrimitive -> err.contentOrNull
                else -> null
            }
            return (msg ?: body).take(500)
        }

        internal fun parseRetryAfterMs(value: String?): Long? {
            if (value.isNullOrBlank()) return null
            value.trim().toDoubleOrNull()?.let { return (it * 1000).toLong().coerceAtLeast(0) }
            return runCatching {
                val at = java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                (at.toInstant().toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0)
            }.getOrNull()
        }
    }
}

object LlmProviders {
    fun create(config: ProviderConfig): LlmProvider = OpenAiCompatibleProvider(config)
}
