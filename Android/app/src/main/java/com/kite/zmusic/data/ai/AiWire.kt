package com.kite.zmusic.data.ai

import org.json.JSONArray
import org.json.JSONObject

data class AiParsedCompletion(
    val text: String = "",
    val thinking: String = "",
    val error: String? = null,
    val toolCalls: List<AiToolCall> = emptyList(),
)

fun coalesceAiTurns(turns: List<AiOutgoingTurn>): List<AiOutgoingTurn> {
    val out = mutableListOf<AiOutgoingTurn>()
    for (turn in turns) {
        val last = out.lastOrNull()
        val plain = last != null &&
            last.toolCalls.isEmpty() &&
            turn.toolCalls.isEmpty() &&
            last.toolResult == null &&
            turn.toolResult == null
        if (plain && last != null && last.role == turn.role) {
            val text = listOf(last.text, turn.text).filter { it.isNotBlank() }.joinToString("\n")
            out[out.lastIndex] = last.copy(text = text, images = last.images + turn.images)
        } else {
            out.add(turn.copy(images = turn.images.toList()))
        }
    }
    return out
}

/**
 * 已发送的用户消息，以及已经结束的助手正文。
 * 还在生成的助手消息不带上。思考过程不回放进下一轮。
 */
fun aiTranscript(
    messages: List<AiHistoryMessage>,
): List<AiOutgoingTurn> {
    val turns = messages.mapNotNull { message ->
        when (message.role) {
            AiChatRole.User -> {
                if (message.text.isBlank() && message.images.isEmpty()) null
                else AiOutgoingTurn(AiChatRole.User, message.text, message.images.toList())
            }
            AiChatRole.Assistant -> {
                if (message.pending) null
                else if (message.text.isBlank()) null
                else AiOutgoingTurn(AiChatRole.Assistant, message.text)
            }
        }
    }
    return coalesceAiTurns(turns)
}

data class AiHistoryMessage(
    val role: AiChatRole,
    val text: String,
    val images: List<AiImagePayload> = emptyList(),
    val pending: Boolean = false,
)

fun buildOpenAiChatBody(
    model: String,
    systemPrompt: String,
    turns: List<AiOutgoingTurn>,
    stream: Boolean,
    thinking: Boolean,
    effort: AiEffort,
    probe: Boolean,
    tools: List<AiMcpExposed> = emptyList(),
): String {
    val messages = JSONArray()
    val system = systemPrompt.trim()
    if (system.isNotEmpty()) {
        messages.put(
            JSONObject()
                .put("role", "system")
                .put("content", system),
        )
    }
    for (turn in coalesceAiTurns(turns)) {
        messages.put(openAiMessage(turn, thinking))
    }
    val body = JSONObject()
        .put("model", model)
        .put("stream", stream)
        .put("messages", messages)
    if (tools.isNotEmpty()) body.put("tools", openAiTools(tools))
    if (thinking) {
        body.put("reasoning_effort", effort.wire)
        // 思考和工具调用共用这一额度。留出工具参数的位置，避免想完就没额度去搜歌、放歌。
        body.put("max_completion_tokens", if (probe) 64 else 16_384)
    } else {
        body.put("max_tokens", if (probe) 16 else 4096)
    }
    return body.toString()
}

/**
 * Auth 接口的报文就是 Anthropic Messages。
 * `system` 单独字段；思考打开时写 `thinking.budget_tokens`，并把同一档
 * `low` / `medium` / `high` 写进 `thinking.effort`，方便认 budget 或 effort 的实现。
 * 界面仍叫 Auth 接口。
 */
fun buildAnthropicChatBody(
    model: String,
    systemPrompt: String,
    turns: List<AiOutgoingTurn>,
    stream: Boolean,
    thinking: Boolean,
    effort: AiEffort,
    probe: Boolean,
    tools: List<AiMcpExposed> = emptyList(),
): String {
    val messages = JSONArray()
    for (turn in coalesceAiTurns(turns)) {
        if (turn.role != AiChatRole.User && turn.role != AiChatRole.Assistant) continue
        messages.put(anthropicMessage(turn))
    }
    val budget = anthropicThinkingBudget(effort)
    val maxTokens = if (thinking) {
        budget + if (probe) 32 else 4096
    } else {
        if (probe) 16 else 4096
    }
    val body = JSONObject()
        .put("model", model)
        .put("max_tokens", maxTokens)
        .put("stream", stream)
        .put("messages", messages)
    if (tools.isNotEmpty()) body.put("tools", anthropicTools(tools))
    val system = systemPrompt.trim()
    if (system.isNotEmpty()) body.put("system", system)
    if (thinking) {
        body.put(
            "thinking",
            JSONObject()
                .put("type", "enabled")
                .put("budget_tokens", budget)
                .put("effort", effort.wire),
        )
    }
    return body.toString()
}

