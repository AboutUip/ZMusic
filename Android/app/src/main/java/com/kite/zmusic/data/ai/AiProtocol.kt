package com.kite.zmusic.data.ai

import com.kite.zmusic.i18n.t
import java.net.URI

/**
 * 只支持这两种协议。
 *
 * 用户口头里的 Auth 接口按 Anthropic Messages 报文实现（`x-api-key`、
 * `anthropic-version`、`/v1/messages`）。界面文案仍叫「Auth 接口」，
 * 不要写成 Anthropic 品牌名。
 */
enum class AiProtocol {
    OpenAi,
    Auth,
    ;

    val wire: String
        get() = when (this) {
            OpenAi -> "openai"
            Auth -> "anthropic"
        }

    companion object {
        fun fromWire(raw: String?): AiProtocol? = when (raw) {
            "openai" -> OpenAi
            "anthropic" -> Auth
            else -> null
        }
    }
}

/** 思考强度。OpenAI 的 `reasoning_effort` 与 Auth 侧的 budget / effort 共用这三档。 */
enum class AiEffort {
    Low,
    Medium,
    High,
    ;

    val wire: String
        get() = when (this) {
            Low -> "low"
            Medium -> "medium"
            High -> "high"
        }

    companion object {
        fun fromWire(raw: String?): AiEffort = when (raw) {
            "low" -> Low
            "high" -> High
            else -> Medium
        }
    }
}

enum class AiChatRole {
    User,
    Assistant,
}

/**
 * 一个已保存模型。字段都是值，`copy` 之后不和别的模型共享可变引用。
 * 同一次新增写进来的多条，各自持有自己的地址、密钥和开关。
 */
data class AiModelProfile(
    val localId: String,
    val protocol: AiProtocol,
    val baseUrl: String,
    val apiKey: String,
    val modelId: String,
    val multimodal: Boolean,
    val thinking: Boolean,
    val effort: AiEffort,
    val streaming: Boolean,
    val systemPrompt: String,
    val enabled: Boolean,
)

data class AiImagePayload(
    val mediaType: String,
    val base64: String,
)

data class AiToolCall(
    val id: String,
    val name: String,
    val arguments: String,
)

data class AiToolResult(
    val id: String,
    val name: String,
    val output: String,
)

data class AiOutgoingTurn(
    val role: AiChatRole,
    val text: String,
    val images: List<AiImagePayload> = emptyList(),
    val toolCalls: List<AiToolCall> = emptyList(),
    val toolResult: AiToolResult? = null,
    /** 思考模式接着调用工具时，要把这段原样带回，否则下一轮会被接口拒绝或空转。 */
    val reasoning: String = "",
    val reasoningSignature: String = "",
)

data class AiCapDraft(
    val modelId: String,
    val multimodal: Boolean = false,
    val thinking: Boolean = false,
    val effort: AiEffort = AiEffort.Medium,
    val streaming: Boolean = true,
)

sealed interface AiRemote<out T> {
    data class Ok<T>(val value: T) : AiRemote<T>
    data class Err(val message: String) : AiRemote<Nothing>
}

sealed interface AiStreamPiece {
    data class Text(val value: String) : AiStreamPiece
    data class Thinking(val value: String) : AiStreamPiece
    data class Signature(val value: String) : AiStreamPiece
    data object Done : AiStreamPiece
    /** 这一条回复已经结束，后面的连接保活不用再等。 */
    data object Stop : AiStreamPiece
    data class Failure(val message: String) : AiStreamPiece
}

/** 拉模型列表之后去哪一页。Auth 失败或空列表进手工填写，OpenAI 留在连接页。 */
enum class AiListNext {
    Pick,
    Manual,
    Stay,
}

fun aiNextAfterModelList(
    protocol: AiProtocol,
    ids: List<String>,
    failed: Boolean,
): AiListNext {
    if (!failed && ids.isNotEmpty()) return AiListNext.Pick
    return if (protocol == AiProtocol.Auth) AiListNext.Manual else AiListNext.Stay
}

/**
 * 当前没有任何启用模型时，刚保存的第一条启用。其余新模型保持关闭。
 * 返回的是新列表，不改传入对象。
 */
