package com.kite.zmusic.ui.player

import androidx.compose.animation.AnimatedVisibility as AnimateVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.PlayerDisplayPrefs
import com.kite.zmusic.data.PlaylistSummary
import com.kite.zmusic.data.PortraitPlayerMode
import com.kite.zmusic.data.TrackExportOptions
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.tuneRowSubtitle
import com.kite.zmusic.playback.SleepTimerUi
import com.kite.zmusic.ui.catalog.launchTrackDownload
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.common.BACK_EDGE_RIGHT
import com.kite.zmusic.ui.common.UrlImage
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.common.predictiveBackLayer
import com.kite.zmusic.ui.common.rememberPredictiveBackUi
import com.kite.zmusic.ui.main.MainControls
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.pageSheetHazeStyle
import com.kite.zmusic.ui.notice.showIslandNotice
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.launch
import com.kite.zmusic.i18n.I18n
import com.kite.zmusic.i18n.t

private val MorePanelShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
private val MoreRowShape = RoundedCornerShape(14.dp)
private val MoreCoverShape = RoundedCornerShape(8.dp)

private enum class MorePage {
    Root,
    AddToPlaylist,
    Download,
    SleepTimer,
    Tune,
    Translation,
    OutputDevice,
    PlayerMode,
}

private val MoreDrillSlide = tween<IntOffset>(durationMillis = 320, easing = FastOutSlowInEasing)
private val MoreDrillFade = tween<Float>(durationMillis = 220)
private val MorePlaylistRowH = 64.dp
private val MoreNestedHeaderH = 72.dp
private val MoreSheetChromeH = 42.dp
private val MoreModeCardH = 68.dp

/**
 * 竖屏「更多」：与音源同壳从下方滑入。
 * 二级页从右侧全覆盖滑入，不用弹窗。
 */
