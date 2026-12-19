package com.kite.zmusic.ui.server

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kite.zmusic.data.QishuiServerStore
import com.kite.zmusic.data.ServerConfigRepository
import com.kite.zmusic.i18n.t
import kotlinx.coroutines.launch

class QishuiServerViewModel(
    private val store: QishuiServerStore,
) : ViewModel() {
    private val initial = store.current()
    private var committed = initial
    private var hostIsMask = initial.host.isNotEmpty()

    var host by mutableStateOf(if (initial.host.isEmpty()) "" else ServerConfigRepository.maskHost(initial.host))
        private set
    var portText by mutableStateOf(if (initial.host.isEmpty()) "" else initial.port.toString())
        private set
    var busy by mutableStateOf(false)
        private set
    var bannerError by mutableStateOf<String?>(null)
        private set
    var statusHint by mutableStateOf<String?>(null)
        private set

    fun reloadFromStore() {
        val endpoint = store.current()
        committed = endpoint
        hostIsMask = endpoint.host.isNotEmpty()
        host = if (endpoint.host.isEmpty()) "" else ServerConfigRepository.maskHost(endpoint.host)
        portText = if (endpoint.host.isEmpty()) "" else endpoint.port.toString()
        bannerError = null
        statusHint = null
    }

    fun onHostChange(value: String) {
        val cleaned = value.filter { !it.isWhitespace() }
        bannerError = null
        statusHint = null
        if (hostIsMask) {
            val mask = ServerConfigRepository.maskHost(committed.host)
            if (cleaned == mask) {
                host = mask
                return
            }
            hostIsMask = false
            host = when {
                cleaned.startsWith(mask) -> cleaned.removePrefix(mask)
                mask.startsWith(cleaned) -> ""
                else -> cleaned
            }
            return
        }
        host = cleaned
    }

    fun onPortChange(value: String) {
        bannerError = null
        statusHint = null
        portText = value.filter { it.isDigit() }.take(5)
    }

    fun saveAndConnect(onSuccess: () -> Unit) {
        if (busy) return
        val typed = host.trim()
        val endpoint = resolveEndpoint(typed) ?: return
        busy = true
        bannerError = null
        statusHint = t("正在探测连接…")
        viewModelScope.launch {
            val result = QishuiServerStore.probe(endpoint.toBaseUrl())
            busy = false
            result.fold(
                onSuccess = {
                    store.persist(endpoint)
                    committed = endpoint
                    hostIsMask = true
                    host = ServerConfigRepository.maskHost(endpoint.host)
                    portText = endpoint.port.toString()
                    statusHint = t("连接成功")
                    onSuccess()
                },
                onFailure = {
                    statusHint = null
                    bannerError = t("无法连接该地址，请检查主机与端口")
                },
            )
        }
    }

    private fun resolveEndpoint(typed: String): ServerConfigRepository.Endpoint? {
        if (hostIsMask || typed.isEmpty()) {
            if (committed.host.isEmpty()) {
                bannerError = t("请输入 URL、域名或 IP")
                return null
            }
            val port = portText.toIntOrNull()
            if (port == null || port !in 1..65535) {
                bannerError = t("端口须为 1–65535")
                return null
            }
            return committed.copy(port = port).normalized()
        }
        if (ServerConfigRepository.looksMasked(typed)) {
            bannerError = t("请输入完整的 URL、域名或 IP")
            return null
        }
        val fallback = portText.toIntOrNull()
        val parsed = ServerConfigRepository.parseServerAddress(typed, fallback ?: -1)
        if (parsed == null) {
            bannerError = if (
                (fallback == null || fallback !in 1..65535) &&
                !typed.contains("://") &&
                !typed.contains(':')
            ) {
                t("端口须为 1–65535")
            } else {
                t("请输入 URL、域名或 IP")
            }
            return null
        }
        return parsed
    }
}

class QishuiServerViewModelFactory(
    private val store: QishuiServerStore,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(QishuiServerViewModel::class.java)) {
            return QishuiServerViewModel(store) as T
        }
        error("Unknown ViewModel: ${modelClass.name}")
    }
}
