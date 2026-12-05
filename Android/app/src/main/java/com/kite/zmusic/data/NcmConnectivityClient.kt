package com.kite.zmusic.data

import com.kite.zmusic.config.NcmApiConfig
import com.kite.zmusic.i18n.t
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 轻量服务器连通性探测（`GET /inner/version`，无需登录）。
 */
class NcmConnectivityClient(
    private val client: OkHttpClient = probeClient(),
) {

    /**
     * @param baseUrl 探测目标；为 null 时使用当前 [NcmApiConfig.baseUrl]
     * @return 成功时为 Unit；失败时携带可读错误信息
     */
    suspend fun checkReachable(baseUrl: String? = null): Result<Unit> {
        val base = (baseUrl ?: NcmApiConfig.baseUrl).trim().trimEnd('/')
        if (base.isEmpty()) {
            return Result.failure(IOException(t("服务器地址为空")))
        }
        return when (probe(base)) {
            ServerProbe.Reachable -> Result.success(Unit)
            ServerProbe.HostRejected -> Result.failure(IOException(t("服务器无响应")))
            ServerProbe.NoAnswer -> Result.failure(IOException(t("无法连接服务器")))
        }
    }

    /**
     * 区分「主机有应答」和「完全没应答」。后者还要再看公网，不能直接当成音乐地址坏了。
     */
    suspend fun probe(baseUrl: String? = null): ServerProbe = withContext(Dispatchers.IO) {
        val base = (baseUrl ?: NcmApiConfig.baseUrl).trim().trimEnd('/')
        if (base.isEmpty()) return@withContext ServerProbe.HostRejected
        val req = Request.Builder().url("$base/inner/version").get().build()
        try {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) ServerProbe.Reachable else ServerProbe.HostRejected
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            classifyProbeFailure(e)
        }
    }

    companion object {
        private val startupClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .callTimeout(4, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        fun forStartup(): NcmConnectivityClient = NcmConnectivityClient(startupClient)

        private fun probeClient() = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }
}
