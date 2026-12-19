package com.kite.zmusic.playback

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kite.zmusic.data.TrackRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class PlaybackViewModelFactory(
    private val bridge: PlaybackBridge,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(PlaybackViewModel::class.java)) {
            return PlaybackViewModel(bridge) as T
        }
        error("Unknown ViewModel class")
    }
}

/** UI 薄封装：状态与命令经 [PlaybackBridge] 到达 Service 内 Coordinator。 */
class PlaybackViewModel(
    private val bridge: PlaybackBridge,
) : ViewModel() {

    val ui: StateFlow<PlaybackUiState> = bridge.ui
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = bridge.ui.value,
        )

    val spectrum: StateFlow<AudioSpectrumBands> = bridge.spectrum
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AudioSpectrumBands.ZERO,
        )

    val pendingOpenPlayer: StateFlow<Boolean> = bridge.pendingOpenPlayer

    fun consumeOpenPlayerRequest() = bridge.consumeOpenPlayerRequest()

    fun playQueue(
        tracks: List<TrackRow>,
        startIndex: Int,
        sourcePlaylistId: Long? = null,
        sourcePlaylistTitle: String? = null,
        fmSession: Boolean = false,
        intelligenceSession: Boolean = false,
        sceneSession: Boolean = false,
        sceneId: String? = null,
    ) {
        bridge.playQueue(
            tracks,
            startIndex,
            sourcePlaylistId,
            sourcePlaylistTitle,
            fmSession,
            intelligenceSession,
            sceneSession,
            sceneId,
        )
    }

    fun startPersonalFm(onStarted: () -> Unit = {}) = bridge.startPersonalFm(onStarted)

    fun applyPersonalFmMode(
        choice: com.kite.zmusic.data.PersonalFmModeChoice,
        onDone: () -> Unit = {},
    ) = bridge.applyPersonalFmMode(choice, onDone)

    fun startIntelligence(
        songId: Long,
        playlistId: Long,
        startSongId: Long = songId,
        onStarted: () -> Unit = {},
    ) = bridge.startIntelligence(songId, playlistId, startSongId, onStarted)

    fun startIntelligenceFromContext(onStarted: () -> Unit = {}) =
        bridge.startIntelligenceFromContext(onStarted)

    fun playIndex(index: Int) = bridge.playIndex(index)

    fun moveQueueItem(from: Int, to: Int) = bridge.moveQueueItem(from, to)

    fun playInsertAfterCurrent(track: TrackRow) = bridge.playInsertAfterCurrent(track)

    fun clearQueue() = bridge.clearQueue()

    fun togglePlayPause() = bridge.togglePlayPause()

    fun seekTo(ms: Long) = bridge.seekTo(ms)

    fun skipNext() = bridge.skipNext()

    fun skipPrevious() = bridge.skipPrevious()

    fun cyclePlaybackMode() = bridge.cyclePlaybackMode()

    fun setPlaybackMode(mode: PlaybackMode): Boolean = bridge.setPlaybackMode(mode)

    fun setHoldAutoAdvance(hold: Boolean) = bridge.setHoldAutoAdvance(hold)
}
