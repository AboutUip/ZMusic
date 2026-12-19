package com.kite.zmusic.plugin

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 插件引擎调试开关。产品默认关闭。
 * 用户在设置里拨动记为 user。崩溃补录只在开关关着时以 module 打开，并且只会关掉自己打开的那次。
 * 关闭后引擎不打日志，并拒绝内部调试 API。不决定插件是否运行。
 */
class PluginDebugStore(
    context: Context,
    prefsName: String = PREFS,
) {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, DEFAULT_ENABLED))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun current(): Boolean = _enabled.value

    fun setEnabled(enabled: Boolean) {
        if (enabled == _enabled.value && owner() == if (enabled) OWNER_USER else null) return
        val editor = prefs.edit().putBoolean(KEY_ENABLED, enabled)
        if (enabled) editor.putString(KEY_OWNER, OWNER_USER) else editor.remove(KEY_OWNER)
        editor.apply()
        _enabled.value = enabled
    }

    fun owner(): String? = prefs.getString(KEY_OWNER, null)

    fun ownerIsModule(): Boolean = owner() == OWNER_MODULE

    /** 开关原来关着才打开，并记成模块。用户已经开着则不动。 */
    fun openByModule() {
        if (current()) return
        prefs.edit().putBoolean(KEY_ENABLED, true).putString(KEY_OWNER, OWNER_MODULE).apply()
        _enabled.value = true
    }

    fun closeIfModule() {
        if (!ownerIsModule()) return
        prefs.edit().putBoolean(KEY_ENABLED, false).remove(KEY_OWNER).apply()
        _enabled.value = false
    }

    companion object {
        const val PREFS = "zmusic_plugin_engine_debug"
        const val KEY_ENABLED = "enabled"
        const val KEY_OWNER = "owner"
        const val OWNER_USER = "user"
        const val OWNER_MODULE = "module"

        /** 产品默认关闭。 */
        const val DEFAULT_ENABLED = false
    }
}