fun stampNewAiModels(
    existing: List<AiModelProfile>,
    incoming: List<AiModelProfile>,
): List<AiModelProfile> {
    val noneEnabled = existing.none { it.enabled }
    val added = incoming.mapIndexed { index, model ->
        model.copy(enabled = noneEnabled && index == 0)
    }
    return existing + added
}

const val AI_BUILTIN_SYSTEM_PROMPT =
    "你是 ZMusic 里的对话助手，只根据当前对话回答。你不是网易云音乐官方，不要冒充官方客服或权利人，也不要承诺代下载、解灰或绕过会员。"

const val AI_PROBE_USER_TEXT = "hi"

const val AI_MCP_HINT =
    "只用 mcp_list、mcp_search、mcp_doc、mcp_call。不认识的功能先调用 mcp_doc，name 写功能名或关键词，再按它返回的 Markdown 示例原样 mcp_call。不要自造字段名，不要编造按钮位置。读当前值调用 app_get，改用户能改的值调用 app_set，路径以 settings、appearance、playback、session、queue 开头。做用户能做的动作调用 app_do，例如播放、队列、导航、歌单、评论、喜欢。"

const val AI_REMOTE_UNREACHABLE = "连接失败"

fun resolveAiSystemPrompt(stored: String): String {
    val custom = stored.trim()
    if (custom.isEmpty()) return t(AI_BUILTIN_SYSTEM_PROMPT)
    return custom
}

fun aiSystemPromptIsBuiltin(typed: String): Boolean {
    val value = typed.trim()
    if (value.isEmpty()) return true
    if (value == AI_BUILTIN_SYSTEM_PROMPT) return true
    return value == t(AI_BUILTIN_SYSTEM_PROMPT)
}

fun normalizeAiBaseUrl(raw: String): String =
    raw.filter { !it.isWhitespace() }.trimEnd('/')

fun normalizeAiApiKey(raw: String): String =
    raw.filter { !it.isWhitespace() }

fun redactAiSecret(text: String, secret: String): String {
    val key = secret.trim()
    if (key.isEmpty()) return text
    return text.replace(key, "•••")
}

fun aiBaseHasVersion(base: String): Boolean {
    val path = runCatching { URI(normalizeAiBaseUrl(base)).path.orEmpty() }.getOrDefault("")
    return path == "/v1" || path.endsWith("/v1") || path.contains("/v1/")
}

fun aiOpenAiModelsUrl(base: String): String = aiOpenAiUrl(base, "models")

fun aiOpenAiChatUrl(base: String): String = aiOpenAiUrl(base, "chat/completions")

fun aiAnthropicModelsUrl(base: String): String {
    val normalized = normalizeAiBaseUrl(base)
    val path = runCatching { URI(normalized).path.orEmpty() }.getOrDefault("")
    if (path.endsWith("/models")) return normalized
    return if (aiBaseHasVersion(normalized)) "$normalized/models" else "$normalized/v1/models"
}

fun aiAnthropicMessagesUrl(base: String): String {
    val normalized = normalizeAiBaseUrl(base)
    val path = runCatching { URI(normalized).path.orEmpty() }.getOrDefault("")
    if (path.endsWith("/messages")) return normalized
    return if (aiBaseHasVersion(normalized)) "$normalized/messages" else "$normalized/v1/messages"
}

/** Auth / Anthropic Messages：思考档位对应的 `budget_tokens`。最小 1024。 */
fun anthropicThinkingBudget(effort: AiEffort): Int = when (effort) {
    AiEffort.Low -> 1024
    AiEffort.Medium -> 4096
    AiEffort.High -> 8192
}

fun aiAuthHeaders(protocol: AiProtocol, apiKey: String, streaming: Boolean): Map<String, String> {
    val headers = linkedMapOf<String, String>()
    headers["Accept"] = if (streaming) "text/event-stream, application/json" else "application/json"
    when (protocol) {
        AiProtocol.OpenAi -> headers["Authorization"] = "Bearer $apiKey"
        AiProtocol.Auth -> {
            headers["x-api-key"] = apiKey
            headers["anthropic-version"] = "2023-06-01"
        }
    }
    return headers
}

private fun aiOpenAiUrl(base: String, leaf: String): String {
    val normalized = normalizeAiBaseUrl(base)
    return if (aiBaseHasVersion(normalized)) "$normalized/$leaf" else "$normalized/v1/$leaf"
}
