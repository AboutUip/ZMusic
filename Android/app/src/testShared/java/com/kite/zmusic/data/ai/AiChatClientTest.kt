package com.kite.zmusic.data.ai

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChatClientTest {
    @Test
    fun openAiProbeUsesBearerAndDoesNotPutKeyInUrlOrBody() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setBody("""{"choices":[{"message":{"content":"ok"}}]}"""),
        )
        server.start()
        try {
            val client = AiChatClient()
            val base = server.url("/v1").toString()
            val result = runBlocking {
                client.probe(
                    profile(
                        protocol = AiProtocol.OpenAi,
                        baseUrl = base,
                        streaming = false,
                        thinking = true,
                    ),
                )
            }
            assertTrue(result is AiRemote.Ok)
            val recorded = server.takeRequest()
            assertEquals("/v1/chat/completions", recorded.path)
            assertEquals("Bearer sk-test-secret", recorded.getHeader("Authorization"))
            assertNull(recorded.getHeader("x-api-key"))
            val body = recorded.body.readUtf8()
            assertFalse(body.contains("sk-test-secret"))
            assertFalse(recorded.requestUrl?.toString().orEmpty().contains("sk-test-secret"))
            assertTrue(body.contains("\"reasoning_effort\":\"low\""))
            assertTrue(body.contains("\"stream\":false"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun authStreamProbeUsesApiKeyHeaderAndSse() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    """
                    event: content_block_delta
                    data: {"delta":{"type":"thinking_delta","thinking":"hmm"}}

                    event: content_block_delta
                    data: {"delta":{"type":"text_delta","text":"hi"}}

                    event: message_stop
                    data: {}

                    """.trimIndent(),
                ),
        )
        server.start()
        try {
            val client = AiChatClient()
            val result = runBlocking {
                client.probe(
                    profile(
                        protocol = AiProtocol.Auth,
                        baseUrl = server.url("/").toString(),
                        streaming = true,
                        thinking = true,
                    ),
                )
            }
            assertTrue(result.toString(), result is AiRemote.Ok)
            val recorded = server.takeRequest()
            assertEquals("/v1/messages", recorded.path)
            assertEquals("sk-test-secret", recorded.getHeader("x-api-key"))
            assertEquals("2023-06-01", recorded.getHeader("anthropic-version"))
            assertNull(recorded.getHeader("Authorization"))
            val body = recorded.body.readUtf8()
            assertFalse(body.contains("sk-test-secret"))
            assertTrue(body.contains("\"stream\":true"))
            assertTrue(body.contains("\"budget_tokens\":1024"))
            assertTrue(body.contains("\"effort\":\"low\""))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun streamProbeRejectsASingleJsonBody() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"ok"}}]}"""))
        server.start()
        try {
            val client = AiChatClient()
            val result = runBlocking {
                client.probe(
                    profile(
                        protocol = AiProtocol.OpenAi,
                        baseUrl = server.url("/v1").toString(),
                        streaming = true,
                        thinking = false,
                    ),
                )
            }
            assertTrue(result is AiRemote.Err)
        } finally {
            server.shutdown()
        }
    }

    private fun profile(
        protocol: AiProtocol,
        baseUrl: String,
        streaming: Boolean,
        thinking: Boolean,
    ) = AiModelProfile(
        localId = "1",
        protocol = protocol,
        baseUrl = baseUrl,
        apiKey = "sk-test-secret",
        modelId = "demo",
        multimodal = false,
        thinking = thinking,
        effort = AiEffort.Low,
        streaming = streaming,
        systemPrompt = "sys",
        enabled = false,
    )
}
