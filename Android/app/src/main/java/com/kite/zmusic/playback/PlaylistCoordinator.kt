package com.kite.zmusic.playback

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.kite.zmusic.R
import com.kite.zmusic.data.AudioQuality
import com.kite.zmusic.data.AudioQualityStore
import com.kite.zmusic.data.TunePrefsStore
import com.kite.zmusic.data.DownloadAccelHit
import com.kite.zmusic.data.DownloadAccelIndex
import com.kite.zmusic.data.DownloadAccelStore
import com.kite.zmusic.data.RealtimeCacheController
import com.kite.zmusic.data.RealtimeCacheMode
import com.kite.zmusic.data.RealtimeCacheStore
import com.kite.zmusic.data.PersistentPlaybackStore
import com.kite.zmusic.data.PrivacyStore
import com.kite.zmusic.data.LikedPlaylistRepository
import com.kite.zmusic.data.LyricPack
import com.kite.zmusic.data.LyricRepository
import com.kite.zmusic.data.NcmHomeParse
import com.kite.zmusic.data.NcmListenReporter
import com.kite.zmusic.listen.listenCloudSwitchRejected
import com.kite.zmusic.listen.listenReportedPositionMs
import com.kite.zmusic.listen.listenSharedTrackIndex
import com.kite.zmusic.listen.mergeSharedListenQueue
import com.kite.zmusic.data.NcmUserClient
import com.kite.zmusic.data.platform.MusicPlatform
import com.kite.zmusic.data.platform.MusicPlatformStore
import com.kite.zmusic.data.platform.CustomPlaySourceClient
import com.kite.zmusic.data.platform.QishuiCatalog
import com.kite.zmusic.data.PersonalFmModeChoice
import com.kite.zmusic.data.PersonalFmModeStore
import com.kite.zmusic.data.PlayUrlResolver
import com.kite.zmusic.data.NcmPlaybackParse
import com.kite.zmusic.data.SessionRepository
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.isNetworkOnline
import com.kite.zmusic.ui.common.UrlImageCache
import com.kite.zmusic.ui.notice.showIslandNotice
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random
import com.kite.zmusic.i18n.I18n
import com.kite.zmusic.i18n.t

/**
 * Service 内播放协调：队列、NCM URL 按需解析、歌词、模式。
 * 不负责通知 / FGS（由 MediaSessionService 独占）。
 *
 * 本阶段保持单类：起播语义（空队列发布、URL 解析、FM 续播）没有单元测试护栏，
 * 不要按“文件太大”再拆实现。边界：
 * - 对外：`playQueue` / `playInsertAfterCurrent` / `playIndex` / skip / mode / FM
 * - 对内：按需 `PlayUrlResolver`、短 TTL 预取、歌词加载
 * - 不：Compose、repository 组装（由 Application / Service 注入）
 */
