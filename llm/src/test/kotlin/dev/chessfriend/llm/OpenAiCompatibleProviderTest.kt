package dev.chessfriend.llm

import io.ktor.utils.io.ByteChannel
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * These use runBlocking, not runTest: the mock server answers on real threads, and
 * runTest's virtual clock would skip straight to the provider's read timeout while waiting for it.
 */
class OpenAiCompatibleProviderTest {
    @AfterTest
    fun reset() = OpenAiCompatibleProvider.forgetRejections()

    private fun sse(vararg chunks: String) = chunks.joinToString("") { "data: $it\n\n" } + "data: [DONE]\n\n"

    private fun clientWith(handler: suspend (body: String) -> Pair<HttpStatusCode, String>): Pair<HttpClient, MutableList<String>> {
        val bodies = mutableListOf<String>()
        val engine = MockEngine { request ->
            val body = (request.body as TextContent).text
            bodies += body
            val (status, text) = handler(body)
            respond(text, status, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        }
        return HttpClient(engine) { expectSuccess = false; install(HttpTimeout) } to bodies
    }

    @Test
    fun `streams text, reasoning, usage and finish`() = runBlocking<Unit> {
        val (client, bodies) = clientWith {
            HttpStatusCode.OK to sse(
                """{"choices":[{"delta":{"reasoning":"hmm"}}]}""",
                """{"choices":[{"delta":{"content":"Hello"}}]}""",
                """{"choices":[{"delta":{"content":" there"},"finish_reason":"stop"}]}""",
                """{"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":3}}""",
            )
        }
        val provider = OpenAiCompatibleProvider(ProviderConfig(ProviderKind.OPENROUTER, apiKey = "k"), client)
        val events = provider.stream(ChatRequest("m", listOf(ChatMessage.user("hi")))).toList()
        assertEquals(
            listOf(
                LlmEvent.Reasoning("hmm"),
                LlmEvent.Text("Hello"),
                LlmEvent.Text(" there"),
                LlmEvent.Finished("stop"),
                LlmEvent.UsageReport(Usage(12, 3)),
            ),
            events,
        )
        val sent = Json.parseToJsonElement(bodies.single()).jsonObject
        assertFalse("temperature" in sent, "unset options are left out")
    }

    @Test
    fun `drops a rejected optional group and retries`() = runBlocking<Unit> {
        val (client, bodies) = clientWith { body ->
            if ("reasoning" in body) HttpStatusCode.BadRequest to """{"error":{"message":"reasoning is not supported"}}"""
            else HttpStatusCode.OK to sse("""{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""")
        }
        val provider = OpenAiCompatibleProvider(ProviderConfig(ProviderKind.OPENROUTER), client)
        val request = ChatRequest("m", listOf(ChatMessage.user("hi")), GenerationOptions(reasoningEffort = ReasoningEffort.LOW, temperature = 0.5))
        val events = provider.stream(request).toList()
        assertTrue(events.any { it is LlmEvent.Notice })
        assertTrue(LlmEvent.Text("ok") in events)
        assertTrue("temperature" in bodies.last(), "other groups are kept")

        // Remembered: the next request skips reasoning without a failed round trip.
        bodies.clear()
        provider.stream(request).toList()
        assertEquals(1, bodies.size)
    }

    @Test
    fun `auth failure is a readable error`() = runBlocking<Unit> {
        val (client, _) = clientWith { HttpStatusCode.Unauthorized to """{"error":{"message":"No auth"}}""" }
        val provider = OpenAiCompatibleProvider(ProviderConfig(ProviderKind.OPENAI), client)
        val e = assertFailsWith<LlmException> { provider.stream(ChatRequest("m", emptyList())).toList() }
        assertEquals(401, e.status)
    }

    @Test
    fun `openai uses max_completion_tokens`() {
        val p = OpenAiCompatibleProvider(ProviderConfig(ProviderKind.OPENAI), HttpClient(MockEngine { respond("") }))
        val body = p.buildBody(ChatRequest("m", emptyList(), GenerationOptions(maxTokens = 100, reasoningEffort = ReasoningEffort.HIGH)))
        assertTrue("max_completion_tokens" in body)
        assertTrue("reasoning_effort" in body)
    }

    @Test
    fun `an unrelated 400 doesn't cost later requests their settings`() = runBlocking<Unit> {
        var tooLong = true
        val (client, bodies) = clientWith {
            if (tooLong) HttpStatusCode.BadRequest to """{"error":{"message":"maximum context length exceeded"}}"""
            else HttpStatusCode.OK to sse("""{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""")
        }
        val provider = OpenAiCompatibleProvider(ProviderConfig(ProviderKind.OPENROUTER), client)
        val request = ChatRequest("m", listOf(ChatMessage.user("hi")), GenerationOptions(reasoningEffort = ReasoningEffort.LOW, temperature = 0.5))
        assertFailsWith<LlmException> { provider.stream(request).toList() }

        tooLong = false
        bodies.clear()
        provider.stream(request).toList()
        assertTrue("reasoning" in bodies.single() && "temperature" in bodies.single())
    }

    @Test
    fun `a long rate limit is waited out only up to the cap, then it's an error`() = runBlocking<Unit> {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("""{"error":{"message":"Daily limit"}}""", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "3600"))
        }) { install(HttpTimeout) }
        val provider = OpenAiCompatibleProvider(ProviderConfig(ProviderKind.OPENROUTER), client, maxRateLimitWaitMs = 200)
        val e = kotlinx.coroutines.withTimeout(10_000) {
            assertFailsWith<LlmException> { provider.stream(ChatRequest("m", emptyList())).toList() }
        }
        assertEquals(429, e.status)
        assertEquals(2, requests, "one more try after the wait")
    }

    @Test
    fun `a reply that goes silent is an error, not a cancellation`() = runBlocking<Unit> {
        val client = HttpClient(MockEngine { respond(ByteChannel(), HttpStatusCode.OK) }) { install(HttpTimeout) }
        val provider = OpenAiCompatibleProvider(ProviderConfig(ProviderKind.CUSTOM, streamTimeoutMs = 200), client)
        assertFailsWith<LlmException> { provider.stream(ChatRequest("m", emptyList())).toList() }
    }
}
