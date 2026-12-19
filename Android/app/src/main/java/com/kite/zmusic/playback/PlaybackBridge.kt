package com.kite.zmusic.playback

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.kite.zmusic.data.LyricRepository
import com.kite.zmusic.data.NcmUserClient
import com.kite.zmusic.data.SessionRepository
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.platform.MusicPlatformStore
import com.kite.zmusic.data.platform.OpenMusicCatalog
import com.kite.zmusic.data.platform.QishuiCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Application 级门面：
 * - MediaController 拉起 [PlaybackService]
 * - 进程内 [PlaylistCoordinator] 处理 playQueue 等业务
 * - UI StateFlow：**禁止**用空队列覆盖已有快照（除非明确 clear）
 */
@OptIn(UnstableApi::class)
class PlaybackBridge(
    context: Context,
    private val sessionRepository: SessionRepository,
    userClient: NcmUserClient,
    platformStore: MusicPlatformStore,
    qishui: QishuiCatalog,
    openCatalog: OpenMusicCatalog,
) {
    private val appContext = context.applicationContext
    private val stateStore = PlaybackStateStore(appContext)
    val lyricRepository = LyricRepository(appContext, userClient, platformStore, qishui, openCatalog)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var coordinator: PlaylistCoordinator? = null
    private var onQueueReordered: ((List<TrackRow>) -> Unit)? = null

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var uiCollectJob: Job? = null
    private var spectrumCollectJob: Job? = null
    private var lyricJob: Job? = null

    private val _ui = MutableStateFlow(stateStore.load() ?: PlaybackUiState())
    val ui: StateFlow<PlaybackUiState> = _ui.asStateFlow()

    private val _spectrum = MutableStateFlow(AudioSpectrumBands.ZERO)
    val spectrum: StateFlow<AudioSpectrumBands> = _spectrum.asStateFlow()

    private val _pendingOpenPlayer = MutableStateFlow(false)
    val pendingOpenPlayer: StateFlow<Boolean> = _pendingOpenPlayer.asStateFlow()

    @Volatile
    var onBindSessionPlayer: ((Player) -> Unit)? = null

    @Volatile
    var musicWillPlay: (() -> Unit)? = null

    private val pending = CopyOnWriteArrayList<() -> Unit>()
    private val connecting = AtomicBoolean(false)

    private val sleepTimerCtrl = SleepTimer(
        scope = scope,
        onStopNow = { runOnCoordinator { it.pauseForSleepTimer() } },
        onWaitDeadline = { runOnCoordinator { it.onSleepWaitDeadline() } },
    )
    val sleepTimer: StateFlow<SleepTimerUi> = sleepTimerCtrl.ui

    init {
        // 冷启动：有队列快照时立刻补歌词，不必等点播放才拉起 Service
        ensureLyricsForCurrentTrack()
    }

    /**
     * 冷启动：已授予通知权限且存在队列快照时，拉起 [PlaybackService] 并以暂停态
     * 装入当前曲，使歌曲通知立刻出现（不必先点播放）。
     * 未开通知权限则静默，保持「仅播放时才起服务」的原逻辑。
     */
    fun maybeWarmMediaNotificationOnColdStart() {
        if (!canPostNotifications(appContext)) return
        val snap = when {
            _ui.value.queue.isNotEmpty() -> _ui.value
            else -> stateStore.load()
        } ?: return
        if (snap.queue.isEmpty() || snap.index !in snap.queue.indices) return
        if (_ui.value.queue.isEmpty()) {
            _ui.value = snap.withHydratedPeeks().copy(hasQueue = true)
        }
        ensureLyricsForCurrentTrack()
        runOnCoordinator { it.preparePausedForNotification() }
    }

    fun stateStore(): PlaybackStateStore = stateStore
    fun sessionRepository(): SessionRepository = sessionRepository
    fun lyricRepository(): LyricRepository = lyricRepository

    /** FL Studio 舞台要拆的那条音频地址；播放器还没起来、或不在队列里时为 null。 */
    suspend fun analysisAudioUri(trackId: Long): String? {
        val coord = coordinator
        if (coord == null) {
            Log.w("ZMusicStudio", "analysis uri: coordinator not attached")
            return null
        }
        return coord.audioUriForAnalysis(trackId)
    }

    fun setPlaybackClockLocked(locked: Boolean) {
        runOnCoordinator { it.setPlaybackClockLocked(locked) }
    }

    fun setListenFollowRemoteAdvance(follow: Boolean) {
        runOnCoordinator { it.setListenFollowRemoteAdvance(follow) }
    }

    fun setListenTogetherActive(active: Boolean) {
        runOnCoordinator { it.setListenTogetherActive(active) }
    }

    /** 通知栏点进 App：主壳打开全屏播放器。 */
    fun requestOpenPlayer() {
        _pendingOpenPlayer.value = true
    }

    fun consumeOpenPlayerRequest() {
        _pendingOpenPlayer.value = false
    }

    /** Service onCreate：注册 Coordinator 并刷 pending。 */
    @Synchronized
    fun attachCoordinator(coord: PlaylistCoordinator) {
        coordinator = coord
        coord.onQueueReordered = onQueueReordered
        coord.sleepTimer = sleepTimerCtrl
        if (sleepTimerCtrl.ui.value.pendingStopAfterTrack) {
            coord.pauseForSleepTimer()
        }
        uiCollectJob?.cancel()
        uiCollectJob = scope.launch {
            coord.ui.collectLatest { publishFromCoordinator(it, isExplicitClear = false) }
        }
        spectrumCollectJob?.cancel()
        spectrumCollectJob = scope.launch {
            coord.spectrum.collectLatest { _spectrum.value = it }
        }
        // 若 Coordinator 刚从快照恢复了队列，合并到 UI
        publishFromCoordinator(coord.ui.value, isExplicitClear = false)
        flushPending()
        ensureLyricsForCurrentTrack()
    }

    @Synchronized
    fun detachCoordinator(coord: PlaylistCoordinator) {
        if (coordinator !== coord) return
        uiCollectJob?.cancel()
        uiCollectJob = null
        spectrumCollectJob?.cancel()
        spectrumCollectJob = null
        _spectrum.value = AudioSpectrumBands.ZERO
        coord.sleepTimer = null
        coordinator = null
        // 保留队列快照到 UI（暂停态）；补齐 peek，避免杀进程后仅 hydrate 时无法手势切歌
        val kept = _ui.value.copy(
            isPlaying = false,
            playWhenReady = false,
            buffering = false,
            loadPending = false,
        )
        if (kept.queue.isNotEmpty()) {
            _ui.value = kept.copy(hasQueue = true).let { s ->
                if (s.peekNextTrack == null && s.peekPrevTrack == null) s.withHydratedPeeks() else s
            }
            stateStore.save(_ui.value)
        }
    }

    fun hydrateForUi() {
        if (_ui.value.queue.isEmpty()) {
            stateStore.load()?.let { _ui.value = it.withHydratedPeeks() }
        } else if (_ui.value.peekNextTrack == null && _ui.value.peekPrevTrack == null) {
            // 已有队列但未起 Service：补 peek，否则横屏黑胶无法手势切歌
            _ui.value = _ui.value.withHydratedPeeks()
        }
        ensureLyricsForCurrentTrack()
    }

    /** 服务还没起来时，给队列里的当前曲补歌词。播放器起来之后由它按实际曲目对齐。 */
    private fun ensureLyricsForCurrentTrack() {
        if (coordinator != null) return
        val track = _ui.value.currentTrack ?: return
        val trackId = track.id
        if (_ui.value.lyricTrackId == trackId && _ui.value.lyricLines.isNotEmpty()) return
        lyricRepository.peekPack(trackId)?.takeIf { it.translationResolved }?.let { cached ->
            if (cached.original.isNotEmpty()) {
                _ui.value = _ui.value.withLyricPack(cached, trackId).copy(
                    lyricPositionMs = _ui.value.positionMs,
                )
            }
            return
        }
        if (_ui.value.lyricLines.isNotEmpty() && _ui.value.translatedLyricLines.isNotEmpty()) return
        lyricJob?.cancel()
        lyricJob = scope.launch {
            val cookie = sessionRepository.session.value?.cookie.orEmpty()
            val local = if (
                !track.localLyricUri.isNullOrBlank() || !track.localTransLyricUri.isNullOrBlank()
            ) {
                lyricRepository.loadFromLocalUris(track.localLyricUri, track.localTransLyricUri)
            } else {
                null
            }
            val pack = if (local != null && local.original.isNotEmpty()) {
                lyricRepository.remember(trackId, local)
                local
            } else {
                lyricRepository.loadBestEffort(trackId, cookie, track)
            }
            if (pack.original.isEmpty()) return@launch
            if (coordinator != null) return@launch
            if (_ui.value.currentTrack?.id == trackId) {
                _ui.value = _ui.value.withLyricPack(pack, trackId).copy(
                    lyricPositionMs = _ui.value.positionMs,
                )
            }
        }
    }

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
        musicWillPlay?.invoke()
        runOnCoordinator {
            it.playQueue(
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
    }

    fun startPersonalFm(onStarted: () -> Unit = {}) {
        musicWillPlay?.invoke()
        runOnCoordinator { it.startPersonalFm(onStarted) }
    }

    fun applyPersonalFmMode(choice: com.kite.zmusic.data.PersonalFmModeChoice, onDone: () -> Unit = {}) {
        musicWillPlay?.invoke()
        runOnCoordinator { it.applyPersonalFmMode(choice, onDone) }
    }

    fun startIntelligence(
        songId: Long,
        playlistId: Long,
        startSongId: Long = songId,
        onStarted: () -> Unit = {},
    ) {
        musicWillPlay?.invoke()
        runOnCoordinator {
            it.startIntelligence(songId, playlistId, startSongId, onStarted)
        }
    }

    fun startIntelligenceFromContext(onStarted: () -> Unit = {}) {
        musicWillPlay?.invoke()
        runOnCoordinator { it.startIntelligenceFromContext(onStarted) }
    }

    fun playIndex(index: Int) = runOnCoordinator { it.playIndex(index) }

    /** 调整队列顺序。正在播的曲不重载。 */
    fun moveQueueItem(from: Int, to: Int) = runOnCoordinator { it.moveQueueItem(from, to) }

    fun removeQueueItem(index: Int) = runOnCoordinator { it.removeQueueItem(index) }

    fun insertQueueItem(index: Int, track: com.kite.zmusic.data.TrackRow) =
        runOnCoordinator { it.insertQueueItem(index, track) }

    /** 一起听房间曲谱落到本机。不重载正在播的那首。 */
    fun replaceQueueOrder(tracks: List<TrackRow>) = runOnCoordinator { it.replaceQueueOrder(tracks) }

    fun setQueueReorderListener(listener: ((List<TrackRow>) -> Unit)?) {
        onQueueReordered = listener
        coordinator?.onQueueReordered = listener
    }

    /** 插到当前曲后面并立刻播放；无队列时单曲起播。 */
    fun playInsertAfterCurrent(track: TrackRow) {
        musicWillPlay?.invoke()
        runOnCoordinator { it.playInsertAfterCurrent(track) }
    }

    /** 排到当前曲后面，不打断正在播的歌。没有队列时才起播。 */
    fun enqueuePlayNext(track: TrackRow, onResult: (PlayNextResult) -> Unit = {}) {
        if (track.id <= 0L) {
            onResult(PlayNextResult.Unavailable)
            return
        }
        runOnCoordinator { coord ->
            val result = coord.enqueuePlayNext(track)
            if (result == PlayNextResult.Started) musicWillPlay?.invoke()
            onResult(result)
        }
    }

    fun playListenTrack(track: TrackRow, positionMs: Long, playWhenReady: Boolean) {
        musicWillPlay?.invoke()
        runOnCoordinator { it.playListenTrack(track, positionMs, playWhenReady) }
    }

    /** 歌单缓存补全后同步扩展当前播放队列（同源 playlistId）。 */
    fun expandQueueFromSourcePlaylist(playlistId: Long, tracks: List<TrackRow>) {
        if (_ui.value.intelligenceActive || _ui.value.sceneActive) return
        runOnCoordinator { it.expandQueueFromSourcePlaylist(playlistId, tracks) }
        // Service 未起时：仅改 Bridge 快照，保证曲谱列表先变完整
        val ui = _ui.value
        if (coordinator == null &&
            ui.hasQueue &&
            !ui.intelligenceActive &&
            !ui.sceneActive &&
            ui.sourcePlaylistId == playlistId &&
            tracks.size > ui.queue.size
        ) {
            val currentId = ui.currentTrack?.id
            val newIndex = when {
                currentId != null -> {
                    val i = tracks.indexOfFirst { it.id == currentId }
                    if (i >= 0) i else ui.index.coerceIn(0, tracks.lastIndex)
                }
                else -> ui.index.coerceIn(0, tracks.lastIndex)
            }
            _ui.value = ui.copy(queue = tracks, index = newIndex).withHydratedPeeks()
            stateStore.save(_ui.value)
        }
    }

    fun clearQueue() {
        sleepTimerCtrl.cancel()
        stateStore.clear()
        coordinator?.clearQueue()
        publishFromCoordinator(
            PlaybackUiState(playbackMode = _ui.value.playbackMode, hasQueue = false),
            isExplicitClear = true,
        )
    }

    /** 服务还没起来时用界面上的快照。已在主线程且播放器在，就读真实进度。 */
    fun captureSnapshot(): PlaybackUiState {
        val coord = coordinator
        return if (coord != null && Looper.myLooper() == Looper.getMainLooper()) {
            coord.exportSnapshot()
        } else {
            _ui.value
        }
    }

    /** 先把界面换成目标队列，再让播放器从上次的位置接上。空队列就是清空。 */
    fun adoptSnapshot(state: PlaybackUiState) {
        if (state.queue.isEmpty() || state.index !in state.queue.indices) {
            clearQueue()
            return
        }
        val parked = state.copy(
            isPlaying = false,
            buffering = false,
            hasQueue = true,
            loadPending = coordinator != null,
            error = null,
        ).withHydratedPeeks()
        _ui.value = parked
        stateStore.save(parked)
        if (state.playWhenReady) musicWillPlay?.invoke()
        runOnCoordinator { it.adoptSnapshot(state) }
    }

    fun togglePlayPause() = runOnCoordinator { it.togglePlayPause() }

    fun setPlayWhenReady(play: Boolean) = runOnCoordinator { it.setPlayWhenReady(play) }

    fun ensureService() = ensureController()

    fun pauseForForeignPlayback() {
        ensureController()
        runOnCoordinator { it.yieldToForeignPlayback(true) }
    }

    fun resumeFromForeignPlayback() {
        runOnCoordinator { it.yieldToForeignPlayback(false) }
    }

    fun bindSessionPlayer(player: Player) {
        val bind: () -> Unit = {
            onBindSessionPlayer?.invoke(player)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) bind() else mainHandler.post(bind)
        if (onBindSessionPlayer == null) {
            pending.add {
                onBindSessionPlayer?.invoke(player)
            }
            ensureController()
        }
    }

    fun restoreMusicSessionPlayer() {
        val bind: () -> Unit = {
            coordinator?.player?.let { onBindSessionPlayer?.invoke(it) }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) bind() else mainHandler.post(bind)
    }

    @Volatile private var reportedVolume = 1f
    @Volatile private var reportedRate = 1f
    private val pluginMeters = MutableStateFlow(0)
    val pluginMeterTicks: StateFlow<Int> = pluginMeters.asStateFlow()

    fun seekTo(ms: Long) = runOnCoordinator { it.seekTo(ms) }

    fun setUserVolume(level: Float) {
        val v = level.coerceIn(0f, 1f)
        reportedVolume = v
        pluginMeters.value = pluginMeters.value + 1
        runOnCoordinator { it.setUserVolume(v) }
    }

    fun userVolume(): Float = reportedVolume

    fun setPluginPlaybackRate(rate: Float) {
        val v = rate.coerceIn(0.1f, 3f)
        reportedRate = v
        pluginMeters.value = pluginMeters.value + 1
        runOnCoordinator { it.setPluginPlaybackRate(v) }
    }

    fun pluginPlaybackRate(): Float = reportedRate

    fun skipNext() = runOnCoordinator { it.skipNext() }

    fun skipPrevious() = runOnCoordinator { it.skipPrevious() }

    fun cyclePlaybackMode() = runOnCoordinator { it.cyclePlaybackMode() }

    fun setPlaybackMode(mode: PlaybackMode): Boolean {
        if (_ui.value.radioActive && mode == PlaybackMode.SHUFFLE) {
            return false
        }
        runOnCoordinator { it.setPlaybackMode(mode) }
        return true
    }

    /** 竖屏评论打开时挂起曲末自动切歌；关闭后若已曲末则进下一首。 */
    fun setHoldAutoAdvance(hold: Boolean) = runOnCoordinator { it.setHoldAutoAdvance(hold) }

    fun duckMusicVolume(level: Float?) = runOnCoordinator { it.duckMusicVolume(level) }

    fun startSleepTimer(minutes: Int, waitForTrackEnd: Boolean) {
        sleepTimerCtrl.start(minutes, waitForTrackEnd)
        ensureController()
    }

    fun cancelSleepTimer() {
        sleepTimerCtrl.cancel()
        runOnCoordinator { it.restoreRepeatAfterSleepCancel() }
    }

    fun setSleepTimerWaitForTrackEnd(wait: Boolean) = sleepTimerCtrl.setWaitForTrackEnd(wait)

    fun stopForLogout() {
        sleepTimerCtrl.cancel()
        musicWillPlay?.invoke()
        stateStore.clear()
        val c = coordinator
        if (c != null) {
            c.clearQueue()
        }
        publishFromCoordinator(PlaybackUiState(), isExplicitClear = true)
        releaseController()
    }

    /**
     * @param isExplicitClear 用户清空 / 登出时允许发布空队列
     */
    private fun publishFromCoordinator(incoming: PlaybackUiState, isExplicitClear: Boolean) {
        if (!isExplicitClear &&
            incoming.queue.isEmpty() &&
            _ui.value.queue.isNotEmpty()
        ) {
            // 忽略 Coordinator 空初始态，防止冲掉迷你条
            return
        }
        // Coordinator 快照不含歌词时，保留 Bridge 已加载的同曲歌词
        val sameTrack = !isExplicitClear &&
            incoming.currentTrack?.id != null &&
            incoming.currentTrack?.id == _ui.value.currentTrack?.id
        // 播放器已经标明歌词属于哪一首时，空词是「上一首清掉了、这一首还在加载」，不要把旧词填回去。
        val merged = if (sameTrack && incoming.lyricTrackId <= 0L) {
            incoming.copy(
                lyricLines = incoming.lyricLines.ifEmpty { _ui.value.lyricLines },
                translatedLyricLines = incoming.translatedLyricLines.ifEmpty {
                    _ui.value.translatedLyricLines
                },
                wordLyricLines = incoming.wordLyricLines.ifEmpty { _ui.value.wordLyricLines },
                translatedWordLyricLines = incoming.translatedWordLyricLines.ifEmpty {
                    _ui.value.translatedWordLyricLines
                },
                lyricTrackId = if (_ui.value.lyricLines.isNotEmpty()) {
                    _ui.value.lyricTrackId
                } else {
                    incoming.lyricTrackId
                },
                lyricPositionMs = if (incoming.lyricLines.isEmpty()) {
                    _ui.value.lyricPositionMs
                } else {
                    incoming.lyricPositionMs
                },
            )
        } else {
            incoming
        }
        _ui.value = merged
        if (merged.queue.isNotEmpty()) {
            stateStore.save(merged)
            val pack = merged.currentTrack?.id?.let { lyricRepository.peekPack(it) }
            if (merged.lyricLines.isEmpty() || pack?.translationResolved != true) {
                ensureLyricsForCurrentTrack()
            }
        } else if (isExplicitClear) {
            stateStore.clear()
        }
    }

    private fun runOnCoordinator(block: (PlaylistCoordinator) -> Unit) {
        val c = coordinator
        if (c != null) {
            // 已在主线程则同步执行：手势切歌先换盘再 post 会导致长按选歌仍读到旧 index
            if (Looper.myLooper() == Looper.getMainLooper()) {
                block(c)
            } else {
                mainHandler.post { block(c) }
            }
        } else {
            pending.add { coordinator?.let(block) }
            ensureController()
        }
    }

    /** 通过 MediaController 连接以启动 MediaSessionService。 */
    private fun ensureController() {
        if (coordinator != null) {
            flushPending()
            return
        }
        if (!connecting.compareAndSet(false, true) && controllerFuture != null) return

        val token = SessionToken(
            appContext,
            ComponentName(appContext, PlaybackService::class.java),
        )
        val future = MediaController.Builder(appContext, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val controller = future.get()
                    mediaController = controller
                    // 监听仅作保活；业务状态以 Coordinator→Bridge 为准
                    controller.addListener(object : Player.Listener {})
                } catch (e: Exception) {
                    Log.e(TAG, "MediaController connect failed", e)
                    controllerFuture = null
                } finally {
                    connecting.set(false)
                    // Service onCreate 应已 attach；再刷一次 pending
                    mainHandler.post { flushPending() }
                }
            },
            MoreExecutors.directExecutor(),
        )
    }

    private fun flushPending() {
        if (coordinator == null) return
        val copy = ArrayList(pending)
        pending.clear()
        copy.forEach { action ->
            mainHandler.post { action() }
        }
    }

    private fun releaseController() {
        mediaController?.release()
        mediaController = null
        controllerFuture?.cancel(true)
        controllerFuture = null
        connecting.set(false)
    }

    fun shutdown() {
        sleepTimerCtrl.cancel()
        releaseController()
        scope.cancel()
    }

    companion object {
        private const val TAG = "PlaybackBridge"

        /** 系统通知总开关 +（API 33+）POST_NOTIFICATIONS。 */
        fun canPostNotifications(context: Context): Boolean {
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            if (Build.VERSION.SDK_INT >= 33) {
                return ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            }
            return true
        }
    }
}
