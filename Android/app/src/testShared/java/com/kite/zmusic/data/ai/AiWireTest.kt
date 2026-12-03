package com.kite.zmusic.data.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiWireTest {
    @Test
    fun openAiAppendsV1WhenMissing() {
        assertEquals(
            "https://api.example.com/v1/models",
            aiOpenAiModelsUrl("https://api.example.com/"),
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            aiOpenAiChatUrl("https://api.example.com"),
        )
    }

    @Test
    fun openAiDoesNotDuplicateVersion() {
        assertEquals(
            "https://api.example.com/v1/models",
            aiOpenAiModelsUrl("https://api.example.com/v1"),
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            aiOpenAiChatUrl("https://api.example.com/v1/"),
        )
    }

    @Test
    fun authMessagesSkipDuplicateVersion() {
        assertEquals(
            "https://api.example.com/v1/messages",
            aiAnthropicMessagesUrl("https://api.example.com"),
        )
        assertEquals(
            "https://api.example.com/v1/messages",
            aiAnthropicMessagesUrl("https://api.example.com/v1"),
        )
        assertEquals(
            "https://api.example.com/v1/messages",
            aiAnthropicMessagesUrl("https://api.example.com/v1/messages"),
        )
    }

    @Test
    fun keyDropsWhitespace() {
        assertEquals("sk-secret", normalizeAiApiKey(" sk-\nsecret "))
    }

    @Test
    fun openAiThinkingSendsEffortAndOmitsItWhenOff() {
        val on = JSONObject(
            buildOpenAiChatBody(
                model = "m",
                systemPrompt = "sys",
                turns = listOf(AiOutgoingTurn(AiChatRole.User, "hi")),
                stream = true,
                thinking = true,
                effort = AiEffort.High,
                probe = true,
            ),
        )
        assertEquals("high", on.getString("reasoning_effort"))
        assertTrue(on.getBoolean("stream"))
        assertFalse(on.has("max_tokens"))
        val off = JSONObject(
            buildOpenAiChatBody(
                model = "m",
                systemPrompt = "sys",
                turns = listOf(AiOutgoingTurn(AiChatRole.User, "hi")),
                stream = false,
                thinking = false,
                effort = AiEffort.High,
                probe = true,
            ),
        )
        assertFalse(off.has("reasoning_effort"))
        assertFalse(off.getBoolean("stream"))
    }

    @Test
    fun authThinkingUsesBudgetAndEffort() {
        val body = JSONObject(
            buildAnthropicChatBody(
                model = "m",
                systemPrompt = "sys",
                turns = listOf(AiOutgoingTurn(AiChatRole.User, "hi")),
                stream = true,
                thinking = true,
                effort = AiEffort.Low,
                probe = true,
            ),
        )
        assertEquals("sys", body.getString("system"))
        assertEquals("low", body.getJSONObject("thinking").getString("effort"))
        assertEquals(1024, body.getJSONObject("thinking").getInt("budget_tokens"))
        assertTrue(body.getBoolean("stream"))
        val messages = body.getJSONArray("messages")
        assertEquals("user", messages.getJSONObject(0).getString("role"))
    }

    @Test
    fun openAiSseReadsReasoningAndDone() {
        val thought = parseOpenAiSseData("""{"choices":[{"delta":{"reasoning_content":"想"}}]}""")
        assertEquals(AiStreamPiece.Thinking("想"), thought.single())
        val text = parseOpenAiSseData("""{"choices":[{"delta":{"reasoning":"a","content":"b"}}]}""")
        assertEquals(listOf(AiStreamPiece.Thinking("a"), AiStreamPiece.Text("b")), text)
        assertEquals(listOf(AiStreamPiece.Done), parseOpenAiSseData("[DONE]"))
    }

    @Test
    fun authSseReadsThinkingAndText() {
        val parser = AnthropicSseAssembler()
        assertTrue(parser.consumeLine("event: content_block_delta").isEmpty())
        val thinking = parser.consumeLine("""data: {"delta":{"type":"thinking_delta","thinking":"嗯"}}""")
        assertEquals(AiStreamPiece.Thinking("嗯"), thinking.single())
        parser.consumeLine("")
        parser.consumeLine("event: content_block_delta")
        val text = parser.consumeLine("""data: {"delta":{"type":"text_delta","text":"好"}}""")
        assertEquals(AiStreamPiece.Text("好"), text.single())
        parser.consumeLine("event: message_stop")
        assertEquals(listOf(AiStreamPiece.Done), parser.consumeLine("data: {}"))
    }

    @Test
    fun authListFailureGoesToManualPage() {
        assertEquals(AiListNext.Manual, aiNextAfterModelList(AiProtocol.Auth, emptyList(), failed = true))
        assertEquals(AiListNext.Stay, aiNextAfterModelList(AiProtocol.OpenAi, emptyList(), failed = true))
        assertEquals(
            AiListNext.Pick,
            aiNextAfterModelList(AiProtocol.OpenAi, listOf("gpt"), failed = false),
        )
    }

    @Test
    fun firstSaveEnablesOnlyTheFirstWhenNoneEnabled() {
        val existing = emptyList<AiModelProfile>()
        val incoming = listOf(profile("a"), profile("b"))
        val saved = stampNewAiModels(existing, incoming)
        assertTrue(saved[0].enabled)
        assertFalse(saved[1].enabled)
        val again = stampNewAiModels(saved, listOf(profile("c")))
        assertEquals(false, again.last().enabled)
        assertTrue(again.first().enabled)
    }

    @Test
    fun transcriptSkipsPendingAssistant() {
        val turns = aiTranscript(
            listOf(
                AiHistoryMessage(AiChatRole.User, "问"),
                AiHistoryMessage(AiChatRole.Assistant, "还在写", pending = true),
                AiHistoryMessage(AiChatRole.User, "再问"),
            ),
        )
        assertEquals(1, turns.size)
        assertEquals(AiChatRole.User, turns.single().role)
        assertEquals("问\n再问", turns.single().text)
    }

    private fun profile(id: String) = AiModelProfile(
        localId = id,
        protocol = AiProtocol.OpenAi,
        baseUrl = "https://api.example.com/v1",
        apiKey = "secret",
        modelId = id,
        multimodal = false,
        thinking = false,
        effort = AiEffort.Medium,
        streaming = true,
        systemPrompt = "",
        enabled = false,
    )
}