@Composable
fun PortraitMoreSheet(
    track: TrackRow,
    onOpenPoster: () -> Unit,
    onOpenListenTogether: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
    displayPrefs: PlayerDisplayPrefs,
    onDisplayPrefsChange: (PlayerDisplayPrefs) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    excludePlaylistId: Long = 0L,
    visible: Boolean = true,
    maxHeight: Dp,
    onDragHandleVertical: (Float) -> Unit,
    onDragHandleEnd: () -> Unit,
    onCoverMinFrac: (Float?) -> Unit,
    /** 梦境页底栏没有曲谱、音源按钮，改由这里进入；经典页传 null 不显示。 */
    onOpenQueue: (() -> Unit)? = null,
    onOpenQuality: (() -> Unit)? = null,
) {
    var page by remember { mutableStateOf(MorePage.Root) }
    var heldNested by remember { mutableStateOf(MorePage.AddToPlaylist) }
    val nestedVisible = remember { MutableTransitionState(false) }
    LaunchedEffect(visible) {
        if (visible) page = MorePage.Root
    }
    if (page != MorePage.Root) heldNested = page
    nestedVisible.targetState = page != MorePage.Root
    val covering = nestedVisible.currentState || nestedVisible.targetState

    val app = LocalContext.current.applicationContext as ZMusicApplication
    val playlists by app.playlistCollectionRepository.playlists.collectAsStateWithLifecycle()
    val targets = remember(playlists, excludePlaylistId) {
        playlists
            .filter { it.isOwned && it.id != excludePlaylistId }
            .sortedWith(
                compareByDescending<PlaylistSummary> { it.isHeartPlaylist }
                    .thenBy { it.name },
            )
    }
    var addingId by remember { mutableStateOf<Long?>(null) }
    val sleepTimer by app.playbackBridge.sleepTimer.collectAsStateWithLifecycle()
    val audioOutput by app.audioOutputController.state.collectAsStateWithLifecycle()
    val tunePrefs by app.tunePrefsStore.prefs.collectAsStateWithLifecycle()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dragHandleVertical by rememberUpdatedState(onDragHandleVertical)
    val dragHandleEnd by rememberUpdatedState(onDragHandleEnd)
    val coverMinFracUpdated by rememberUpdatedState(onCoverMinFrac)
    LaunchedEffect(covering, heldNested, targets.size, maxHeight, navInset) {
        if (covering) {
            coverMinFracUpdated(
                moreCoverMinFrac(
                    page = heldNested,
                    playlistCount = targets.size,
                    maxHeight = maxHeight,
                    navInset = navInset,
                ),
            )
        } else {
            coverMinFracUpdated(null)
        }
    }

    PluginSurfaceSlot(id = "sheet/player.more", modifier = modifier) {
    Box(
        Modifier
            .fillMaxWidth()
            .fillMaxSize()
            .clip(MorePanelShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        MoreSheetGlass(hazeState = hazeState)
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = 14.dp)
                .navigationBarsPadding(),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { _, dragAmount ->
                                dragHandleVertical(dragAmount)
                            },
                            onDragEnd = { dragHandleEnd() },
                            onDragCancel = { dragHandleEnd() },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MainPalette.Hint),
                )
            }
            MorePageStack(
                nestedVisible = nestedVisible,
                heldNested = heldNested,
                track = track,
                targets = targets,
                addingId = addingId,
                sleepTimer = sleepTimer,
                audioOutputSubtitle = audioOutput.moreSubtitle,
                tuneSubtitle = tuneRowSubtitle(tunePrefs),
                displayPrefs = displayPrefs,
                hazeState = hazeState,
                onOpenAddToPlaylist = { page = MorePage.AddToPlaylist },
                onOpenDownload = { page = MorePage.Download },
                onOpenSleepTimer = { page = MorePage.SleepTimer },
                onOpenTune = { page = MorePage.Tune },
                onOpenTranslation = { page = MorePage.Translation },
                onOpenOutputDevice = { page = MorePage.OutputDevice },
                onOpenPlayerMode = { page = MorePage.PlayerMode },
                onOpenPoster = onOpenPoster,
                onOpenListenTogether = onOpenListenTogether,
                onOpenSettings = onOpenSettings,
                onOpenQueue = onOpenQueue,
                onOpenQuality = onOpenQuality,
                onDisplayPrefsChange = onDisplayPrefsChange,
                onBack = { page = MorePage.Root },
                onAddingId = { addingId = it },
                onClose = onClose,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
    }
    }
}

private fun moreCoverMinFrac(
    page: MorePage,
    playlistCount: Int,
    maxHeight: Dp,
    navInset: Dp,
): Float {
    val need = when (page) {
        MorePage.AddToPlaylist -> {
            val list = if (playlistCount <= 0) {
                80.dp
            } else {
                MorePlaylistRowH * playlistCount + 8.dp
            }
            MoreSheetChromeH + navInset + MoreNestedHeaderH + list
        }
        MorePage.Download -> {
            MoreSheetChromeH + navInset + MoreNestedHeaderH + 72.dp + 56.dp * 6 + 52.dp
        }
        MorePage.SleepTimer -> maxHeight * (2f / 3f)
        MorePage.Tune -> maxHeight * (2f / 3f)
        MorePage.OutputDevice -> {
            MoreSheetChromeH + navInset + MoreNestedHeaderH + 72.dp + 56.dp * 6
        }
        MorePage.Translation -> {
            MoreSheetChromeH + navInset + MoreNestedHeaderH + 72.dp + 56.dp * 4 + 28.dp
        }
        MorePage.PlayerMode -> {
            MoreSheetChromeH + navInset + MoreNestedHeaderH + 12.dp + MoreModeCardH * 2 + 8.dp + 16.dp
        }
        MorePage.Root -> maxHeight / 3f
    }
    return (need / maxHeight).coerceIn(1f / 3f, 1f)
}

