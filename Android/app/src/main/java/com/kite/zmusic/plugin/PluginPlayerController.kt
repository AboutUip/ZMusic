package com.kite.zmusic.plugin

/**
 * 播放控制。实现必须切到主线程再碰 [com.kite.zmusic.playback.PlaybackBridge]。
 */
interface PluginPlayerController {
    fun play(): Boolean
    fun pause(): Boolean
    fun next(): Boolean
    fun prev(): Boolean
    fun seek(ms: Long): Boolean
    fun setLiked(liked: Boolean): Boolean
    fun setVolume(level: Float): Boolean
    fun volume(): Float
    fun setPlaybackRate(rate: Float): Boolean
    fun playbackRate(): Float
    fun mode(): String
    fun setMode(name: String): Boolean
    fun cycleMode(): Boolean
    fun playAt(index: Int): Boolean
    fun clearQueue(): Boolean
    fun removeQueueAt(index: Int): Boolean
    fun moveQueue(from: Int, to: Int): Boolean
    fun insertQueueNext(track: com.kite.zmusic.data.TrackRow): Boolean
    fun openPlayer(): Boolean
    fun sleep(): Map<String, Any?>
    fun sleepStart(minutes: Int, waitForTrackEnd: Boolean): Boolean
    fun sleepCancel(): Boolean
    fun lyric(): Map<String, Any?>
    fun lyricLine(): Map<String, Any?>?
    fun setQuality(level: String): Boolean
    fun replaceQueue(tracks: List<com.kite.zmusic.data.TrackRow>): Boolean
    fun playTracks(tracks: List<com.kite.zmusic.data.TrackRow>, index: Int): Boolean
    fun startIntelligence(songId: Long, playlistId: Long): Boolean
    fun setFmMode(mode: String, submode: String?): Boolean
    fun selectSmartOutput(): Boolean
    fun selectOutput(id: Int): Boolean
    fun logout(): Boolean
    fun toggleLyricOverlay(): Boolean
    fun unlockLyricOverlay(): Boolean
    fun download(track: com.kite.zmusic.data.TrackRow, level: String?): Boolean
    fun saveToCloud(track: com.kite.zmusic.data.TrackRow): Boolean
    fun share(track: com.kite.zmusic.data.TrackRow, target: String): Boolean
    fun listenInvite(): Boolean
    fun listenSend(text: String): Boolean
    fun listenLeave(): Boolean
    fun recognize(kind: String): Boolean

    companion object {
        val Noop: PluginPlayerController = object : PluginPlayerController {
            override fun play(): Boolean = false
            override fun pause(): Boolean = false
            override fun next(): Boolean = false
            override fun prev(): Boolean = false
            override fun seek(ms: Long): Boolean = false
            override fun setLiked(liked: Boolean): Boolean = false
            override fun setVolume(level: Float): Boolean = false
            override fun volume(): Float = 1f
            override fun setPlaybackRate(rate: Float): Boolean = false
            override fun playbackRate(): Float = 1f
            override fun mode(): String = "order"
            override fun setMode(name: String): Boolean = false
            override fun cycleMode(): Boolean = false
            override fun playAt(index: Int): Boolean = false
            override fun clearQueue(): Boolean = false
            override fun removeQueueAt(index: Int): Boolean = false
            override fun moveQueue(from: Int, to: Int): Boolean = false
            override fun insertQueueNext(track: com.kite.zmusic.data.TrackRow): Boolean = false
            override fun openPlayer(): Boolean = false
            override fun sleep(): Map<String, Any?> = mapOf(
                "active" to false,
                "remainingMs" to 0,
                "waitForTrackEnd" to false,
                "pendingStopAfterTrack" to false,
            )
            override fun sleepStart(minutes: Int, waitForTrackEnd: Boolean): Boolean = false
            override fun sleepCancel(): Boolean = false
            override fun lyric(): Map<String, Any?> = mapOf(
                "index" to -1,
                "text" to null,
                "translation" to null,
                "truncated" to false,
                "lines" to emptyList<Any>(),
                "translations" to emptyList<Any>(),
            )
            override fun lyricLine(): Map<String, Any?>? = null
            override fun setQuality(level: String): Boolean = false
            override fun replaceQueue(tracks: List<com.kite.zmusic.data.TrackRow>): Boolean = false
            override fun playTracks(tracks: List<com.kite.zmusic.data.TrackRow>, index: Int): Boolean = false
            override fun startIntelligence(songId: Long, playlistId: Long): Boolean = false
            override fun setFmMode(mode: String, submode: String?): Boolean = false
            override fun selectSmartOutput(): Boolean = false
            override fun selectOutput(id: Int): Boolean = false
            override fun logout(): Boolean = false
            override fun toggleLyricOverlay(): Boolean = false
            override fun unlockLyricOverlay(): Boolean = false
            override fun download(track: com.kite.zmusic.data.TrackRow, level: String?): Boolean = false
            override fun saveToCloud(track: com.kite.zmusic.data.TrackRow): Boolean = false
            override fun share(track: com.kite.zmusic.data.TrackRow, target: String): Boolean = false
            override fun listenInvite(): Boolean = false
            override fun listenSend(text: String): Boolean = false
            override fun listenLeave(): Boolean = false
            override fun recognize(kind: String): Boolean = false
        }
    }
}
