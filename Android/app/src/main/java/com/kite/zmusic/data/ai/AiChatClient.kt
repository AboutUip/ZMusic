package com.kite.zmusic.data.ai

import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * 直连用户填写的 baseURL。不要把密钥送到音乐服务器或社区服务器，也不要写进日志。
 *
 * Auth 模型走 Anthropic Messages 报文。界面仍叫 Auth 接口。
 */
class AiChatClient(
    private val http: OkHttpClient = defaultClient(),
) {
    suspend fun listModels(
        protocol: AiProtocol,
        baseUrl: String,
        apiKey: String,
    ): AiRemote<List<String>> = guarded(apiKey) {
        val url = when (protocol) {
            AiProtocol.OpenAi -> aiOpenAiModelsUrl(baseUrl)
            AiProtocol.Auth -> aiAnthropicModelsUrl(baseUrl)
        }
        val request = Request.Builder()
            .url(url)
            .get()
            .applyHeaders(protocol, apiKey, streaming = false)
            .build()
        execute(request, apiKey) { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                AiRemote.Err(httpFailure(response.code, body, apiKey))
            } else {
                AiRemote.Ok(parseModelIds(body))
            }
        }
    }

    suspend fun probe(profile: AiModelProfile): AiRemote<Unit> {
        val turn = AiOutgoingTurn(AiChatRole.User, AI_PROBE_USER_TEXT)
        return converse(
            profile = profile,
            history = listOf(turn),
            probe = true,
            onEvent = {},
        )
    }

    suspend fun converse(
        profile: AiModelProfile,
        history: List<AiOutgoingTurn>,
        probe: Boolean = false,
        tools: List<AiMcpExposed> = emptyList(),
        toolCalls: MutableList<AiToolCall>? = null,
        onEvent: suspend (AiStreamPiece) -> Unit,
    ): AiRemote<Unit> = guarded(profile.apiKey) {
        val exposed = if (probe) emptyList() else tools
        val body = when (profile.protocol) {
            AiProtocol.OpenAi -> buildOpenAiChatBody(
                model = profile.modelId,
                systemPrompt = profile.systemPrompt,
                turns = history,
                stream = profile.streaming,
                thinking = profile.thinking,
                effort = profile.effort,
                probe = probe,
                tools = exposed,
            )
            AiProtocol.Auth -> buildAnthropicChatBody(
                model = profile.modelId,
                systemPrompt = profile.systemPrompt,
                turns = history,
                stream = profile.streaming,
                thinking = profile.thinking,
                effort = profile.effort,
                probe = probe,
                tools = exposed,
            )
        }
        val url = when (profile.protocol) {
            AiProtocol.OpenAi -> aiOpenAiChatUrl(profile.baseUrl)
            AiProtocol.Auth -> aiAnthropicMessagesUrl(profile.baseUrl)
        }
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON_MEDIA))
            .applyHeaders(profile.protocol, profile.apiKey, profile.streaming)
            .build()
        execute(request, profile.apiKey) { response ->
            if (!response.isSuccessful) {
                val raw = response.body?.string().orEmpty()
                return@execute AiRemote.Err(httpFailure(response.code, raw, profile.apiKey))
            }
            if (profile.streaming) readStream(profile, response, onEvent, toolCalls)
            else readComplete(profile, response, toolCalls)
        }
    }

    private suspend fun readComplete(
        profile: AiModelProfile,
        response: Response,
        toolCalls: MutableList<AiToolCall>?,
    ): AiRemote<Unit> {
        val raw = response.body?.string().orEmpty()
        if (looksLikeSse(raw)) {
            return AiRemote.Err(redactAiSecret("没有收到完整响应", profile.apiKey))
        }
        val parsed = when (profile.protocol) {
            AiProtocol.OpenAi -> parseOpenAiCompletion(raw)
            AiProtocol.Auth -> parseAnthropicCompletion(raw)
        }
        val error = parsed.error
        return if (error != null) {
            AiRemote.Err(redactAiSecret(error, profile.apiKey).take(160))
        } else {
            toolCalls?.addAll(parsed.toolCalls)
            AiRemote.Ok(Unit)
        }
    }

    private suspend fun readStream(
        profile: AiModelProfile,
        response: Response,
        onEvent: suspend (AiStreamPiece) -> Unit,
        toolCalls: MutableList<AiToolCall>?,
    ): AiRemote<Unit> {
        val source = response.body?.source() ?: return AiRemote.Err(AI_REMOTE_UNREACHABLE)
        val anthropic = AnthropicSseAssembler()
        val openAiTools = OpenAiToolAssembler()
        var sawSse = false
        var failure: String? = null
        var stop = false
        while (!source.exhausted() && !stop) {
            coroutineContext.ensureActive()
            val line = source.readUtf8Line() ?: break
            if (line.startsWith("data:")) sawSse = true
            val pieces = when (profile.protocol) {
                AiProtocol.OpenAi -> {
                    if (!line.startsWith("data:")) emptyList()
                    else {
                        val data = line.substringAfter("data:").trim()
                        runCatching { org.json.JSONObject(data) }.getOrNull()?.let(openAiTools::accept)
                        parseOpenAiSseData(data)
                    }
                }
                AiProtocol.Auth -> anthropic.consumeLine(line)
            }
            for (piece in pieces) {
                when (piece) {
                    is AiStreamPiece.Failure -> {
                        failure = piece.message
                        stop = true
                    }
                    AiStreamPiece.Done, AiStreamPiece.Stop -> stop = true
                    else -> onEvent(piece)
                }
                if (stop) break
            }
        }
        if (failure != null) {
            return AiRemote.Err(redactAiSecret(failure, profile.apiKey).take(160))
        }
        if (!sawSse) return AiRemote.Err(redactAiSecret("没有收到流式响应", profile.apiKey))
        val calls = when (profile.protocol) {
            AiProtocol.OpenAi -> openAiTools.finish()
            AiProtocol.Auth -> anthropic.finish()
        }
        toolCalls?.addAll(calls)
        onEvent(AiStreamPiece.Done)
        return AiRemote.Ok(Unit)
    }

    private suspend fun <T> execute(
        request: Request,
        apiKey: String,
        block: suspend (Response) -> AiRemote<T>,
    ): AiRemote<T> {
        val call = http.newCall(request)
        return try {
            withContext(Dispatchers.IO) {
                coroutineContext.job.invokeOnCompletion { cause ->
                    if (cause != null) call.cancel()
                }
                call.execute().use { response -> block(response) }
            }
        } catch (cancelled: CancellationException) {
            call.cancel()
            throw cancelled
        } catch (error: Exception) {
            call.cancel()
            if (!coroutineContext.isActive) {
                throw CancellationException("ai call cancelled")
            }
            AiRemote.Err(publicError(error, apiKey))
        }
    }

    private suspend fun <T> guarded(
        apiKey: String,
        block: suspend () -> AiRemote<T>,
    ): AiRemote<T> = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        AiRemote.Err(publicError(error, apiKey))
    }

    private fun publicError(error: Exception, apiKey: String): String {
        val raw = error.message?.trim().orEmpty()
        val text = redactAiSecret(raw, apiKey).lineSequence().firstOrNull().orEmpty()
        return text.ifBlank { AI_REMOTE_UNREACHABLE }.take(160)
    }

    private fun httpFailure(status: Int, body: String, apiKey: String): String {
        val parsed = runCatching {
            val root = org.json.JSONObject(body)
            root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: root.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull()
        val detail = parsed ?: "HTTP $status"
        return redactAiSecret(detail, apiKey).lineSequence().first().take(160)
    }

    private fun Request.Builder.applyHeaders(
        protocol: AiProtocol,
        apiKey: String,
        streaming: Boolean,
    ): Request.Builder {
        aiAuthHeaders(protocol, apiKey, streaming).forEach { (name, value) -> header(name, value) }
        return this
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .build()
    }
}
