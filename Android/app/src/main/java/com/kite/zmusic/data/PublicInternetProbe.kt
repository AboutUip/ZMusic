package com.kite.zmusic.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.coroutines.cancellation.CancellationException

/**
 * 音乐地址没有应答时，用直连公网 IP 区分「没有公网」和「音乐地址不可达」。
 * 不走域名，避免断网时再卡在 DNS；不使用系统 VALIDATED，国内网络经常校验失败。
 */
object PublicInternetProbe {
    private const val CONNECT_MS = 1_200

    private val endpoints = listOf(
        InetSocketAddress("223.5.5.5", 443),
        InetSocketAddress("223.5.5.5", 53),
        InetSocketAddress("223.6.6.6", 443),
        InetSocketAddress("119.29.29.29", 443),
        InetSocketAddress("119.29.29.29", 53),
        InetSocketAddress("180.76.76.76", 443),
    )

    suspend fun reachable(): Boolean = withContext(Dispatchers.IO) {
        val result = CompletableDeferred<Boolean>()
        val sockets = endpoints.map { Socket() }
        val jobs = endpoints.zip(sockets).map { (addr, socket) ->
            launch {
                val ok = connect(socket, addr)
                if (ok) result.complete(true)
            }
        }
        val waiter = launch {
            jobs.joinAll()
            result.complete(false)
        }
        try {
            result.await()
        } finally {
            waiter.cancel()
            jobs.forEach { it.cancel() }
            sockets.forEach { socket -> runCatching { socket.close() } }
        }
    }

    private fun connect(socket: Socket, addr: InetSocketAddress): Boolean =
        try {
            socket.connect(addr, CONNECT_MS)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
}
