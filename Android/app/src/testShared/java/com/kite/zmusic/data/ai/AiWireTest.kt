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

    @Test
    fun openAiStopEndsAToolCallAndThinkingIsSentBack() {
        val pieces = parseOpenAiSseData(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","function":{"name":"mcp_call","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}""",
        )
        assertEquals(AiStreamPiece.Stop, pieces.single())
        val body = JSONObject(
            buildOpenAiChatBody(
                model = "m",
                systemPrompt = "",
                turns = listOf(
                    AiOutgoingTurn(AiChatRole.User, "放一首"),
                    AiOutgoingTurn(
                        AiChatRole.Assistant,
                        "",
                        toolCalls = listOf(AiToolCall("c1", "mcp_call", """{"name":"song.search"}""")),
                        reasoning = "先搜",
                    ),
                ),
                stream = true,
                thinking = true,
                effort = AiEffort.Medium,
                probe = false,
            ),
        )
        assertEquals(16384, body.getInt("max_completion_tokens"))
        val assistant = body.getJSONArray("messages").getJSONObject(1)
        assertEquals("先搜", assistant.getString("reasoning_content"))
        assertEquals("mcp_call", assistant.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
    }

    @Test
    fun authThinkingBlockPrecedesToolUse() {
        val parser = AnthropicSseAssembler()
        parser.consumeLine("event: content_block_delta")
        val signature = parser.consumeLine("""data: {"delta":{"type":"signature_delta","signature":"sig"}}""")
        assertEquals(AiStreamPiece.Signature("sig"), signature.single())
        val body = JSONObject(
            buildAnthropicChatBody(
                model = "m",
                systemPrompt = "",
                turns = listOf(
                    AiOutgoingTurn(
                        AiChatRole.Assistant,
                        "",
                        toolCalls = listOf(AiToolCall("toolu_1", "song.play", """{"id":1}""")),
                        reasoning = "播这首",
                        reasoningSignature = "sig",
                    ),
                ),
                stream = true,
                thinking = true,
                effort = AiEffort.Low,
                probe = false,
            ),
        )
        val content = body.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("thinking", content.getJSONObject(0).getString("type"))
        assertEquals("sig", content.getJSONObject(0).getString("signature"))
        assertEquals("tool_use", content.getJSONObject(1).getString("type"))
        assertEquals("song.play", content.getJSONObject(1).getString("name"))
    }

    @Test
    fun openAiToolCallsAssembleAcrossChunksAndFinalMessage() {
        val streamed = OpenAiToolAssembler()
        streamed.accept(toolChunk("{\"name\":\"song.search\"", index = 0, id = "c1", name = "mcp_call"))
        streamed.accept(toolChunk(",\"arguments\":{\"query\":\"晴天\"}}", index = 0, id = null, name = null))
        val streamedCall = streamed.finish().single()
        assertEquals("mcp_call", streamedCall.name)
        assertEquals("""{"name":"song.search","arguments":{"query":"晴天"}}""", streamedCall.arguments)
        val finalMessage = OpenAiToolAssembler()
        val message = JSONObject().put(
            "choices",
            org.json.JSONArray().put(
                JSONObject().put(
                    "message",
                    JSONObject().put(
                        "tool_calls",
                        org.json.JSONArray().put(
                            JSONObject()
                                .put("id", "c2")
                                .put(
                                    "function",
                                    JSONObject()
                                        .put("name", "song.play")
                                        .put("arguments", JSONObject().put("id", 186016)),
                                ),
                        ),
                    ),
                ),
            ),
        )
        finalMessage.accept(message)
        val played = finalMessage.finish().single()
        assertEquals("song.play", played.name)
        assertTrue(played.arguments.contains("186016"))
    }

    private fun toolChunk(arguments: String, index: Int, id: String?, name: String?): JSONObject {
        val function = JSONObject().put("arguments", arguments)
        if (name != null) function.put("name", name)
        val call = JSONObject().put("index", index).put("function", function)
        if (id != null) call.put("id", id)
        return JSONObject().put(
            "choices",
            org.json.JSONArray().put(JSONObject().put("delta", JSONObject().put("tool_calls", org.json.JSONArray().put(call)))),
        )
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