@Composable
private fun MorePageStack(
    nestedVisible: MutableTransitionState<Boolean>,
    heldNested: MorePage,
    track: TrackRow,
    targets: List<PlaylistSummary>,
    addingId: Long?,
    sleepTimer: SleepTimerUi,
    audioOutputSubtitle: String,
    tuneSubtitle: String,
    displayPrefs: PlayerDisplayPrefs,
    hazeState: HazeState?,
    onOpenAddToPlaylist: () -> Unit,
    onOpenDownload: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenTune: () -> Unit,
    onOpenTranslation: () -> Unit,
    onOpenOutputDevice: () -> Unit,
    onOpenPlayerMode: () -> Unit,
    onOpenPoster: () -> Unit,
    onOpenListenTogether: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenQueue: (() -> Unit)?,
    onOpenQuality: (() -> Unit)?,
    onDisplayPrefsChange: (PlayerDisplayPrefs) -> Unit,
    onBack: () -> Unit,
    onAddingId: (Long?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.clipToBounds()) {
        val covering = nestedVisible.currentState || nestedVisible.targetState
        val backUi = rememberPredictiveBackUi(enabled = covering) {
            onBack()
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 8.dp),
        ) {
            Text(
                text = t("更多"),
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.2).sp,
                ),
            )
            Spacer(Modifier.height(14.dp))
            if (onOpenQueue != null) {
                MoreActionRow(
                    icon = ZIcons.Playlist,
                    title = t("曲谱"),
                    subtitle = t("接下来要播的歌"),
                    onClick = onOpenQueue,
                )
                Spacer(Modifier.height(8.dp))
            }
            if (onOpenQuality != null) {
                MoreActionRow(
                    icon = ZIcons.Quality,
                    title = t("音源"),
                    subtitle = t("切换播放音质"),
                    onClick = onOpenQuality,
                )
                Spacer(Modifier.height(8.dp))
            }
            MoreActionRow(
                icon = ZIcons.CollectPlaylist,
                title = t("添加到歌单"),
                subtitle = t("放到自己创建的歌单里"),
                onClick = onOpenAddToPlaylist,
            )
            Spacer(Modifier.height(8.dp))
            MoreActionRow(
                icon = ZIcons.GetApp,
                title = t("下载"),
                subtitle = t("保存到 Download/ZMusic"),
                onClick = onOpenDownload,
            )
            Spacer(Modifier.height(8.dp))
            MoreActionRow(
                icon = ZIcons.Timer,
                title = t("定时停止"),
                subtitle = sleepTimerRowSubtitle(sleepTimer),
                onClick = onOpenSleepTimer,
            )
            Spacer(Modifier.height(8.dp))
            MoreActionRow(
                icon = ZIcons.Handshake,
                title = t("一起听"),
                subtitle = t("邀请朋友同步听歌"),
                onClick = onOpenListenTogether,
            )
            Spacer(Modifier.height(8.dp))
            MoreActionRow(
                icon = ZIcons.Translate,
                title = t("翻译"),
                subtitle = translationRowSubtitle(displayPrefs),
                onClick = onOpenTranslation,
            )
            Spacer(Modifier.height(8.dp))
            MoreActionRow(
                icon = ZIcons.Speaker,
                title = t("输出设备"),
                subtitle = audioOutputSubtitle,
                onClick = onOpenOutputDevice,
            )
            Spacer(Modifier.height(8.dp))
            MoreActionRow(
                icon = ZIcons.GraphicEq,
                title = t("调音"),
                subtitle = tuneSubtitle,
                onClick = onOpenTune,
            )
            Spacer(Modifier.height(8.dp))
            MoreActionRow(
                icon = ZIcons.Wallpaper,
                title = t("海报"),
                subtitle = t("选歌词做成分享图"),
                onClick = onOpenPoster,
            )
            Spacer(Modifier.height(8.dp))
            MoreActionRow(
                icon = ZIcons.PlayerMode,
                title = t("播放器模式"),
                subtitle = t("当前：%s", portraitPlayerModeTitle(displayPrefs.portraitPlayerMode)),
                onClick = onOpenPlayerMode,
            )
            Spacer(Modifier.height(8.dp))
            MoreActionRow(
                icon = ZIcons.Settings,
                title = t("播放器设置"),
                subtitle = t("背景、歌词与布局"),
                onClick = onOpenSettings,
            )
        }
        AnimateVisibility(
            visibleState = nestedVisible,
            modifier = Modifier
                .matchParentSize()
                .zIndex(1f)
                .predictiveBackLayer(backUi),
            enter = slideInHorizontally(MoreDrillSlide) { it } + fadeIn(MoreDrillFade),
                        // 退场方向跟随手势边缘（同 SettingsDrillHost，防右缘快滑末尾横扫回屏）。
            exit = slideOutHorizontally(MoreDrillSlide) {
                if (backUi.swipeEdge == BACK_EDGE_RIGHT && backUi.progress > 0f) -it else it
            } + fadeOut(MoreDrillFade),
        ) {
            MoreNestedCover(
                page = heldNested,
                track = track,
                targets = targets,
                addingId = addingId,
                sleepTimer = sleepTimer,
                displayPrefs = displayPrefs,
                hazeState = hazeState,
                onBack = onBack,
                onAddingId = onAddingId,
                onDisplayPrefsChange = onDisplayPrefsChange,
                onClose = onClose,
            )
        }
    }
}

