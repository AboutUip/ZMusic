package com.kite.zmusic.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.kite.zmusic.config.QishuiApiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 汽水车机 HTTP 服务。和网易云音乐服务器分开保存。
 * 编译期默认来自 local.properties，缺省为空。
 */
class QishuiServerStore(context: Context) {
    private val prefs: SharedPreferences = createPrefs(context.applicationContext)
    private val _endpoint = MutableStateFlow(readStored() ?: defaultEndpoint())
    val endpoint: StateFlow<ServerConfigRepository.Endpoint> = _endpoint.asStateFlow()

    init {
        applyToRuntime()
    }

    fun current(): ServerConfigRepository.Endpoint = _endpoint.value

    fun persist(endpoint: ServerConfigRepository.Endpoint) {
        val e = endpoint.normalized()
        require(e.host.isNotEmpty()) { "host empty" }
        require(e.port in 1..65535) { "invalid port: ${e.port}" }
        prefs.edit()
            .putString(KEY_HOST, e.host)
            .putInt(KEY_PORT, e.port)
            .putString(KEY_SCHEME, e.scheme)
            .putString(KEY_PATH, e.path)
            .apply()
        _endpoint.value = e
        applyToRuntime()
    }

    fun applyToRuntime() {
        val endpoint = current()
        QishuiApiConfig.setRuntimeBaseUrl(if (endpoint.host.isBlank()) "" else endpoint.toBaseUrl())
    }

    private fun readStored(): ServerConfigRepository.Endpoint? {
        val host = prefs.getString(KEY_HOST, null)?.trim().orEmpty()
        val port = prefs.getInt(KEY_PORT, -1)
        if (host.isEmpty() || port !in 1..65535) return null
        return ServerConfigRepository.Endpoint(
            host = host,
            port = port,
            scheme = prefs.getString(KEY_SCHEME, null).orEmpty(),
            path = prefs.getString(KEY_PATH, null).orEmpty(),
        ).normalized()
    }

    companion object {
        fun defaultEndpoint(): ServerConfigRepository.Endpoint {
            val raw = QishuiApiConfig.defaultBaseUrl
            if (raw.isBlank()) return ServerConfigRepository.Endpoint(host = "", port = 80)
            return ServerConfigRepository.parseServerAddress(raw, 80)
                ?: ServerConfigRepository.Endpoint(host = "", port = 80)
        }

        private const val PREFS_NAME = "zmusic_qishui_server"
        private const val KEY_HOST = "qishui_host"
        private const val KEY_PORT = "qishui_port"
        private const val KEY_SCHEME = "qishui_scheme"
        private const val KEY_PATH = "qishui_path"

        private fun createPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

        suspend fun probe(baseUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
            runCatching {
                val root = baseUrl.trim().trimEnd('/')
                require(root.startsWith("http://") || root.startsWith("https://")) { "bad url" }
                val client = OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build()
                client.newCall(Request.Builder().url("$root/health").get().build()).execute().use { response ->
                    if (!response.isSuccessful) error("health ${response.code}")
                    val text = response.body?.string().orEmpty()
                    if (!text.contains("\"ok\":true") && !text.contains("\"ok\": true")) error("health body")
                }
            }
        }
    }
}
