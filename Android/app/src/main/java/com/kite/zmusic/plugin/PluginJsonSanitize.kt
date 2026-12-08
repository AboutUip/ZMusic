package com.kite.zmusic.plugin

import org.json.JSONArray
import org.json.JSONObject

/**
 * 把曲库 JSON 收成插件能读的 Map。字段原样保留，不删登录材料，也不删播放地址。
 */
internal object PluginJsonSanitize {
    private const val MAX_DEPTH = 256

    fun clean(value: Any?): Any? = clean(value, 0)

    private fun clean(value: Any?, depth: Int): Any? {
        if (value == null || value === JSONObject.NULL) return null
        if (depth > MAX_DEPTH) return value.toString()
        return when (value) {
            is JSONObject -> {
                val map = LinkedHashMap<String, Any?>()
                val keys = value.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    map[key] = clean(value.opt(key), depth + 1)
                }
                map
            }
            is JSONArray -> {
                val list = ArrayList<Any?>(value.length())
                for (i in 0 until value.length()) {
                    list.add(clean(value.opt(i), depth + 1))
                }
                list
            }
            is String -> value
            is Boolean, is Int, is Long, is Double, is Float -> value
            is Number -> value.toDouble()
            else -> value.toString()
        }
    }
}
