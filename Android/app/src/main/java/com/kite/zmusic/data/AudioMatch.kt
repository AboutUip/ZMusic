package com.kite.zmusic.data

import org.json.JSONObject

internal fun parseAudioMatch(json: JSONObject): List<TrackRow> {
    val buckets = ArrayList<JSONObject>()
    fun collect(node: JSONObject?, depth: Int) {
        if (node == null || depth > 4) return
        node.optJSONArray("result")?.let { array ->
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { buckets.add(it) }
            }
        }
        collect(node.optJSONObject("data"), depth + 1)
    }
    collect(json, 0)
    val seen = LinkedHashSet<Long>()
    val out = ArrayList<TrackRow>()
    for (item in buckets) {
        val song = item.optJSONObject("song") ?: item
        val body = song.optJSONObject("song") ?: song
        val track = NcmLibraryParse.trackFromSongObject(body) ?: continue
        if (seen.add(track.id)) out.add(track)
    }
    return out
}
