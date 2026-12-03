package com.kite.zmusic.data.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本机 AI 模型。和登录凭证一样走 [EncryptedSharedPreferences]。
 * 不要把这里的密钥写进普通日志。
 */
class AiModelStore(context: Context) {
    private val prefs: SharedPreferences = createPrefs(context.applicationContext)
    private val _models = MutableStateFlow(read())
    val models: StateFlow<List<AiModelProfile>> = _models.asStateFlow()

    fun current(): List<AiModelProfile> = _models.value

    fun enabled(): AiModelProfile? = _models.value.firstOrNull { it.enabled }

    fun addAll(incoming: List<AiModelProfile>) {
        if (incoming.isEmpty()) return
        persist(stampNewAiModels(_models.value, incoming.map { it.copy() }))
    }

    fun update(profile: AiModelProfile) {
        val next = _models.value.map { existing ->
            if (existing.localId != profile.localId) existing
            else profile.copy(enabled = existing.enabled)
        }
        persist(next)
    }

    fun setEnabled(localId: String, enabled: Boolean) {
        val next = if (enabled) {
            _models.value.map { it.copy(enabled = it.localId == localId) }
        } else {
            _models.value.map { model ->
                if (model.localId == localId) model.copy(enabled = false) else model
            }
        }
        persist(next)
    }

    fun delete(localId: String) {
        persist(_models.value.filter { it.localId != localId })
    }

    private fun persist(models: List<AiModelProfile>) {
        val normalized = normalizeEnabled(models)
        prefs.edit().putString(KEY_MODELS, encode(normalized)).apply()
        _models.value = normalized
    }

    private fun read(): List<AiModelProfile> {
        val raw = prefs.getString(KEY_MODELS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching { decode(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "zmusic_ai_models"
        private const val KEY_MODELS = "models"

        fun maskApiKey(key: String): String {
            val trimmed = key.trim()
            if (trimmed.isEmpty()) return ""
            if (trimmed.length <= 13) return "***"
            return "${trimmed.take(10)}…${trimmed.takeLast(3)}"
        }

        fun looksMasked(value: String): Boolean {
            val trimmed = value.trim()
            return trimmed.contains('…') || trimmed.contains("***") || trimmed.contains('*')
        }

        private fun createPrefs(context: Context): SharedPreferences = EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )

        private fun normalizeEnabled(models: List<AiModelProfile>): List<AiModelProfile> {
            var seen = false
            return models.map { model ->
                if (!model.enabled) model
                else if (seen) model.copy(enabled = false)
                else {
                    seen = true
                    model
                }
            }
        }

        private fun encode(models: List<AiModelProfile>): String {
            val array = JSONArray()
            for (model in models) {
                array.put(
                    JSONObject()
                        .put("localId", model.localId)
                        .put("protocol", model.protocol.wire)
                        .put("baseUrl", model.baseUrl)
                        .put("apiKey", model.apiKey)
                        .put("modelId", model.modelId)
                        .put("multimodal", model.multimodal)
                        .put("thinking", model.thinking)
                        .put("effort", model.effort.wire)
                        .put("streaming", model.streaming)
                        .put("systemPrompt", model.systemPrompt)
                        .put("enabled", model.enabled),
                )
            }
            return array.toString()
        }

        private fun decode(raw: String): List<AiModelProfile> {
            val array = JSONArray(raw)
            val models = ArrayList<AiModelProfile>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val protocol = AiProtocol.fromWire(item.optString("protocol")) ?: continue
                val localId = item.optString("localId").trim()
                val modelId = item.optString("modelId").trim()
                val baseUrl = normalizeAiBaseUrl(item.optString("baseUrl"))
                val apiKey = normalizeAiApiKey(item.optString("apiKey"))
                if (localId.isEmpty() || modelId.isEmpty() || baseUrl.isEmpty() || apiKey.isEmpty()) continue
                models.add(
                    AiModelProfile(
                        localId = localId,
                        protocol = protocol,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        modelId = modelId,
                        multimodal = item.optBoolean("multimodal"),
                        thinking = item.optBoolean("thinking"),
                        effort = AiEffort.fromWire(item.optString("effort")),
                        streaming = if (item.has("streaming")) item.optBoolean("streaming") else true,
                        systemPrompt = item.optString("systemPrompt"),
                        enabled = item.optBoolean("enabled"),
                    ),
                )
            }
            return normalizeEnabled(models)
        }
    }
}