@Composable
private fun BoxScope.MoreSheetGlass(hazeState: HazeState?) {
    if (hazeState != null) {
        Box(
            Modifier
                .matchParentSize()
                .hazeEffect(state = hazeState, style = pageSheetHazeStyle()),
        )
    } else {
        Box(
            Modifier
                .matchParentSize()
                .background(MainPalette.Page.copy(alpha = 0.96f)),
        )
    }
    Box(
        Modifier
            .matchParentSize()
            .background(MainPalette.SheetWash),
    )
}

@Composable
private fun MoreNestedCover(
    page: MorePage,
    track: TrackRow,
    targets: List<PlaylistSummary>,
    addingId: Long?,
    sleepTimer: SleepTimerUi,
    displayPrefs: PlayerDisplayPrefs,
    hazeState: HazeState?,
    onBack: () -> Unit,
    onAddingId: (Long?) -> Unit,
    onDisplayPrefsChange: (PlayerDisplayPrefs) -> Unit,
    onClose: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        MoreSheetGlass(hazeState = hazeState)
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onBack,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = ZIcons.ChevronLeft,
                        contentDescription = t("返回"),
                        tint = MainPalette.Ink,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    text = when (page) {
                        MorePage.AddToPlaylist -> t("添加到歌单")
                        MorePage.Download -> t("下载")
                        MorePage.SleepTimer -> t("定时停止")
                        MorePage.Tune -> t("调音")
                        MorePage.Translation -> t("翻译")
                        MorePage.OutputDevice -> t("输出设备")
                        MorePage.PlayerMode -> t("播放器模式")
                        MorePage.Root -> t("更多")
                    },
                    style = TextStyle(
                        color = MainPalette.Ink,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        letterSpacing = (-0.2).sp,
                    ),
                )
            }
            when (page) {
                MorePage.AddToPlaylist -> {
                    PluginSurfaceSlot(
                        id = "sheet/player.more.add-playlist",
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                    Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = track.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            color = MainPalette.Secondary,
                            fontSize = 13.sp,
                        ),
                    )
                    Spacer(Modifier.height(12.dp))
                    BoxWithConstraints(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        if (targets.isEmpty()) {
                            Box(
                                Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = t("还没有可添加的歌单\n先在个人页创建一个"),
                                    style = TextStyle(
                                        color = MainPalette.Secondary,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                    ),
                                )
                            }
                        } else {
                            val listH = (MorePlaylistRowH * targets.size + 8.dp)
                                .coerceAtMost(maxHeight)
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(listH),
                                contentPadding = PaddingValues(bottom = 8.dp),
                            ) {
                                items(targets, key = { it.id }) { pl ->
                                    MorePlaylistRow(
                                        playlist = pl,
                                        enabled = addingId == null,
                                        onClick = {
                                            if (addingId != null) return@MorePlaylistRow
                                            onAddingId(pl.id)
                                            scope.launch {
                                                val msg = app.playlistEditor.addTrack(pl, track)
                                                context.showIslandNotice(msg, track.coverUrl)
                                                onAddingId(null)
                                                if (!isAddTrackFailure(msg)) onClose()
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    }
                    }
                }
                MorePage.Download -> {
                    PluginSurfaceSlot(
                        id = "sheet/player.more.download",
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                    Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = track.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            color = MainPalette.Secondary,
                            fontSize = 13.sp,
                        ),
                    )
                    Spacer(Modifier.height(12.dp))
                    MoreDownloadPanel(
                        track = track,
                        onClose = onClose,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                    )
                    }
                    }
                }
                MorePage.SleepTimer -> {
                    PluginSurfaceSlot(
                        id = "sheet/player.more.sleep",
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                    Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(12.dp))
                    PortraitSleepTimerPanel(
                        timer = sleepTimer,
                        onStart = { minutes, wait ->
                            app.playbackBridge.startSleepTimer(minutes, wait)
                            context.showIslandNotice(
                                t("将在 %s 分钟后停止播放", minutes),
                                track.coverUrl,
                            )
                        },
                        onCancel = {
                            app.playbackBridge.cancelSleepTimer()
                            context.showIslandNotice(t("已取消定时停止"), track.coverUrl)
                        },
                        onWaitChange = { app.playbackBridge.setSleepTimerWaitForTrackEnd(it) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                    }
                    }
                }
                MorePage.Tune -> {
                    PluginSurfaceSlot(
                        id = "sheet/player.more.tune",
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                    Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(12.dp))
                    PortraitTunePanel(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                    }
                    }
                }
                MorePage.Translation -> {
                    PluginSurfaceSlot(
                        id = "sheet/player.more.translation",
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                    Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(12.dp))
                    MoreTranslationPanel(
                        prefs = displayPrefs,
                        onPrefsChange = onDisplayPrefsChange,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                    )
                    }
                    }
                }
                MorePage.OutputDevice -> {
                    PluginSurfaceSlot(
                        id = "sheet/player.more.output",
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                    Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(12.dp))
                    PortraitAudioOutputPanel(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                    }
                    }
                }
                MorePage.PlayerMode -> {
                    PluginSurfaceSlot(
                        id = "sheet/player.more.mode",
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                    Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(12.dp))
                    MorePlayerModePanel(
                        selected = displayPrefs.portraitPlayerMode,
                        onSelect = { mode ->
                            if (mode != displayPrefs.portraitPlayerMode) {
                                onDisplayPrefsChange(displayPrefs.copy(portraitPlayerMode = mode))
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                    )
                    }
                    }
                }
                MorePage.Root -> Unit
            }
        }
    }
}

