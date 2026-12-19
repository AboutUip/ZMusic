package com.kite.zmusic.config

import com.kite.zmusic.BuildConfig

/**
 * 汽水车机服务基地址。
 *
 * 编译期默认是 `BuildConfig.QISHUI_API_BASE_URL`（`Android/local.properties` 的
 * `qishui.api.base.url`）。仓库示例留空，克隆后要自己填；本机配置写真实地址。
 * 运行期由设置里的「汽水音乐服务器」覆盖。
 */
object QishuiApiConfig {
    val defaultBaseUrl: String = BuildConfig.QISHUI_API_BASE_URL.trim().trimEnd('/')

    @Volatile
    private var runtimeBaseUrl: String? = null

    val baseUrl: String
        get() = runtimeBaseUrl?.takeIf { it.isNotBlank() } ?: defaultBaseUrl

    fun setRuntimeBaseUrl(url: String?) {
        runtimeBaseUrl = url?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    }
}
