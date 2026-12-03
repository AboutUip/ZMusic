package com.kite.zmusic.data

import org.json.JSONObject

/**
 * `/song/url/v1` 解析出的单曲地址。
 *
 * [trialOnly] 为真表示官方只下发了试听片段（`freeTrialInfo` 非空）：URL 能播，但不是整首歌。
 * 播放链路据此决定要不要交给「解灰+免VIP」换源，而不是把它当成一次成功的解析。
 */
internal data class ResolvedSongUrl(
    val url: String,
    val trialOnly: Boolean,
)

internal object NcmPlaybackParse {

    /**
     * 只要有地址就返回，不区分完整与试听。保留给不需要区分二者的调用方。
     * 需要判断「是否只是试听片段」时用 [songUrlDetail]。
     */
    fun songUrlForId(json: JSONObject, id: Long): String? {
        if (NcmJson.apiCode(json) != 200) return null
        val arr = json.optJSONArray("data") ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optLong("id") != id) continue
            val u = o.optString("url")
            return u.takeIf { it.isNotBlank() }
        }
        return null
    }

    /**
     * 解析 `data[]` 中指定 id 的地址，并保留「是否只是试听片段」。
     *
     * 这一位信息是播放链路的关键：无会员账号请求 VIP 曲时，官方会返回 HTTP 200 加一个
     * 30 秒左右的试听地址，只看 `url` 非空会把试听误判成成功。
     */
    fun songUrlDetail(json: JSONObject, id: Long): ResolvedSongUrl? {
        if (NcmJson.apiCode(json) != 200) return null
        val arr = json.optJSONArray("data") ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optLong("id") != id) continue
            val url = o.optString("url")
            if (url.isBlank()) continue
            return ResolvedSongUrl(url = url, trialOnly = isTrialFragment(o.opt("freeTrialInfo")))
        }
        return null
    }

    /**
     * `freeTrialInfo` 有三种形态：
     * - 字段缺省或 JSON `null` —— 完整音源
     * - 对象 —— 试听片段（带起止秒数）
     * - 字符串 `"null"` —— 部分兼容实现（含 `unblock` 换源）的写法，同样表示完整音源
     */
    private fun isTrialFragment(raw: Any?): Boolean = when (raw) {
        null, JSONObject.NULL -> false
        is JSONObject -> raw.length() > 0
        else -> raw.toString().trim().let { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    /**
     * `/song/url/match`（UnblockNeteaseMusic 等外部解灰）常见为 data.url 对象，
     * 也兼容官方 song/url 的 data 数组。
     */
    fun unblockedSongUrl(json: JSONObject, id: Long): String? {
        json.optJSONObject("data")?.optString("url")
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        songUrlForId(json, id)?.let { return it }
        json.optJSONArray("data")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                o.optString("url").takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        return json.optString("url").takeIf { it.isNotBlank() }
    }

    /** 优先读 `lrc.lyric`；无 code/非 200 时仍尝试解析（部分代理响应缺顶层 code）。 */
    fun lrcText(json: JSONObject): String? {
        val code = NcmJson.apiCode(json)
        if (code != 200 && code != -1 && !json.has("lrc")) return null
        val lrc = json.optJSONObject("lrc") ?: return null
        return lrc.optString("lyric").takeIf { it.isNotBlank() }
    }

    fun translatedLrcText(json: JSONObject): String? {
        val tlyric = json.optJSONObject("tlyric") ?: return null
        return tlyric.optString("lyric").takeIf { it.isNotBlank() }
    }

    fun yrcText(json: JSONObject): String? {
        val yrcObj = json.optJSONObject("yrc")
        if (yrcObj != null) {
            return yrcObj.optString("lyric").takeIf { it.isNotBlank() }
        }
        val raw = json.optString("yrc")
        return raw.takeIf { it.isNotBlank() && it.contains('[') }
    }

    fun ytlrcText(json: JSONObject): String? {
        val ytlrcObj = json.optJSONObject("ytlrc")
        if (ytlrcObj != null) {
            return ytlrcObj.optString("lyric").takeIf { it.isNotBlank() }
        }
        val raw = json.optString("ytlrc")
        return raw.takeIf { it.isNotBlank() && it.contains('[') }
    }
}