fun parseModelIds(body: String): List<String> {
    val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
    val array = root.optJSONArray("data") ?: root.optJSONArray("models") ?: return emptyList()
    val ids = ArrayList<String>(array.length())
    for (index in 0 until array.length()) {
        val item = array.optJSONObject(index) ?: continue
        val id = item.optString("id").ifBlank { item.optString("name") }.trim()
        if (id.isNotEmpty() && id !in ids) ids.add(id)
    }
    return ids
}

fun parseOpenAiCompletion(body: String): AiParsedCompletion {
    val root = runCatching { JSONObject(body) }.getOrNull()
        ?: return AiParsedCompletion(error = "响应无法解析")
    jsonError(root)?.let { return AiParsedCompletion(error = it) }
    val choice = root.optJSONArray("choices")?.optJSONObject(0)
        ?: return AiParsedCompletion(error = "响应无法解析")
    val message = choice.optJSONObject("message") ?: JSONObject()
    val text = jsonLooseText(message.opt("content"))
    val thinking = jsonLooseText(message.opt("reasoning"))
        .ifEmpty { jsonLooseText(message.opt("reasoning_content")) }
    return AiParsedCompletion(text = text, thinking = thinking, toolCalls = openAiToolCalls(message))
}

fun parseAnthropicCompletion(body: String): AiParsedCompletion {
    val root = runCatching { JSONObject(body) }.getOrNull()
        ?: return AiParsedCompletion(error = "响应无法解析")
    jsonError(root)?.let { return AiParsedCompletion(error = it) }
    if (root.optString("type") == "error") {
        return AiParsedCompletion(error = jsonError(root) ?: "响应无法解析")
    }
    val content = root.optJSONArray("content")
    if (content == null && !root.has("stop_reason") && !root.has("id")) {
        return AiParsedCompletion(error = "响应无法解析")
    }
    var text = ""
    var thinking = ""
    val calls = ArrayList<AiToolCall>()
    if (content != null) {
        for (index in 0 until content.length()) {
            val block = content.optJSONObject(index) ?: continue
            when (block.optString("type")) {
                "text" -> text += block.optString("text")
                "thinking" -> thinking += block.optString("thinking")
                "tool_use" -> calls.add(anthropicToolCall(block))
            }
        }
    }
    return AiParsedCompletion(text = text, thinking = thinking, toolCalls = calls)
}

fun parseOpenAiSseData(data: String): List<AiStreamPiece> {
    val payload = data.trim()
    if (payload.isEmpty()) return emptyList()
    if (payload == "[DONE]") return listOf(AiStreamPiece.Done)
    val root = runCatching { JSONObject(payload) }.getOrNull()
        ?: return listOf(AiStreamPiece.Failure("响应无法解析"))
    jsonError(root)?.let { return listOf(AiStreamPiece.Failure(it)) }
    val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return emptyList()
    val delta = choice.optJSONObject("delta")
    val pieces = ArrayList<AiStreamPiece>(3)
    if (delta != null) {
        val thinking = jsonLooseText(delta.opt("reasoning"))
            .ifEmpty { jsonLooseText(delta.opt("reasoning_content")) }
        val text = jsonLooseText(delta.opt("content"))
        if (thinking.isNotEmpty()) pieces.add(AiStreamPiece.Thinking(thinking))
        if (text.isNotEmpty()) pieces.add(AiStreamPiece.Text(text))
    }
    val reason = choice.optString("finish_reason")
    if (reason.isNotEmpty() && reason != "null") pieces.add(AiStreamPiece.Stop)
    return pieces
}

/**
 * Anthropic SSE：`message_start`、`content_block_delta` 的 `text_delta` / `thinking_delta`、
 * `message_stop`。事件名可以在 `event:` 行，也可以写在 data 的 `type` 里。
 */
class AnthropicSseAssembler {
    private var eventName: String = ""
    private val tools = sortedMapOf<Int, ToolAcc>()
    private var current = -1

    fun finish(): List<AiToolCall> = tools.values.mapNotNull { it.toCall() }

    fun consumeLine(line: String): List<AiStreamPiece> {
        val trimmed = line.trimEnd('\r').trim()
        if (trimmed.isEmpty()) {
            eventName = ""
            return emptyList()
        }
        if (trimmed.startsWith("event:")) {
            eventName = trimmed.substringAfter("event:").trim()
            return emptyList()
        }
        if (!trimmed.startsWith("data:")) return emptyList()
        val data = trimmed.substringAfter("data:").trim()
        if (data.isEmpty() || data == "[DONE]") {
            return if (data == "[DONE]") listOf(AiStreamPiece.Done) else emptyList()
        }
        val root = runCatching { JSONObject(data) }.getOrNull()
            ?: return listOf(AiStreamPiece.Failure("响应无法解析"))
        jsonError(root)?.let { return listOf(AiStreamPiece.Failure(it)) }
        val type = eventName.ifBlank { root.optString("type") }
        if (type == "content_block_start") noteAnthropicToolStart(root)
        return when (type) {
            "message_stop" -> listOf(AiStreamPiece.Done)
            "error" -> listOf(AiStreamPiece.Failure(jsonError(root) ?: "响应无法解析"))
            "content_block_delta" -> anthropicDelta(root, this)
            else -> emptyList()
        }
    }

