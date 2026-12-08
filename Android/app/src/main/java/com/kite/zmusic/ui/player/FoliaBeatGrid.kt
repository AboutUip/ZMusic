package com.kite.zmusic.ui.player

import com.kite.zmusic.studio.StudioArrangement
import org.json.JSONArray
import org.json.JSONObject

/**
 * 把 FL Studio 拆出来的匀速网格收成 Folia 的节拍表。
 * 只标 beat：相位不是小节第一拍。可信度不够时不发，页面继续只用频谱。
 */
internal object FoliaBeatGrid {
    const val MIN_CONFIDENCE = 0.2f
    private const val MAX_EVENTS = 20_000
    private var cachedKey: String? = null
    private var cachedEvents: List<FoliaBeatEvent>? = null

    fun push(enabled: Boolean, trackId: Long, arrangement: StudioArrangement?): FoliaBeatPush {
        if (!enabled) {
            return FoliaBeatPush(key = "off", events = emptyList())
        }
        if (trackId <= 0L || arrangement == null || arrangement.trackId != trackId) {
            return FoliaBeatPush(key = "wait:$trackId", events = null)
        }
        val count = eventCount(arrangement)
        if (count == null) {
            return FoliaBeatPush(
                key = "skip:$trackId:${arrangement.tempoConfidence}",
                events = null,
            )
        }
        val key = "grid:$trackId:${arrangement.beatOriginMs}:${arrangement.beatPeriodMs}:$count"
        val cached = cachedEvents
        if (key == cachedKey && cached != null) {
            return FoliaBeatPush(key, cached)
        }
        val events = eventsOf(arrangement) ?: return FoliaBeatPush(
            key = "skip:$trackId:${arrangement.tempoConfidence}",
            events = null,
        )
        cachedKey = key
        cachedEvents = events
        return FoliaBeatPush(key, events)
    }

    fun payload(trackId: Long, events: List<FoliaBeatEvent>): JSONObject {
        val list = JSONArray()
        events.forEach { event ->
            val item = JSONObject()
            item.put("t", event.tSec)
            item.put("kind", "beat")
            list.put(item)
        }
        val payload = JSONObject()
        payload.put("songKey", trackId.toString())
        payload.put("events", list)
        return payload
    }

    private fun eventCount(arrangement: StudioArrangement): Int? {
        if (arrangement.tempoConfidence < MIN_CONFIDENCE) return null
        val period = arrangement.beatPeriodMs.toDouble()
        if (period < 1.0) return null
        val end = arrangement.durationMs.toDouble()
        if (end <= 0.0) return null
        var ms = arrangement.beatOriginMs.toDouble()
        var count = 0
        while (ms <= end && count < MAX_EVENTS) {
            if (ms >= 0.0) count += 1
            ms += period
        }
        return count.takeIf { it > 0 }
    }

    private fun eventsOf(arrangement: StudioArrangement): List<FoliaBeatEvent>? {
        if (eventCount(arrangement) == null) return null
        val period = arrangement.beatPeriodMs.toDouble()
        val end = arrangement.durationMs.toDouble()
        val out = ArrayList<FoliaBeatEvent>()
        var ms = arrangement.beatOriginMs.toDouble()
        while (ms <= end && out.size < MAX_EVENTS) {
            if (ms >= 0.0) out.add(FoliaBeatEvent(ms / 1000.0))
            ms += period
        }
        return out.takeIf { it.isNotEmpty() }
    }
}

internal data class FoliaBeatEvent(val tSec: Double)

/** [events] 为 null 时这一拍还不用推。空列表用来把已经送过的表清掉。 */
internal data class FoliaBeatPush(
    val key: String,
    val events: List<FoliaBeatEvent>?,
)
