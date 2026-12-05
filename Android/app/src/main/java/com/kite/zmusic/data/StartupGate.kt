package com.kite.zmusic.data

import java.net.ConnectException
import java.net.SocketException
import javax.net.ssl.SSLException

/**
 * 启动分流：
 * 没有可用网络 → 进主界面并固定离线；
 * 网络可用，但音乐地址没有正常应答 → 进入 IP 配置页。
 */
enum class StartupGate {
    EnterApp,
    EnterOffline,
    ServerConfig,
}

/** 音乐服务探测结果。 */
sealed class ServerProbe {
    /** 收到成功的 HTTP 响应。 */
    data object Reachable : ServerProbe()

    /** 主机有应答，但不是可用的音乐服务（HTTP 失败、端口拒绝、TLS 在连通后失败）。 */
    data object HostRejected : ServerProbe()

    /** 超时、DNS 失败或没有路由。可能是没网，也可能是这台机器被拦住。 */
    data object NoAnswer : ServerProbe()

    val hostAnswered: Boolean
        get() = this is Reachable || this is HostRejected
}

internal fun startupGate(
    linkUp: Boolean,
    probe: ServerProbe,
    publicInternet: Boolean,
): StartupGate {
    if (!linkUp) return StartupGate.EnterApp
    return when (probe) {
        ServerProbe.Reachable -> StartupGate.EnterApp
        ServerProbe.HostRejected -> StartupGate.ServerConfig
        ServerProbe.NoAnswer ->
            if (publicInternet) StartupGate.ServerConfig else StartupGate.EnterOffline
    }
}

/**
 * [linkUp] 在探测前后都会再读一次，避免探测期间网已经断开仍被送进 IP 页。
 * 只有音乐地址完全没有应答时才问 [hasPublicInternet]。
 */
suspend fun resolveStartupGate(
    linkUp: () -> Boolean,
    probe: suspend () -> ServerProbe,
    hasPublicInternet: suspend () -> Boolean,
): StartupGate {
    if (!linkUp()) return StartupGate.EnterApp
    val result = probe()
    if (result == ServerProbe.Reachable) return StartupGate.EnterApp
    if (!linkUp()) {
        return if (result == ServerProbe.HostRejected) StartupGate.EnterApp else StartupGate.EnterOffline
    }
    val internet = if (result == ServerProbe.NoAnswer) hasPublicInternet() else false
    if (result == ServerProbe.NoAnswer && !linkUp()) return StartupGate.EnterOffline
    return startupGate(linkUp = true, probe = result, publicInternet = internet)
}

internal fun classifyProbeFailure(error: Throwable): ServerProbe {
    val chain = generateSequence(error) { it.cause }.take(8).toList()
    if (chain.any { it.connectionRefused() }) return ServerProbe.HostRejected
    if (chain.any { it is SSLException }) return ServerProbe.HostRejected
    if (chain.any { it is ConnectException || it is SocketException }) return ServerProbe.NoAnswer
    return ServerProbe.NoAnswer
}

private fun Throwable.connectionRefused(): Boolean {
    val msg = message?.lowercase().orEmpty()
    return "econnrefused" in msg || "connection refused" in msg
}
