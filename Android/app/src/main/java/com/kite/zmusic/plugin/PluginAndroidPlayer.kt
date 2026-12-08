package com.kite.zmusic.plugin

import android.os.Handler
import com.kite.zmusic.data.AudioQuality
import com.kite.zmusic.data.AudioQualityStore
import com.kite.zmusic.data.LikedPlaylistRepository
import com.kite.zmusic.data.LyricOverlayStore
import com.kite.zmusic.data.PersonalFmModeChoice
import com.kite.zmusic.data.SessionRepository
import com.kite.zmusic.playback.AudioOutputController
import com.kite.zmusic.playback.PlaybackBridge
import com.kite.zmusic.playback.SleepTimer

/**
 * 主线程转发播放控制；喜欢先改本地再后台确认，失败重试后回滚。
 * 不在插件线程等待主线程，避免 `delay` 之外再卡住 JS。
 */
internal class PluginHostActions(
    val logout: () -> Unit = {},
    val download: (com.kite.zmusic.data.TrackRow, String?) -> Unit = { _, _ -> },
    val saveToCloud: (com.kite.zmusic.data.TrackRow) -> Unit = {},
    val share: (com.kite.zmusic.data.TrackRow, String) -> Boolean = { _, _ -> false },
    val listenInvite: () -> Unit = {},
    val listenSend: (String) -> Unit = {},
    val listenLeave: () -> Unit = {},
    val recognize: (String) -> Unit = {},
)

