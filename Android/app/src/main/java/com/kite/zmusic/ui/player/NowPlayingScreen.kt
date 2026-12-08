package com.kite.zmusic.ui.player

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.LandscapePlayerPageType
import com.kite.zmusic.data.PlayerDisplayPrefs
import com.kite.zmusic.data.PlayerDisplayPrefsStore
import com.kite.zmusic.data.PortraitPlayerMode
import com.kite.zmusic.data.PlaylistTrackLoader
import com.kite.zmusic.data.TrackArtist
import com.kite.zmusic.i18n.t
import com.kite.zmusic.playback.PlaybackUiState
import com.kite.zmusic.plugin.PluginHostRuntime
import com.kite.zmusic.plugin.PluginLookPresent
import com.kite.zmusic.ui.common.dismissSoftwareImeIfAwake
import com.kite.zmusic.ui.common.hideSoftwareIme
import com.kite.zmusic.ui.common.isSoftwareImeVisible
import com.kite.zmusic.ui.common.rememberNetworkOnline
import com.kite.zmusic.ui.community.rememberCommunityLoginOpener
import com.kite.zmusic.ui.notice.showIslandNotice
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun NowPlayingScreen(
    state: PlaybackUiState,
    isLandscape: Boolean,
    onDismiss: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onCyclePlaybackMode: () -> Unit,
    modifier: Modifier = Modifier,
    onPlayInsertSong: (Long) -> Unit = {},
    onOpenPlaylist: (Long, String, String?) -> Unit = { _, _, _ -> },
    onOpenAlbum: (Long, String, String?) -> Unit = { _, _, _ -> },
    onOpenArtist: (() -> Unit)? = null,
    onOpenPortraitArtist: (TrackArtist) -> Unit = {},
    onOpenUser: (Long, String, String?) -> Unit = { _, _, _ -> },
    onPlayQueueIndex: (Int) -> Unit = {},
    onMoveQueue: (from: Int, to: Int) -> Unit = { _, _ -> },
    /** 竖屏评论打开时挂起曲末自动下一首 */
    onHoldAutoAdvanceChange: (Boolean) -> Unit = {},
    /** 横屏额外左侧 inset（本页已无 Dock，通常为 0） */
    landscapeStartInset: Dp = 0.dp,
) {
    val track = state.currentTrack ?: return
    val sliderDraggingState = remember { mutableStateOf(false) }
    var sliderDragging by sliderDraggingState
    val sliderValueState = remember { mutableFloatStateOf(0f) }
    var sliderValue by sliderValueState

    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val online = rememberNetworkOnline()
    val onlineNow = rememberUpdatedState(online)
    val displayPrefsStore = remember { PlayerDisplayPrefsStore(context) }
    var displayPrefs by remember { mutableStateOf(displayPrefsStore.load()) }
    var displayPrefsSaveJob by remember { mutableStateOf<Job?>(null) }
    val displayPrefsLatest by rememberUpdatedState(displayPrefs)
    // 竖屏设置独立持久化，与横屏互不覆盖
    val portraitDisplayPrefsStore = remember {
        PlayerDisplayPrefsStore(context, PlayerDisplayPrefsStore.PREFS_PORTRAIT)
    }
    var portraitDisplayPrefs by remember { mutableStateOf(portraitDisplayPrefsStore.load()) }
    var portraitDisplayPrefsSaveJob by remember { mutableStateOf<Job?>(null) }
    val portraitDisplayPrefsLatest by rememberUpdatedState(portraitDisplayPrefs)
    val prefsPersistScope = rememberCoroutineScope()
    // 滑条拖动只改内存态；磁盘防抖写入，避免澎湃等机型高频 apply 损坏偏好导致无法再进
    fun updateDisplayPrefs(next: PlayerDisplayPrefs) {
        val sanitized = next.sanitized()
        displayPrefs = sanitized
        displayPrefsSaveJob?.cancel()
        displayPrefsSaveJob = prefsPersistScope.launch {
            delay(200)
            displayPrefsStore.save(sanitized)
        }
    }
    fun flushDisplayPrefs() {
        displayPrefsSaveJob?.cancel()
        displayPrefsSaveJob = null
        displayPrefsStore.save(displayPrefsLatest)
    }
    fun updatePortraitDisplayPrefs(next: PlayerDisplayPrefs) {
        val sanitized = next.sanitized()
        portraitDisplayPrefs = sanitized
        portraitDisplayPrefsSaveJob?.cancel()
        portraitDisplayPrefsSaveJob = prefsPersistScope.launch {
            delay(200)
            portraitDisplayPrefsStore.save(sanitized)
        }
    }
    fun flushPortraitDisplayPrefs() {
        portraitDisplayPrefsSaveJob?.cancel()
        portraitDisplayPrefsSaveJob = null
        portraitDisplayPrefsStore.save(portraitDisplayPrefsLatest)
    }
    DisposableEffect(Unit) {
        onDispose {
            flushDisplayPrefs()
            flushPortraitDisplayPrefs()
        }
    }
    LaunchedEffect(Unit) {
        var first = true
        com.kite.zmusic.data.PlayerDisplayPrefsStore.saved.collect {
            if (first) {
                first = false
                return@collect
            }
            displayPrefs = displayPrefsStore.load()
            portraitDisplayPrefs = portraitDisplayPrefsStore.load()
        }
    }
    val keepScreenOn = when {
        isLandscape -> displayPrefs.keepScreenOn
        portraitDisplayPrefs.portraitPlayerMode == PortraitPlayerMode.Dream ->
            portraitDisplayPrefs.dreamKeepScreenOn
        else -> portraitDisplayPrefs.keepScreenOn
    }
    val playerView = LocalView.current
    val activity = LocalActivity.current
    // 播放页每次挂载：再监测一次 IME（横竖屏共用同一入口）。
    LaunchedEffect(Unit) {
        fun dismissIfAwake() {
            dismissSoftwareImeIfAwake(
                playerView,
                activity,
                hideComposeKeyboard = { keyboard?.hide() },
                clearComposeFocus = { focusManager.clearFocus(force = true) },
            )
        }
        dismissIfAwake()
        delay(48)
        dismissIfAwake()
        delay(160)
        if (isSoftwareImeVisible(playerView) ||
            playerView.findFocus() != null ||
            activity?.currentFocus != null
        ) {
            keyboard?.hide()
            focusManager.clearFocus(force = true)
            hideSoftwareIme(playerView, activity)
        }
    }
    DisposableEffect(keepScreenOn, playerView) {
        val previous = playerView.keepScreenOn
        if (keepScreenOn) {
            playerView.keepScreenOn = true
        }
        onDispose {
            playerView.keepScreenOn = previous
        }
    }

    val app = context.applicationContext as ZMusicApplication
    val audioQuality by app.audioQualityStore.quality.collectAsStateWithLifecycle()
    val workshopAuth by app.workshopAuthStore.session.collectAsStateWithLifecycle()
    val listenUi by app.listenTogether.ui.collectAsStateWithLifecycle()
    val communityQr = rememberCommunityLoginOpener(
        onPlaySong = onPlayInsertSong,
    )
    var queueDemand by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.sourcePlaylistId) { queueDemand = 0 }
    fun needQueueThrough(index: Int) {
        val want = index + PlaylistTrackLoader.PAGE + 8
        if (want > queueDemand) queueDemand = want
    }
    PlaylistQueueHydrator(
        playlistId = state.sourcePlaylistId,
        currentIndex = state.index,
        loadedCount = state.queue.size,
        demandMinCount = queueDemand,
    )
    val likedRepo = app.likedPlaylistRepository
    // 首帧即读缓存，避免切歌先闪「未喜欢」
    var trackLiked by remember(track.id) {
        mutableStateOf(likedRepo.isLiked(track.id) ?: false)
    }

    LaunchedEffect(track.id) {
        fun paintFromCache() {
            val liked = likedRepo.isLiked(track.id)
            if (liked != null) {
                trackLiked = liked
            } else {
                val session = app.sessionRepository.session.value
                if (session == null || session.isGuest) trackLiked = false
            }
        }
        paintFromCache()
        launch {
            likedRepo.snapshot.collect { paintFromCache() }
        }
        launch {
            likedRepo.likeStatus.collect { paintFromCache() }
        }
        likedRepo.prefetchLikeStatuses(listOf(track))
    }

    fun toggleTrackLike() {
        val session = app.sessionRepository.session.value
        if (session == null || session.isGuest || session.cookie.isBlank()) {
            context.showIslandNotice(t("请先登录"))
            return
        }
        val likedTrack = track
        val next = !trackLiked
        trackLiked = next
        likedRepo.applyLocalLike(likedTrack, liked = next)
        likedRepo.submitLike(likedTrack, next, session.cookie)
    }

    val lyricSeekHoldState = remember { mutableLongStateOf(-1L) }
    var lyricSeekHoldMs by lyricSeekHoldState
    val lyricSeekFromState = remember { mutableLongStateOf(-1L) }
    var lyricSeekFromMs by lyricSeekFromState
    val lyricClockNow by rememberUpdatedState(state.lyricClockMs())
    // 歌词页切歌不收起：歌词在页内整屏滚成新歌
    LaunchedEffect(track.id) {
        sliderDragging = false
        lyricSeekHoldMs = -1L
    }
    // 松手后播放器要过一两帧才报出新位置，歌词先停在落点，免得回闪到旧句。
    LaunchedEffect(lyricSeekHoldMs) {
        val target = lyricSeekHoldMs
        if (target < 0L) return@LaunchedEffect
        val from = lyricSeekFromMs
        withTimeoutOrNull(2_500L) {
            snapshotFlow { lyricClockNow }.first { pos ->
                pos in (target - 250L)..(target + 1_200L) &&
                    (abs(pos - from) > 250L || abs(target - from) <= 250L)
            }
        }
        lyricSeekHoldMs = -1L
    }

    val seekClock = rememberSeekDisplayClock(
        trackId = track.id,
        positionMs = state.positionMs,
        durationMs = state.durationMs,
        loadPending = state.loadPending,
        seeking = sliderDragging,
        scrubPositionMs = sliderValue.toLong(),
    )
    val duration = seekClock.durationMs
    val seekDisplayPos = seekClock.positionMs
    val displayPos = if (sliderDragging) sliderValue.toLong() else seekDisplayPos
    val lyricOnTrack = state.lyricTrackId <= 0L || state.lyricTrackId == track.id
    val lyricPos = when {
        sliderDragging && lyricOnTrack -> sliderValue.toLong()
        lyricSeekHoldMs >= 0L && lyricOnTrack -> lyricSeekHoldMs
        else -> state.lyricClockMs()
    }
    // 歌词选择抽到小函数：避免在超大 Composable 里混用 List/Boolean 的 remember key（ART VerifyError）
    val lyricBundle = rememberDisplayLyrics(
        state = state,
        portraitPrefs = portraitDisplayPrefs,
    )
    val lyricLines = lyricBundle.lines
    val lyricCompanions = lyricBundle.companions

    // 下滑退出阈值：交给竖/横屏 body 的空白手势识别
    val dismissSwipeThresholdPx = with(LocalDensity.current) {
        (if (isLandscape) 120.dp else 112.dp).toPx()
    }
    // Animatable：连点开关会取消上一跳，从当前强度反向；时长按剩余路程缩放，打断可预测
    val rainOn = PluginLookPresent.atmosphereRain(displayPrefs.rainNightEnabled) &&
        !(isLandscape && displayPrefs.landscapePageType.displayed() != LandscapePlayerPageType.Focus)
    val rainProgress = remember {
        Animatable(if (rainOn) 1f else 0f)
    }
    LaunchedEffect(rainOn) {
        val target = if (rainOn) 1f else 0f
        val distance = kotlin.math.abs(target - rainProgress.value).coerceIn(0f, 1f)
        val durationMs = (1_100f * distance).toInt().coerceIn(280, 1_100)
        rainProgress.animateTo(
            targetValue = target,
            animationSpec = tween(
                durationMillis = durationMs,
                easing = CubicBezierEasing(0.22f, 0.8f, 0.28f, 1f),
            ),
        )
    }
    val rainIntensity = rainProgress.value
    // 设置面板磨砂源：横竖屏共用视觉源；配置数据彼此隔离
    val settingsHazeState = rememberHazeState()
    // 叠层状态和界面拼装另成方法，避免本函数超过 ART 编译指令上限。
    NowPlayingScreenStage(
        state = state,
        track = track,
        isLandscape = isLandscape,
        modifier = modifier,
        landscapeStartInset = landscapeStartInset,
        onDismiss = onDismiss,
        onTogglePlay = onTogglePlay,
        onSeek = onSeek,
        onSkipNext = onSkipNext,
        onSkipPrev = onSkipPrev,
        onCyclePlaybackMode = onCyclePlaybackMode,
        onPlayInsertSong = onPlayInsertSong,
        onOpenPlaylist = onOpenPlaylist,
        onOpenAlbum = onOpenAlbum,
        onOpenArtist = onOpenArtist,
        onOpenPortraitArtist = onOpenPortraitArtist,
        onOpenUser = onOpenUser,
        onPlayQueueIndex = onPlayQueueIndex,
        onMoveQueue = onMoveQueue,
        onHoldAutoAdvanceChange = onHoldAutoAdvanceChange,
        sliderDraggingState = sliderDraggingState,
        sliderValueState = sliderValueState,
        lyricSeekHoldState = lyricSeekHoldState,
        lyricSeekFromState = lyricSeekFromState,
        keyboard = keyboard,
        focusManager = focusManager,
        playerView = playerView,
        activity = activity,
        online = online,
        onlineNow = onlineNow,
        displayPrefs = displayPrefs,
        portraitDisplayPrefs = portraitDisplayPrefs,
        updateDisplayPrefs = ::updateDisplayPrefs,
        updatePortraitDisplayPrefs = ::updatePortraitDisplayPrefs,
        flushDisplayPrefs = ::flushDisplayPrefs,
        flushPortraitDisplayPrefs = ::flushPortraitDisplayPrefs,
        app = app,
        audioQuality = audioQuality,
        workshopAuth = workshopAuth,
        listenUi = listenUi,
        communityQr = communityQr,
        trackLiked = run {
            PluginHostRuntime.revision()
            when (val raw = PluginHostRuntime.override("playback.liked")) {
                is Boolean -> raw
                is Number -> raw.toInt() != 0
                is String -> raw.equals("true", true) || raw == "1"
                else -> trackLiked
            }
        },
        toggleTrackLike = ::toggleTrackLike,
        needQueueThrough = ::needQueueThrough,
        lyricLines = lyricLines,
        lyricCompanions = lyricCompanions,
        lyricPos = lyricPos,
        displayPos = displayPos,
        seekDisplayPos = seekDisplayPos,
        duration = duration,
        dismissSwipeThresholdPx = dismissSwipeThresholdPx,
        rainIntensity = rainIntensity,
        settingsHazeState = settingsHazeState,
    )

}

