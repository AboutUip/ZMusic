package com.kite.zmusic.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.kite.zmusic.i18n.t
import java.util.concurrent.atomic.AtomicBoolean

enum class NetworkPhase {
    Online,
    Fluctuating,
    Offline,
}

data class NetworkUiState(
    val phase: NetworkPhase,
    val online: Boolean,
)

sealed class NetworkCommand {
    data object ForceHome : NetworkCommand()
}

internal object NetworkPhaseLogic {
    const val GRACE_MS = 60_000L

    fun onLinkChanged(phase: NetworkPhase, online: Boolean): NetworkPhase = when (phase) {
        NetworkPhase.Online -> if (online) NetworkPhase.Online else NetworkPhase.Fluctuating
        NetworkPhase.Fluctuating -> if (online) NetworkPhase.Online else NetworkPhase.Fluctuating
        NetworkPhase.Offline -> if (online) NetworkPhase.Online else NetworkPhase.Offline
    }

    fun onGraceExpired(phase: NetworkPhase, online: Boolean): NetworkPhase {
        if (phase != NetworkPhase.Fluctuating) return phase
        return if (online) NetworkPhase.Online else NetworkPhase.Offline
    }

    /** [from] 为 null 表示主界面第一次看到该相位：在线开场不提示。 */
    fun islandNotice(from: NetworkPhase?, to: NetworkPhase): String? = when (to) {
        NetworkPhase.Fluctuating -> t("网络波动，正在等待恢复")
        NetworkPhase.Offline -> t("已进入离线模式")
        NetworkPhase.Online -> if (from != null) t("网络已恢复") else null
    }
}

/**
 * 启动探测已经确认没有公网时置位。网卡可能仍标着 INTERNET，
 * 但离线模式里不应再把它当成可以拉流。
 */
internal object NetworkSignals {
    val forceOffline = AtomicBoolean(false)
}

/** 系统默认网络是否还在，且声明自己可以上网。不代表公网真的通。 */
fun Context.hasNetworkLink(): Boolean =
    activeNetworkCapabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

/**
 * 系统已经完成连通性校验。国内网络经常校验失败，所以这只作为「确实有网」的快路径，
 * 不能反过来当成没网。
 */
fun Context.hasValidatedInternet(): Boolean {
    val caps = activeNetworkCapabilities() ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

fun Context.isNetworkOnline(): Boolean {
    if (NetworkSignals.forceOffline.get()) return false
    return hasNetworkLink()
}

private fun Context.activeNetworkCapabilities(): NetworkCapabilities? {
    val cm = getSystemService(ConnectivityManager::class.java) ?: return null
    val network = cm.activeNetwork ?: return null
    return cm.getNetworkCapabilities(network)
}
