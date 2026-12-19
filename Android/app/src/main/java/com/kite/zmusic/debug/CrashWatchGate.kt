package com.kite.zmusic.debug

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import com.kite.zmusic.BuildConfig
import com.kite.zmusic.data.ServerConfigRepository
import com.kite.zmusic.data.hasNetworkLink
import com.kite.zmusic.plugin.PluginDebugStore
import java.util.UUID

internal object CrashWatchGate {
    private const val TAG = "ZMusicCrash"

    fun boot(app: Application) {
        val logs = LogFiles(app)
        val files = CrashFiles(logs.root)
        val deadline = System.currentTimeMillis() + CrashWatch.COLLECTOR_WAIT_MS
        while (CrashWatch.shouldWait(files, collectorAlive(logs)) && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                break
            }
        }
        val recovered = logs.recoverIfAbandoned()
        CrashWatch.onLogClosed(files, sessionLog = recovered)
        val debug = StoreDebug(PluginDebugStore(app))
        val hooks = CrashWatch.boot(
            files = files,
            versionCode = BuildConfig.VERSION_CODE,
            debug = debug,
            online = app.hasNetworkLink(),
            identity = identity(files),
        ) { json ->
            CrashWatchHttp.post(endpoint(), json)
        }
        when {
            hooks.stopRecording -> LogCollectController.cease(app)
            hooks.startRecording -> LogCollectController.start(app, asUser = false, announce = false)
        }
    }

    fun onJavaCrash(app: Application) {
        CrashWatch.noteJavaCrash(CrashFiles(LogFiles(app).root))
    }

    fun submitSettled(context: Context): Boolean {
        val files = CrashFiles(LogFiles(context).root)
        val json = CrashWatch.manualPayload(files, identity(files)) ?: return false
        if (!context.hasNetworkLink()) return false
        return CrashWatchHttp.post(endpoint(), json) == HttpClass.STORED
    }

    private fun collectorAlive(logs: LogFiles): Boolean = logs.active.exists() && !logs.beatStale()

    private fun endpoint(): String {
        val host = BuildConfig.COMMUNITY_SERVER_HOST.trim()
        if (host.isEmpty()) return ""
        val port = BuildConfig.COMMUNITY_SERVER_PORT.coerceIn(1, 65535)
        return ServerConfigRepository.Endpoint(host, port).toBaseUrl() +
            "/api/v1/communities/zmusic/telemetry"
    }

    private fun identity(files: CrashFiles): CrashIdentity = CrashIdentity(
        installId = files.installId(),
        sessionId = UUID.randomUUID().toString().replace("-", "").take(16),
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        manufacturer = Build.MANUFACTURER.orEmpty(),
        brand = Build.BRAND.orEmpty(),
        model = Build.MODEL.orEmpty(),
        sdk = Build.VERSION.SDK_INT,
        releaseName = Build.VERSION.RELEASE.orEmpty(),
        abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
    )

    private class StoreDebug(private val store: PluginDebugStore) : CrashDebug {
        override fun openAsModule() = store.openByModule()
        override fun closeIfModule() = store.closeIfModule()
    }

    private fun logFailure(error: Throwable) {
        try {
            Log.e(TAG, "crash watch", error)
        } catch (_: Throwable) {
        }
    }

    fun bootSafely(app: Application) {
        try {
            boot(app)
        } catch (error: Throwable) {
            logFailure(error)
        }
    }
}
