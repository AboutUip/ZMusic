package com.kite.zmusic.data

import android.util.Log
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.notice.IslandNoticeCenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicReference

data class FoliaNodeUi(
    val downloading: Boolean = false,
    val percent: Int = 0,
    val ready: Boolean = false,
    val error: String? = null,
)

/**
 * 模组开关。默认关。打开时若本机还没有这份 Node，就下载并用灵动岛报进度；
 * 已经校验过的同一版本直接打开。关掉只停用，不删除文件。
 */
class FoliaNodeCoordinator(
    http: OkHttpClient,
    private val notices: IslandNoticeCenter,
    private val store: FoliaSupportStore,
    private val runtime: FoliaNodeRuntime,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val http = http
    private val _ui = MutableStateFlow(initial())
    val ui: StateFlow<FoliaNodeUi> = _ui.asStateFlow()
    private var job: Job? = null
    private val call = AtomicReference<Call?>(null)
    private var ownsSticky = false

    /** 已经有可用的 Node，不必再下载。 */
    fun installed(): Boolean {
        val build = runtime.buildForDevice() ?: return false
        return runtime.isReady(build)
    }

    fun enableInstalled() {
        if (!store.current()) return
        if (!installed()) return
        store.setMods(true)
        _ui.value = FoliaNodeUi(ready = true)
    }

    fun disable() {
        call.getAndSet(null)?.cancel()
        job?.cancel()
        job = null
        store.setMods(false)
        _ui.value = FoliaNodeUi()
        clearSticky()
    }

    fun startDownload() {
        if (!store.current()) return
        val build = runtime.buildForDevice()
        if (build == null) {
            fail(t("这台设备没有对应的 Node.js"))
            return
        }
        if (runtime.isReady(build)) {
            enableInstalled()
            notices.show(t("已开启模组支持"))
            return
        }
        job?.cancel()
        job = scope.launch {
            _ui.value = FoliaNodeUi(downloading = true, percent = 0)
            sticky(t("正在下载 Node.js… %s%%", 0))
            val result = runtime.install(build, http, { next -> call.set(next) }) { percent ->
                if (percent >= 100) {
                    _ui.value = FoliaNodeUi(downloading = true, percent = 100)
                    sticky(t("正在安装 Node.js…"))
                } else {
                    _ui.value = FoliaNodeUi(downloading = true, percent = percent)
                    sticky(t("正在下载 Node.js… %s%%", percent))
                }
            }
            call.set(null)
            if (!isActive) return@launch
            result.fold(
                onSuccess = {
                    store.setMods(true)
                    _ui.value = FoliaNodeUi(ready = true)
                    clearSticky()
                    notices.show(t("已开启模组支持"))
                },
                onFailure = { error ->
                    if (!isActive || error is kotlinx.coroutines.CancellationException) return@fold
                    Log.w(TAG, "node install failed", error)
                    val detail = error.message.orEmpty()
                    val message = when {
                        detail == "checksum" -> t("Node.js 校验没通过")
                        detail == "probe" -> t("Node.js 没有跑起来")
                        detail.startsWith("http ") -> t("Node.js 下载失败（%s）", detail.removePrefix("http "))
                        else -> t("Node.js 下载失败")
                    }
                    fail(message)
                },
            )
        }
    }

    private fun initial(): FoliaNodeUi {
        val build = runtime.buildForDevice()
        if (store.modsCurrent() && build != null && runtime.isReady(build)) {
            return FoliaNodeUi(ready = true)
        }
        if (store.modsCurrent()) store.setMods(false)
        return FoliaNodeUi()
    }

    private fun fail(message: String) {
        store.setMods(false)
        _ui.value = FoliaNodeUi(error = message)
        clearSticky()
        notices.show(message)
    }

    private fun sticky(message: String) {
        ownsSticky = true
        notices.setSticky(message)
    }

    private fun clearSticky() {
        if (!ownsSticky) return
        ownsSticky = false
        notices.clearSticky()
    }

    companion object {
        private const val TAG = "FoliaNode"
    }
}