private fun isAddTrackFailure(msg: String): Boolean {
    val zh = I18n.sourceOf(msg)
    return zh.contains("失败") ||
        zh.startsWith("请先") ||
        zh.startsWith("无法") ||
        zh.startsWith("只能")
}

private fun portraitPlayerModeTitle(mode: PortraitPlayerMode): String = when (mode) {
    PortraitPlayerMode.Classic -> t("经典模式")
    PortraitPlayerMode.Dream -> t("梦境模式")
}

@Composable
private fun MorePlayerModePanel(
    selected: PortraitPlayerMode,
    onSelect: (PortraitPlayerMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MorePlayerModeCard(
            icon = ZIcons.Album,
            title = portraitPlayerModeTitle(PortraitPlayerMode.Classic),
            subtitle = t("黑胶唱片与沉浸歌词"),
            selected = selected == PortraitPlayerMode.Classic,
            onClick = { onSelect(PortraitPlayerMode.Classic) },
        )
        MorePlayerModeCard(
            icon = ZIcons.PlayerMode,
            title = portraitPlayerModeTitle(PortraitPlayerMode.Dream),
            subtitle = t("封面融进背景，逐字歌词"),
            selected = selected == PortraitPlayerMode.Dream,
            onClick = { onSelect(PortraitPlayerMode.Dream) },
        )
    }
}

