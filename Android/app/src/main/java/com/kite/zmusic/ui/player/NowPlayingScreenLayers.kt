@file:Suppress("UnusedBoxWithConstraintsScope")

package com.kite.zmusic.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateSet
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.AudioQuality
import com.kite.zmusic.data.ChromeGlassMode
import com.kite.zmusic.data.LrcLine
import com.kite.zmusic.data.LyricRoleStyle
import com.kite.zmusic.data.PlayerBackgroundPreset
import com.kite.zmusic.data.PlayerDisplayPrefs
import com.kite.zmusic.data.LandscapePlayerPageType
import com.kite.zmusic.data.PortraitPlayerMode
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.plugin.PluginLookPresent
import com.kite.zmusic.plugin.PluginStylePresent
import com.kite.zmusic.plugin.PluginStyleSurface
import com.kite.zmusic.playback.PlaybackUiState
import com.kite.zmusic.ui.common.rememberUrlImageBitmap
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.main.LocalChromeBackdrop
import com.kite.zmusic.ui.main.LocalChromeGlassStyle
import com.kite.zmusic.ui.notice.showIslandNotice
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.kite.zmusic.i18n.t

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NowPlayingScreenLayers(
    modifier: Modifier,
    isLandscape: Boolean,
    state: PlaybackUiState,
    track: TrackRow,
    lyricLines: List<LrcLine>,
    lyricCompanions: List<LrcLine?>,
    lyricPos: Long,
    displayPos: Long,
    seekDisplayPos: Long,
    duration: Long,
    sliderDragging: Boolean,
    sliderValue: Float,
    onSliderDraggingChange: (Boolean) -> Unit,
    onSliderValueChange: (Float) -> Unit,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onCyclePlaybackMode: () -> Unit,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
    onOpenArtist: (() -> Unit)?,
    onOpenPortraitArtist: (com.kite.zmusic.data.TrackArtist) -> Unit = {},
    onOpenUser: (Long, String, String?) -> Unit = { _, _, _ -> },
    onPlayInsertSong: (Long) -> Unit = {},
    onOpenPlaylist: (Long, String, String?) -> Unit = { _, _, _ -> },
    onOpenAlbum: (Long, String, String?) -> Unit = { _, _, _ -> },
    onPlayQueueIndex: (Int) -> Unit,
    onMoveQueue: (from: Int, to: Int) -> Unit = { _, _ -> },
    onNeedQueueThrough: (Int) -> Unit,
    trackLiked: Boolean,
    onToggleLike: () -> Unit,
    displayPrefs: PlayerDisplayPrefs,
    portraitDisplayPrefs: PlayerDisplayPrefs,
    onDisplayPrefsChange: (PlayerDisplayPrefs) -> Unit,
    onPortraitDisplayPrefsChange: (PlayerDisplayPrefs) -> Unit,
    onPortraitDisplayPrefsFlush: () -> Unit,
    onDisplayPrefsFlush: () -> Unit,
    settingsHazeState: HazeState,
    rainIntensity: Float,
    dismissSwipeThresholdPx: Float,
    landscapeStartInset: Dp,
    audioQuality: AudioQuality,
    app: ZMusicApplication,
    portraitLyricsOpen: Boolean,
    onPortraitLyricsOpenChange: (Boolean) -> Unit,
    portraitSettingsOpen: Boolean,
    portraitScoreOpen: Boolean,
    portraitQualityOpen: Boolean,
    portraitShareOpen: Boolean,
    portraitCommentsOpen: Boolean,
    portraitListenOpen: Boolean,
    portraitMoreOpen: Boolean,
    portraitWikiOpen: Boolean,
    portraitPosterOpen: Boolean,
    portraitPosterFrozenPositionMs: Long,
    portraitBackgroundEditorOpen: Boolean,
    onPortraitBackgroundEditorOpenChange: (Boolean) -> Unit,
    portraitLyricStyleEditorOpen: Boolean,
    portraitLyricSelectOpen: Boolean,
    portraitSettingsT: Float,
    portraitScoreT: Float,
    portraitQualityT: Float,
    portraitShareT: Float,
    portraitCommentsT: Float,
    portraitListenT: Float,
    portraitWikiT: Float,
    portraitMoreT: Float,
    portraitLyricSelectT: Float,
    portraitLyricStyleT: Float,
    portraitLiveLyricAlpha: Float,
    portraitStyleCloneAlpha: Float,
    portraitCustomBg: PlayerBackgroundPreset?,
    portraitCustomBgProgress: Float,
    landscapeCustomBg: PlayerBackgroundPreset?,
    landscapeCustomBgProgress: Float,
    portraitSheetFrac: Animatable<Float, AnimationVector1D>,
    portraitMoreSheetFrac: Animatable<Float, AnimationVector1D>,
    portraitScoreSheetFrac: Animatable<Float, AnimationVector1D>,
    portraitCommentsSheetFrac: Animatable<Float, AnimationVector1D>,
    portraitSheetDragVel: Float,
    onPortraitSheetDragVelChange: (Float) -> Unit,
    portraitMoreSheetDragVel: Float,
    onPortraitMoreSheetDragVelChange: (Float) -> Unit,
    portraitScoreSheetDragVel: Float,
    onPortraitScoreSheetDragVelChange: (Float) -> Unit,
    portraitMoreNested: Boolean,
    onPortraitMoreNestedChange: (Boolean) -> Unit,
    portraitMoreSavedFrac: Float,
    onPortraitMoreSavedFracChange: (Float) -> Unit,
    portraitSheetScope: CoroutineScope,
    portraitScoreRevealToken: Int,
    onPortraitPlayerRootCoords: (LayoutCoordinates) -> Unit,
    onPortraitLyricsBandCoords: (LayoutCoordinates) -> Unit,
    portraitLyricSelectSelected: SnapshotStateSet<Int>,
    portraitLyricSelectResumeToken: Int,
    onPortraitLyricSelectResumeTokenChange: (Int) -> Unit,
    portraitLyricStyleSnapshot: LyricStyleSnapshot?,
    portraitLyricStyleFrozenPositionMs: Long,
    draftPortraitLyricPlaying: LyricRoleStyle,
    draftPortraitLyricPlayed: LyricRoleStyle,
    draftPortraitLyricUnplayed: LyricRoleStyle,
    draftPortraitPlayedCount: Int,
    draftPortraitUpcomingCount: Int,
    draftPortraitLineSpacing: Float,
    onDraftPortraitLyricPlayingChange: (LyricRoleStyle) -> Unit,
    onDraftPortraitLyricPlayedChange: (LyricRoleStyle) -> Unit,
    onDraftPortraitLyricUnplayedChange: (LyricRoleStyle) -> Unit,
    onDraftPortraitPlayedCountChange: (Int) -> Unit,
    onDraftPortraitUpcomingCountChange: (Int) -> Unit,
    onDraftPortraitLineSpacingChange: (Float) -> Unit,
    closePortraitSettings: () -> Unit,
    closePortraitScore: () -> Unit,
    closePortraitQuality: () -> Unit,
    closePortraitShare: () -> Unit,
    closePortraitComments: () -> Unit,
    closePortraitListen: () -> Unit,
    closePortraitWiki: () -> Unit,
    closePortraitMore: () -> Unit,
    closePortraitLyricSelect: () -> Unit,
    closePortraitPoster: () -> Unit,
    closePortraitLyricStyleEditor: (Boolean) -> Unit,
    openPortraitMore: () -> Unit,
    openPortraitScore: () -> Unit,
    openPortraitQuality: () -> Unit,
    openPortraitShare: () -> Unit,
    openPortraitComments: () -> Unit,
    openPortraitListen: () -> Unit,
    requestPortraitListen: () -> Unit,
    openCommunityScan: () -> Unit,
    openPortraitWiki: () -> Unit,
    openPortraitSettings: () -> Unit,
    openPortraitPoster: () -> Unit,
    openPortraitLyricSelect: () -> Unit,
    requestPortraitLyricStyleEditor: () -> Unit,
    snapPortraitSheet: () -> Unit,
    snapPortraitMoreSheet: () -> Unit,
    snapPortraitScoreSheet: () -> Unit,
) {
    val context = LocalContext.current
    val expand = LocalPlayerExpand.current
    val listenUi by app.listenTogether.ui.collectAsStateWithLifecycle()
    val listenChatOpen = !isLandscape && portraitCommentsOpen && listenUi.inRoom
    LaunchedEffect(listenChatOpen) {
        app.listenTogether.setChatForeground(listenChatOpen)
    }
    DisposableEffect(Unit) {
        onDispose { app.listenTogether.setChatForeground(false) }
    }
    val landscapeStage = PluginStylePresent.paint(
        PluginStylePresent.paint(displayPrefs, PluginStyleSurface.Focus),
        PluginStyleSurface.Dynamic,
    )
    val portraitStage = PluginStylePresent.paint(portraitDisplayPrefs, PluginStyleSurface.Portrait)
    val dreamPortrait = !isLandscape && portraitStage.portraitPlayerMode == PortraitPlayerMode.Dream
    val dreamCoverUrl = if (dreamPortrait) track.coverUrl else null
    val dreamCover = rememberUrlImageBitmap(dreamCoverUrl, DreamCoverMaxPx)
    val dreamPalette = rememberDreamPalette(dreamCover, dreamCoverUrl)
    val expandLook = PlayerExpandLook.from(
        prefs = if (isLandscape) landscapeStage else portraitStage,
        landscape = isLandscape,
    ).let { look ->
        if (dreamPortrait) {
            look.copy(
                titleDestColor = dreamPalette.title,
                stageDest = dreamPalette.base,
                lightChrome = if (portraitLyricsOpen) dreamPalette.light else dreamPalette.topLight,
            )
        } else {
            look
        }
    }
    // 在飞层同帧组合前写入，避免 open() 清空 look 后飞默认黑胶。
    expand?.reportLook(expandLook)
    SideEffect {
        expand?.reportLook(expandLook)
    }
    val needPlayerLiquid = LocalChromeGlassStyle.current.mode == ChromeGlassMode.Liquid
    val atmosphereBackdrop = rememberLayerBackdrop()
    val playerContentBackdrop = rememberLayerBackdrop()
    val playerOverlayBackdrop = rememberCombinedBackdrop(atmosphereBackdrop, playerContentBackdrop)
    Box(
        modifier
            .fillMaxSize()
            .then(
                if (!isLandscape) {
                    Modifier.onGloballyPositioned { onPortraitPlayerRootCoords(it) }
                } else {
                    Modifier
                },
            ),
    ) {
        CompositionLocalProvider(
            LocalChromeBackdrop provides if (needPlayerLiquid) playerOverlayBackdrop else null,
        ) {
        val stageBackdrop = @Composable {
        if (isLandscape) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (needPlayerLiquid) {
                            Modifier.layerBackdrop(atmosphereBackdrop)
                        } else {
                            Modifier
                        },
                    )
                    .hazeSource(state = settingsHazeState, zIndex = 0f),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .playerExpandStageFill(),
                )
                val landscapeImmersive =
                    displayPrefs.landscapePageType.displayed() != LandscapePlayerPageType.Focus
                if (!landscapeImmersive) {
                Box(Modifier.fillMaxSize().playerExpandAtmosphereReveal()) {
                    GeminiOrbsBackdrop(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = (1f - landscapeCustomBgProgress).coerceIn(0f, 1f)
                            },
                        activeHalo = PluginLookPresent.atmosphereHalo(displayPrefs.activeHalo) &&
                            landscapeCustomBg == null,
                        playWhenReady = state.playWhenReady,
                        positionMs = state.positionMs,
                        scrubbing = sliderDragging,
                        trackId = track.id,
                        loadPending = state.loadPending,
                    )
                    PlayerCustomBackgroundLayer(
                        preset = landscapeCustomBg,
                        progress = landscapeCustomBgProgress,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (rainIntensity > 0.01f) {
                        RainGlassAtmosphere(
                            modifier = Modifier.fillMaxSize(),
                            intensity = rainIntensity,
                        )
                    }
                }
                }
            }
        } else {
            // 竖屏：自定义背景与光球交叉淡入；自定义图铺满含系统栏区域
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (needPlayerLiquid) {
                            Modifier.layerBackdrop(atmosphereBackdrop)
                        } else {
                            Modifier
                        },
                    )
                    .hazeSource(state = settingsHazeState, zIndex = 0f),
            ) {
                // 不透明底：Fit 留白 / 交叉淡入时不透出主界面迷你条
                Box(
                    Modifier
                        .fillMaxSize()
                        .playerExpandStageFill(),
                )
                Box(Modifier.fillMaxSize().playerExpandAtmosphereReveal()) {
                    if (dreamPortrait) {
                        DreamBackdrop(
                            palette = dreamPalette,
                            moving = state.playWhenReady &&
                                !portraitCommentsOpen &&
                                !portraitSettingsOpen &&
                                !portraitWikiOpen,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                    GeminiOrbsBackdrop(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = (1f - portraitCustomBgProgress).coerceIn(0f, 1f)
                            },
                        activeHalo = PluginLookPresent.atmosphereHalo(portraitDisplayPrefs.activeHalo) &&
                            portraitCustomBg == null,
                        playWhenReady = state.playWhenReady,
                        positionMs = state.positionMs,
                        scrubbing = sliderDragging,
                        trackId = track.id,
                        loadPending = state.loadPending,
                        motionEnabled = !portraitLyricsOpen &&
                            !portraitCommentsOpen &&
                            !portraitSettingsOpen &&
                            !portraitPosterOpen,
                    )
                    PlayerCustomBackgroundLayer(
                        preset = portraitCustomBg,
                        progress = portraitCustomBgProgress,
                        modifier = Modifier.fillMaxSize(),
                    )
                    }
                }
            }
        }

        // 竖屏歌词页：全屏低透光磨砂铺在背景之上、控件之下（含播放条区域，无局部卡片）
        val lyricVeilT by animateFloatAsState(
            targetValue = if (!isLandscape && portraitLyricsOpen && !dreamPortrait) 1f else 0f,
            animationSpec = tween(
                durationMillis = if (portraitLyricsOpen) 380 else 260,
                easing = FastOutSlowInEasing,
            ),
            label = "portraitLyricReadingVeil",
        )
        PortraitLyricReadingVeil(
            progress = lyricVeilT,
            hazeState = settingsHazeState,
            transparency = portraitStage.lyricBackgroundTransparency,
            modifier = Modifier.fillMaxSize(),
        )

        }
        val lyricsOnTrack = state.lyricTrackId <= 0L || state.lyricTrackId == track.id
        val portraitSheets = PortraitPlayerSheetChrome(
            settingsOpen = portraitSettingsOpen,
            scoreOpen = portraitScoreOpen,
            qualityOpen = portraitQualityOpen,
            commentsOpen = portraitCommentsOpen,
            shareOpen = portraitShareOpen,
            panelHold = portraitSettingsOpen ||
                portraitScoreOpen ||
                portraitQualityOpen ||
                portraitShareOpen ||
                portraitCommentsOpen ||
                portraitListenOpen ||
                portraitMoreOpen ||
                portraitPosterOpen ||
                portraitBackgroundEditorOpen ||
                portraitLyricStyleEditorOpen ||
                portraitWikiOpen,
            onOpenMore = { openPortraitMore() },
            onOpenScore = { openPortraitScore() },
            onOpenQuality = { openPortraitQuality() },
            onOpenComments = { openPortraitComments() },
            onOpenShare = { openPortraitShare() },
            onOpenWiki = { openPortraitWiki() },
            onCloseSettings = { closePortraitSettings() },
            onCloseScore = { closePortraitScore() },
            onCloseQuality = { closePortraitQuality() },
            onCloseComments = { closePortraitComments() },
            onCloseShare = { closePortraitShare() },
            onOpenUser = onOpenUser,
            onOpenListenTogether = { openPortraitListen() },
        )
        val classicColumn = @Composable {
        Column(
            Modifier
                .fillMaxSize()
                // 横屏：内容可延伸进挖孔区；仅避开底部导航条。
                // 左右边距对称交给底部播放条自行处理，避免 End-only inset 导致不居中。
                .then(
                    if (isLandscape) {
                        // 横屏全铺：底栏 / 动态页 chrome 自行侵入系统导航条，避免小白条外另留一条缝。
                        Modifier
                    } else {
                        // 竖屏底部留给播放组件延伸到系统导航条区域做垂直居中
                        Modifier.windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            ),
                        )
                    },
                )
                .padding(
                    start = if (isLandscape) 0.dp else (landscapeStartInset + 12.dp),
                    end = if (isLandscape) 0.dp else 12.dp,
                    top = if (isLandscape) 0.dp else 6.dp,
                    bottom = 0.dp,
                ),
        ) {
            if (isLandscape) {
                LandscapePlayerBody(
                    track = track,
                    lines = lyricLines,
                    lyricCompanions = lyricCompanions,
                    lyricsOnTrack = lyricsOnTrack,
                    lyricsMissing = state.lyricMissing,
                    lyricReplayEpoch = state.lyricReplayEpoch,
                    originalOnTop = portraitDisplayPrefs.portraitLyricOriginalOnTop,
                    showCompanionOnOthers =
                        portraitDisplayPrefs.portraitLyricOthersShowTranslation,
                    positionMs = lyricPos,
                    seekPositionMs = displayPos,
                    isPlaying = state.isPlaying,
                    playWhenReady = state.playWhenReady,
                    buffering = state.buffering,
                    loadPending = state.loadPending,
                    onTogglePlay = onTogglePlay,
                    onSkipNext = onSkipNext,
                    onSkipPrev = onSkipPrev,
                    playbackMode = state.playbackMode,
                    onCyclePlaybackMode = onCyclePlaybackMode,
                    trackLiked = trackLiked,
                    onToggleLike = onToggleLike,
                    durationMs = duration,
                    onArtistClick = onOpenArtist,
                    sliderDragging = sliderDragging,
                    sliderValue = sliderValue,
                    onSliderDragStart = {
                        if (!state.loadPending) {
                            onSliderDraggingChange(true)
                            onSliderValueChange(seekDisplayPos.toFloat())
                        }
                    },
                    onSliderChange = { onSliderValueChange(it) },
                    onSliderDragEnd = { v ->
                        onSliderDraggingChange(false)
                        onSeek(v.toLong().coerceIn(0L, state.durationMs))
                    },
                    onDismiss = onDismiss,
                    dismissSwipeThresholdPx = dismissSwipeThresholdPx,
                    displayPrefs = displayPrefs,
                    stagePrefs = landscapeStage,
                    onDisplayPrefsChange = onDisplayPrefsChange,
                    onDisplayPrefsFlush = onDisplayPrefsFlush,
                    settingsHazeState = settingsHazeState,
                    landscapeCustomBg = landscapeCustomBg,
                    landscapeCustomBgProgress = landscapeCustomBgProgress,
                    playerLiquidBackdrop = if (needPlayerLiquid) playerContentBackdrop else null,
                    peekNextTrack = state.peekNextTrack,
                    peekPrevTrack = state.peekPrevTrack,
                    notice = state.notice,
                    transportWakeToken = state.transportWakeToken,
                    onSeek = onSeek,
                    queue = state.queue,
                    queueIndex = state.index,
                    onPlayQueueIndex = onPlayQueueIndex,
                    onMoveQueue = onMoveQueue,
                    onNeedQueueThrough = onNeedQueueThrough,
                    modifier = Modifier.weight(1f),
                )
            } else {
                PortraitPlayerBody(
                    track = track,
                    lines = lyricLines,
                    lyricCompanions = lyricCompanions,
                    lyricsOnTrack = lyricsOnTrack,
                    lyricsMissing = state.lyricMissing,
                    lyricReplayEpoch = state.lyricReplayEpoch,
                    positionMs = lyricPos,
                    seekPositionMs = displayPos,
                    lyricsExpanded = portraitLyricsOpen,
                    onOpenLyrics = { onPortraitLyricsOpenChange(true) },
                    onCollapseLyrics = {
                        if (portraitLyricSelectOpen || portraitLyricSelectT > 0.001f) {
                            closePortraitLyricSelect()
                        } else {
                            onPortraitLyricsOpenChange(false)
                        }
                    },
                    playWhenReady = state.playWhenReady,
                    isPlaying = state.isPlaying,
                    buffering = state.loadPending,
                    onTogglePlay = onTogglePlay,
                    onSkipNext = onSkipNext,
                    onSkipPrev = onSkipPrev,
                    playbackMode = state.playbackMode,
                    onCyclePlaybackMode = onCyclePlaybackMode,
                    trackLiked = trackLiked,
                    onToggleLike = onToggleLike,
                    durationMs = duration,
                    sliderDragging = sliderDragging,
                    sliderValue = sliderValue,
                    onSliderDragStart = {
                        onSliderDraggingChange(true)
                        onSliderValueChange(seekDisplayPos.toFloat())
                    },
                    onSliderChange = { onSliderValueChange(it) },
                    onSliderDragEnd = { v ->
                        onSliderDraggingChange(false)
                        onSeek(v.toLong().coerceIn(0L, state.durationMs))
                    },
                    onDismiss = onDismiss,
                    onOpenArtist = onOpenPortraitArtist,
                    dismissSwipeThresholdPx = dismissSwipeThresholdPx,
                    sheets = portraitSheets,
                    displayPrefs = portraitStage,
                    peekNextTrack = state.peekNextTrack,
                    peekPrevTrack = state.peekPrevTrack,
                    onSeek = onSeek,
                    lyric = PortraitLyricOverlay(
                        contentAlpha = portraitLiveLyricAlpha,
                        onBandCoords = onPortraitLyricsBandCoords,
                        frozenPositionMs = if (portraitLyricStyleSnapshot != null) {
                            portraitLyricStyleFrozenPositionMs
                        } else {
                            null
                        },
                        selectOpen = portraitLyricSelectOpen,
                        selectProgress = portraitLyricSelectT,
                        selectSelected = portraitLyricSelectSelected,
                        selectResumeToken = portraitLyricSelectResumeToken,
                        onSelectResumeConsumed = { onPortraitLyricSelectResumeTokenChange(0) },
                        onSelectLongPress = { openPortraitLyricSelect() },
                        onSelectToggle = { index ->
                            if (index in portraitLyricSelectSelected) {
                                portraitLyricSelectSelected.remove(index)
                            } else {
                                portraitLyricSelectSelected.add(index)
                            }
                        },
                        onSelectCancel = { closePortraitLyricSelect() },
                        onSelectCopy = {
                            copyLyricSelection(
                                context,
                                lyricLines,
                                portraitLyricSelectSelected.toSet(),
                                lyricCompanions,
                            )
                            closePortraitLyricSelect()
                        },
                    ),
                    hazeState = settingsHazeState,
                    playerLiquidBackdrop = if (needPlayerLiquid) playerContentBackdrop else null,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        }
        val playerColumn = @Composable {
            if (dreamPortrait) {
                PortraitDreamBody(
                    track = track,
                    cover = dreamCover,
                    palette = dreamPalette,
                    lines = lyricLines,
                    lyricCompanions = lyricCompanions,
                    lyricsOnTrack = lyricsOnTrack,
                    positionMs = lyricPos,
                    seekPositionMs = displayPos,
                    durationMs = duration,
                    lyricsExpanded = portraitLyricsOpen,
                    onOpenLyrics = { onPortraitLyricsOpenChange(true) },
                    onCollapseLyrics = { onPortraitLyricsOpenChange(false) },
                    playWhenReady = state.playWhenReady,
                    isPlaying = state.isPlaying,
                    onTogglePlay = onTogglePlay,
                    onSkipNext = onSkipNext,
                    onSkipPrev = onSkipPrev,
                    playbackMode = state.playbackMode,
                    onCyclePlaybackMode = onCyclePlaybackMode,
                    trackLiked = trackLiked,
                    onToggleLike = onToggleLike,
                    sliderDragging = sliderDragging,
                    sliderValue = sliderValue,
                    onSliderDragStart = {
                        onSliderDraggingChange(true)
                        onSliderValueChange(seekDisplayPos.toFloat())
                    },
                    onSliderChange = { onSliderValueChange(it) },
                    onSliderDragEnd = { v ->
                        onSliderDraggingChange(false)
                        onSeek(v.toLong().coerceIn(0L, state.durationMs))
                    },
                    onSeek = onSeek,
                    onDismiss = onDismiss,
                    onOpenArtist = onOpenPortraitArtist,
                    dismissSwipeThresholdPx = dismissSwipeThresholdPx,
                    sheets = portraitSheets,
                    displayPrefs = portraitStage,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                classicColumn()
            }
        }
        val portraitChrome: @Composable BoxScope.() -> Unit = {
        // 竖屏设置：独立配置 + 可拉伸底部面板（吸附 1/3、2/3、全屏，不强制）
        if (!isLandscape && (portraitSettingsT > 0.001f || portraitSettingsOpen)) {
            val density = LocalDensity.current
            PortraitBottomSheetViewport(
                onDismiss = { closePortraitSettings() },
                dismissEnabled = portraitSettingsOpen || portraitSettingsT > 0.05f,
            ) {
                val screenH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                // 全屏吸附不超过状态栏下沿，避免把手顶进状态栏后无法再下拉
                val statusTopPx = with(density) {
                    WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx()
                }
                val maxSheetH = (screenH - statusTopPx).coerceAtLeast(screenH * 0.5f)
                val sheetHPx = (portraitSheetFrac.value * maxSheetH)
                    .coerceIn(maxSheetH * 0.12f, maxSheetH)
                val sheetHDp = with(density) { sheetHPx.toDp() }
                NowPlayingSettingsSheet(
                    prefs = portraitDisplayPrefs,
                    onPrefsChange = onPortraitDisplayPrefsChange,
                    hazeState = settingsHazeState,
                    showTransferActions = false,
                    titleOnlyHeader = true,
                    headerTitle = if (portraitDisplayPrefs.portraitPlayerMode == PortraitPlayerMode.Dream) {
                        t("梦境显示")
                    } else {
                        t("竖屏显示")
                    },
                    portraitContent = true,
                    enableRealtimeHaze = true,
                    panelShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    glassBlurRadius = 56.dp,
                    showDragHandle = true,
                    onOpenCustomBackgroundEditor = {
                        onPortraitBackgroundEditorOpenChange(true)
                    },
                    onOpenLyricStyleEditor = {
                        requestPortraitLyricStyleEditor()
                    },
                    onDragHandleVertical = { dragAmount ->
                        // 跟手：向上拖为负 → 增高；记录高度变化速度供松手吸附偏向
                        val deltaFrac = -dragAmount / maxSheetH
                        onPortraitSheetDragVelChange(
                            portraitSheetDragVel * 0.62f + deltaFrac * 0.38f,
                        )
                        val next = (portraitSheetFrac.value + deltaFrac).coerceIn(0.12f, 1f)
                        portraitSheetScope.launch { portraitSheetFrac.snapTo(next) }
                    },
                    onDragHandleEnd = { snapPortraitSheet() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(sheetHDp)
                        .portraitSheetSurface(portraitSettingsT, sheetHPx),
                )
            }
        }

        // 竖屏曲谱：与设置同壳层动画；打开固定 2/3，可吸附 1/3·2/3·全屏
        if (!isLandscape && (portraitScoreT > 0.001f || portraitScoreOpen)) {
            val density = LocalDensity.current
            PortraitBottomSheetViewport(
                onDismiss = { closePortraitScore() },
                dismissEnabled = portraitScoreOpen || portraitScoreT > 0.05f,
            ) {
                val screenH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val statusTopPx = with(density) {
                    WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx()
                }
                val maxSheetH = (screenH - statusTopPx).coerceAtLeast(screenH * 0.5f)
                val sheetHPx = (portraitScoreSheetFrac.value * maxSheetH)
                    .coerceIn(maxSheetH * 0.12f, maxSheetH)
                val sheetHDp = with(density) { sheetHPx.toDp() }
                PortraitQueueSheet(
                    hostTracks = state.queue,
                    currentIndex = state.index,
                    isPlaying = state.playWhenReady,
                    revealToken = portraitScoreRevealToken,
                    onPlayIndex = onPlayQueueIndex,
                    onMoveQueue = onMoveQueue,
                    hazeState = settingsHazeState,
                    onDragHandleVertical = { dragAmount ->
                        val deltaFrac = -dragAmount / maxSheetH
                        onPortraitScoreSheetDragVelChange(
                            portraitScoreSheetDragVel * 0.62f + deltaFrac * 0.38f,
                        )
                        val next = (portraitScoreSheetFrac.value + deltaFrac)
                            .coerceIn(0.12f, 1f)
                        portraitSheetScope.launch { portraitScoreSheetFrac.snapTo(next) }
                    },
                    onDragHandleEnd = { snapPortraitScoreSheet() },
                    onApproachEnd = onNeedQueueThrough,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(sheetHDp)
                        .portraitSheetSurface(portraitScoreT, sheetHPx),
                )
            }
        }

        // 竖屏音源：与曲谱同壳层进出场；固定打开 1/3
        if (!isLandscape && (portraitQualityT > 0.001f || portraitQualityOpen)) {
            val density = LocalDensity.current
            PortraitBottomSheetViewport(
                onDismiss = { closePortraitQuality() },
                dismissEnabled = portraitQualityOpen || portraitQualityT > 0.05f,
            ) {
                val screenH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val statusTopPx = with(density) {
                    WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx()
                }
                val maxSheetH = (screenH - statusTopPx).coerceAtLeast(screenH * 0.5f)
                val sheetHPx = maxSheetH / 3f
                val sheetHDp = with(density) { sheetHPx.toDp() }
                PortraitQualitySheet(
                    selected = audioQuality,
                    onSelect = { next ->
                        if (next != audioQuality) {
                            app.audioQualityStore.set(next)
                            context.showIslandNotice(t("已切换到%s", next.title))
                        }
                        closePortraitQuality()
                    },
                    hazeState = settingsHazeState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(sheetHDp)
                        .portraitSheetSurface(portraitQualityT, sheetHPx),
                )
            }
        }

        // 竖屏分享：wrap 内容高度，用实测高度滑入，避免底部假空隙
        if (!isLandscape && (portraitShareT > 0.001f || portraitShareOpen)) {
            val density = LocalDensity.current
            val fallbackHPx = with(density) { rememberPortraitShareSheetHeight().toPx() }
            var measuredHPx by remember { mutableFloatStateOf(0f) }
            val sheetHPx = measuredHPx.takeIf { it > 1f } ?: fallbackHPx
            PortraitBottomSheetViewport(
                onDismiss = { closePortraitShare() },
                dismissEnabled = portraitShareOpen || portraitShareT > 0.05f,
            ) {
            PortraitShareSheet(
                onPick = { target ->
                    closePortraitShare()
                    if (target == NcmShareTarget.CopyLink) {
                        when (NcmShare.send(context, track, target, app.musicPlatformStore.current == com.kite.zmusic.data.platform.MusicPlatform.QISHUI)) {
                            NcmShareResult.Copied -> context.showIslandNotice(t("已复制链接"))
                            NcmShareResult.NoLink -> context.showIslandNotice(t("当前歌曲无法分享"))
                            else -> context.showIslandNotice(t("复制失败"))
                        }
                        return@PortraitShareSheet
                    }
                    if (track.id <= 0L) {
                        context.showIslandNotice(t("当前歌曲无法分享"))
                        return@PortraitShareSheet
                    }
                    portraitSheetScope.launch {
                        context.showIslandNotice(t("正在生成分享图"))
                        val uri = ShareSongPoster.prepareShareUri(app, track)
                        if (uri == null) {
                            context.showIslandNotice(t("分享图生成失败"))
                            return@launch
                        }
                        when (val result = NcmShare.sendImage(context, uri, target)) {
                            NcmShareResult.Opened -> Unit
                            else -> NcmShare.imageResultNotice(target, result)
                                ?.let { context.showIslandNotice(it) }
                        }
                    }
                },
                hazeState = settingsHazeState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { measuredHPx = it.height.toFloat() }
                    .portraitSheetSurface(portraitShareT, sheetHPx),
            )
            }
        }

        // 竖屏评论：与曲谱同壳层进出场；固定打开 2/3，上箭头扩全屏（不可拖拽改高）
        if (!isLandscape && (portraitCommentsT > 0.001f || portraitCommentsOpen)) {
            val density = LocalDensity.current
            val commentCookie = app.sessionRepository.session.value?.cookie.orEmpty()
            PortraitBottomSheetViewport(
                onDismiss = { closePortraitComments() },
                dismissEnabled = portraitCommentsOpen || portraitCommentsT > 0.05f,
            ) {
                val screenH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                // 全屏时弹窗/背景铺满到屏幕顶（含状态栏区域）；内容区仍自留安全边距
                val maxSheetH = screenH
                val sheetHPx = (portraitCommentsSheetFrac.value * maxSheetH)
                    .coerceIn(maxSheetH * (2f / 3f), maxSheetH)
                val sheetHDp = with(density) { sheetHPx.toDp() }
                if (listenUi.inRoom) {
                    PluginSurfaceSlot(
                        id = "sheet/player.listen-chat",
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(sheetHDp)
                            .portraitSheetSurface(portraitCommentsT, sheetHPx),
                    ) {
                    PortraitListenChatSheet(
                        openProgress = portraitCommentsT,
                        sheetFrac = portraitCommentsSheetFrac.value,
                        onExpandFullscreen = {
                            portraitSheetScope.launch {
                                portraitCommentsSheetFrac.animateCommentSheetFrac(1f)
                            }
                        },
                        onCollapseToTwoThirds = {
                            portraitSheetScope.launch {
                                portraitCommentsSheetFrac.animateCommentSheetFrac(2f / 3f)
                            }
                        },
                        hazeState = settingsHazeState,
                        onOpenUser = onOpenUser,
                        modifier = Modifier.fillMaxSize(),
                    )
                    }
                } else {
                PortraitCommentsSheet(
                    songId = track.id,
                    cookie = commentCookie,
                    openProgress = portraitCommentsT,
                    sheetFrac = portraitCommentsSheetFrac.value,
                    onExpandFullscreen = {
                        portraitSheetScope.launch {
                            portraitCommentsSheetFrac.animateCommentSheetFrac(1f)
                        }
                    },
                    onCollapseToTwoThirds = {
                        portraitSheetScope.launch {
                            portraitCommentsSheetFrac.animateCommentSheetFrac(2f / 3f)
                        }
                    },
                    coverUrl = track.coverUrl,
                    hazeState = settingsHazeState,
                    onOpenUser = onOpenUser,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(sheetHDp)
                        .portraitSheetSurface(portraitCommentsT, sheetHPx),
                )
                }
            }
        }

        if (!isLandscape && (portraitListenT > 0.001f || portraitListenOpen)) {
            val density = LocalDensity.current
            PortraitBottomSheetViewport(
                onDismiss = { closePortraitListen() },
                dismissEnabled = portraitListenOpen || portraitListenT > 0.05f,
            ) {
                val screenH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val statusTopPx = with(density) {
                    WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx()
                }
                val maxSheetH = (screenH - statusTopPx).coerceAtLeast(screenH * 0.5f)
                val sheetHPx = maxSheetH * (2f / 3f)
                val sheetHDp = with(density) { sheetHPx.toDp() }
                PluginSurfaceSlot(
                    id = "sheet/player.listen-together",
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(sheetHDp)
                        .portraitSheetSurface(portraitListenT, sheetHPx),
                ) {
                PortraitListenTogetherSheet(
                    onNeedLogin = { requestPortraitListen() },
                    onScanJoin = openCommunityScan,
                    hazeState = settingsHazeState,
                    modifier = Modifier.fillMaxSize(),
                )
                }
            }
        }

        // 竖屏：自定义背景全屏编辑器（沉浸铺满，样式对齐设置面板）
        if (!isLandscape) {
            CustomBackgroundEditorOverlay(
                open = portraitBackgroundEditorOpen,
                prefs = portraitDisplayPrefs,
                sampleTrack = track,
                onPrefsChange = onPortraitDisplayPrefsChange,
                onDismiss = {
                    onPortraitDisplayPrefsFlush()
                    onPortraitBackgroundEditorOpenChange(false)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 竖屏：制作海报全屏向导
        if (!isLandscape) {
            PosterMakeOverlay(
                open = portraitPosterOpen,
                track = track,
                lines = lyricLines,
                frozenPositionMs = portraitPosterFrozenPositionMs,
                onDismiss = { closePortraitPoster() },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (!isLandscape && (portraitMoreT > 0.001f || portraitMoreOpen)) {
            val density = LocalDensity.current
            PortraitBottomSheetViewport(
                onDismiss = { closePortraitMore() },
                dismissEnabled = portraitMoreOpen || portraitMoreT > 0.05f,
            ) {
                val screenH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val statusTopPx = with(density) {
                    WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx()
                }
                val maxSheetH = (screenH - statusTopPx).coerceAtLeast(screenH * 0.5f)
                val sheetHPx = (portraitMoreSheetFrac.value * maxSheetH)
                    .coerceIn(maxSheetH * 0.12f, maxSheetH)
                val sheetHDp = with(density) { sheetHPx.toDp() }
                val maxSheetHDp = with(density) { maxSheetH.toDp() }
                PortraitMoreSheet(
                    track = track,
                    excludePlaylistId = state.sourcePlaylistId ?: 0L,
                    visible = portraitMoreOpen,
                    maxHeight = maxSheetHDp,
                    displayPrefs = portraitDisplayPrefs,
                    onDisplayPrefsChange = onPortraitDisplayPrefsChange,
                    onOpenPoster = {
                        closePortraitMore()
                        openPortraitPoster()
                    },
                    onOpenListenTogether = { requestPortraitListen() },
                    onOpenSettings = {
                        closePortraitMore()
                        openPortraitSettings()
                    },
                    onOpenQueue = if (dreamPortrait) {
                        {
                            closePortraitMore()
                            openPortraitScore()
                        }
                    } else {
                        null
                    },
                    onOpenQuality = if (dreamPortrait) {
                        {
                            closePortraitMore()
                            openPortraitQuality()
                        }
                    } else {
                        null
                    },
                    onClose = { closePortraitMore() },
                    hazeState = settingsHazeState,
                    onDragHandleVertical = { dragAmount ->
                        val deltaFrac = -dragAmount / maxSheetH
                        onPortraitMoreSheetDragVelChange(
                            portraitMoreSheetDragVel * 0.62f + deltaFrac * 0.38f,
                        )
                        val next = (portraitMoreSheetFrac.value + deltaFrac).coerceIn(0.12f, 1f)
                        portraitSheetScope.launch { portraitMoreSheetFrac.snapTo(next) }
                    },
                    onDragHandleEnd = { snapPortraitMoreSheet() },
                    onCoverMinFrac = { minFrac ->
                        portraitSheetScope.launch {
                            if (minFrac != null) {
                                if (!portraitMoreNested) {
                                    onPortraitMoreSavedFracChange(portraitMoreSheetFrac.value)
                                    onPortraitMoreNestedChange(true)
                                }
                                if (minFrac > portraitMoreSheetFrac.value + 0.02f) {
                                    portraitMoreSheetFrac.animateTo(
                                        minFrac.coerceIn(1f / 3f, 1f),
                                        animationSpec = spring(
                                            dampingRatio = 0.82f,
                                            stiffness = 380f,
                                        ),
                                    )
                                }
                            } else if (portraitMoreNested) {
                                onPortraitMoreNestedChange(false)
                                portraitMoreSheetFrac.animateTo(
                                    portraitMoreSavedFrac.coerceIn(1f / 3f, 1f),
                                    animationSpec = spring(
                                        dampingRatio = 0.82f,
                                        stiffness = 380f,
                                    ),
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(sheetHDp)
                        .portraitSheetSurface(portraitMoreT, sheetHPx),
                )
            }
        }

        // 竖屏：歌词样式全屏编辑（克隆穿透 + 优雅进出场）
        if (!isLandscape) {
            val styleSnap = portraitLyricStyleSnapshot
            val styleT = portraitLyricStyleT
            if (styleT > 0.001f || portraitLyricStyleEditorOpen) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val statusTop = WindowInsets.statusBars
                        .asPaddingValues()
                        .calculateTopPadding()
                    val navBottom = WindowInsets.navigationBars
                        .asPaddingValues()
                        .calculateBottomPadding()
                    val restSlot = portraitLyricStyleRestPreviewSlot(
                        screenWidth = maxWidth,
                        screenHeight = maxHeight,
                        statusTop = statusTop,
                        navBottom = navBottom,
                    )
                    PortraitLyricStyleEditorOverlay(
                        progress = styleT,
                        draftPlaying = draftPortraitLyricPlaying,
                        draftPlayed = draftPortraitLyricPlayed,
                        draftUnplayed = draftPortraitLyricUnplayed,
                        draftPlayedCount = draftPortraitPlayedCount,
                        draftUpcomingCount = draftPortraitUpcomingCount,
                        draftLineSpacingDp = draftPortraitLineSpacing,
                        onDraftPlayingChange = onDraftPortraitLyricPlayingChange,
                        onDraftPlayedChange = onDraftPortraitLyricPlayedChange,
                        onDraftUnplayedChange = onDraftPortraitLyricUnplayedChange,
                        onDraftPlayedCountChange = onDraftPortraitPlayedCountChange,
                        onDraftUpcomingCountChange = onDraftPortraitUpcomingCountChange,
                        onDraftLineSpacingChange = onDraftPortraitLineSpacingChange,
                        hazeState = settingsHazeState,
                        onDismiss = { closePortraitLyricStyleEditor(false) },
                        onBackToSettings = { closePortraitLyricStyleEditor(true) },
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (styleSnap != null && portraitStyleCloneAlpha > 0.001f) {
                        LyricStyleCloneLayer(
                            snapshot = styleSnap.copy(
                                playedCount = draftPortraitPlayedCount,
                                upcomingCount = draftPortraitUpcomingCount,
                                lineSpacingDp = draftPortraitLineSpacing,
                            ),
                            draftPlaying = draftPortraitLyricPlaying,
                            draftPlayed = draftPortraitLyricPlayed,
                            draftUnplayed = draftPortraitLyricUnplayed,
                            progress = styleT,
                            targetSlot = restSlot,
                            uiScale = portraitStage.uiScale,
                            contentAlpha = portraitStyleCloneAlpha,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        // 竖屏：右上短通知（贴外层 Box，避免挡在 Column 流式布局里）
        if (!isLandscape) {
            PlaybackCornerNotice(
                notice = state.notice,
                chromeProgress = 0f,
                topBase = 10.dp,
                endPad = 14.dp,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }

        // 竖屏黑胶：上滑盖住百科（不跟手）；横屏 / 歌词页不进入
        if (!isLandscape && (portraitWikiT > 0.001f || portraitWikiOpen)) {
            val wikiCookie = app.sessionRepository.session.value?.cookie.orEmpty()
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                val h = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                PortraitSongWikiOverlay(
                    track = track,
                    cookie = wikiCookie,
                    dismissSwipeThresholdPx = dismissSwipeThresholdPx,
                    onClose = closePortraitWiki,
                    onPlayInsertSong = onPlayInsertSong,
                    onOpenPlaylist = onOpenPlaylist,
                    onOpenAlbum = onOpenAlbum,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationY = (1f - portraitWikiT) * h
                        },
                )
            }
        }
        }
        stageBackdrop()
        playerColumn()
        portraitChrome()
        }
    }
}