    private fun noteAnthropicToolStart(root: JSONObject) {
        val block = root.optJSONObject("content_block") ?: return
        if (block.optString("type") != "tool_use") return
        val index = root.optInt("index")
        tools[index] = ToolAcc(block.optString("id"), block.optString("name"))
        current = index
    }

    internal fun noteAnthropicToolDelta(root: JSONObject, delta: JSONObject) {
        if (delta.optString("type") != "input_json_delta") return
        val index = if (root.has("index")) root.optInt("index") else current
        tools[index]?.args?.append(delta.optString("partial_json"))
    }
}

class OpenAiToolAssembler {
    private val tools = sortedMapOf<Int, ToolAcc>()

    fun accept(root: JSONObject) {
        val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return
        val holder = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return
        val calls = holder.optJSONArray("tool_calls") ?: return
        for (index in 0 until calls.length()) {
            val call = calls.optJSONObject(index) ?: continue
            val at = if (call.has("index") && !call.isNull("index")) call.optInt("index") else index
            val acc = tools.getOrPut(at) { ToolAcc("", "") }
            call.optString("id").takeIf { it.isNotBlank() }?.let { acc.id = it }
            val function = call.optJSONObject("function") ?: continue
            function.optString("name").takeIf { it.isNotBlank() }?.let { acc.name = it }
            val piece = function.opt("arguments")
            if (piece != null && piece != JSONObject.NULL) acc.args.append(piece.toString())
        }
    }

    fun finish(): List<AiToolCall> = tools.values.mapNotNull { it.toCall() }
}

fun looksLikeSse(body: String): Boolean {
    val trimmed = body.trimStart()
    return trimmed.startsWith("data:") || trimmed.startsWith("event:") || body.contains("\ndata:")
}

private fun anthropicDelta(root: JSONObject, assembler: AnthropicSseAssembler): List<AiStreamPiece> {
    val delta = root.optJSONObject("delta") ?: return emptyList()
    assembler.noteAnthropicToolDelta(root, delta)
    return when (delta.optString("type")) {
        "text_delta" -> {
            val text = delta.optString("text")
            if (text.isEmpty()) emptyList() else listOf(AiStreamPiece.Text(text))
        }
        "thinking_delta" -> {
            val thinking = delta.optString("thinking")
            if (thinking.isEmpty()) emptyList() else listOf(AiStreamPiece.Thinking(thinking))
        }
        "signature_delta" -> {
            val signature = delta.optString("signature")
            if (signature.isEmpty()) emptyList() else listOf(AiStreamPiece.Signature(signature))
        }
        else -> emptyList()
    }
}

private class ToolAcc(
    var id: String,
    var name: String,
) {
    val args = StringBuilder()

    fun toCall(): AiToolCall? {
        if (name.isBlank()) return null
        return AiToolCall(id.ifBlank { "call-$name" }, name, args.toString())
    }
}

private fun openAiTools(tools: List<AiMcpExposed>): JSONArray {
    val array = JSONArray()
    for (tool in tools) {
        array.put(
            JSONObject()
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", tool.name)
                        .put("description", tool.description)
                        .put("parameters", tool.parameters),
                ),
        )
    }
    return array
}

private fun anthropicTools(tools: List<AiMcpExposed>): JSONArray {
    val array = JSONArray()
    for (tool in tools) {
        array.put(
            JSONObject()
                .put("name", tool.name)
                .put("description", tool.description)
                .put("input_schema", tool.parameters),
        )
    }
    return array
}

private fun openAiToolCalls(message: JSONObject): List<AiToolCall> {
    val array = message.optJSONArray("tool_calls") ?: return emptyList()
    val calls = ArrayList<AiToolCall>(array.length())
    for (index in 0 until array.length()) {
        val call = array.optJSONObject(index) ?: continue
        val function = call.optJSONObject("function") ?: continue
        val name = function.optString("name")
        if (name.isBlank()) continue
        calls.add(
            AiToolCall(
                id = call.optString("id").ifBlank { "call-$index" },
                name = name,
                arguments = function.optString("arguments"),
            ),
        )
    }
    return calls
}