@Composable
private fun MorePlayerModeCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val onT by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "morePlayerModeOn",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(MoreModeCardH)
            .clip(MoreRowShape)
            .background(MainPalette.Card)
            .background(MainPalette.Accent.copy(alpha = 0.14f * onT))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) MainPalette.Accent else MainPalette.Ink,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = TextStyle(
                    color = if (selected) MainPalette.Accent else MainPalette.Ink,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
            )
        }
        Icon(
            imageVector = ZIcons.Check,
            contentDescription = null,
            tint = MainPalette.Accent,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer {
                    alpha = onT
                    scaleX = 0.6f + 0.4f * onT
                    scaleY = 0.6f + 0.4f * onT
                },
        )
    }
}

private fun translationRowSubtitle(prefs: PlayerDisplayPrefs): String = when {
    !prefs.portraitLyricPreferTranslation -> t("有译文时显示翻译歌词")
    prefs.portraitLyricTranslationCoexist -> t("已开启 · 原文与译文并存")
    else -> t("已开启 · 覆盖原歌词")
}

@Composable
private fun MoreDownloadPanel(
    track: TrackRow,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val initial = remember { app.trackExportRepository.lastOptions() }
    var quality by remember { mutableStateOf(initial.quality) }
    var includeCover by remember { mutableStateOf(initial.includeCover) }
    var includeLyrics by remember { mutableStateOf(initial.includeLyrics) }
    var includeMetadata by remember { mutableStateOf(initial.includeMetadata) }
    var busy by remember { mutableStateOf(false) }
    val switchColors = MainControls.switchColors()
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(MoreRowShape)
                .background(MainPalette.Card)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                text = t("音质"),
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
            )
            Spacer(Modifier.height(8.dp))
            AudioQualityGrid(
                selected = quality,
                onSelect = { quality = it },
                compact = true,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${quality.title} · ${quality.caption}",
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
            )
        }
        MoreSwitchRow(
            title = t("封面"),
            subtitle = t("封面图单独存一份"),
            checked = includeCover,
            enabled = true,
            switchColors = switchColors,
            onCheckedChange = { includeCover = it },
        )
        MoreSwitchRow(
            title = t("歌词"),
            subtitle = t("原文和翻译各一份 .lrc"),
            checked = includeLyrics,
            enabled = true,
            switchColors = switchColors,
            onCheckedChange = { includeLyrics = it },
        )
        MoreSwitchRow(
            title = t("元数据"),
            subtitle = t("歌名、歌手、专辑写入 music.json"),
            checked = includeMetadata,
            enabled = true,
            switchColors = switchColors,
            onCheckedChange = { includeMetadata = it },
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(MoreRowShape)
                .background(MainPalette.Accent)
                .clickable(
                    enabled = !busy,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        if (busy) return@clickable
                        busy = true
                        val options = TrackExportOptions(
                            quality = quality,
                            includeCover = includeCover,
                            includeLyrics = includeLyrics,
                            includeMetadata = includeMetadata,
                        )
                        app.trackExportRepository.rememberOptions(options)
                        launchTrackDownload(app, track, options)
                        onClose()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = t("下载"),
                style = TextStyle(
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
            )
        }
    }
}