@UnstableApi
class PlaylistCoordinator(
    private val context: Context,
    private val sessionRepository: SessionRepository,
    private val stateStore: PlaybackStateStore,
    private val lyricRepository: LyricRepository,
    private val likedPlaylistRepository: LikedPlaylistRepository,
    private val audioQualityStore: AudioQualityStore,
    private val tunePrefsStore: TunePrefsStore,
    private val downloadAccelStore: DownloadAccelStore,
    private val downloadAccelIndex: DownloadAccelIndex,
    private val realtimeCacheStore: RealtimeCacheStore,
    private val realtimeCache: RealtimeCacheController,
    private val persistentPlaybackStore: PersistentPlaybackStore,
    private val privacyStore: PrivacyStore,
    private val userClient: NcmUserClient,
    private val platformStore: MusicPlatformStore,
    private val qishui: QishuiCatalog,
    private val customPlaySource: CustomPlaySourceClient,
    private val audioOutputController: AudioOutputController,
    private val fmModeStore: PersonalFmModeStore,
    private val onTrackCommitted: (TrackRow) -> Unit = {},
    private val onClearAndStopService: (() -> Unit)? = null,
    private val isPodcastTrack: (Long) -> Boolean = { false },
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e ->
            Log.w(TAG, "uncaught", e)
        },
    )

    private val listenReporter = NcmListenReporter(
        userClient = userClient,
        sessionRepository = sessionRepository,
        scope = scope,
    )

    private val _spectrum = MutableStateFlow(AudioSpectrumBands.ZERO)
    val spectrum: StateFlow<AudioSpectrumBands> = _spectrum.asStateFlow()

    private var lastSpectrumPublishMs = 0L
    private val tuneProcessor = TuneAudioProcessor()

    private val spectrumProcessor = SpectrumTapAudioProcessor { bands ->
        // 音频 hop ~6ms；UI 只需约一帧一次。量化后相等则跳过，避免掀整棵 Compose 树。
        // Folia 的推送更稀，峰值要在丢掉这次发布之前记下。
        FoliaSpectrumHold.note(bands)
        val now = android.os.SystemClock.elapsedRealtime()
        val quantized = bands.quantized()
        if (quantized == _spectrum.value) return@SpectrumTapAudioProcessor
        if (now - lastSpectrumPublishMs < 16L && quantized != AudioSpectrumBands.ZERO) {
            return@SpectrumTapAudioProcessor
        }
        lastSpectrumPublishMs = now
        _spectrum.value = quantized
    }

    private val renderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioOutputPlaybackParams: Boolean,
        ): AudioSink {
            return DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(true)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                    .setAudioProcessors(arrayOf(tuneProcessor, spectrumProcessor))
                .build()
        }
    }.apply {
        setEnableDecoderFallback(true)
        setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
    }

    private val musicAudioAttrs = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    private val exoPlayer: ExoPlayer = ExoPlayer.Builder(context, renderersFactory).build().apply {
        setAudioAttributes(musicAudioAttrs, true)
        setWakeMode(C.WAKE_MODE_NETWORK)
        pauseAtEndOfMediaItems = false
    }

    val player: Player = QueueAwarePlayer(exoPlayer)

    private val persistentFocus = PersistentPlaybackFocus(
        context = context,
        store = persistentPlaybackStore,
        scope = scope,
        player = exoPlayer,
        musicAudioAttrs = musicAudioAttrs,
    )

    private val _ui = MutableStateFlow(PlaybackUiState())
    val ui: StateFlow<PlaybackUiState> = _ui.asStateFlow()

    private var playbackMode: PlaybackMode = PlaybackMode.ORDER
    private var fmActive: Boolean = false
    private var intelligenceActive: Boolean = false
    private var sceneActive: Boolean = false
    private var sceneId: String? = null
    private var fmHydrateJob: Job? = null
    private var pendingFmAdvance: Boolean = false
    private var fmKickExtra: Boolean = false
    private val radioActive: Boolean get() = fmActive || intelligenceActive || sceneActive

    private var loadJob: Job? = null
    private var lyricJob: Job? = null
    private var lyricLoadFor = 0L
    private var prefetchJob: Job? = null
    private var tickerJob: Job? = null
    private var noticeJob: Job? = null
    private var errorRetryJob: Job? = null
    @Volatile
    private var playbackClockLocked: Boolean = false
    /** 非空时播放速度用这个值，调音面板的速度让开。 */
    private var pluginPlaybackRate: Float? = null
    /** 一起听客人：曲末不要本机自动切歌，等远端 track 时钟。 */
    @Volatile
    private var listenFollowRemoteAdvance: Boolean = false
    private var listenTogetherActive: Boolean = false
    /** 本次装载是否开播；失败重试 / 跳过不可播时沿用，避免冷启动预热被打成自动播放。 */
    private var loadPlayWhenReady = false

    /**
     * 音源短缓存：当前曲 + 邻曲常驻；切走后仍可作为「上一首」命中（不 remove-on-play）。
     * 仅保留 keep 集合，过期与超限一并淘汰。
     */
    private val urlCache = mutableMapOf<Long, CachedUrl>()
    /** 预检失败 / 播放失败：短时拉黑，切歌直接跳过 */
    private val unplayableUntil = mutableMapOf<Long, Long>()
    private var retryCount = 0
    private var retryIndex = -1
    /** 随机模式预选下一首，保证预览封面与真实切歌一致 */
    private var preparedShuffleNext: Int? = null
    /** 播客下一期已经挂进播放器、正在缓冲的曲目 id。0 表示没有。 */
    private var preloadedPodcastNextId: Long = 0L
    /** 随机模式真实播放历史（队列下标），用于上一首回退 */
    private val shuffleHistory = ArrayDeque<Int>()
    /**
     * UI（如竖屏评论）打开时挂起曲末自动切歌：先停在曲末，关闭后再进下一首。
     */
    private var holdAutoAdvance = false
    private var pendingAdvanceAfterHold = false
    /** 定时停止与 STATE_ENDED 竞态：已暂停则勿再自动切歌。 */
    private var suppressAutoAdvanceOnce = false

    /** 由 [PlaybackBridge] 在 attach 时注入；倒计时本身不挂在本类上。 */
    @Volatile
    var sleepTimer: SleepTimer? = null
    private var appliedQuality: AudioQuality = audioQualityStore.current()
    /** 下载加速命中提示：同一首歌连播不重复弹。 */
    private var accelNoticeTrackId = 0L
    private var sampleTrackId = 0L
    private var sampleQuality = ""
    private var sampleListenedMs = 0L
    private var sampleDurationMs = 0L
    private var sampleStartedAt = 0L
    private var sampleAccumAt = 0L
    private var sampleLastPos = -1L

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> {
                    val ui = _ui.value
                    val mediaId = exoPlayer.currentMediaItem?.mediaId
                    if (!PlaybackLoadGate.canCommitReady(ui.loadPending, mediaId, ui.currentTrack?.id)) {
                        alignLyricsToPlayer()
                        noteAudibleLyricPosition()
                        return
                    }
                    val d = exoPlayer.duration
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val playingId = LyricPlaybackAlign.playingTrackId(mediaId)
                    val dur = if (d > 0 && d != C.TIME_UNSET) d else _ui.value.durationMs
                    _ui.update {
                        val lyricPos = if (it.lyricTrackId == playingId || it.lyricTrackId <= 0L) {
                            pos
                        } else {
                            it.lyricPositionMs
                        }
                        it.copy(
                            buffering = false,
                            loadPending = false,
                            positionMs = pos,
                            lyricPositionMs = lyricPos,
                            lyricReplayEpoch = loopEpoch(it, pos, dur),
                            durationMs = if (d > 0 && d != C.TIME_UNSET) d else it.durationMs,
                        )
                    }
                    alignLyricsToPlayer()
                    persistSnapshot()
                }
                Player.STATE_BUFFERING -> _ui.update { it.copy(buffering = true) }
                Player.STATE_ENDED -> {
                    // 手动切歌已进入 loadPending 时忽略，避免曲末再 onEnded 连跳下一首
                    if (!_ui.value.loadPending) onEnded()
                }
                Player.STATE_IDLE -> _ui.update { it.copy(buffering = false) }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                publishPlaybackClock(exoPlayer.currentPosition.coerceAtLeast(0L))
            }
            alignLyricsToPlayer()
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                adoptPlayingPodcastItem(mediaItem)
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            // 单曲循环由播放器自己把同一条拉回开头，不会换 mediaId，歌词要靠这次回绕再滚一屏
            if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION) return
            if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) return
            publishPlaybackClock(newPosition.positionMs.coerceAtLeast(0L))
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            persistentFocus.onIsPlayingChanged(isPlaying)
            _ui.update { it.copy(isPlaying = isPlaying) }
            if (!isPlaying) persistSnapshot()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (persistentFocus.consumePlayWhenReadyChange(playWhenReady, reason)) return
            _ui.update { it.copy(playWhenReady = playWhenReady) }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "player error ${error.errorCodeName}", error)
            val idx = _ui.value.index
            val trackId = _ui.value.currentTrack?.id
            // 失效坏链，进入加载态后台重试；不展示 Source error 文案
            if (trackId != null) urlCache.remove(trackId)
            _ui.update {
                it.copy(
                    error = null,
                    buffering = true,
                    loadPending = true,
                    isPlaying = false,
                    playWhenReady = false,
                    transportWakeToken = it.transportWakeToken + 1,
                )
            }
            errorRetryJob?.cancel()
            errorRetryJob = scope.launch {
                delay(280)
                if (idx == _ui.value.index && _ui.value.hasQueue) {
                    loadAndPlayIndex(
                        idx,
                        isRetry = true,
                        resumePlayWhenReady = loadPlayWhenReady,
                    )
                }
            }
        }
    }

    init {
        exoPlayer.addListener(playerListener)
        audioOutputController.attachPlayer(exoPlayer)
        tuneProcessor.setPrefs(tunePrefsStore.current())
        applyTunePlaybackParameters()
        scope.launch {
            tunePrefsStore.prefs.collect { next ->
                tuneProcessor.setPrefs(next)
                applyTunePlaybackParameters()
            }
        }
        // 从快照恢复模式与进度，不联网冲队列
        stateStore.load()?.let { snap ->
            playbackMode = snap.playbackMode
            fmActive = snap.fmActive
            intelligenceActive = snap.intelligenceActive
            sceneActive = snap.sceneActive
            sceneId = snap.sceneId
            fmKickExtra = radioActive
            if (radioActive && playbackMode == PlaybackMode.SHUFFLE) {
                playbackMode = PlaybackMode.ORDER
            }
            val restoredId = snap.currentTrack?.id ?: 0L
            val mem = if (restoredId > 0L) lyricRepository.peekPack(restoredId) else null
            _ui.value = if (restoredId > 0L && mem != null && mem.original.isNotEmpty()) {
                snap.copy(
                    lyricLines = mem.original,
                    translatedLyricLines = mem.translated,
                    wordLyricLines = mem.wordOriginal,
                    translatedWordLyricLines = mem.wordTranslated,
                    lyricTrackId = restoredId,
                    lyricPositionMs = snap.positionMs,
                    playbackMode = playbackMode,
                    fmActive = fmActive,
                    intelligenceActive = intelligenceActive,
                    sceneActive = sceneActive,
                    sceneId = sceneId,
                )
            } else {
                snap.copy(
                    playbackMode = playbackMode,
                    fmActive = fmActive,
                    intelligenceActive = intelligenceActive,
                    sceneActive = sceneActive,
                    sceneId = sceneId,
                )
            }
            if (radioActive) ensureRadioLookahead()
            if (restoredId > 0L) {
                scope.launch {
                    val cookie = sessionRepository.session.value?.cookie.orEmpty()
                    val track = snap.currentTrack
                    val pack = if (track != null) {
                        lyricPackFor(track, cookie)
                    } else {
                        lyricRepository.loadBestEffort(restoredId, cookie, null)
                    }
                    if (pack.original.isEmpty() || !lyricsMayBindTo(restoredId)) return@launch
                    _ui.update {
                        it.withLyricPack(pack, restoredId).copy(lyricPositionMs = it.lyricPositionMs)
                    }
                }
            }
            applyRepeatMode()
            refreshPeeksAndPrefetch()
        }
        applyRepeatMode()
        startTicker()
        persistentFocus.start()
        scope.launch {
            audioQualityStore.quality.drop(1).collect { next ->
                if (next == appliedQuality) return@collect
                appliedQuality = next
                val cur = _ui.value.currentTrack
                if (cur != null && realtimeCache.playUri(cur.id, next) != null) {
                    reloadCurrentForQuality()
                    return@collect
                }
                if (cur != null && downloadAccelIndex.audioUri(cur.id) != null) return@collect
                reloadCurrentForQuality()
            }
        }
        scope.launch {
            downloadAccelStore.enabled.drop(1).collect { on ->
                if (!on) reloadCurrentForQuality()
            }
        }
        scope.launch {
            realtimeCacheStore.state.drop(1).collect { prefs ->
                if (!prefs.enabled) {
                    discardSample()
                    reloadCurrentForQuality()
                } else {
                    switchCurrentToRealtimeCacheIfNeeded()
                }
            }
        }
        scope.launch {
            downloadAccelIndex.hits.collect { map ->
                switchCurrentToLocalIfNeeded(map)
            }
        }
        scope.launch {
            realtimeCache.indexRevision.drop(1).collect {
                switchCurrentToRealtimeCacheIfNeeded()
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
        if (sleepTimer?.onLeavingTrack() == true) return
        if (tracks.isEmpty()) return
        val idx = startIndex.coerceIn(0, tracks.lastIndex)
        if (refuseCloudDiskSwitch(_ui.value.currentTrack, tracks[idx])) return
        val fm = fmSession || I18n.sourceOf(sourcePlaylistTitle.orEmpty()) == "私人漫游"
        val scene = sceneSession && !sceneId.isNullOrBlank()
        val radio = fm || intelligenceSession || scene
        if (!radio) {
            fmHydrateJob?.cancel()
            fmHydrateJob = null
            pendingFmAdvance = false
        }
        fmActive = fm
        intelligenceActive = intelligenceSession
        sceneActive = scene
        this.sceneId = if (scene) sceneId else null
        fmKickExtra = radio
        if (radio && playbackMode == PlaybackMode.SHUFFLE) {
            playbackMode = PlaybackMode.ORDER
            preparedShuffleNext = null
            shuffleHistory.clear()
        }
        cancelLoads()
        urlCache.clear()
        unplayableUntil.clear()
        preparedShuffleNext = null
        shuffleHistory.clear()
        pendingAdvanceAfterHold = false
        retryCount = 0
        retryIndex = -1
        _ui.update {
            it.copy(
                queue = tracks,
                index = idx,
                error = null,
                loadPending = true,
                hasQueue = true,
                sourcePlaylistId = sourcePlaylistId,
                sourcePlaylistTitle = sourcePlaylistTitle,
                playbackMode = playbackMode,
                fmActive = fm,
                intelligenceActive = intelligenceSession,
                sceneActive = sceneActive,
                sceneId = this.sceneId,
            )
        }
        persistSnapshot()
        flushSample()
        listenReporter.flush()
        loadAndPlayIndex(idx)
        if (radio) ensureRadioLookahead()
    }

    /**
     * 把 [track] 插到当前曲后面并立刻播放，其余队列保留。
     * 无队列时当作单曲起播。已在队列中则先挪到当前曲后方，避免重复。
     */
    fun playInsertAfterCurrent(track: TrackRow) {
        if (track.id <= 0L) return
        val ui = _ui.value
        if (refuseCloudDiskSwitch(ui.currentTrack, track)) return
        if (!ui.hasQueue || ui.queue.isEmpty() || ui.index !in ui.queue.indices) {
            playQueue(listOf(track), 0, null, track.name)
            return
        }
        if (sleepTimer?.onLeavingTrack() == true) return
        if (ui.queue[ui.index].id == track.id) {
            playIndex(ui.index)
            return
        }
        var cur = ui.index
        val queue = ui.queue.toMutableList()
        val existing = queue.indexOfFirst { it.id == track.id }
        if (existing >= 0) {
            queue.removeAt(existing)
            remapQueueIndicesAfterRemove(existing)
            if (existing < cur) cur -= 1
        }
        val insertAt = (cur + 1).coerceAtMost(queue.size)
        queue.add(insertAt, track)
        remapQueueIndicesAfterInsert(insertAt)
        _ui.update {
            it.copy(
                queue = queue,
                index = cur,
                sourcePlaylistId = if (radioActive) it.sourcePlaylistId else null,
            )
        }
        persistSnapshot()
        loadAndPlayIndex(insertAt, recordShuffleHistory = true)
        if (radioActive) ensureRadioLookahead()
    }

    /**
     * 排到当前曲后面，正在播的那首不停。
     * 没有在播的队列时改为一首起播。随机模式下，下一首就锁定这首。
     */
    fun enqueuePlayNext(track: TrackRow): PlayNextResult {
        if (track.id <= 0L) return PlayNextResult.Unavailable
        val ui = _ui.value
        if (!ui.hasQueue || ui.queue.isEmpty() || ui.index !in ui.queue.indices) {
            if (refuseCloudDiskSwitch(ui.currentTrack, track)) return PlayNextResult.Rejected
            playQueue(listOf(track), 0, null, track.name)
            return PlayNextResult.Started
        }
        val placed = queuePlayNext(ui.queue, ui.index, track) { it.id }
            ?: return PlayNextResult.Unavailable
        return when (placed) {
            QueuePlayNext.AlreadyPlaying -> PlayNextResult.AlreadyPlaying
            QueuePlayNext.AlreadyNext -> PlayNextResult.AlreadyNext
            is QueuePlayNext.Queued -> {
                val old = ui.queue
                remapShuffleIndices { i ->
                    val id = old.getOrNull(i)?.id ?: return@remapShuffleIndices null
                    placed.queue.indexOfFirst { it.id == id }.takeIf { it >= 0 }
                }
                if (playbackMode == PlaybackMode.SHUFFLE) {
                    preparedShuffleNext = placed.insertedAt
                }
                _ui.update {
                    it.copy(
                        queue = placed.queue,
                        index = placed.index,
                        hasQueue = true,
                    )
                }
                refreshPeeksAndPrefetch()
                persistSnapshot()
                onQueueReordered?.invoke(placed.queue)
                PlayNextResult.Queued
            }
        }
    }

    private fun remapQueueIndicesAfterRemove(removed: Int) {
        remapShuffleIndices { i ->
            when {
                i == removed -> null
                i > removed -> i - 1
                else -> i
            }
        }
    }

    private fun remapQueueIndicesAfterInsert(insertAt: Int) {
        remapShuffleIndices { i -> if (i >= insertAt) i + 1 else i }
    }

    private fun remapShuffleIndices(transform: (Int) -> Int?) {
        if (shuffleHistory.isNotEmpty()) {
            val next = ArrayDeque<Int>(shuffleHistory.size)
            for (i in shuffleHistory) {
                val mapped = transform(i) ?: continue
                next.addLast(mapped)
            }
            shuffleHistory.clear()
            shuffleHistory.addAll(next)
        }
        preparedShuffleNext = preparedShuffleNext?.let(transform)
    }

    fun startPersonalFm(onStarted: () -> Unit = {}) {
        if (platformStore.current != MusicPlatform.NETEASE) {
            context.showIslandNotice(t("未支持"))
            return
        }
        fmHydrateJob?.cancel()
        scope.launch {
            val tracks = fetchPersonalFmBatch()
            if (tracks.isEmpty()) {
                context.showIslandNotice(t("暂时没有漫游歌曲"))
                return@launch
            }
            playQueue(tracks, 0, null, t("私人漫游"), fmSession = true)
            context.showIslandNotice(t("已开启私人漫游"))
            onStarted()
        }
    }

    fun applyPersonalFmMode(choice: PersonalFmModeChoice, onDone: () -> Unit = {}) {
        if (platformStore.current != MusicPlatform.NETEASE) {
            context.showIslandNotice(t("未支持"))
            onDone()
            return
        }
        if (choice == fmModeStore.current() && fmActive) {
            onDone()
            return
        }
        fmHydrateJob?.cancel()
        scope.launch {
            val prev = fmModeStore.current()
            fmModeStore.set(choice)
            val tracks = fetchPersonalFmBatch()
            if (tracks.isEmpty()) {
                fmModeStore.set(prev)
                context.showIslandNotice(t("暂时没有漫游歌曲"))
                onDone()
                return@launch
            }
            playQueue(tracks, 0, null, t("私人漫游"), fmSession = true)
            context.showIslandNotice(t("已切换到%s模式", choice.label()))
            onDone()
        }
    }

    fun startIntelligence(
        songId: Long,
        playlistId: Long,
        startSongId: Long = songId,
        onStarted: () -> Unit = {},
    ) {
        if (songId <= 0L || playlistId <= 0L) {
            context.showIslandNotice(t("先在我喜欢的音乐里收藏几首歌"))
            return
        }
        fmHydrateJob?.cancel()
        scope.launch {
            val tracks = fetchIntelligenceBatch(songId, playlistId, startSongId)
            if (tracks.isEmpty()) {
                context.showIslandNotice(t("暂时没有心动歌曲"))
                return@launch
            }
            val start = tracks.indexOfFirst { it.id == startSongId }.takeIf { it >= 0 } ?: 0
            playQueue(
                tracks,
                start,
                playlistId,
                t("心动模式"),
                intelligenceSession = true,
            )
            context.showIslandNotice(t("已开启心动模式"))
            onStarted()
        }
    }

    /** 功能页 / 播放页更多：固定用「我喜欢的音乐」当种子歌单。 */
    fun startIntelligenceFromContext(onStarted: () -> Unit = {}) {
        scope.launch {
            val liked = resolveLikedForIntelligence()
            if (liked == null || liked.playlistId <= 0L) {
                context.showIslandNotice(t("先在我喜欢的音乐里收藏几首歌"))
                return@launch
            }
            val playing = _ui.value.currentTrack
            val seed = playing?.id?.takeIf { id ->
                liked.likedIds.contains(id) || liked.tracks.any { it.id == id }
            } ?: liked.tracks.firstOrNull()?.id
                ?: liked.displayIds.firstOrNull()
                ?: liked.allLikedIds.firstOrNull()
                ?: 0L
            if (seed <= 0L) {
                context.showIslandNotice(t("先在我喜欢的音乐里收藏几首歌"))
                return@launch
            }
            startIntelligence(
                songId = seed,
                playlistId = liked.playlistId,
                onStarted = onStarted,
            )
        }
    }

    private suspend fun resolveLikedForIntelligence(): LikedPlaylistRepository.Snapshot? {
        val cached = likedPlaylistRepository.peek()
        if (cached != null && cached.playlistId > 0L &&
            (cached.tracks.isNotEmpty() || cached.displayIds.isNotEmpty() || cached.allLikedIds.isNotEmpty())
        ) {
            return cached
        }
        return runCatching { likedPlaylistRepository.forceRefresh() }.getOrNull()
            ?: likedPlaylistRepository.peek()?.takeIf { it.playlistId > 0L }
    }

    /** 在当前队列内跳转到指定索引（保留队列与随机历史策略）。 */
    fun playIndex(index: Int) {
        pendingAdvanceAfterHold = false
        val q = _ui.value.queue
        if (index !in q.indices) return
        if (refuseCloudDiskSwitch(_ui.value.currentTrack, q[index])) return
        if (index == _ui.value.index) {
            if (!exoPlayer.playWhenReady) {
                exoPlayer.play()
            }
            return
        }
        loadAndPlayIndex(index, recordShuffleHistory = true)
    }

    /**
     * 调整播放顺序。正在播的那首只改下标，不重新加载，进度留在这首上。
     */
    fun moveQueueItem(from: Int, to: Int) {
        val ui = _ui.value
        val next = reorderQueue(ui.queue, from, to) ?: return
        val newIndex = queueIndexAfterMove(ui.index, from, to).coerceIn(0, next.lastIndex)
        remapShuffleIndices { i -> queueIndexAfterMove(i, from, to) }
        _ui.update {
            it.copy(
                queue = next,
                index = newIndex,
            )
        }
        refreshPeeksAndPrefetch()
        persistSnapshot()
        onQueueReordered?.invoke(next)
    }

    /** 从队列拿掉一首。拿掉的是正在播的那首时，改播新下标上的曲目。 */
    fun removeQueueItem(index: Int) {
        val ui = _ui.value
        if (index !in ui.queue.indices) return
        val next = ui.queue.toMutableList().also { it.removeAt(index) }
        if (next.isEmpty()) {
            _ui.update { it.copy(queue = emptyList(), index = -1, hasQueue = false) }
            exoPlayer.stop()
            persistSnapshot()
            onQueueReordered?.invoke(emptyList())
            return
        }
        val removedCurrent = index == ui.index
        val newIndex = when {
            index < ui.index -> ui.index - 1
            index == ui.index -> index.coerceAtMost(next.lastIndex)
            else -> ui.index
        }.coerceIn(0, next.lastIndex)
        _ui.update { it.copy(queue = next, index = newIndex, hasQueue = true) }
        refreshPeeksAndPrefetch()
        persistSnapshot()
        onQueueReordered?.invoke(next)
        if (removedCurrent) loadAndPlayIndex(newIndex, recordShuffleHistory = false)
    }

    /** 把一首插进队列。插在当前曲之前时，正在播的下标后移，不重载。 */
    fun insertQueueItem(index: Int, track: TrackRow) {
        val ui = _ui.value
        val at = index.coerceIn(0, ui.queue.size)
        val next = ui.queue.toMutableList().also { it.add(at, track) }
        val newIndex = when {
            !ui.hasQueue || ui.index < 0 -> 0
            at <= ui.index -> ui.index + 1
            else -> ui.index
        }
        _ui.update { it.copy(queue = next, index = newIndex, hasQueue = true) }
        refreshPeeksAndPrefetch()
        persistSnapshot()
        onQueueReordered?.invoke(next)
        if (!ui.hasQueue) loadAndPlayIndex(0, recordShuffleHistory = false)
    }

    /**
     * 用一起听房间曲谱替换本机顺序。正在播的那首还在列表里时只改下标，不重载。
     */
    fun replaceQueueOrder(shared: List<TrackRow>) {
        if (shared.isEmpty()) return
        val ui = _ui.value
        val currentId = ui.currentTrack?.id ?: 0L
        val merged = mergeSharedListenQueue(ui.queue, shared, currentId)
        if (merged.isEmpty()) return
        val newIndex = when {
            currentId > 0L -> merged.indexOfFirst { it.id == currentId }.let { if (it >= 0) it else 0 }
            else -> ui.index.coerceIn(0, merged.lastIndex)
        }
        val same = ui.queue.size == merged.size &&
            ui.index == newIndex &&
            ui.queue.indices.all { ui.queue[it].id == merged[it].id }
        if (same) return
        val old = ui.queue
        remapShuffleIndices { i ->
            val id = old.getOrNull(i)?.id ?: return@remapShuffleIndices null
            merged.indexOfFirst { it.id == id }.takeIf { it >= 0 }
        }
        _ui.update {
            it.copy(
                queue = merged,
                index = newIndex,
                hasQueue = true,
            )
        }
        refreshPeeksAndPrefetch()
        persistSnapshot()
    }

    /** 本机拖动改序之后通知一起听。远端替换队列不会走这里。 */
    var onQueueReordered: ((List<TrackRow>) -> Unit)? = null

    /**
     * 同源歌单后台补全后扩展播放队列（曲谱 / 切歌 peek 与完整列表一致）。
     * 按当前曲 id 重定位索引，不打断正在播的媒体。
     */
    fun expandQueueFromSourcePlaylist(playlistId: Long, tracks: List<TrackRow>) {
        if (intelligenceActive || sceneActive || playlistId <= 0L || tracks.isEmpty()) return
        val ui = _ui.value
        if (!ui.hasQueue || ui.sourcePlaylistId != playlistId) return
        if (tracks.size <= ui.queue.size) {
            // 同长度但内容更完整（封面等）仍可替换；更短则忽略防回退
            if (tracks.size < ui.queue.size) return
            val sameIds = ui.queue.size == tracks.size &&
                ui.queue.indices.all { ui.queue[it].id == tracks[it].id }
            if (sameIds) return
        }
        val currentId = ui.currentTrack?.id
        val newIndex = when {
            currentId != null -> {
                val i = tracks.indexOfFirst { it.id == currentId }
                if (i >= 0) i else ui.index.coerceIn(0, tracks.lastIndex)
            }
            else -> ui.index.coerceIn(0, tracks.lastIndex)
        }
        _ui.update {
            it.copy(
                queue = tracks,
                index = newIndex,
            )
        }
        refreshPeeksAndPrefetch()
        persistSnapshot()
    }

    fun clearQueue() {
        sleepTimer?.cancel()
        flushSample()
        listenReporter.flush()
        cancelLoads()
        urlCache.clear()
        unplayableUntil.clear()
        preparedShuffleNext = null
        shuffleHistory.clear()
        holdAutoAdvance = false
        pendingAdvanceAfterHold = false
        fmHydrateJob?.cancel()
        fmHydrateJob = null
        pendingFmAdvance = false
        fmActive = false
        intelligenceActive = false
        sceneActive = false
        sceneId = null
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        playbackMode = _ui.value.playbackMode
        stateStore.clear()
        _ui.value = PlaybackUiState(playbackMode = playbackMode, hasQueue = false)
        onClearAndStopService?.invoke()
    }

    /** 切模式前抄一份现场进度，位置跟播放器走，不拿可能滞后的界面进度。 */
    fun exportSnapshot(): PlaybackUiState {
        val livePos = if (exoPlayer.mediaItemCount > 0) {
            exoPlayer.currentPosition.coerceAtLeast(0L)
        } else {
            _ui.value.positionMs
        }
        val play = if (exoPlayer.mediaItemCount > 0) {
            exoPlayer.playWhenReady
        } else {
            _ui.value.playWhenReady
        }
        return _ui.value.copy(positionMs = livePos, playWhenReady = play)
    }

    /**
     * 装回某一模式自己的队列。会停掉当前这一首，再从上次的位置继续或暂停。
     * 空队列交给 [clearQueue]。
     */
    fun adoptSnapshot(state: PlaybackUiState) {
        if (state.queue.isEmpty() || state.index !in state.queue.indices) {
            clearQueue()
            return
        }
        cancelLoads()
        urlCache.clear()
        unplayableUntil.clear()
        preparedShuffleNext = null
        shuffleHistory.clear()
        pendingAdvanceAfterHold = false
        retryCount = 0
        retryIndex = -1
        holdAutoAdvance = false
        fmHydrateJob?.cancel()
        fmHydrateJob = null
        pendingFmAdvance = false
        playbackMode = state.playbackMode
        fmActive = state.fmActive
        intelligenceActive = state.intelligenceActive
        sceneActive = state.sceneActive
        sceneId = state.sceneId
        fmKickExtra = radioActive
        if (radioActive && playbackMode == PlaybackMode.SHUFFLE) {
            playbackMode = PlaybackMode.ORDER
        }
        val idx = state.index.coerceIn(0, state.queue.lastIndex)
        _ui.value = state.copy(
            index = idx,
            isPlaying = false,
            buffering = false,
            playbackMode = playbackMode,
            fmActive = fmActive,
            intelligenceActive = intelligenceActive,
            sceneActive = sceneActive,
            sceneId = sceneId,
            hasQueue = true,
            error = null,
            loadPending = true,
            lyricLines = emptyList(),
            translatedLyricLines = emptyList(),
            wordLyricLines = emptyList(),
            translatedWordLyricLines = emptyList(),
            lyricTrackId = 0L,
            peekNextTrack = null,
            peekPrevTrack = null,
        ).withHydratedPeeks()
        persistSnapshot()
        loadAndPlayIndex(
            idx,
            resumeAtMs = state.positionMs.coerceAtLeast(0L),
            resumePlayWhenReady = state.playWhenReady,
        )
        if (radioActive) ensureRadioLookahead()
    }

    fun setPlayWhenReady(play: Boolean) {
        if (play) {
            if (exoPlayer.mediaItemCount == 0) {
                val i = _ui.value.index
                if (i >= 0 && _ui.value.hasQueue) {
                    loadAndPlayIndex(
                        i,
                        resumeAtMs = _ui.value.positionMs.coerceAtLeast(0L),
                        resumePlayWhenReady = true,
                    )
                }
            } else if (!exoPlayer.playWhenReady) {
                exoPlayer.play()
            }
        } else if (exoPlayer.playWhenReady || exoPlayer.isPlaying) {
            exoPlayer.pause()
        }
    }

    /**
     * 一起听落到本机：切到 [track]、seek 到 [positionMs]，播放状态用绝对值而不是 toggle。
     * 已在播同一首则只对齐进度和暂停/播放。
     */
    fun playListenTrack(track: TrackRow, positionMs: Long, playWhenReady: Boolean) {
        if (track.id <= 0L) return
        val ui = _ui.value
        if (listenCloudSwitchRejected(listenTogetherActive, ui.currentTrack, track)) return
        val pos = positionMs.coerceAtLeast(0L)
        if (!ui.hasQueue || ui.queue.isEmpty() || ui.index !in ui.queue.indices) {
            cancelLoads()
            _ui.update {
                it.copy(
                    queue = listOf(track),
                    index = 0,
                    error = null,
                    loadPending = true,
                    hasQueue = true,
                    sourcePlaylistId = null,
                    sourcePlaylistTitle = track.name,
                )
            }
            persistSnapshot()
            loadAndPlayIndex(0, resumeAtMs = pos, resumePlayWhenReady = playWhenReady)
            return
        }
        if (ui.queue[ui.index].id == track.id) {
            seekTo(pos)
            setPlayWhenReady(playWhenReady)
            return
        }
        val existing = listenSharedTrackIndex(ui.queue.map { it.id }, track.id)
        if (existing >= 0) {
            loadAndPlayIndex(
                existing,
                resumeAtMs = pos,
                resumePlayWhenReady = playWhenReady,
                recordShuffleHistory = true,
            )
            return
        }
        val cur = ui.index
        val queue = ui.queue.toMutableList()
        val insertAt = (cur + 1).coerceAtMost(queue.size)
        queue.add(insertAt, track)
        remapQueueIndicesAfterInsert(insertAt)
        _ui.update {
            it.copy(
                queue = queue,
                index = insertAt,
                sourcePlaylistId = if (radioActive) it.sourcePlaylistId else null,
            )
        }
        persistSnapshot()
        loadAndPlayIndex(
            insertAt,
            resumeAtMs = pos,
            resumePlayWhenReady = playWhenReady,
            recordShuffleHistory = true,
        )
        if (radioActive) ensureRadioLookahead()
    }

    fun togglePlayPause() {
        if (exoPlayer.playWhenReady) {
            exoPlayer.pause()
        } else {
            if (exoPlayer.mediaItemCount == 0) {
                val i = _ui.value.index
                if (i >= 0 && _ui.value.hasQueue) {
                    // 从快照中止位置续播，勿从头开始
                    loadAndPlayIndex(i, resumeAtMs = _ui.value.positionMs)
                }
            } else {
                exoPlayer.play()
            }
        }
    }

    /**
     * 冷启动：有队列快照时以暂停态装入当前曲，让 Media3 挂上歌曲通知
     *（不自动开播）。已有 MediaItem 时不重复装载。
     */
    fun preparePausedForNotification() {
        if (exoPlayer.mediaItemCount > 0) return
        val ui = _ui.value
        if (!ui.hasQueue || ui.index !in ui.queue.indices) return
        val track = ui.queue[ui.index]
        if (!hasLocalAudio(track) && !context.isNetworkOnline()) return
        loadAndPlayIndex(
            idx = ui.index,
            resumeAtMs = ui.positionMs.coerceAtLeast(0L),
            resumePlayWhenReady = false,
        )
    }

    /** MV 占用焦点时：暂停歌曲且不要在 MV 暂停时被系统焦点抢回去。 */
    fun yieldToForeignPlayback(active: Boolean) {
        persistentFocus.setForeignYield(active)
    }

    fun duckMusicVolume(level: Float?) {
        persistentFocus.setOverlayDuck(level)
    }

    fun setUserVolume(level: Float) {
        persistentFocus.setUserVolume(level)
    }

    /** 插件倍速盖过调音面板的速度。一起听锁速时仍保持 1。 */
    fun setPluginPlaybackRate(rate: Float) {
        pluginPlaybackRate = rate.coerceIn(0.1f, 3f)
        applyTunePlaybackParameters()
    }

    fun seekTo(ms: Long) {
        val target = ms.coerceAtLeast(0L)
        val from = exoPlayer.currentPosition.coerceAtLeast(0L)
        val jumped = kotlin.math.abs(target - from) > 400L
        exoPlayer.seekTo(target)
        _ui.update {
            if (it.lyricTrackId <= 0L || it.lyricTrackId == it.currentTrack?.id) {
                it.copy(positionMs = target, lyricPositionMs = target)
            } else {
                it.copy(positionMs = target)
            }
        }
        // 大幅跳转且正在播放：1s 声音渐起，避免位置硬切
        if (jumped && exoPlayer.isPlaying) {
            persistentFocus.fadeInFromSilence(durationMs = 1_000L)
        }
    }

    fun skipNext() {
        pendingAdvanceAfterHold = false
        val i = _ui.value.index
        if (!_ui.value.hasQueue || i < 0) return
        val ni = nextPlayableIndex(i, wrap = !radioActive)
        if (ni != null && refuseCloudDiskSwitch(_ui.value.currentTrack, _ui.value.queue.getOrNull(ni))) return
        if (ni != null) {
            if (!playPreloadedPodcastNext(ni)) {
                loadAndPlayIndex(ni, recordShuffleHistory = true)
            }
            if (radioActive) ensureRadioLookahead()
            return
        }
        if (radioActive) {
            pendingFmAdvance = true
            ensureRadioLookahead()
        }
    }

    fun skipPrevious() {
        pendingAdvanceAfterHold = false
        val i = _ui.value.index
        if (!_ui.value.hasQueue || i < 0) return
        if (playbackMode == PlaybackMode.SHUFFLE) {
            // 随机模式：回退到真实听过的上一首；无历史则从头
            while (shuffleHistory.isNotEmpty()) {
                val pi = shuffleHistory.removeLast()
                val t = _ui.value.queue.getOrNull(pi) ?: continue
                if (pi == i) continue
                if (isUnplayable(t.id)) continue
                if (refuseCloudDiskSwitch(_ui.value.currentTrack, t)) {
                    shuffleHistory.addLast(pi)
                    return
                }
                // 回退后下一首重新随机，不再回到刚才那首
                preparedShuffleNext = null
                loadAndPlayIndex(pi, recordShuffleHistory = false)
                return
            }
            seekTo(0L)
            return
        }
        val pi = prevPlayableIndex(i)
        if (pi != null && refuseCloudDiskSwitch(_ui.value.currentTrack, _ui.value.queue.getOrNull(pi))) return
        if (pi != null) {
            loadAndPlayIndex(pi, recordShuffleHistory = false)
        } else {
            seekTo(0L)
        }
    }

    fun cyclePlaybackMode() {
        playbackMode = if (radioActive) {
            when (playbackMode) {
                PlaybackMode.ORDER -> PlaybackMode.REPEAT_ONE
                PlaybackMode.REPEAT_ONE, PlaybackMode.SHUFFLE -> PlaybackMode.ORDER
            }
        } else {
            when (playbackMode) {
                PlaybackMode.ORDER -> PlaybackMode.REPEAT_ONE
                PlaybackMode.REPEAT_ONE -> PlaybackMode.SHUFFLE
                PlaybackMode.SHUFFLE -> PlaybackMode.ORDER
            }
        }
        preparedShuffleNext = null
        if (playbackMode != PlaybackMode.SHUFFLE) {
            shuffleHistory.clear()
        }
        applyRepeatMode()
        _ui.update { it.copy(playbackMode = playbackMode) }
        refreshPeeksAndPrefetch()
        persistSnapshot()
    }

    fun setPlaybackMode(mode: PlaybackMode): Boolean {
        if (radioActive && mode == PlaybackMode.SHUFFLE) return false
        if (playbackMode == mode) return true
        playbackMode = mode
        preparedShuffleNext = null
        if (playbackMode != PlaybackMode.SHUFFLE) {
            shuffleHistory.clear()
        }
        applyRepeatMode()
        _ui.update { it.copy(playbackMode = playbackMode) }
        refreshPeeksAndPrefetch()
        persistSnapshot()
        return true
    }

    fun release() {
        flushSample()
        listenReporter.flush()
        cancelLoads()
        tickerJob?.cancel()
        persistentFocus.release()
        audioOutputController.detachPlayer(exoPlayer)
        exoPlayer.removeListener(playerListener)
        exoPlayer.release()
        _spectrum.value = AudioSpectrumBands.ZERO
    }

    /** 一起听按墙钟插值，锁定本机变速/变调以免把 origin 拉开。均衡仍本机生效。 */
    fun setPlaybackClockLocked(locked: Boolean) {
        if (playbackClockLocked == locked) return
        playbackClockLocked = locked
        applyTunePlaybackParameters()
    }

    fun setListenFollowRemoteAdvance(follow: Boolean) {
        listenFollowRemoteAdvance = follow
    }

    fun setListenTogetherActive(active: Boolean) {
        listenTogetherActive = active
    }

    /** 一起听里切到云盘歌：不改队列、不换正在播的那首，只提示发起的这一方。 */
    private fun refuseCloudDiskSwitch(current: TrackRow?, target: TrackRow?): Boolean {
        if (!listenCloudSwitchRejected(listenTogetherActive, current, target)) return false
        context.showIslandNotice(t("一起听不能播放云盘歌曲，对方听不到"), target?.coverUrl)
        return true
    }

    private fun applyTunePlaybackParameters() {
        val prefs = tunePrefsStore.current()
        val speed = when {
            playbackClockLocked -> 1f
            pluginPlaybackRate != null -> pluginPlaybackRate!!
            else -> prefs.playbackSpeed()
        }
        val pitch = if (playbackClockLocked) 1f else prefs.playbackPitch()
        val next = PlaybackParameters(speed, pitch)
        val cur = exoPlayer.playbackParameters
        if (cur.speed != next.speed || cur.pitch != next.pitch) {
            exoPlayer.playbackParameters = next
        }
    }

    private fun applyRepeatMode() {
        exoPlayer.repeatMode = when (playbackMode) {
            PlaybackMode.REPEAT_ONE -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** 同一首从后段回到开头时，把重播代际和进度写在同一次更新里，歌词才能定住结尾再滚。 */
    private fun loopEpoch(state: PlaybackUiState, nextMs: Long, durationMs: Long): Int {
        val loop = LyricPlaybackAlign.sameTrackLooped(
            repeatOne = playbackMode == PlaybackMode.REPEAT_ONE,
            previousMs = state.positionMs,
            nextMs = nextMs,
            durationMs = durationMs,
        )
        return if (loop) state.lyricReplayEpoch + 1 else state.lyricReplayEpoch
    }

    private fun publishPlaybackClock(positionMs: Long) {
        val pos = positionMs.coerceAtLeast(0L)
        val playingId = LyricPlaybackAlign.playingTrackId(exoPlayer.currentMediaItem?.mediaId)
        val reported = exoPlayer.duration
        val durationMs = if (reported > 0L && reported != C.TIME_UNSET) {
            reported
        } else {
            _ui.value.durationMs
        }
        _ui.update { cur ->
            val epoch = loopEpoch(cur, pos, if (durationMs > 0L) durationMs else cur.durationMs)
            val lyricFollows = cur.lyricTrackId == playingId ||
                cur.lyricTrackId <= 0L ||
                cur.lyricTrackId == cur.currentTrack?.id
            if (lyricFollows) {
                cur.copy(positionMs = pos, lyricPositionMs = pos, lyricReplayEpoch = epoch)
            } else {
                cur.copy(positionMs = pos, lyricReplayEpoch = epoch)
            }
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (true) {
                delay(200)
                alignLyricsToPlayer()
                noteAudibleLyricPosition()
                val ui = _ui.value
                val st = exoPlayer.playbackState
                if (!ui.loadPending && ui.currentTrack != null) {
                    val dur = when {
                        exoPlayer.duration > 0L && exoPlayer.duration != C.TIME_UNSET ->
                            exoPlayer.duration
                        else -> ui.durationMs
                    }
                    val pos = when {
                        st == Player.STATE_IDLE || st == Player.STATE_ENDED -> ui.positionMs
                        else -> exoPlayer.currentPosition.coerceAtLeast(0L)
                    }
                    val playing = ui.playWhenReady &&
                        (st == Player.STATE_READY || st == Player.STATE_BUFFERING)
                    listenReporter.tick(
                        playing = playing,
                        track = ui.currentTrack,
                        durationMs = dur,
                        positionMs = pos,
                        quality = audioQualityStore.current(),
                        sourcePlaylistId = ui.sourcePlaylistId,
                        sourcePlaylistTitle = ui.sourcePlaylistTitle,
                        playMode = ncmPlayMode(playbackMode, radioActive),
                    )
                }
                // 切歌加载中 / 播放器仍是旧曲时，勿回写进度（否则会 0→旧进度→0 闪烁）
                if (ui.loadPending) continue
                val expectedId = ui.currentTrack?.id?.toString() ?: continue
                if (exoPlayer.currentMediaItem?.mediaId != expectedId) continue
                if (st == Player.STATE_IDLE || st == Player.STATE_ENDED) continue
                // seek 时 BUFFERING 会短暂报出旧进度或 0，不要盖掉已经拨好的界面进度。
                val pos = listenReportedPositionMs(
                    buffering = st == Player.STATE_BUFFERING,
                    playerPositionMs = exoPlayer.currentPosition,
                    uiPositionMs = ui.positionMs,
                ) ?: continue
                publishPlaybackClock(pos)
                val dur = when {
                    exoPlayer.duration > 0L && exoPlayer.duration != C.TIME_UNSET ->
                        exoPlayer.duration
                    else -> ui.durationMs
                }
                sampleTick(
                    playing = exoPlayer.isPlaying && !ui.loadPending,
                    track = ui.currentTrack,
                    durationMs = dur,
                    quality = audioQualityStore.current(),
                    positionMs = pos,
                )
            }
        }
    }

    /** 倒计时到点且不等本首结束：立即暂停。 */
    fun pauseForSleepTimer() {
        sleepTimer?.cancel()
        pendingAdvanceAfterHold = false
        pendingFmAdvance = false
        if (exoPlayer.playbackState == Player.STATE_ENDED) {
            suppressAutoAdvanceOnce = true
        }
        exoPlayer.pause()
        exoPlayer.playWhenReady = false
        flushSample()
        listenReporter.flush()
        _ui.update {
            it.copy(
                isPlaying = false,
                playWhenReady = false,
                buffering = false,
                loadPending = false,
            )
        }
        persistSnapshot()
        applyRepeatMode()
        context.showIslandNotice(t("已定时停止"), _ui.value.currentTrack?.coverUrl)
    }

    fun restoreRepeatAfterSleepCancel() {
        applyRepeatMode()
    }

    /** 到点且选择等本首结束：关掉单曲循环，若已停住则立刻结束。 */
    fun onSleepWaitDeadline() {
        exoPlayer.repeatMode = Player.REPEAT_MODE_OFF
        val st = exoPlayer.playbackState
        if (!exoPlayer.playWhenReady ||
            st == Player.STATE_ENDED ||
            st == Player.STATE_IDLE
        ) {
            pauseForSleepTimer()
        }
    }

    /**
     * 竖屏评论等 UI 打开时：曲末先停住，不自动切歌；关闭后再进下一首。
     */
    fun setHoldAutoAdvance(hold: Boolean) {
        if (holdAutoAdvance == hold) {
            if (!hold && pendingAdvanceAfterHold) {
                pendingAdvanceAfterHold = false
                advanceAfterCommentsHold()
            }
            return
        }
        holdAutoAdvance = hold
        if (hold) {
            // 单曲循环时 Exo 可能不进 STATE_ENDED；评论打开期间强制 OFF
            exoPlayer.repeatMode = Player.REPEAT_MODE_OFF
        } else {
            applyRepeatMode()
            if (pendingAdvanceAfterHold) {
                pendingAdvanceAfterHold = false
                advanceAfterCommentsHold()
            }
        }
    }

    private fun onEnded() {
        if (listenFollowRemoteAdvance) {
            // 停在曲末等房主/远端时钟，勿 pause、勿切下一首，避免空/满房同时 onEnded 连跳。
            return
        }
        if (suppressAutoAdvanceOnce) {
            suppressAutoAdvanceOnce = false
            return
        }
        listenReporter.onCompleted()
        if (sleepTimer?.onTrackEnded() == true) return
        if (holdAutoAdvance) {
            pendingAdvanceAfterHold = true
            exoPlayer.pause()
            _ui.update {
                it.copy(
                    isPlaying = false,
                    playWhenReady = false,
                    buffering = false,
                    loadPending = false,
                )
            }
            persistSnapshot()
            return
        }
        when (playbackMode) {
            PlaybackMode.REPEAT_ONE -> {
                exoPlayer.seekTo(0L)
                exoPlayer.play()
                publishPlaybackClock(0L)
            }
            PlaybackMode.ORDER, PlaybackMode.SHUFFLE -> {
                val wrapList = playbackMode == PlaybackMode.ORDER && !radioActive
                val ni = nextPlayableIndex(_ui.value.index, wrap = wrapList)
                val next = ni?.let { _ui.value.queue.getOrNull(it) }
                if (ni != null && refuseCloudDiskSwitch(_ui.value.currentTrack, next)) {
                    exoPlayer.pause()
                    _ui.update {
                        it.copy(
                            isPlaying = false,
                            playWhenReady = false,
                            buffering = false,
                            loadPending = false,
                        )
                    }
                    persistSnapshot()
                } else if (ni != null) {
                    if (!playPreloadedPodcastNext(ni)) {
                        loadAndPlayIndex(ni, recordShuffleHistory = true)
                    }
                    if (radioActive) ensureRadioLookahead()
                } else if (radioActive) {
                    pendingFmAdvance = true
                    ensureRadioLookahead()
                } else {
                    exoPlayer.pause()
                    _ui.update {
                        it.copy(
                            isPlaying = false,
                            playWhenReady = false,
                            buffering = false,
                            loadPending = false,
                        )
                    }
                    persistSnapshot()
                }
            }
        }
    }

    /** 评论关闭后：按「下一首」切歌并播放（含原单曲循环模式下的挂起曲末）。 */
    private fun advanceAfterCommentsHold() {
        val ni = nextPlayableIndex(_ui.value.index, wrap = !radioActive)
        if (ni != null) {
            loadAndPlayIndex(ni, recordShuffleHistory = true)
        } else {
            applyRepeatMode()
            persistSnapshot()
        }
    }

    /** 跳过预检失败曲目后的下一首（切歌 / 播完 / 预览一致）。 */
    private fun nextPlayableIndex(from: Int, wrap: Boolean = false): Int? {
        val q = _ui.value.queue
        if (q.isEmpty()) return null
        return when (playbackMode) {
            PlaybackMode.ORDER, PlaybackMode.REPEAT_ONE -> {
                var i = from + 1
                while (i <= q.lastIndex) {
                    if (!isUnplayable(q[i].id)) return i
                    i++
                }
                if (!wrap) return null
                i = 0
                while (i < from) {
                    if (!isUnplayable(q[i].id)) return i
                    i++
                }
                from.takeIf { it in q.indices && !isUnplayable(q[it].id) }
            }
            PlaybackMode.SHUFFLE -> {
                repeat(q.size.coerceAtMost(12)) {
                    val n = ensureShuffleNext(from) ?: return null
                    if (!isUnplayable(q[n].id)) return n
                    preparedShuffleNext = null
                }
                null
            }
        }
    }

    private fun prevPlayableIndex(from: Int): Int? {
        val q = _ui.value.queue
        if (q.isEmpty()) return null
        return when (playbackMode) {
            PlaybackMode.ORDER, PlaybackMode.REPEAT_ONE -> {
                var i = from - 1
                while (i >= 0) {
                    if (!isUnplayable(q[i].id)) return i
                    i--
                }
                null
            }
            PlaybackMode.SHUFFLE -> {
                // 预览用：历史栈顶即为真实上一首（不弹出）
                shuffleHistory.lastOrNull()?.takeIf { idx ->
                    idx != from &&
                        idx in q.indices &&
                        !isUnplayable(q[idx].id)
                }
            }
        }
    }

    private fun ensureShuffleNext(from: Int): Int? {
        val size = _ui.value.queue.size
        if (size <= 1) return null
        val existing = preparedShuffleNext
        if (existing != null && existing != from && existing in 0 until size) return existing
        val n = pickShuffle(from, size)
        preparedShuffleNext = n
        return n
    }

    private fun refreshPeeksAndPrefetch() {
        refreshPeeks()
        scheduleNeighborPrefetch()
    }

    private fun refreshPeeks() {
        val ui = _ui.value
        val i = ui.index
        if (!ui.hasQueue || i < 0) {
            _ui.update { it.copy(peekNextTrack = null, peekPrevTrack = null) }
            return
        }
        val next = nextPlayableIndex(i, wrap = !radioActive)?.let { ui.queue.getOrNull(it) }
        val prev = prevPlayableIndex(i)?.let { ui.queue.getOrNull(it) }
        _ui.update { it.copy(peekNextTrack = next, peekPrevTrack = prev) }
        pruneUrlCache(
            buildSet {
                ui.currentTrack?.id?.let { add(it) }
                next?.id?.let { add(it) }
                prev?.id?.let { add(it) }
                if (ui.radioActive) {
                    ui.queue.drop(ui.index + 1).take(FM_AHEAD).forEach { add(it.id) }
                }
            },
        )
    }

    /**
     * 始终预热邻曲：音源 URL + 歌词 + 封面。
     * URL 失败则拉黑并重选 peek，使切歌可直接跳过无法播放的曲。
     */
    private fun scheduleNeighborPrefetch() {
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            var rounds = 0
            while (rounds++ < 4 && isActive) {
                val ui = _ui.value
                if (!ui.hasQueue) return@launch
                val cookie = sessionRepository.session.value?.cookie.orEmpty()
                val neighbors = buildList {
                    ui.peekNextTrack?.let { add(it) }
                    ui.peekPrevTrack?.let { add(it) }
                    if (ui.radioActive) {
                        addAll(ui.queue.drop(ui.index + 1).take(FM_AHEAD))
                    }
                }.distinctBy { it.id }
                val current = ui.currentTrack
                var marked = false

                coroutineScope {
                    val jobs = buildList {
                        for (t in neighbors) {
                            add(async { lyricRepository.prefetch(t.id, cookie, t) })
                            add(async { UrlImageCache.prefetch(context, t.coverUrl) })
                        }
                        // 当前封面也预热（通知/返回页）
                        current?.coverUrl?.let { url ->
                            add(async { UrlImageCache.prefetch(context, url) })
                        }
                        current?.let { t ->
                            if (lyricRepository.peekPack(t.id)?.translationResolved != true) {
                                add(async { lyricRepository.prefetch(t.id, cookie, t) })
                            }
                        }
                    }
                    jobs.awaitAll()
                }
                likedPlaylistRepository.prefetchLikeStatuses(
                    buildList {
                        current?.let { add(it) }
                        addAll(neighbors)
                    },
                )

                for (t in neighbors) {
                    if (isUnplayable(t.id)) continue
                    if (urlCache[t.id]?.isFresh() == true) continue
                    if (!hasLocalAudio(t) && !context.isNetworkOnline()) continue
                    val url = resolvePlayUrl(t, cookie, notifyUnlock = false)
                    if (url.isNullOrBlank()) {
                        if (!context.isNetworkOnline()) continue
                        markUnplayable(t.id)
                        clearPreparedIfTrack(t.id)
                        marked = true
                    } else {
                        urlCache[t.id] = CachedUrl(url, System.currentTimeMillis())
                        attachPodcastNextIfReady(t, url)
                    }
                }
                if (!marked) break
                refreshPeeks()
            }
        }
    }

    /**
     * 当前在播播客时，把已经解析好的下一期挂到播放器后面，让它提前缓冲。
     * 只追加一条，不替换正在出声的那条。
     */
    private fun attachPodcastNextIfReady(candidate: TrackRow, url: String) {
        val ui = _ui.value
        val current = ui.currentTrack ?: return
        val next = ui.peekNextTrack ?: return
        if (candidate.id != next.id || candidate.id == current.id) return
        if (!isPodcastTrack(current.id) || !isPodcastTrack(next.id)) return
        if (url.isBlank()) return
        if (exoPlayer.mediaItemCount == 0) return
        if (exoPlayer.currentMediaItem?.mediaId != current.id.toString()) return
        val desired = next.id.toString()
        val upcoming = exoPlayer.currentMediaItemIndex + 1
        if (upcoming < exoPlayer.mediaItemCount &&
            exoPlayer.getMediaItemAt(upcoming).mediaId == desired
        ) {
            preloadedPodcastNextId = next.id
            return
        }
        while (exoPlayer.mediaItemCount > exoPlayer.currentMediaItemIndex + 1) {
            exoPlayer.removeMediaItem(exoPlayer.mediaItemCount - 1)
        }
        exoPlayer.addMediaItem(buildMediaItem(next, url))
        preloadedPodcastNextId = next.id
    }

    /** 下一期已经在播放器里缓冲过，就直接切过去，不再重新解析地址。 */
    private fun playPreloadedPodcastNext(index: Int): Boolean {
        val ui = _ui.value
        val track = ui.queue.getOrNull(index) ?: return false
        if (!isPodcastTrack(track.id)) return false
        if (exoPlayer.mediaItemCount < 2) return false
        val upcoming = exoPlayer.currentMediaItemIndex + 1
        if (upcoming >= exoPlayer.mediaItemCount) return false
        if (exoPlayer.getMediaItemAt(upcoming).mediaId != track.id.toString()) return false
        if (sleepTimer?.onLeavingTrack() == true) return true
        rememberShuffleStep(index)
        listenReporter.flushIfTrackChanged(track.id)
        _ui.update {
            it.copy(
                index = index,
                loadPending = false,
                buffering = exoPlayer.playbackState != Player.STATE_READY,
                hasQueue = true,
                error = null,
                positionMs = 0L,
                durationMs = track.durationMs.coerceAtLeast(0L),
                playWhenReady = true,
            )
        }
        preloadedPodcastNextId = 0L
        exoPlayer.seekToNextMediaItem()
        exoPlayer.playWhenReady = true
        trimPodcastPlaylistToCurrent()
        onTrackCommitted(track)
        refreshPeeksAndPrefetch()
        persistSnapshot()
        loadLyricsAsync(track, sessionRepository.session.value?.cookie.orEmpty())
        return true
    }

    /** 播到结尾时播放器自己进了预加载的下一期，把队列下标对齐过去。 */
    private fun adoptPlayingPodcastItem(mediaItem: MediaItem?) {
        val id = mediaItem?.mediaId?.toLongOrNull() ?: return
        if (!isPodcastTrack(id)) return
        val ui = _ui.value
        if (ui.currentTrack?.id == id) return
        val index = ui.queue.indexOfFirst { it.id == id }
        if (index < 0) return
        val track = ui.queue[index]
        rememberShuffleStep(index)
        listenReporter.flushIfTrackChanged(track.id)
        _ui.update {
            it.copy(
                index = index,
                loadPending = false,
                buffering = false,
                hasQueue = true,
                error = null,
                positionMs = 0L,
                durationMs = track.durationMs.coerceAtLeast(0L),
                playWhenReady = exoPlayer.playWhenReady,
            )
        }
        preloadedPodcastNextId = 0L
        trimPodcastPlaylistToCurrent()
        onTrackCommitted(track)
        refreshPeeksAndPrefetch()
        persistSnapshot()
        loadLyricsAsync(track, sessionRepository.session.value?.cookie.orEmpty())
    }

    private fun trimPodcastPlaylistToCurrent() {
        val current = exoPlayer.currentMediaItemIndex
        if (current > 0) exoPlayer.removeMediaItems(0, current)
    }

    private fun rememberShuffleStep(index: Int) {
        val fromIndex = _ui.value.index
        if (playbackMode == PlaybackMode.SHUFFLE &&
            fromIndex >= 0 &&
            fromIndex != index &&
            fromIndex in _ui.value.queue.indices
        ) {
            shuffleHistory.addLast(fromIndex)
            while (shuffleHistory.size > MAX_SHUFFLE_HISTORY) {
                shuffleHistory.removeFirst()
            }
        }
    }

    private fun isUnplayable(trackId: Long): Boolean {
        val until = unplayableUntil[trackId] ?: return false
        if (System.currentTimeMillis() >= until) {
            unplayableUntil.remove(trackId)
            return false
        }
        return true
    }

    private fun markUnplayable(trackId: Long) {
        unplayableUntil[trackId] = System.currentTimeMillis() + UNPLAYABLE_TTL_MS
        urlCache.remove(trackId)
        if (unplayableUntil.size > UNPLAYABLE_MAX) {
            unplayableUntil.entries
                .sortedBy { it.value }
                .take(unplayableUntil.size - UNPLAYABLE_MAX + 16)
                .map { it.key }
                .forEach { unplayableUntil.remove(it) }
        }
    }

    private fun clearPreparedIfTrack(trackId: Long) {
        val q = _ui.value.queue
        preparedShuffleNext?.let { idx ->
            if (q.getOrNull(idx)?.id == trackId) preparedShuffleNext = null
        }
        shuffleHistory.removeAll { q.getOrNull(it)?.id == trackId }
    }

    /** 只保留当前 + 邻曲的新鲜 URL；上一首切走后仍可作下一轮 prev。 */
    private fun pruneUrlCache(keep: Set<Long>) {
        val now = System.currentTimeMillis()
        urlCache.entries.removeAll { (id, cached) ->
            id !in keep || !cached.isFresh(now)
        }
    }

    private fun loadAndPlayIndex(
        idx: Int,
        isRetry: Boolean = false,
        resumeAtMs: Long = 0L,
        recordShuffleHistory: Boolean = false,
        resumePlayWhenReady: Boolean = true,
    ) {
        val track = _ui.value.queue.getOrNull(idx) ?: return
        if (refuseCloudDiskSwitch(_ui.value.currentTrack, track)) return
        loadPlayWhenReady = resumePlayWhenReady
        if (!isRetry && idx != _ui.value.index && sleepTimer?.onLeavingTrack() == true) {
            return
        }
        val nextQuality = audioQualityStore.current()
        if (sampleTrackId > 0L &&
            (sampleTrackId != track.id || sampleQuality != nextQuality.level)
        ) {
            flushSample()
        }
        listenReporter.flushIfTrackChanged(track.id)
        val livePrefs = realtimeCacheStore.current()
        if (livePrefs.liveDownloadEnabled) {
            realtimeCache.notifyRealtimePlayStarted(track.id, nextQuality)
        }
        if (!isRetry) {
            if (retryIndex != idx) {
                retryIndex = idx
                retryCount = 0
            }
        } else {
            retryCount++
            if (retryCount > MAX_RETRIES) {
                markUnplayable(track.id)
                postUnplayableNotice()
                advanceAfterFailure(idx)
                return
            }
        }
        val fromIndex = _ui.value.index
        if (recordShuffleHistory &&
            playbackMode == PlaybackMode.SHUFFLE &&
            fromIndex >= 0 &&
            fromIndex != idx &&
            fromIndex in _ui.value.queue.indices
        ) {
            shuffleHistory.addLast(fromIndex)
            while (shuffleHistory.size > MAX_SHUFFLE_HISTORY) {
                shuffleHistory.removeFirst()
            }
        }
        // 快切：取消旧曲加载，立即切到目标索引并只加载当前曲
        cancelLoads(keepPrefetch = false)
        // 切走后下一首预选作废，保证之后「下一首」重新随机
        preparedShuffleNext = null
        val startPos = resumeAtMs.coerceAtLeast(0L)
        val cachedLyrics = lyricRepository.peekPack(track.id)
        // 先标 loadPending 再暂停旧曲。否则 playWhenReady=false 会在旧曲、非加载态下发到一起听。
        _ui.update {
            it.copy(
                index = idx,
                loadPending = true,
                buffering = true,
                hasQueue = true,
                error = null,
                positionMs = startPos,
                durationMs = track.durationMs.coerceAtLeast(0L),
                isPlaying = false,
                playWhenReady = false,
            )
        }
        alignLyricsToPlayer()
        noteAudibleLyricPosition()
        // 切歌：只暂停旧曲，勿 stop/clearMediaItems —— 清空播放列表会拆掉 Media3 通知再重建，触发系统 FGS 警告
        exoPlayer.playWhenReady = false
        refreshPeeksAndPrefetch()
        if (radioActive) ensureRadioLookahead()
        val loadGen = track.id
        loadJob = scope.launch {
            val cookie = sessionRepository.session.value?.cookie.orEmpty()
            try {
                // 下载目录里的歌词先读进内存。播放器还停在上一首时不能写上界面，
                // 等媒体切过来，align 会从这份内存直接接上，离线也不再去联网。
                val localLyrics = exportedLyricPack(track)
                if (localLyrics != null) {
                    if (lyricsMayBindTo(track.id)) {
                        _ui.update { it.withLyricPack(localLyrics, track.id) }
                    }
                } else if (cachedLyrics == null ||
                    cachedLyrics.original.isEmpty() ||
                    !cachedLyrics.translationResolved
                ) {
                    val diskOrNet = lyricRepository.loadBestEffort(track.id, cookie, track)
                    if (diskOrNet.original.isNotEmpty() && lyricsMayBindTo(track.id)) {
                        _ui.update { it.withLyricPack(diskOrNet, track.id) }
                    }
                }
                // 已被更新的快切目标取代则放弃
                if (_ui.value.currentTrack?.id != loadGen) return@launch
                // 重试时强制重新解析；否则可命中邻曲预热缓存
                val cached = if (isRetry) {
                    null
                } else {
                    urlCache[track.id]?.takeIf { it.isFresh() }?.url
                }
                if (isRetry) urlCache.remove(track.id)
                val url = cached ?: resolvePlayUrl(track, cookie, notifyUnlock = true)?.also {
                    urlCache[track.id] = CachedUrl(it, System.currentTimeMillis())
                }
                if (_ui.value.currentTrack?.id != loadGen) return@launch
                if (url.isNullOrBlank()) {
                    if (!hasLocalAudio(track) && !context.isNetworkOnline()) {
                        _ui.update {
                            it.copy(
                                loadPending = false,
                                buffering = false,
                                isPlaying = false,
                                playWhenReady = false,
                            )
                        }
                        return@launch
                    }
                    markUnplayable(track.id)
                    postUnplayableNotice()
                    advanceAfterFailure(idx)
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    if (_ui.value.currentTrack?.id != loadGen) return@withContext
                    // 直接替换当前 MediaItem，通知原地更新，不经历「无曲目 → 撤通知」
                    preloadedPodcastNextId = 0L
                    exoPlayer.setMediaItem(buildMediaItem(track, url), startPos)
                    applyRepeatMode()
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = resumePlayWhenReady
                }
                if (_ui.value.currentTrack?.id != loadGen) return@launch
                if (!isRetry && resumePlayWhenReady) {
                    onTrackCommitted(track)
                    maybeNoticeCacheAccel(track, url)
                }
                persistSnapshot()
                val needOnlineLyrics = localLyrics == null ||
                    (localLyrics.wordOriginal.isEmpty() && context.isNetworkOnline())
                if (needOnlineLyrics) {
                    loadLyricsAsync(track, cookie)
                }
            } catch (e: Exception) {
                if (_ui.value.currentTrack?.id != loadGen) return@launch
                Log.w(TAG, "loadAndPlayIndex failed", e)
                if (!context.isNetworkOnline()) {
                    _ui.update {
                        it.copy(
                            loadPending = false,
                            buffering = false,
                            isPlaying = false,
                            playWhenReady = false,
                        )
                    }
                    return@launch
                }
                markUnplayable(track.id)
                postUnplayableNotice()
                advanceAfterFailure(idx)
            }
        }
    }

    /** 右上角短通知 + 唤醒底部控件；3 秒后自动清除。 */
    private fun postUnplayableNotice() {
        val track = _ui.value.currentTrack
        Log.w(
            "ZMusicSource",
            "skip unplayable id=${track?.id} name=${track?.name} platform=${platformStore.current.id}",
        )
        val token = System.currentTimeMillis()
        noticeJob?.cancel()
        _ui.update {
            it.copy(
                error = null,
                notice = PlaybackNotice(token = token, message = t("该歌曲不可播放")),
                transportWakeToken = it.transportWakeToken + 1,
                loadPending = true,
                buffering = true,
            )
        }
        noticeJob = scope.launch {
            delay(NOTICE_VISIBLE_MS)
            _ui.update { cur ->
                if (cur.notice?.token == token) cur.copy(notice = null) else cur
            }
        }
    }

    private fun advanceAfterFailure(failedIndex: Int) {
        val failedId = _ui.value.queue.getOrNull(failedIndex)?.id
        if (failedId != null) markUnplayable(failedId)
        when (playbackMode) {
            PlaybackMode.ORDER -> {
                val ni = nextPlayableIndex(failedIndex, wrap = !radioActive)
                if (ni != null) {
                    loadAndPlayIndex(
                        ni,
                        recordShuffleHistory = false,
                        resumePlayWhenReady = loadPlayWhenReady,
                    )
                    if (radioActive) ensureRadioLookahead()
                } else if (radioActive) {
                    pendingFmAdvance = true
                    ensureRadioLookahead()
                } else {
                    _ui.update { it.copy(loadPending = false, isPlaying = false, playWhenReady = false, buffering = false) }
                }
            }
            PlaybackMode.SHUFFLE -> {
                preparedShuffleNext = null
                val ni = nextPlayableIndex(failedIndex)
                if (ni != null) {
                    loadAndPlayIndex(
                        ni,
                        recordShuffleHistory = false,
                        resumePlayWhenReady = loadPlayWhenReady,
                    )
                } else {
                    _ui.update { it.copy(loadPending = false, isPlaying = false, playWhenReady = false, buffering = false) }
                }
            }
            PlaybackMode.REPEAT_ONE -> {
                if (retryCount <= MAX_RETRIES) {
                    loadAndPlayIndex(
                        failedIndex,
                        isRetry = true,
                        resumePlayWhenReady = loadPlayWhenReady,
                    )
                } else {
                    _ui.update { it.copy(loadPending = false, isPlaying = false, playWhenReady = false, buffering = false) }
                }
            }
        }
    }

    private val fallbackArtworkData: ByteArray by lazy {
        // 预读 256px RGBA PNG；禁止用过大原图塞进 MediaMetadata
        context.resources.openRawResource(R.drawable.ic_notification_artwork).use { it.readBytes() }
    }

    private fun buildMediaItem(track: TrackRow, url: String): MediaItem {
        val cover = track.coverUrl?.takeIf { it.isNotBlank() }
        val injected = com.kite.zmusic.plugin.PluginHostRuntime.getData("chrome/notification") as? Map<*, *>
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(injected?.get("title") as? String ?: track.name)
            .setArtist(injected?.get("artists") as? String ?: track.artists)
            .setAlbumTitle(track.album)
        if (cover != null) {
            metaBuilder.setArtworkUri(Uri.parse(cover))
        } else {
            metaBuilder.setArtworkData(
                fallbackArtworkData,
                MediaMetadata.PICTURE_TYPE_FRONT_COVER,
            )
        }
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(url)
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    private fun lyricsMayBindTo(trackId: Long): Boolean = LyricPlaybackAlign.mayBindLyrics(
        playingTrackId = LyricPlaybackAlign.playingTrackId(exoPlayer.currentMediaItem?.mediaId),
        queueTrackId = _ui.value.currentTrack?.id ?: 0L,
        lyricTargetId = trackId,
    )

    /** 播放器曲目已经换了，而界面歌词还是另一首时，立刻换成正在响的那首。 */
    private fun alignLyricsToPlayer() {
        val playingId = LyricPlaybackAlign.playingTrackId(exoPlayer.currentMediaItem?.mediaId)
        if (!LyricPlaybackAlign.needsRepair(playingId, _ui.value.lyricTrackId)) return
        val known = _ui.value.queue.any { it.id == playingId } || _ui.value.currentTrack?.id == playingId
        if (!LyricPlaybackAlign.shouldReplaceLyrics(playingId, _ui.value.lyricTrackId, known)) return
        val track = _ui.value.queue.firstOrNull { it.id == playingId }
            ?: _ui.value.currentTrack?.takeIf { it.id == playingId }
            ?: return
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val cached = lyricRepository.peekPack(playingId)?.takeIf { it.original.isNotEmpty() }
        if (cached != null) {
            _ui.update { cur ->
                if (!LyricPlaybackAlign.needsRepair(playingId, cur.lyricTrackId)) cur
                else cur.withLyricPack(cached, playingId).copy(lyricPositionMs = pos)
            }
            if (!cached.translationResolved) {
                val cookie = sessionRepository.session.value?.cookie.orEmpty()
                loadLyricsAsync(track, cookie)
            }
            return
        }
        _ui.update { cur ->
            if (!LyricPlaybackAlign.needsRepair(playingId, cur.lyricTrackId)) cur
            else cur.clearLyricsFor(playingId).copy(lyricPositionMs = pos)
        }
        val cookie = sessionRepository.session.value?.cookie.orEmpty()
        loadLyricsAsync(track, cookie)
    }

    /** 进度条已切走时，歌词进度继续跟还在响的那一首，不跟进度条。 */
    private fun noteAudibleLyricPosition() {
        val playingId = LyricPlaybackAlign.playingTrackId(exoPlayer.currentMediaItem?.mediaId)
        val ui = _ui.value
        if (playingId <= 0L || ui.lyricTrackId != playingId) return
        if (ui.currentTrack?.id == playingId) return
        val st = exoPlayer.playbackState
        if (st == Player.STATE_IDLE || st == Player.STATE_ENDED) return
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        if (pos == ui.lyricPositionMs) return
        _ui.update { cur ->
            if (cur.lyricTrackId == playingId && cur.currentTrack?.id != playingId) {
                cur.copy(lyricPositionMs = pos)
            } else {
                cur
            }
        }
    }

    /** 下载目录的歌词。读到就放进内存，供切歌对齐使用。 */
    private suspend fun exportedLyricPack(track: TrackRow): LyricPack? {
        val hit = downloadAccelIndex.exportedHit(track.id)
        val lyricUri = track.localLyricUri ?: hit?.lyricUri
        val transUri = track.localTransLyricUri ?: hit?.transLyricUri
        if (lyricUri.isNullOrBlank() && transUri.isNullOrBlank()) return null
        val pack = lyricRepository.loadFromLocalUris(lyricUri, transUri)
        if (pack.original.isEmpty()) return null
        lyricRepository.remember(track.id, pack)
        return pack
    }

    /**
     * 本机词优先。在线且还没有逐字歌词时再向接口补一次；
     * 接口失败则留着已经读到的本机词。
     */
    private suspend fun lyricPackFor(track: TrackRow, cookie: String): LyricPack {
        val local = exportedLyricPack(track)
        if (local != null && (!context.isNetworkOnline() || local.wordOriginal.isNotEmpty())) {
            return local
        }
        val net = lyricRepository.loadBestEffort(track.id, cookie, track)
        return if (net.original.isNotEmpty()) net else local ?: net
    }

    private fun loadLyricsAsync(track: TrackRow, cookie: String) {
        if (lyricJob?.isActive == true && lyricLoadFor == track.id) return
        lyricJob?.cancel()
        lyricLoadFor = track.id
        lyricJob = scope.launch {
            val pack = lyricPackFor(track, cookie)
            if (pack.original.isEmpty()) {
                _ui.update { cur ->
                    if (cur.lyricTrackId == track.id && cur.lyricLines.isEmpty()) {
                        cur.copy(lyricMissing = true)
                    } else {
                        cur
                    }
                }
                return@launch
            }
            if (!lyricsMayBindTo(track.id)) return@launch
            _ui.update { cur ->
                if (!lyricsMayBindTo(track.id)) cur
                else cur.withLyricPack(pack, track.id)
            }
        }
    }

    private fun ensureRadioLookahead() {
        if (!radioActive) return
        if (fmHydrateJob?.isActive == true) return
        val remaining = _ui.value.queue.size - _ui.value.index - 1
        if (remaining >= FM_AHEAD && !fmKickExtra) return
        fmHydrateJob = scope.launch { hydrateRadioLookahead() }
    }

    private suspend fun hydrateRadioLookahead() {
        var requests = 0
        while (currentCoroutineContext().isActive && radioActive && requests < FM_MAX_REQUESTS) {
            val remaining = _ui.value.queue.size - _ui.value.index - 1
            if (remaining >= FM_AHEAD) break
            val batch = fetchRadioBatch()
            requests++
            if (batch.isEmpty()) break
            if (!appendRadioTracks(batch)) break
        }
        if (currentCoroutineContext().isActive && radioActive && requests < FM_MAX_REQUESTS) {
            val extra = fetchRadioBatch()
            requests++
            if (extra.isNotEmpty()) appendRadioTracks(extra)
        }
        fmKickExtra = false
        refreshPeeksAndPrefetch()
        if (pendingFmAdvance && radioActive) {
            val ni = nextPlayableIndex(_ui.value.index)
            if (ni != null) {
                pendingFmAdvance = false
                loadAndPlayIndex(ni, recordShuffleHistory = false)
            }
        }
    }

    private fun appendRadioTracks(tracks: List<TrackRow>): Boolean {
        if (!radioActive || tracks.isEmpty()) return false
        val seen = _ui.value.queue.mapTo(HashSet()) { it.id }
        val extra = tracks.filter { it.id > 0L && seen.add(it.id) }
        if (extra.isEmpty()) return false
        _ui.update { it.copy(queue = it.queue + extra) }
        persistSnapshot()
        return true
    }

    private suspend fun fetchRadioBatch(): List<TrackRow> = when {
        sceneActive -> fetchSceneBatch()
        intelligenceActive -> fetchIntelligenceBatch()
        else -> fetchPersonalFmBatch()
    }

    private suspend fun fetchSceneBatch(): List<TrackRow> {
        val id = sceneId?.trim().orEmpty()
        if (id.isEmpty() || platformStore.current != MusicPlatform.QISHUI) return emptyList()
        return runCatching { qishui.sceneTracks(id, first = false) }.getOrDefault(emptyList())
    }

    private suspend fun fetchIntelligenceBatch(
        songId: Long = _ui.value.currentTrack?.id ?: 0L,
        playlistId: Long = _ui.value.sourcePlaylistId ?: 0L,
        startSongId: Long = songId,
    ): List<TrackRow> {
        val cookie = sessionRepository.session.value?.cookie.orEmpty()
        if (cookie.isBlank() || songId <= 0L || playlistId <= 0L) return emptyList()
        return runCatching {
            val json = withContext(Dispatchers.IO) {
                userClient.playmodeIntelligenceList(
                    songId = songId,
                    playlistId = playlistId,
                    cookie = cookie,
                    startSongId = startSongId,
                )
            }
            NcmHomeParse.intelligenceTracks(json)
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchPersonalFmBatch(): List<TrackRow> {
        val cookie = sessionRepository.session.value?.cookie.orEmpty()
        if (cookie.isBlank()) return emptyList()
        return runCatching {
            val json = withContext(Dispatchers.IO) {
                userClient.personalFm(cookie, fmModeStore.current())
            }
            NcmHomeParse.personalFmTracks(json)
        }.getOrDefault(emptyList())
    }

    private fun cancelLoads(keepPrefetch: Boolean = false) {
        loadJob?.cancel()
        lyricJob?.cancel()
        errorRetryJob?.cancel()
        if (!keepPrefetch) prefetchJob?.cancel()
        persistentFocus.snapVolume()
    }

    private fun persistSnapshot() {
        val s = _ui.value
        if (s.hasQueue && s.queue.isNotEmpty()) stateStore.save(s)
    }

    private fun reloadCurrentForQuality() {
        urlCache.clear()
        retryCount = 0
        val idx = _ui.value.index
        if (!_ui.value.hasQueue || idx !in _ui.value.queue.indices) return
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L).let { cur ->
            if (cur > 0L) cur else _ui.value.positionMs
        }
        val play = exoPlayer.playWhenReady || _ui.value.playWhenReady
        loadAndPlayIndex(
            idx = idx,
            isRetry = false,
            resumeAtMs = pos,
            resumePlayWhenReady = play,
        )
    }

    private fun switchCurrentToLocalIfNeeded(map: Map<Long, DownloadAccelHit>) {
        val ui = _ui.value
        val track = ui.currentTrack ?: return
        val local = map[track.id]?.audioUri ?: return
        urlCache[track.id] = CachedUrl(local, System.currentTimeMillis())
        val playing = exoPlayer.currentMediaItem?.localConfiguration?.uri?.toString()
        if (playing == local) {
            if (exoPlayer.playWhenReady || ui.playWhenReady) {
                maybeNoticeCacheAccel(track, local)
            }
        }
        // 这首正在播时不要换成本地文件：setMediaItem 会打断正在出声的解码器。
    }

    private fun switchCurrentToRealtimeCacheIfNeeded() {
        val ui = _ui.value
        val track = ui.currentTrack ?: return
        val local = realtimeCache.playUri(track.id, audioQualityStore.current()) ?: return
        urlCache[track.id] = CachedUrl(local, System.currentTimeMillis())
        // 只记下缓存地址，当前这条在线流继续播；下次进这首再走本地。
    }

    private fun sampleTick(
        playing: Boolean,
        track: TrackRow?,
        durationMs: Long,
        quality: AudioQuality,
        positionMs: Long,
    ) {
        val prefs = realtimeCacheStore.current()
        if (!prefs.enabled || !prefs.mode.available) {
            discardSample()
            return
        }
        val id = track?.id ?: 0L
        if (id <= 0L) {
            flushSample()
            return
        }
        val q = quality.level
        val wrapped = sampleTrackId == id &&
            sampleQuality == q &&
            sampleLastPos > 0L &&
            durationMs > 0L &&
            sampleLastPos > durationMs * 3 / 4 &&
            positionMs < durationMs / 10 &&
            sampleListenedMs >= 1_000L
        if (wrapped || sampleTrackId != id || sampleQuality != q) {
            if (wrapped || sampleTrackId > 0L) flushSample()
            sampleTrackId = id
            sampleQuality = q
            sampleListenedMs = 0L
            sampleDurationMs = durationMs.coerceAtLeast(0L)
            sampleStartedAt = System.currentTimeMillis()
            sampleAccumAt = 0L
            sampleLastPos = positionMs
        }
        if (durationMs > sampleDurationMs) sampleDurationMs = durationMs
        sampleLastPos = positionMs
        if (playing && prefs.liveDownloadEnabled) {
            realtimeCache.notifyRealtimePlayStarted(id, quality)
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (playing) {
            if (sampleAccumAt > 0L) {
                sampleListenedMs += (now - sampleAccumAt).coerceIn(0L, 500L)
            }
            sampleAccumAt = now
        } else {
            sampleAccumAt = 0L
        }
    }

    private fun flushSample() {
        val id = sampleTrackId
        val quality = sampleQuality
        val listened = sampleListenedMs
        val duration = sampleDurationMs
        val started = sampleStartedAt
        val mode = realtimeCacheStore.current().mode
        discardSample()
        if (id <= 0L || quality.isBlank()) return
        val q = AudioQuality.fromLevel(quality)
        if (mode == RealtimeCacheMode.Realtime) {
            realtimeCache.notifyRealtimePlayEnded(id, q, listened, duration)
            return
        }
        if (mode == RealtimeCacheMode.Aggressive) {
            realtimeCache.resetAggressiveListenSession()
            return
        }
        if (listened < 200L) return
        realtimeCache.recordSession(
            trackId = id,
            quality = q,
            listenedMs = listened,
            durationMs = duration,
            startedAt = if (started > 0L) started else System.currentTimeMillis() - listened,
            endedAt = System.currentTimeMillis(),
        )
    }

    private fun discardSample() {
        sampleTrackId = 0L
        sampleQuality = ""
        sampleListenedMs = 0L
        sampleDurationMs = 0L
        sampleStartedAt = 0L
        sampleAccumAt = 0L
        sampleLastPos = -1L
    }

    private fun maybeNoticeCacheAccel(track: TrackRow, playUrl: String) {
        if (!downloadAccelStore.current()) {
            accelNoticeTrackId = 0L
            return
        }
        val local = downloadAccelIndex.audioUri(track.id)
        if (local.isNullOrBlank() || playUrl != local) {
            accelNoticeTrackId = 0L
            return
        }
        if (accelNoticeTrackId == track.id) return
        accelNoticeTrackId = track.id
        val cover = track.coverUrl ?: downloadAccelIndex.lookup(track.id)?.coverUri
        context.showIslandNotice(t("此歌曲已进行缓存加速"), cover)
    }

    private fun hasLocalAudio(track: TrackRow): Boolean =
        realtimeCache.playUri(track.id, audioQualityStore.current()) != null ||
            !track.localAudioUri.isNullOrBlank() ||
            downloadAccelIndex.audioUri(track.id) != null

    /**
     * FL Studio 舞台离线拆解要用的音频地址。当前这首和后面预拆的几首都走这里。
     * 本机缓存、正在播的那条、音源短缓存优先；都没有才现解析一次（不发解锁提示）。
     *
     * 播放器和音源缓存都只能在主线程读，调用方可能在后台线程，所以这里切回去取。
     */
    suspend fun audioUriForAnalysis(trackId: Long): String? {
        val track = _ui.value.queue.firstOrNull { it.id == trackId }
        if (track == null) {
            Log.w(TAG, "analysis uri: track $trackId not in queue")
            return null
        }
        val fromPlayer = withContext(Dispatchers.Main.immediate) {
            val local = realtimeCache.playUri(track.id, audioQualityStore.current())
                ?: track.localAudioUri?.takeIf { it.isNotBlank() }
                ?: downloadAccelIndex.audioUri(track.id)
            if (!local.isNullOrBlank()) return@withContext local
            val playing = exoPlayer.currentMediaItem
            val playingUri = if (playing?.mediaId == track.id.toString()) {
                playing.localConfiguration?.uri?.toString()
            } else {
                null
            }
            playingUri?.takeIf { it.isNotBlank() }
                ?: urlCache[track.id]?.takeIf { it.isFresh() }?.url?.takeIf { it.isNotBlank() }
        }
        if (!fromPlayer.isNullOrBlank()) return fromPlayer
        val cookie = sessionRepository.session.value?.cookie.orEmpty()
        val resolved = resolvePlayUrl(track, cookie, notifyUnlock = false)
        if (!resolved.isNullOrBlank()) {
            withContext(Dispatchers.Main.immediate) {
                urlCache[track.id] = CachedUrl(resolved, System.currentTimeMillis())
            }
        } else {
            Log.w(TAG, "analysis uri: unresolved track=$trackId")
        }
        return resolved
    }

    private suspend fun resolvePlayUrl(
        track: TrackRow,
        cookie: String,
        notifyUnlock: Boolean,
    ): String? {
        realtimeCache.playUri(track.id, audioQualityStore.current())?.let { return it }
        track.localAudioUri?.takeIf { it.isNotBlank() }?.let { return it }
        downloadAccelIndex.audioUri(track.id)?.let { return it }
        if (track.id <= 0L) return null
        if (!context.isNetworkOnline()) return null
        if (platformStore.current == MusicPlatform.QISHUI) {
            return runCatching { qishui.playUrl(track.id) }
                .onFailure { Log.e("ZMusicSource", "qishui play failed id=${track.id}", it) }
                .getOrNull()
        }
        if (platformStore.current != MusicPlatform.NETEASE) {
            return customPlaySource.musicUrl(platformStore.current, track, audioQualityStore.current())
        }
        // 「解灰+免VIP」统一在解析层收口：官方给整曲就直接用（有会员的账号走这条，零额外开销），
        // 官方只给试听或没给地址时才换源。这里只负责把开关意图传下去并给出提示。
        val resolved = runCatching {
            PlayUrlResolver.resolveTrack(
                userClient = userClient,
                trackId = track.id,
                cookie = cookie,
                quality = audioQualityStore.current(),
                allowUnblock = privacyStore.songUnlockGrayEnabled(),
            )
        }.onFailure { Log.w(TAG, "resolvePlayUrl failed id=${track.id}", it) }
            .getOrNull()
            ?: return null
        if (resolved.unlocked && notifyUnlock) {
            withContext(Dispatchers.Main) {
                context.showIslandNotice(t("已对此歌曲成功解灰"), track.coverUrl)
            }
        }
        return resolved.url
    }

    private fun pickShuffle(current: Int, size: Int): Int {
        if (size <= 1) return current
        var n = current
        while (n == current) n = Random.nextInt(0, size)
        return n
    }

    private fun ncmPlayMode(mode: PlaybackMode, radio: Boolean): String = when {
        radio -> "fm"
        mode == PlaybackMode.SHUFFLE -> "random"
        mode == PlaybackMode.REPEAT_ONE -> "single_loop"
        else -> "list_loop"
    }

    private fun canSeekNext(): Boolean {
        val i = _ui.value.index
        if (!_ui.value.hasQueue || i < 0) return false
        if (radioActive) return true
        return nextPlayableIndex(i, wrap = true) != null
    }

    private inner class QueueAwarePlayer(player: ExoPlayer) : ForwardingPlayer(player) {
        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands()
                .buildUpon()
                .add(COMMAND_SEEK_TO_NEXT)
                .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(COMMAND_SEEK_TO_PREVIOUS)
                .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .build()

        override fun isCommandAvailable(command: @Player.Command Int): Boolean = when (command) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> canSeekNext()
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
                _ui.value.hasQueue && _ui.value.index >= 0
            else -> super.isCommandAvailable(command)
        }

        override fun seekToNext() = skipNext()
        override fun seekToNextMediaItem() = skipNext()
        override fun seekToPrevious() = skipPrevious()
        override fun seekToPreviousMediaItem() = skipPrevious()
        override fun hasNextMediaItem(): Boolean = canSeekNext()
        override fun hasPreviousMediaItem(): Boolean = _ui.value.hasQueue && _ui.value.index >= 0
    }

    private data class CachedUrl(val url: String, val atMs: Long) {
        fun isFresh(now: Long = System.currentTimeMillis()) = now - atMs < URL_TTL_MS
    }

    companion object {
        private const val TAG = "PlaylistCoordinator"
        private const val MAX_RETRIES = 2
        private const val NOTICE_VISIBLE_MS = 3_000L
        private const val URL_TTL_MS = 10 * 60 * 1000L
        private const val UNPLAYABLE_TTL_MS = 15 * 60 * 1000L
        private const val UNPLAYABLE_MAX = 64
        private const val MAX_SHUFFLE_HISTORY = 64
        private const val FM_AHEAD = 4
        private const val FM_MAX_REQUESTS = 8
    }
}