private fun anthropicToolCall(block: JSONObject): AiToolCall {
    val input = block.opt("input")
    val arguments = when (input) {
        is JSONObject -> input.toString()
        is String -> input
        else -> "{}"
    }
    return AiToolCall(
        id = block.optString("id").ifBlank { "call-${block.optString("name")}" },
        name = block.optString("name"),
        arguments = arguments,
    )
}

private fun openAiMessage(turn: AiOutgoingTurn, thinking: Boolean): JSONObject {
    val result = turn.toolResult
    if (result != null) {
        return JSONObject()
            .put("role", "tool")
            .put("tool_call_id", result.id)
            .put("content", result.output)
    }
    val message = JSONObject().put("role", if (turn.role == AiChatRole.Assistant) "assistant" else "user")
    val content = if (turn.role == AiChatRole.User && turn.images.isNotEmpty()) {
        openAiUserParts(turn)
    } else {
        turn.text
    }
    if (turn.toolCalls.isEmpty() || content is String && content.isNotEmpty() || content !is String) {
        message.put("content", content)
    }
    if (turn.toolCalls.isNotEmpty()) {
        val calls = JSONArray()
        for (call in turn.toolCalls) {
            calls.put(
                JSONObject()
                    .put("id", call.id)
                    .put("type", "function")
                    .put(
                        "function",
                        JSONObject().put("name", call.name).put("arguments", call.arguments.ifBlank { "{}" }),
                    ),
            )
        }
        message.put("tool_calls", calls)
    }
    if (turn.role == AiChatRole.Assistant && thinking &&
        (turn.reasoning.isNotEmpty() || turn.toolCalls.isNotEmpty())
    ) {
        message.put("reasoning_content", turn.reasoning)
    }
    return message
}

private fun openAiUserParts(turn: AiOutgoingTurn): JSONArray {
    val parts = JSONArray()
    if (turn.text.isNotBlank()) {
        parts.put(JSONObject().put("type", "text").put("text", turn.text))
    }
    for (image in turn.images) {
        val url = "data:${image.mediaType};base64,${image.base64}"
        parts.put(
            JSONObject()
                .put("type", "image_url")
                .put("image_url", JSONObject().put("url", url)),
        )
    }
    return parts
}

private fun anthropicMessage(turn: AiOutgoingTurn): JSONObject {
    val result = turn.toolResult
    if (result != null) {
        return JSONObject()
            .put("role", "user")
            .put(
                "content",
                JSONArray().put(
                    JSONObject()
                        .put("type", "tool_result")
                        .put("tool_use_id", result.id)
                        .put("content", result.output),
                ),
            )
    }
    if (turn.role == AiChatRole.Assistant && turn.toolCalls.isNotEmpty()) {
        val blocks = JSONArray()
        if (turn.reasoning.isNotBlank() && turn.reasoningSignature.isNotBlank()) {
            blocks.put(
                JSONObject()
                    .put("type", "thinking")
                    .put("thinking", turn.reasoning)
                    .put("signature", turn.reasoningSignature),
            )
        }
        if (turn.text.isNotBlank()) {
            blocks.put(JSONObject().put("type", "text").put("text", turn.text))
        }
        for (call in turn.toolCalls) {
            val input = runCatching { JSONObject(call.arguments.ifBlank { "{}" }) }.getOrElse { JSONObject() }
            blocks.put(
                JSONObject()
                    .put("type", "tool_use")
                    .put("id", call.id)
                    .put("name", call.name)
                    .put("input", input),
            )
        }
        return JSONObject().put("role", "assistant").put("content", blocks)
    }
    val role = if (turn.role == AiChatRole.Assistant) "assistant" else "user"
    val content = if (turn.role == AiChatRole.User && turn.images.isNotEmpty()) {
        val parts = JSONArray()
        for (image in turn.images) {
            parts.put(
                JSONObject()
                    .put("type", "image")
                    .put(
                        "source",
                        JSONObject()
                            .put("type", "base64")
                            .put("media_type", image.mediaType)
                            .put("data", image.base64),
                    ),
            )
        }
        if (turn.text.isNotBlank()) {
            parts.put(JSONObject().put("type", "text").put("text", turn.text))
        }
        parts
    } else {
        turn.text
    }
    return JSONObject().put("role", role).put("content", content)
}

private fun jsonError(root: JSONObject): String? {
    val error = root.optJSONObject("error")
    if (error != null) {
        val message = error.optString("message").ifBlank { error.optString("type") }
        if (message.isNotBlank()) return message
    }
    if (root.optString("type") == "error") {
        val nested = root.optJSONObject("error")
        val message = nested?.optString("message").orEmpty().ifBlank { root.optString("message") }
        if (message.isNotBlank()) return message
    }
    return null
}

private fun jsonLooseText(value: Any?): String = when (value) {
    is String -> value
    is JSONObject -> value.optString("text").ifBlank { value.optString("content") }
    else -> ""
}