@Composable
private fun MoreTranslationPanel(
    prefs: PlayerDisplayPrefs,
    onPrefsChange: (PlayerDisplayPrefs) -> Unit,
    modifier: Modifier = Modifier,
) {
    val transOn = prefs.portraitLyricPreferTranslation
    val coexist = prefs.portraitLyricTranslationCoexist
    val coexistEnabled = transOn
    val pairEnabled = transOn && coexist
    val switchColors = MainControls.switchColors()
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MoreSwitchRow(
            title = t("显示翻译歌词"),
            subtitle = t("开启后，有译文的歌曲按下方方式显示"),
            checked = transOn,
            enabled = true,
            switchColors = switchColors,
            onCheckedChange = { on ->
                onPrefsChange(prefs.copy(portraitLyricPreferTranslation = on))
            },
        )
        MoreChoiceRow(
            title = t("显示方式"),
            subtitle = if (coexist) t("播放中显示原文和译文两行") else t("有译文时只显示翻译"),
            labels = listOf(t("覆盖原歌词"), t("与原文并存")),
            selectedIndex = if (coexist) 1 else 0,
            enabled = coexistEnabled,
            onSelect = { index ->
                onPrefsChange(prefs.copy(portraitLyricTranslationCoexist = index == 1))
            },
        )
        MoreChoiceRow(
            title = t("两行顺序"),
            subtitle = if (prefs.portraitLyricOriginalOnTop) t("原文在上 · 译文在下") else t("译文在上 · 原文在下"),
            labels = listOf(t("原文在上"), t("原文在下")),
            selectedIndex = if (prefs.portraitLyricOriginalOnTop) 0 else 1,
            enabled = pairEnabled,
            onSelect = { index ->
                onPrefsChange(prefs.copy(portraitLyricOriginalOnTop = index == 0))
            },
        )
        MoreSwitchRow(
            title = t("其余歌词显示译文"),
            subtitle = if (prefs.portraitLyricOthersShowTranslation) {
                t("已播和待播行也显示译文")
            } else {
                t("只有播放中显示译文")
            },
            checked = prefs.portraitLyricOthersShowTranslation,
            enabled = pairEnabled,
            switchColors = switchColors,
            onCheckedChange = { on ->
                onPrefsChange(prefs.copy(portraitLyricOthersShowTranslation = on))
            },
        )
    }
}

@Composable
private fun MoreSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    switchColors: androidx.compose.material3.SwitchColors,
    onCheckedChange: (Boolean) -> Unit,
) {
    val enT by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.40f,
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "moreSwitchEn",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = enT }
            .clip(MoreRowShape)
            .background(MainPalette.Card)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onCheckedChange(!checked) },
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = switchColors,
        )
    }
}

@Composable
private fun MoreChoiceRow(
    title: String,
    subtitle: String,
    labels: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    val enT by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.40f,
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "moreChoiceEn",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = enT }
            .clip(MoreRowShape)
            .background(MainPalette.Card)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = title,
            style = TextStyle(
                color = MainPalette.Ink,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
            ),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = TextStyle(
                color = MainPalette.Secondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            ),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MainPalette.TrackOff),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                val on = index == selectedIndex
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (on) MainPalette.Accent.copy(alpha = 0.18f) else Color.Transparent,
                        )
                        .clickable(
                            enabled = enabled,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(index) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = TextStyle(
                            color = if (on) MainPalette.Accent else MainPalette.Secondary,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                            fontSize = 13.sp,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MoreRowShape)
            .background(MainPalette.Card)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MainPalette.Ink,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
            )
        }
        Icon(
            imageVector = ZIcons.ChevronRight,
            contentDescription = null,
            tint = MainPalette.Hint,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun MorePlaylistRow(
    playlist: PlaylistSummary,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MoreRowShape)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UrlImage(
            url = playlist.resolvedCoverUrl(),
            contentDescription = playlist.name,
            modifier = Modifier
                .size(48.dp)
                .clip(MoreCoverShape)
                .background(MainPalette.Placeholder),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (playlist.isHeartPlaylist) {
                    t("喜欢的音乐")
                } else {
                    t("%s 首", playlist.trackCount)
                },
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 12.sp,
                ),
            )
        }
    }
}
