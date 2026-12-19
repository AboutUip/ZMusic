package com.kite.zmusic.plugin

import com.kite.zmusic.data.AudioQuality
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.playback.PlaybackUiState
import com.kite.zmusic.playback.SleepTimerUi

/**
 * 给 `Xuan.player.get` 与 `player.*` 钩子用的只读快照。
 * [playing] 对应宿主 `playWhenReady`，不是瞬时 `isPlaying`。
 */
data class PluginPlaybackSnapshot(
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val liked: Boolean? = null,
    val track: PluginTrackSnap? = null,
    val queueIndex: Int = -1,
    val queueLength: Int = 0,
    val queueTracks: List<PluginTrackSnap> = emptyList(),
    val queueIds: List<Long> = emptyList(),
    val truncated: Boolean = false,
    val mode: String = "order",
    val lyricIndex: Int = -1,
    val lyricText: String? = null,
    val lyricTranslation: String? = null,
    val lyricOriginal: List<Map<String, Any?>> = emptyList(),
    val lyricTranslated: List<Map<String, Any?>> = emptyList(),
    val lyricWord: List<Map<String, Any?>> = emptyList(),
    val lyricWordTranslated: List<Map<String, Any?>> = emptyList(),
    val sourcePlaylistId: Long? = null,
    val sourcePlaylistTitle: String? = null,
    val fmActive: Boolean = false,
    val intelligenceActive: Boolean = false,
    val sceneActive: Boolean = false,
    val buffering: Boolean = false,
    val error: String? = null,
    val volume: Float = 1f,
    val rate: Float = 1f,
    val quality: String = AudioQuality.EXHIGH.level,
    val sleepActive: Boolean = false,
    val sleepRemainingMs: Long = 0L,
    val sleepWaitForTrackEnd: Boolean = false,
    val sleepPendingStopAfterTrack: Boolean = false,
) {
    val trackId: Long? get() = track?.id

    fun toGetMap(): Map<String, Any?> = mapOf(
        "playing" to playing,
        "positionMs" to positionMs,
        "durationMs" to durationMs,
        "liked" to liked,
        "track" to track?.toMap(liked),
        "queue" to queueMap(),
        "mode" to mode,
        "lyric" to mapOf(
            "index" to lyricIndex,
            "text" to lyricText,
            "translation" to lyricTranslation,
        ),
    )

    fun trackArg(): Any? = track?.toMap(liked)

    fun queueMap(): Map<String, Any?> = mapOf(
        "length" to queueLength,
        "index" to queueIndex,
        "tracks" to queueTracks.map { it.toQueueMap() },
        "truncated" to truncated,
    )

    fun likedMap(): Map<String, Any?> = mapOf("liked" to liked)

    fun stateMap(): Map<String, Any?> = mapOf("playing" to playing)

    fun modeMap(): Map<String, Any?> = mapOf("mode" to mode)

    fun lyricEventMap(): Map<String, Any?> = mapOf(
        "index" to lyricIndex,
        "text" to lyricText,
        "translation" to lyricTranslation,
    )

    companion object {
        val EMPTY = PluginPlaybackSnapshot()

        fun from(
            ui: PlaybackUiState,
            liked: Boolean?,
            volume: Float = 1f,
            rate: Float = 1f,
            quality: String = AudioQuality.EXHIGH.level,
            sleep: SleepTimerUi = SleepTimerUi(),
        ): PluginPlaybackSnapshot {
            val current = ui.currentTrack
            val ids = ui.queue.map { it.id }
            val shown = ui.queue.map { it.toPluginSnap() }
            val lyricAt = PluginLyricMaps.indexAt(ui.lyricLines, ui.lyricClockMs())
            val transAt = PluginLyricMaps.indexAt(ui.translatedLyricLines, ui.lyricClockMs())
            return PluginPlaybackSnapshot(
                playing = ui.playWhenReady,
                positionMs = ui.positionMs.coerceAtLeast(0L),
                durationMs = when {
                    ui.durationMs > 0L -> ui.durationMs
                    current != null -> current.durationMs.coerceAtLeast(0L)
                    else -> 0L
                },
                liked = if (current == null) null else liked,
                track = current?.toPluginSnap(),
                queueIndex = if (ui.hasQueue && ui.index in ui.queue.indices) ui.index else -1,
                queueLength = ui.queue.size,
                queueTracks = shown,
                queueIds = ids,
                truncated = false,
                mode = ui.playbackMode.pluginName(),
                lyricIndex = lyricAt,
                lyricText = ui.lyricLines.getOrNull(lyricAt)?.text,
                lyricTranslation = ui.translatedLyricLines.getOrNull(transAt)?.text,
                lyricOriginal = PluginLyricMaps.lines(ui.lyricLines),
                lyricTranslated = PluginLyricMaps.lines(ui.translatedLyricLines),
                lyricWord = PluginLyricMaps.lines(ui.wordLyricLines),
                lyricWordTranslated = PluginLyricMaps.lines(ui.translatedWordLyricLines),
                sourcePlaylistId = ui.sourcePlaylistId,
                sourcePlaylistTitle = ui.sourcePlaylistTitle,
                fmActive = ui.fmActive,
                intelligenceActive = ui.intelligenceActive,
                sceneActive = ui.sceneActive,
                buffering = ui.buffering,
                error = ui.error,
                volume = volume,
                rate = rate,
                quality = quality,
                sleepActive = sleep.active,
                sleepRemainingMs = sleep.remainingMs.coerceAtLeast(0L),
                sleepWaitForTrackEnd = sleep.waitForTrackEnd,
                sleepPendingStopAfterTrack = sleep.pendingStopAfterTrack,
            )
        }
    }
}

data class PluginTrackSnap(
    val id: Long,
    val name: String,
    val artists: String,
    val album: String?,
    val durationMs: Long,
    val coverUrl: String?,
    val sourceId: String? = null,
    val sourceHash: String? = null,
    val albumMid: String? = null,
    val sourceSongId: Long = 0L,
    val artistRefs: List<Map<String, Any?>> = emptyList(),
    val localAudioUri: String? = null,
    val localLyricUri: String? = null,
    val fee: Int = 0,
    val fromCloudDisk: Boolean = false,
) {
    fun toMap(liked: Boolean?): Map<String, Any?> {
        val map = toQueueMap()
        map["liked"] = liked
        return map
    }

    fun toQueueMap(): MutableMap<String, Any?> = linkedMapOf(
        "id" to id,
        "name" to name,
        "artists" to artists,
        "album" to album,
        "durationMs" to durationMs,
        "coverUrl" to coverUrl,
        "sourceId" to sourceId,
        "sourceHash" to sourceHash,
        "albumMid" to albumMid,
        "sourceSongId" to sourceSongId,
        "artistRefs" to artistRefs,
        "localAudioUri" to localAudioUri,
        "localLyricUri" to localLyricUri,
        "fee" to fee,
        "fromCloudDisk" to fromCloudDisk,
    )
}

internal fun TrackRow.toPluginSnap(): PluginTrackSnap = PluginTrackSnap(
    id = id,
    name = name,
    artists = artists,
    album = album,
    durationMs = durationMs.coerceAtLeast(0L),
    coverUrl = coverUrl,
    sourceId = sourceId,
    sourceHash = sourceHash,
    albumMid = albumMid,
    sourceSongId = sourceSongId,
    artistRefs = artistRefs.map { ref ->
        mapOf("id" to ref.id, "name" to ref.name)
    },
    localAudioUri = localAudioUri,
    localLyricUri = localLyricUri,
    fee = fee,
    fromCloudDisk = fromCloudDisk,
)
