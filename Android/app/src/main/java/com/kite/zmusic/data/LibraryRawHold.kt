package com.kite.zmusic.data

import org.json.JSONObject

/**
 * 宿主已经拿到的曲库接口原文。按数据树枝留下整段 JSON，不删字段。
 * 分页接口按顺序留下每一页。
 */
internal object LibraryRawHold {
    private val lock = Any()
    private val single = LinkedHashMap<String, String>()
    private val pages = LinkedHashMap<String, ArrayList<String>>()

    @Volatile
    var onChanged: (() -> Unit)? = null

    fun note(branch: String, json: JSONObject?) {
        if (json == null) return
        synchronized(lock) {
            single[branch] = json.toString()
            pages.remove(branch)
        }
        onChanged?.invoke()
    }

    fun notePage(branch: String, json: JSONObject?, reset: Boolean) {
        if (json == null) return
        synchronized(lock) {
            val list = if (reset) ArrayList() else pages.getOrPut(branch) { ArrayList() }
            if (reset) pages[branch] = list
            list.add(json.toString())
            single.remove(branch)
        }
        onChanged?.invoke()
    }

    fun copy(): Pair<Map<String, String>, Map<String, List<String>>> = synchronized(lock) {
        single.toMap() to pages.mapValues { it.value.toList() }
    }
}