internal class PluginAndroidPlayer(
    private val mainHandler: Handler,
    private val playback: PlaybackBridge,
    private val likedRepo: LikedPlaylistRepository,
    private val session: SessionRepository,
    private val audioQuality: AudioQualityStore,
    private val lyricOverlay: LyricOverlayStore,
    private val audioOutput: AudioOutputController,
    private val actions: PluginHostActions = PluginHostActions(),
) : PluginPlayerController {
    override fun play(): Boolean {
        val ui = playback.ui.value
        if (!ui.hasQueue || ui.index < 0) return false
        mainHandler.post {
            playback.ensureService()
            if (!playback.ui.value.playWhenReady) playback.togglePlayPause()
        }
        return true
    }

    override fun pause(): Boolean {
        if (!playback.ui.value.hasQueue) return false
        mainHandler.post {
            if (playback.ui.value.playWhenReady) playback.togglePlayPause()
        }
        return true
    }

    override fun next(): Boolean {
        if (!playback.ui.value.hasQueue) return false
        mainHandler.post { playback.skipNext() }
        return true
    }

    override fun prev(): Boolean {
        if (!playback.ui.value.hasQueue) return false
        mainHandler.post { playback.skipPrevious() }
        return true
    }

    override fun seek(ms: Long): Boolean {
        if (!playback.ui.value.hasQueue) return false
        mainHandler.post { playback.seekTo(ms.coerceAtLeast(0L)) }
        return true
    }

    override fun setVolume(level: Float): Boolean {
        playback.setUserVolume(level)
        return true
    }

    override fun volume(): Float = playback.userVolume()

    override fun setPlaybackRate(rate: Float): Boolean {
        playback.setPluginPlaybackRate(rate)
        return true
    }

    override fun playbackRate(): Float = playback.pluginPlaybackRate()

    override fun mode(): String = playback.ui.value.playbackMode.pluginName()

    override fun setMode(name: String): Boolean {
        val mode = playbackModeFromPlugin(name) ?: return false
        return playback.setPlaybackMode(mode)
    }

    override fun cycleMode(): Boolean {
        mainHandler.post { playback.cyclePlaybackMode() }
        return true
    }

    override fun playAt(index: Int): Boolean {
        val ui = playback.ui.value
        if (!ui.hasQueue || index !in ui.queue.indices) return false
        mainHandler.post { playback.playIndex(index) }
        return true
    }

    override fun clearQueue(): Boolean {
        mainHandler.post { playback.clearQueue() }
        return true
    }

    override fun removeQueueAt(index: Int): Boolean {
        val ui = playback.ui.value
        if (index !in ui.queue.indices) return false
        mainHandler.post { playback.removeQueueItem(index) }
        return true
    }

    override fun moveQueue(from: Int, to: Int): Boolean {
        val ui = playback.ui.value
        if (from !in ui.queue.indices || to !in ui.queue.indices) return false
        mainHandler.post { playback.moveQueueItem(from, to) }
        return true
    }

    override fun insertQueueNext(track: com.kite.zmusic.data.TrackRow): Boolean {
        val ui = playback.ui.value
        val at = if (ui.index >= 0) ui.index + 1 else ui.queue.size
        mainHandler.post { playback.insertQueueItem(at, track) }
        return true
    }

    override fun openPlayer(): Boolean {
        mainHandler.post { playback.requestOpenPlayer() }
        return true
    }

    override fun sleep(): Map<String, Any?> {
        val ui = playback.sleepTimer.value
        return mapOf(
            "active" to ui.active,
            "remainingMs" to ui.remainingMs.coerceAtLeast(0L),
            "waitForTrackEnd" to ui.waitForTrackEnd,
            "pendingStopAfterTrack" to ui.pendingStopAfterTrack,
        )
    }

    override fun sleepStart(minutes: Int, waitForTrackEnd: Boolean): Boolean {
        if (minutes !in SleepTimer.MIN_MINUTES..SleepTimer.MAX_MINUTES) return false
        mainHandler.post { playback.startSleepTimer(minutes, waitForTrackEnd) }
        return true
    }

    override fun sleepCancel(): Boolean {
        mainHandler.post { playback.cancelSleepTimer() }
        return true
    }

    override fun lyric(): Map<String, Any?> {
        val ui = playback.ui.value
        return PluginLyricMaps.pack(
            original = ui.lyricLines,
            translated = ui.translatedLyricLines,
            positionMs = ui.lyricClockMs(),
        )
    }

    override fun lyricLine(): Map<String, Any?>? {
        val ui = playback.ui.value
        return PluginLyricMaps.current(
            original = ui.lyricLines,
            translated = ui.translatedLyricLines,
            positionMs = ui.lyricClockMs(),
        )
    }

    override fun setLiked(liked: Boolean): Boolean {
        val sess = session.session.value ?: return false
        if (sess.isGuest) return false
        val cookie = sess.cookie
        if (cookie.isBlank()) return false
        val track = playback.ui.value.currentTrack ?: return false
        likedRepo.applyLocalLike(track, liked = liked)
        likedRepo.submitLike(track, liked, cookie)
        return true
    }

    override fun setQuality(level: String): Boolean {
        val quality = AudioQuality.entries.firstOrNull {
            it.level.equals(level.trim(), ignoreCase = true)
        } ?: return false
        audioQuality.set(quality)
        return true
    }

    override fun replaceQueue(tracks: List<com.kite.zmusic.data.TrackRow>): Boolean {
        if (tracks.isEmpty()) return false
        mainHandler.post { playback.replaceQueueOrder(tracks) }
        return true
    }

    override fun playTracks(tracks: List<com.kite.zmusic.data.TrackRow>, index: Int): Boolean {
        if (tracks.isEmpty() || index !in tracks.indices) return false
        mainHandler.post { playback.playQueue(tracks, index) }
        return true
    }

    override fun startIntelligence(songId: Long, playlistId: Long): Boolean {
        if (songId <= 0L) return false
        mainHandler.post { playback.startIntelligence(songId, playlistId) }
        return true
    }

    override fun setFmMode(mode: String, submode: String?): Boolean {
        val name = mode.trim()
        if (name.isEmpty()) return false
        val choice = PersonalFmModeChoice(name, submode?.trim()?.takeIf { it.isNotEmpty() })
        mainHandler.post { playback.applyPersonalFmMode(choice) }
        return true
    }

    override fun selectSmartOutput(): Boolean {
        mainHandler.post { audioOutput.selectSmart() }
        return true
    }

    override fun selectOutput(id: Int): Boolean {
        val device = audioOutput.state.value.devices.firstOrNull { it.id == id } ?: return false
        mainHandler.post { audioOutput.selectDevice(device) }
        return true
    }

    override fun logout(): Boolean {
        mainHandler.post { actions.logout() }
        return true
    }

    override fun toggleLyricOverlay(): Boolean {
        val next = !lyricOverlay.current().enabled
        lyricOverlay.setEnabled(next)
        return true
    }

    override fun unlockLyricOverlay(): Boolean {
        lyricOverlay.setLocked(false)
        return true
    }

    override fun download(track: com.kite.zmusic.data.TrackRow, level: String?): Boolean {
        mainHandler.post { actions.download(track, level) }
        return true
    }

    override fun saveToCloud(track: com.kite.zmusic.data.TrackRow): Boolean {
        if (track.id <= 0L) return false
        mainHandler.post { actions.saveToCloud(track) }
        return true
    }

    override fun share(track: com.kite.zmusic.data.TrackRow, target: String): Boolean =
        actions.share(track, target)

    override fun listenInvite(): Boolean {
        mainHandler.post { actions.listenInvite() }
        return true
    }

    override fun listenSend(text: String): Boolean {
        val body = text.trim()
        if (body.isEmpty()) return false
        mainHandler.post { actions.listenSend(body) }
        return true
    }

    override fun listenLeave(): Boolean {
        mainHandler.post { actions.listenLeave() }
        return true
    }

    override fun recognize(kind: String): Boolean {
        if (kind != "hum" && kind != "listen" && kind != "stop") return false
        mainHandler.post { actions.recognize(kind) }
        return true
    }
}
