package com.kite.zmusic.debug

import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

internal object CrashWatchHttp {
    const val CONNECT_MS = 4_000
    const val READ_MS = 8_000

    fun post(url: String, json: String, connectMs: Int = CONNECT_MS, readMs: Int = READ_MS): HttpClass {
        if (url.isBlank()) return HttpClass.UNREACHABLE
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectMs
            readTimeout = readMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            classifyCode(conn.responseCode)
        } catch (error: Throwable) {
            classify(error)
        } finally {
            conn.disconnect()
        }
    }

    fun classifyCode(code: Int): HttpClass = when (code) {
        in 200..299 -> HttpClass.STORED
        400, 413 -> HttpClass.REJECTED
        404 -> HttpClass.UNREACHABLE
        else -> HttpClass.RETRY
    }

    fun classify(error: Throwable): HttpClass = when (error) {
        is SocketTimeoutException -> HttpClass.RETRY
        is UnknownHostException, is NoRouteToHostException -> HttpClass.UNREACHABLE
        is ConnectException -> if (offlineConnect(error)) HttpClass.RETRY else HttpClass.UNREACHABLE
        else -> HttpClass.RETRY
    }

    private fun offlineConnect(error: ConnectException): Boolean {
        val text = error.message?.lowercase().orEmpty()
        return text.contains("unreachable") || text.contains("enetunreach") || text.contains("enetdown")
    }
}
