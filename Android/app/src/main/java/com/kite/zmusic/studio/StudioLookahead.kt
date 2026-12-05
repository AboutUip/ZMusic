package com.kite.zmusic.studio

import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.playback.PlaybackMode

/** 当前这首之外，最多再向后拆几首。 */
internal const val STUDIO_LOOKAHEAD = 3

/**
 * 按真实会播到的顺序，取出后面要预拆的曲目。
 *
 * 顺序播放走到列表末尾会回头，电台不回头。随机只知道已经定下来的下一首，
 * 再往后还没抽，就不提前拆。
 */
internal fun studioLookaheadIds(
    queue: List<TrackRow>,
    index: Int,
    mode: PlaybackMode,
    peekNextId: Long,
    radio: Boolean,
    currentId: Long,
    limit: Int = STUDIO_LOOKAHEAD,
): List<Long> {
    if (currentId <= 0L || limit <= 0) return emptyList()
    if (mode == PlaybackMode.SHUFFLE) {
        return if (peekNextId > 0L && peekNextId != currentId) listOf(peekNextId) else emptyList()
    }
    if (queue.isEmpty()) return emptyList()
    val start = when {
        index in queue.indices && queue[index].id == currentId -> index
        else -> queue.indexOfFirst { it.id == currentId }
    }
    if (start < 0) return emptyList()
    val out = ArrayList<Long>(limit)
    var cursor = start
    var steps = 0
    while (out.size < limit && steps < queue.size) {
        cursor++
        steps++
        if (cursor > queue.lastIndex) {
            if (radio) break
            cursor = 0
        }
        if (cursor == start) break
        val id = queue[cursor].id
        if (id <= 0L || id == currentId || id in out) continue
        out.add(id)
    }
    return out
}
