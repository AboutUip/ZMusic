package com.kite.zmusic.ui.main

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.AppMode
import com.kite.zmusic.data.ChromeGlassMode
import com.kite.zmusic.data.ChromeWallpaperState
import com.kite.zmusic.data.NetworkCommand
import com.kite.zmusic.data.NetworkPhase
import com.kite.zmusic.data.NetworkPhaseLogic
import com.kite.zmusic.data.SessionRepository
import com.kite.zmusic.data.TrackArtist
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.playback.MvPlayback
import com.kite.zmusic.playback.PlaybackMode
import com.kite.zmusic.playback.PlaybackViewModel
import com.kite.zmusic.plugin.PluginDebugProbe
import com.kite.zmusic.ui.settings.DebugLogPage
import com.kite.zmusic.plugin.PluginLookPresent
import com.kite.zmusic.ui.artist.resolveTrackArtists
import com.kite.zmusic.ui.chrome.ChromeWallpaperLayer
import com.kite.zmusic.ui.chrome.LocalChromeWallpaperFrame
import com.kite.zmusic.ui.chrome.LocalChromeWallpaperPainted
import com.kite.zmusic.ui.chrome.LocalWallpaperViewport
import com.kite.zmusic.ui.chrome.WallpaperViewport
import com.kite.zmusic.ui.chrome.chromePage
import com.kite.zmusic.ui.chrome.chromeWallpaperSurface
import com.kite.zmusic.ui.chrome.pagerPageKeepsOwnWallpaperLayer
import com.kite.zmusic.ui.chrome.pagerPageShowsOwnWallpaper
import com.kite.zmusic.ui.chrome.preloadWallpaperBitmap
import com.kite.zmusic.ui.chrome.wallpaperSurface
import com.kite.zmusic.ui.home.HomeRefreshBridge
import com.kite.zmusic.ui.home.HomeStagePagerBlock
import com.kite.zmusic.ui.home.HomeStagePose
import com.kite.zmusic.ui.home.LocalHomeRefreshBridge
import com.kite.zmusic.ui.home.LocalHomeStageGate
import com.kite.zmusic.ui.home.LocalHomeStagePagerBlock
import com.kite.zmusic.ui.home.LocalHomeStagePose
import com.kite.zmusic.ui.home.homeStageFollow
import com.kite.zmusic.ui.home.homeStageHorizontalContent
import com.kite.zmusic.ui.home.LocalLoftChromeReveal
import com.kite.zmusic.ui.home.LocalMainFloorLocked
import com.kite.zmusic.ui.home.homeLoftArmed
import com.kite.zmusic.ui.home.homeLoftChromeReveal
import com.kite.zmusic.ui.home.loftHitBlock
import com.kite.zmusic.ui.home.MainFloorLock
import com.kite.zmusic.ui.home.MainLoftHost
import com.kite.zmusic.ui.common.PredictiveBackAxis
import com.kite.zmusic.ui.common.dismissSoftwareImeIfAwake
import com.kite.zmusic.ui.common.hideSoftwareIme
import com.kite.zmusic.ui.common.isSoftwareImeVisible
import com.kite.zmusic.ui.common.predictiveBackLayer
import com.kite.zmusic.ui.common.rememberPredictiveBackUi
import com.kite.zmusic.ui.catalog.PlaylistManageBar
import com.kite.zmusic.ui.catalog.PlaylistManageBridge
import com.kite.zmusic.ui.library.SpaceDarkBarsProgress
import com.kite.zmusic.ui.library.spaceChromeLeave
import com.kite.zmusic.ui.mv.MvPlayerScreen
import com.kite.zmusic.ui.user.LocalUserAvatarHandoff
import com.kite.zmusic.ui.user.UserAvatarFlightDriver
import com.kite.zmusic.ui.user.UserAvatarFlightOverlay
import com.kite.zmusic.ui.user.UserAvatarHandoff
import com.kite.zmusic.data.PlaybackChromeMode
import com.kite.zmusic.ui.player.MiniPlayerBar
import com.kite.zmusic.ui.player.PlaybackIsland
import com.kite.zmusic.ui.player.FoliaLandscapePlayer
import com.kite.zmusic.ui.player.FoliaWebSession
import com.kite.zmusic.ui.player.foliaPagePackaged
import com.kite.zmusic.ui.player.NowPlayingScreen
import com.kite.zmusic.ui.player.LocalPlayerExpand
import com.kite.zmusic.ui.player.PlayerExpandFlightLayer
import com.kite.zmusic.ui.player.PlayerExpandFlightProgress
import com.kite.zmusic.ui.player.PlayerExpandHost
import com.kite.zmusic.ui.player.PlayerExpandState
import com.kite.zmusic.ui.theme.TextTheme
import com.kite.zmusic.ui.player.formulaMiniBarRect
import com.kite.zmusic.ui.player.isAnchorValid
import com.kite.zmusic.ui.player.acceptsRestingMiniBar
import com.kite.zmusic.ui.player.preferCloseMiniBar
import com.kite.zmusic.ui.plugin.PluginPageChrome
import com.kite.zmusic.ui.plugin.PluginPageScreen
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.notice.showIslandNotice
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.kite.zmusic.i18n.t

private val MainPagerDestinations = MainDestination.entries

/** Dock 松手切页：轻滑过约 1/4 格即切；滑得够远可一次到个人，不限一页。 */
private const val DockCommitFraction = 0.22f
private const val DockFlingTabsPerSec = 3.2f

/**
 * 浅色主壳：内容全幅滚动，底部悬浮 Dock + 迷你播放条叠在内容之上。
 */
@Composable
fun MainShell(
    sessionRepository: SessionRepository,
    playback: PlaybackViewModel,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playingTrackId by remember(playback) {
        playback.ui.map { it.currentTrack?.id ?: 0L }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(playback.ui.value.currentTrack?.id ?: 0L)
    val playingSourceId by remember(playback) {
        playback.ui.map { it.sourcePlaylistId ?: 0L }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(playback.ui.value.sourcePlaylistId ?: 0L)
    val playWhenReady by remember(playback) {
        playback.ui.map { it.playWhenReady }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(playback.ui.value.playWhenReady)
    var showFullPlayer by rememberSaveable { mutableStateOf(false) }
    var overlayStack by remember { mutableStateOf<List<MainOverlay>>(emptyList()) }
    var playerOverlayLift by remember { mutableStateOf(false) }
    val userAvatarHandoff = remember { UserAvatarHandoff() }
    LaunchedEffect(playerOverlayLift, overlayStack.isEmpty(), userAvatarHandoff.active) {
        if (!playerOverlayLift || overlayStack.isNotEmpty() || userAvatarHandoff.active) return@LaunchedEffect
        delay(360)
        if (overlayStack.isEmpty() && !userAvatarHandoff.active) playerOverlayLift = false
    }
    val playlistManage = remember { PlaylistManageBridge() }
    var userSpaceProgress by remember { mutableFloatStateOf(0f) }
    val overlay = overlayStack.lastOrNull()
    val context = LocalContext.current
    val app = context.applicationContext as ZMusicApplication
    LaunchedEffect(playingSourceId, playWhenReady) {
        if (!playWhenReady || playingSourceId <= 0L) return@LaunchedEffect
        val pl = app.playlistCollectionRepository.find(playingSourceId)
        if (pl != null && !pl.isOwned) {
            app.recentCollectionStore.touchPlaylist(playingSourceId)
        }
    }
    val pluginDebug by app.pluginDebugStore.enabled.collectAsStateWithLifecycle()
    val pluginPages by app.pluginEngine.ui.pages.collectAsStateWithLifecycle()
    val probeReady = pluginPages[PluginDebugProbe.ID]?.containsKey(PluginDebugProbe.PAGE) == true
    val showProbeTab = pluginDebug && probeReady
    val probeNavigate = remember { mutableStateOf({}) }
    val probeLeave = remember { mutableStateOf({}) }
    val net by app.networkMode.state.collectAsStateWithLifecycle()
    fun pushOverlay(next: MainOverlay) {
        val phase = net.phase
        val online = net.online
        if (!online && next is MainOverlay.Search) {
            context.showIslandNotice(t("搜索需要网络"))
            return
        }
        if (!online && next is MainOverlay.ProfileEdit) {
            context.showIslandNotice(t("编辑资料需要网络"))
            return
        }
        if (!online && next is MainOverlay.UserRelations) {
            context.showIslandNotice(
                if (next.fans) t("查看粉丝需要网络") else t("查看关注需要网络"),
            )
            return
        }
        if (phase == NetworkPhase.Offline &&
            next !is MainOverlay.CachedSongs &&
            next !is MainOverlay.RecentPlay &&
            next !is MainOverlay.RecentPlaySearch &&
            next !is MainOverlay.Settings &&
            next !is MainOverlay.CreativeWorkshop &&
            next !is MainOverlay.PluginPage
        ) {
            return
        }
        if (next is MainOverlay.Mv) {
            val cur = overlayStack.lastOrNull() as? MainOverlay.Mv
            if (cur?.id == next.id) return
            overlayStack = overlayStack.filter { it !is MainOverlay.Mv } + next
            return
        }
        if (overlayStack.lastOrNull()?.stackKey() == next.stackKey()) return
        overlayStack = overlayStack + next
    }
    fun popOverlay() {
        overlayStack = overlayStack.dropLast(1)
    }
    /**
     * 叠层返回统一出口:飞行进来的用户主页走头像返程(与系统返回同一条
     * 连贯动画),其余页面普通出栈。左上角返回箭头与系统返回都走这里。
     */
    fun popOverlayOrExitUserFlight() {
        val top = overlayStack.lastOrNull()
        val flyingUserHome = playerOverlayLift &&
            userAvatarHandoff.active &&
            userAvatarHandoff.origin != null &&
            (top as? MainOverlay.User)?.id == userAvatarHandoff.userId
        if (flyingUserHome) {
            userAvatarHandoff.requestExit()
        } else {
            popOverlay()
        }
    }
    LaunchedEffect(pluginDebug) {
        if (!pluginDebug) {
            overlayStack = overlayStack.filterNot {
                it is MainOverlay.PluginPage && it.pluginId == PluginDebugProbe.ID
            }
            probeLeave.value()
        }
    }
    val onPluginUiCommand = rememberUpdatedState<(com.kite.zmusic.plugin.PluginUiCommand) -> Unit> { cmd ->
        when (cmd) {
            is com.kite.zmusic.plugin.PluginUiCommand.OpenPage -> {
                if (cmd.pluginId == PluginDebugProbe.ID) {
                    probeNavigate.value()
                } else {
                    val next = MainOverlay.PluginPage(cmd.pluginId, cmd.pageName, cmd.instance)
                    val depth = overlayStack.count {
                        it is MainOverlay.PluginPage && it.pluginId == cmd.pluginId
                    }
                    if (depth < com.kite.zmusic.plugin.PluginUiBridge.MAX_STACK &&
                        overlayStack.none { it.stackKey() == next.stackKey() }
                    ) {
                        pushOverlay(next)
                    }
                }
            }
            is com.kite.zmusic.plugin.PluginUiCommand.ClosePlugin -> {
                overlayStack = overlayStack.filterNot {
                    it is MainOverlay.PluginPage && it.pluginId == cmd.pluginId
                }
                if (cmd.pluginId == PluginDebugProbe.ID) probeLeave.value()
            }
            is com.kite.zmusic.plugin.PluginUiCommand.ClosePage ->
                overlayStack = overlayStack.filterNot {
                    it is MainOverlay.PluginPage &&
                        it.pluginId == cmd.pluginId &&
                        it.pageName == cmd.pageName
                }
            is com.kite.zmusic.plugin.PluginUiCommand.Back -> {
                val top = overlayStack.lastOrNull() as? MainOverlay.PluginPage
                if (top?.pluginId == cmd.pluginId) popOverlay()
            }
        }
    }
    LaunchedEffect(app.pluginEngine.ui) {
        app.pluginEngine.ui.consumePendingOpen()?.let { frame ->
            onPluginUiCommand.value(
                com.kite.zmusic.plugin.PluginUiCommand.OpenPage(
                    frame.pluginId,
                    frame.pageName,
                    frame.instance,
                ),
            )
        }
        app.pluginEngine.ui.commands.collect { cmd ->
            onPluginUiCommand.value(cmd)
        }
    }
    LaunchedEffect(overlayStack) {
        app.pluginEngine.ui.syncOpenStack(
            overlayStack.mapNotNull { overlay ->
                val page = overlay as? MainOverlay.PluginPage ?: return@mapNotNull null
                com.kite.zmusic.plugin.PluginOpenFrame(page.pluginId, page.pageName, page.instance)
            },
        )
    }

    val landscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val dockInsetHold = remember { mutableStateOf(0.dp) }
    val dockRestBottomHold = remember { mutableStateOf(0.dp) }
    val dockRestBottomLandscape = remember { mutableStateOf(landscape) }
    val density = LocalDensity.current
    val chromeView = LocalView.current
    val activity = LocalActivity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val mvActive by remember(app.mvPlayback) {
        app.mvPlayback.ui.map { it.active }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(app.mvPlayback.ui.value.active)
    val playbackChrome by app.playbackChromeStore.mode.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val expand = remember {
        PlayerExpandState(scope, initiallyOpen = showFullPlayer)
    }
    val foliaLandscape by app.foliaSupportStore.enabled.collectAsStateWithLifecycle()
    val foliaPackaged = remember { foliaPagePackaged(context) }
    SideEffect {
        expand.foliaHandoff = landscape && foliaLandscape && foliaPackaged
    }
    val playerHeld = showFullPlayer || expand.mounted
    LaunchedEffect(playerHeld) {
        app.listenTogether.setPlayerForeground(playerHeld)
    }
    // 进播放页：监测输入法是否仍醒着；是则显性收回（覆盖自动/手动、横竖屏）。
    LaunchedEffect(playerHeld) {
        if (!playerHeld) return@LaunchedEffect
        fun dismissIfAwake() {
            dismissSoftwareImeIfAwake(
                chromeView,
                activity,
                hideComposeKeyboard = { keyboard?.hide() },
                clearComposeFocus = { focusManager.clearFocus(force = true) },
            )
        }
        dismissIfAwake()
        // insets / InputConnection 可能晚一拍；再补两次，仍醒则强制 hide。
        delay(48)
        dismissIfAwake()
        delay(160)
        if (isSoftwareImeVisible(chromeView) ||
            chromeView.findFocus() != null ||
            activity?.currentFocus != null
        ) {
            keyboard?.hide()
            focusManager.clearFocus(force = true)
            hideSoftwareIme(chromeView, activity)
        }
    }
    // 播放页卸掉后 Compose insets 可能还有几帧是 0。多冻几帧，且冻结期内不要改 rest。
    var restPadLatch by remember { mutableIntStateOf(0) }
    LaunchedEffect(playerHeld) {
        if (playerHeld) {
            restPadLatch = 1
            return@LaunchedEffect
        }
        repeat(8) { withFrameNanos { } }
        restPadLatch = 0
    }

    val navBarLive = remember { mutableStateOf(0.dp) }

    fun readViewNavBarDp(): Dp {
        val px = ViewCompat.getRootWindowInsets(chromeView)
            ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
            ?.bottom
            ?: 0
        return with(density) { px.toDp() }
    }

    fun stableNavBarDp(composeNav: Dp): Dp {
        val fromView = readViewNavBarDp()
        return maxOf(composeNav, fromView)
    }

    fun rememberDockRestBottom(navBottom: Dp) {
        val next = navBottom + FloatingChromeBottom
        val held = dockRestBottomHold.value
        val sameOrient = dockRestBottomLandscape.value == landscape
        // 横竖屏都不要把瞬时塌掉的 navigationBars 写成新的休息底距。
        if (navBottom <= 0.dp && held > FloatingChromeBottom) {
            return
        }
        if (sameOrient && held > FloatingChromeBottom && next + 1.dp < held) {
            return
        }
        dockRestBottomHold.value = next
        dockRestBottomLandscape.value = landscape
    }

    fun formulaPlayerHomePx(): Int {
        val bottomGap = if (dockRestBottomHold.value > FloatingChromeBottom) {
            dockRestBottomHold.value
        } else {
            stableNavBarDp(navBarLive.value) + FloatingChromeBottom
        }
        val dockPart = if (landscape || overlay != null) {
            0.dp
        } else {
            FloatingDockHeight + FloatingChromeGap
        }
        return with(density) {
            (bottomGap + dockPart + MiniPlayerStackHeight).roundToPx()
        }
    }

    fun formulaMiniBarInShell(): Rect {
        val side = with(density) {
            (if (landscape) 20.dp else FloatingChromeSide).toPx()
        }
        val rail = with(density) {
            if (landscape) LandscapeRailWidth.toPx() else 0f
        }
        val barH = with(density) { MiniPlayerStackHeight.toPx() }
        val maxBarW = if (landscape) {
            Float.POSITIVE_INFINITY
        } else {
            with(density) { MiniPlayerMaxWidth.toPx() }
        }
        return formulaMiniBarRect(
            shell = expand.shellRect,
            sidePx = side,
            railPx = rail,
            barH = barH,
            homeFromBottom = formulaPlayerHomePx().toFloat(),
            maxBarWidthPx = maxBarW,
        )
    }

    fun captureDockForPlayer() {
        rememberDockRestBottom(stableNavBarDp(navBarLive.value))
        val next = formulaMiniBarInShell()
        if (next.isAnchorValid()) {
            expand.fallbackMiniBar = next
        }
    }

    fun islandExpandSource(): Boolean =
        playbackChrome == PlaybackChromeMode.Island && !mvActive && playingTrackId > 0L

    fun openFullPlayer() {
        // 打开当下立刻收一次，避免展开动画期间键盘挡画面。
        dismissSoftwareImeIfAwake(
            chromeView,
            activity,
            hideComposeKeyboard = { keyboard?.hide() },
            clearComposeFocus = { focusManager.clearFocus(force = true) },
        )
        // 灵动岛的落点由岛自己钉住；这里再写成底栏公式会把展开起点拽回去。
        if (!islandExpandSource()) captureDockForPlayer()
        showFullPlayer = true
        expand.open()
    }

    fun closeFullPlayer() {
        if (!islandExpandSource() && dockRestBottomLandscape.value != landscape) {
            rememberDockRestBottom(stableNavBarDp(navBarLive.value))
        }
        // 关闭这一下布局还没闪。落点用当前真实迷你条，不要用少了导航条的公式盖掉。
        val live = expand.toShell(expand.miniBar)
        if (live.isAnchorValid()) {
            expand.fallbackMiniBar = live
        } else if (!islandExpandSource()) {
            expand.fallbackMiniBar = preferCloseMiniBar(
                expand.fallbackMiniBar,
                formulaMiniBarInShell(),
            )
        }
        showFullPlayer = false
        expand.close()
    }

    var pendingPluginDest by remember { mutableStateOf<MainDestination?>(null) }
    SideEffect {
        app.pluginEngine.setNavigator { req ->
            when (req.name) {
                "player" -> {
                    openFullPlayer()
                    true
                }
                "search" -> {
                    pushOverlay(MainOverlay.Search)
                    true
                }
                "settings" -> {
                    pushOverlay(MainOverlay.Settings)
                    true
                }
                "charts" -> {
                    pushOverlay(MainOverlay.Charts)
                    true
                }
                "fm" -> {
                    pushOverlay(MainOverlay.Fm)
                    true
                }
                "daily" -> {
                    pushOverlay(MainOverlay.Daily)
                    true
                }
                "cloud" -> {
                    pushOverlay(MainOverlay.CloudDisk)
                    true
                }
                "workshop" -> {
                    pushOverlay(MainOverlay.CreativeWorkshop)
                    true
                }
                "back" -> when {
                    showFullPlayer -> {
                        closeFullPlayer()
                        true
                    }
                    overlayStack.isNotEmpty() -> {
                        popOverlay()
                        true
                    }
                    else -> false
                }
                "home" -> {
                    if (showFullPlayer) closeFullPlayer()
                    overlayStack = emptyList()
                    true
                }
                "destination" -> {
                    val dest = when (req.title.trim().lowercase()) {
                        "home", "主页" -> MainDestination.Home
                        "features", "功能" -> MainDestination.Features
                        "profile", "个人" -> MainDestination.Profile
                        else -> null
                    } ?: return@setNavigator false
                    if (showFullPlayer) closeFullPlayer()
                    pendingPluginDest = dest
                    true
                }
                "appMode" -> {
                    val mode = when (req.title.trim().lowercase()) {
                        "music", "音乐" -> AppMode.Music
                        "podcast", "播客" -> AppMode.Podcast
                        "chat", "对话" -> AppMode.Chat
                        else -> null
                    } ?: return@setNavigator false
                    app.appModeStore.set(mode)
                    true
                }
                "settingsPage" -> {
                    pushOverlay(MainOverlay.Settings)
                    com.kite.zmusic.plugin.PluginSettingsNav.request(req.title)
                    true
                }
                "overlay" -> {
                    val key = req.title.trim()
                    if (key.isEmpty() || key.equals("none", true) || key.equals("null", true)) {
                        overlayStack = emptyList()
                        true
                    } else {
                        val next = MainOverlay.fromStackKey(key) ?: return@setNavigator false
                        pushOverlay(next)
                        true
                    }
                }
                "playlist" -> {
                    pushOverlay(MainOverlay.Playlist(req.id, req.title.ifBlank { req.id.toString() }))
                    true
                }
                "album" -> {
                    pushOverlay(MainOverlay.Album(req.id, req.title.ifBlank { req.id.toString() }))
                    true
                }
                "artist" -> {
                    pushOverlay(MainOverlay.Artist(req.id, req.title.ifBlank { req.id.toString() }))
                    true
                }
                "mv" -> {
                    pushOverlay(MainOverlay.Mv(req.id, req.title.ifBlank { req.id.toString() }))
                    true
                }
                "user" -> {
                    pushOverlay(MainOverlay.User(req.id, req.title.ifBlank { req.id.toString() }))
                    true
                }
                else -> false
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { app.pluginEngine.setNavigator(null) }
    }

    val pendingOpenPlayer by playback.pendingOpenPlayer.collectAsStateWithLifecycle()
    LaunchedEffect(pendingOpenPlayer, playingTrackId, mvActive) {
        if (!pendingOpenPlayer) return@LaunchedEffect
        if (mvActive) {
            playback.consumeOpenPlayerRequest()
            val mv = app.mvPlayback.ui.value
            if (mv.mvId <= 0L) return@LaunchedEffect
            // 通知栏点进：与歌曲进播放页对等，拉起当前 MV。
            if (showFullPlayer || expand.mounted) closeFullPlayer()
            pushOverlay(
                MainOverlay.Mv(
                    id = mv.mvId,
                    title = mv.title,
                    coverUrl = mv.coverUrl,
                    artist = mv.artistLine,
                ),
            )
            return@LaunchedEffect
        }
        if (playingTrackId > 0L) {
            if (app.appModeStore.current() != AppMode.Music) return@LaunchedEffect
            if (app.podcastPlayMemory.contains(playingTrackId)) return@LaunchedEffect
            playback.consumeOpenPlayerRequest()
            openFullPlayer()
        }
    }
    var pendingPlay by remember { mutableStateOf<PendingPlayRequest?>(null) }
    var pendingInsert by remember { mutableStateOf<TrackRow?>(null) }
    var pendingFm by remember { mutableStateOf(false) }
    var pendingIntelligenceFromContext by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingPlay
        pendingPlay = null
        val insert = pendingInsert
        pendingInsert = null
        val startFm = pendingFm
        pendingFm = false
        val intelCtx = pendingIntelligenceFromContext
        pendingIntelligenceFromContext = false
        if (pending != null) {
            playback.playQueue(
                pending.tracks,
                pending.startIndex,
                pending.playlistId,
                pending.playlistTitle,
                sceneSession = !pending.sceneId.isNullOrBlank(),
                sceneId = pending.sceneId,
            )
            openFullPlayer()
            if (!granted) {
                context.showIslandNotice(t("未开启通知时，系统可能在息屏后限制后台播放"))
            }
        } else if (insert != null) {
            playback.playInsertAfterCurrent(insert)
            openFullPlayer()
            if (!granted) {
                context.showIslandNotice(t("未开启通知时，系统可能在息屏后限制后台播放"))
            }
        } else if (startFm) {
            playback.startPersonalFm { openFullPlayer() }
            if (!granted) {
                context.showIslandNotice(t("未开启通知时，系统可能在息屏后限制后台播放"))
            }
        } else if (intelCtx) {
            playback.startIntelligenceFromContext { openFullPlayer() }
            if (!granted) {
                context.showIslandNotice(t("未开启通知时，系统可能在息屏后限制后台播放"))
            }
        }
    }

    fun playTracksWithNotificationPermission(
        list: List<TrackRow>,
        idx: Int,
        plId: Long?,
        plTitle: String?,
        sceneId: String? = null,
    ) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingPlay = PendingPlayRequest(list, idx, plId, plTitle, sceneId)
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        playback.playQueue(
            list,
            idx,
            plId,
            plTitle,
            sceneSession = !sceneId.isNullOrBlank(),
            sceneId = sceneId,
        )
        openFullPlayer()
    }

    fun playSceneWithNotificationPermission(
        list: List<TrackRow>,
        sceneId: String,
        title: String,
    ) {
        playTracksWithNotificationPermission(list, 0, null, title, sceneId)
    }

    fun playInsertAfterCurrentWithNotificationPermission(track: TrackRow) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingInsert = track
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        playback.playInsertAfterCurrent(track)
        openFullPlayer()
    }

    fun playLinkedSong(songId: Long) {
        scope.launch {
            val cookie = sessionRepository.session.value?.cookie.orEmpty()
            val track = withContext(Dispatchers.IO) {
                runCatching {
                    app.songRepository.trackById(songId, cookie)
                }.getOrNull()
            }
            if (track != null) {
                playInsertAfterCurrentWithNotificationPermission(track)
            } else {
                context.showIslandNotice(t("暂时无法打开这首歌"))
            }
        }
    }

    fun startFmWithPermission() {
        if (!net.online) {
            context.showIslandNotice(t("当前无网络"))
            return
        }
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingFm = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        playback.startPersonalFm { openFullPlayer() }
    }

    fun startIntelligenceFromContextWithPermission() {
        if (!net.online) {
            context.showIslandNotice(t("当前无网络"))
            return
        }
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingIntelligenceFromContext = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        playback.startIntelligenceFromContext { openFullPlayer() }
    }

    fun hint(msg: String) {
        context.showIslandNotice(msg)
    }

    LaunchedEffect(playingTrackId, mvActive) {
        if (mvActive) {
            showFullPlayer = false
            expand.snapClosed()
        } else if (playingTrackId <= 0L) {
            closeFullPlayer()
        }
    }

    val pagerCount = MainPagerDestinations.size + if (showProbeTab) 1 else 0
    val probePageIndex = MainPagerDestinations.size
    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { pagerCount },
    )
    var landscapePage by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(landscape) {
        if (landscape) {
            landscapePage = pagerState.currentPage
        } else if (pagerState.currentPage != landscapePage) {
            pagerState.scrollToPage(landscapePage)
        }
    }

    val floorLock = remember { MainFloorLock() }
    val homeRefresh = remember { HomeRefreshBridge() }
    val homeStageBlock = remember { HomeStagePagerBlock() }
    val homeStagePose = remember { HomeStagePose() }

    fun goTo(dest: MainDestination) {
        if (floorLock.locked) return
        val target = MainPagerDestinations.indexOf(dest)
        if (target < 0) return
        if (landscape) {
            landscapePage = target
            return
        }
        if (target != pagerState.targetPage) {
            scope.launch {
                pagerState.animateScrollToPage(
                    target,
                    animationSpec = spring(
                        dampingRatio = 0.92f,
                        stiffness = 520f,
                    ),
                )
            }
        }
    }

    val pluginDest = pendingPluginDest
    LaunchedEffect(pluginDest) {
        val dest = pluginDest ?: return@LaunchedEffect
        pendingPluginDest = null
        goTo(dest)
    }

    fun goToProbe() {
        if (!showProbeTab) {
            context.showIslandNotice(t("探针未就绪"))
            return
        }
        if (landscape) {
            landscapePage = probePageIndex
            return
        }
        if (pagerState.targetPage != probePageIndex) {
            scope.launch {
                pagerState.animateScrollToPage(
                    probePageIndex,
                    animationSpec = spring(
                        dampingRatio = 0.92f,
                        stiffness = 520f,
                    ),
                )
            }
        }
    }

    fun leaveProbeIfCurrent() {
        if (landscape) {
            if (landscapePage >= probePageIndex) landscapePage = 0
        } else if (pagerState.currentPage >= probePageIndex) {
            scope.launch { pagerState.scrollToPage(0) }
        }
    }
    probeNavigate.value = { goToProbe() }
    probeLeave.value = { leaveProbeIfCurrent() }
    LaunchedEffect(showProbeTab, pagerCount) {
        if (pagerState.currentPage >= pagerCount) {
            pagerState.scrollToPage((pagerCount - 1).coerceAtLeast(0))
        }
        if (landscapePage >= pagerCount) {
            landscapePage = (pagerCount - 1).coerceAtLeast(0)
        }
    }

    fun goToFromRail(dest: MainDestination) {
        if (overlayStack.isNotEmpty()) overlayStack = emptyList()
        goTo(dest)
    }

    val landscapeNow = rememberUpdatedState(landscape)
    LaunchedEffect(Unit) {
        launch {
            delay(520)
            var last: NetworkPhase? = null
            app.networkMode.state.collect { ui ->
                val to = ui.phase
                if (to == last) return@collect
                val from = last
                last = to
                NetworkPhaseLogic.islandNotice(from, to)?.let { context.showIslandNotice(it) }
            }
        }
        app.networkMode.commands.collect { cmd ->
            when (cmd) {
                NetworkCommand.ForceHome -> {
                    overlayStack = emptyList()
                    app.mvPlayback.stop()
                    if (landscapeNow.value) {
                        landscapePage = 0
                    } else {
                        goTo(MainDestination.Home)
                    }
                }
            }
        }
    }

    fun dragDockByTabs(deltaTabs: Float) {
        if (floorLock.locked || deltaTabs == 0f) return
        val info = pagerState.layoutInfo
        val stride = (info.pageSize + info.pageSpacing).toFloat()
        if (stride <= 0f) return
        pagerState.dispatchRawDelta(deltaTabs * stride)
    }

    fun settleDockPager(velocityTabsPerSec: Float, startPage: Int) {
        if (floorLock.locked) return
        val last = (pagerCount - 1).coerceAtLeast(0)
        val origin = startPage.coerceIn(0, last)
        val pos = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
            .coerceIn(0f, last.toFloat())
        val travel = pos - origin
        val direction = when {
            abs(travel) > 0.001f -> sign(travel).toInt()
            abs(velocityTabsPerSec) > 0.001f -> sign(velocityTabsPerSec).toInt()
            else -> 0
        }
        val distanceSteps = if (abs(travel) < DockCommitFraction) {
            0
        } else {
            floor(abs(travel) + (1f - DockCommitFraction)).toInt()
        }
        val flingStep =
            if (distanceSteps == 0 && abs(velocityTabsPerSec) >= DockFlingTabsPerSec) 1 else 0
        val steps = (distanceSteps + flingStep).coerceAtLeast(0)
        val target = if (direction == 0 || steps == 0) {
            origin
        } else {
            (origin + direction * steps).coerceIn(0, last)
        }
        if (target == pagerState.currentPage &&
            abs(pagerState.currentPageOffsetFraction) < 0.002f
        ) {
            return
        }
        scope.launch {
            pagerState.animateScrollToPage(
                target,
                animationSpec = spring(
                    dampingRatio = 0.92f,
                    stiffness = 520f,
                ),
            )
        }
    }

    val backdrop = rememberLayerBackdrop()
    val dockHaze = remember { HazeState() }
    val itemHaze = remember { HazeState() }
    var wallpaperViewport by remember { mutableStateOf<WallpaperViewport?>(null) }
    val overlayOpen = overlay != null
    val spaceOpen = userSpaceProgress > 0.18f
    val holdChrome = playerHeld
    val showDock = !overlayOpen || overlay is MainOverlay.Mv
    val showManage = playlistManage.active &&
        (overlay is MainOverlay.Playlist ||
            overlay is MainOverlay.CachedSongs ||
            overlay is MainOverlay.CloudDisk) &&
        !playerHeld
    val islandMusic = playbackChrome == PlaybackChromeMode.Island &&
        !mvActive &&
        playingTrackId > 0L
    val showMini = (mvActive || playingTrackId > 0L) && !islandMusic && !showManage
    LaunchedEffect(overlay) {
        if (overlay !is MainOverlay.Playlist &&
            overlay !is MainOverlay.CachedSongs &&
            overlay !is MainOverlay.CloudDisk
        ) {
            playlistManage.exit()
        }
        if (overlay is MainOverlay.Mv && Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    val dockReveal by animateFloatAsState(
        targetValue = if (showDock) 1f else 0f,
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "dockReveal",
    )
    val currentPagerPage = if (landscape) landscapePage else pagerState.currentPage
    val probeSelected = showProbeTab && currentPagerPage == probePageIndex
    var debugLogViewing by remember { mutableStateOf(false) }
    LaunchedEffect(probeSelected) {
        if (!probeSelected) debugLogViewing = false
    }
    val currentDest = MainPagerDestinations.getOrElse(currentPagerPage) {
        MainDestination.Home
    }
    SideEffect {
        val top = overlayStack.lastOrNull()
        val route = when {
            showFullPlayer -> "player"
            top != null -> top.stackKey()
            else -> currentDest.name.lowercase()
        }
        com.kite.zmusic.plugin.PluginHostData.noteSession(
            mapOf(
                "route" to route,
                "overlay" to top?.stackKey(),
                "destination" to currentDest.name.lowercase(),
                "appMode" to app.appModeStore.current().name,
                "orientation" to if (landscape) "landscape" else "portrait",
                "foreground" to app.pluginEngine.hostFacts().foreground,
                "network" to app.pluginEngine.network(),
            ),
        )
    }
    val wallpaperStored by app.chromeWallpaperStore.state.collectAsStateWithLifecycle()
    val wallpaper = PluginLookPresent.wallpaper(wallpaperStored)
    val wallpaperFrame = wallpaper.frame(
        chromeWallpaperSurface(
            overlay = overlay,
            destination = currentDest,
        ),
        landscape,
    )
    LaunchedEffect(wallpaper, landscape) {
        MainPagerDestinations.forEach { dest ->
            val path = wallpaper.frame(dest.wallpaperSurface(), landscape)?.imagePath
            if (!path.isNullOrBlank()) preloadWallpaperBitmap(path)
        }
    }
    val navBarDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val freezeChromePad = holdChrome || restPadLatch != 0
    val stableNav = stableNavBarDp(navBarDp)
    val liveRestBottom = stableNav + FloatingChromeBottom
    val heldRest = dockRestBottomHold.value
    val chromeBottomGap = when {
        freezeChromePad && heldRest > 0.dp -> heldRest
        heldRest > 0.dp && liveRestBottom < heldRest -> heldRest
        else -> liveRestBottom
    }
    val dockH = FloatingDockHeight * dockReveal
    val accessoryH = if (showMini || showManage) MiniPlayerStackHeight else 0.dp
    val chromeGap = if (showMini || showManage) FloatingChromeGap * dockReveal else 0.dp
    val liveChromeInset =
        if (landscape) {
            chromeBottomGap + accessoryH + chromeGap + 8.dp
        } else {
            chromeBottomGap +
                dockH +
                accessoryH +
                chromeGap +
                8.dp
        }
    SideEffect {
        if (stableNav > 0.dp) {
            navBarLive.value = stableNav
        }
        // 冻结期内不要把塌掉的 Compose insets 写进 rest，否则底栏会先掉再弹回。
        if (!freezeChromePad || dockRestBottomLandscape.value != landscape) {
            rememberDockRestBottom(stableNav)
        }
        if (!freezeChromePad) {
            dockInsetHold.value = liveChromeInset
            if (!islandMusic) {
                val resting = formulaMiniBarInShell()
                if (resting.isAnchorValid()) {
                    expand.fallbackMiniBar = resting
                }
            }
        } else if (!islandMusic && expand.acceptsRestingMiniBar()) {
            val live = expand.toShell(expand.miniBar)
            if (live.isAnchorValid()) expand.fallbackMiniBar = live
        }
    }
    val chromeInset =
        if (freezeChromePad && dockInsetHold.value > 0.dp) dockInsetHold.value else liveChromeInset

    @Composable
    fun ShellOverlays(
        modifier: Modifier = Modifier,
        flightKey: String? = null,
        flightProgress: Float = 1f,
        backEnabled: Boolean = true,
    ) {
        CatalogOverlayHost(
            overlayStack = overlayStack,
            searchInStack = overlayStack.any { it is MainOverlay.Search },
            sessionRepository = sessionRepository,
            contentBottomInset = chromeInset,
            onBack = { popOverlayOrExitUserFlight() },
            onPlayTracks = { list, idx, plId, plTitle ->
                playTracksWithNotificationPermission(list, idx, plId, plTitle)
            },
            onOpenPlaylist = { id, title, cover ->
                pushOverlay(MainOverlay.Playlist(id, title, cover))
            },
            onPushOverlay = { pushOverlay(it) },
            onHint = ::hint,
            onLogout = onLogout,
            onPlaySong = { songId -> playLinkedSong(songId) },
            playingTrackId = playingTrackId,
            playingSourceId = playingSourceId,
            isPlaying = playWhenReady,
            manageBridge = playlistManage,
            includeMv = false,
            flightKey = flightKey,
            flightProgress = flightProgress,
            backEnabled = backEnabled,
            modifier = modifier,
        )
    }

    val glassMode = LocalChromeGlassStyle.current.mode
    val itemChrome = if (wallpaperFrame != null) wallpaper.itemChrome else ChromeGlassMode.Solid
    val needLiquid = glassMode == ChromeGlassMode.Liquid || itemChrome == ChromeGlassMode.Liquid
    val needItemFrosted = wallpaperFrame != null && itemChrome == ChromeGlassMode.Frosted
    val needDockFrosted = glassMode == ChromeGlassMode.Frosted

    val sectionContent: @Composable (MainDestination) -> Unit = { dest ->
        MainSectionContent(
            destination = dest,
            isLandscape = landscape,
            sessionRepository = sessionRepository,
            onPlayTracks = { list, idx, plId, plTitle ->
                playTracksWithNotificationPermission(list, idx, plId, plTitle)
            },
            onPlayScene = { list, sceneId, title ->
                playSceneWithNotificationPermission(list, sceneId, title)
            },
            onOpenOverlay = { pushOverlay(it) },
            onStartFm = { startFmWithPermission() },
            onStartIntelligence = { startIntelligenceFromContextWithPermission() },
            onPlaySong = { songId -> playLinkedSong(songId) },
            onHint = ::hint,
            contentBottomInset = chromeInset,
            onUserSpaceProgress = { userSpaceProgress = it },
            modifier = Modifier.fillMaxSize(),
        )
    }

    when {
        overlay is MainOverlay.Mv && landscape -> MainDarkSystemBars()
        overlay is MainOverlay.Mv -> MainMvPortraitSystemBars()
        expand.immersiveChrome && !landscape && expand.look?.let { !it.landscape && it.lightChrome } == true ->
            MainLightStageSystemBars()
        expand.immersiveChrome || userSpaceProgress > SpaceDarkBarsProgress -> MainDarkSystemBars()
        else -> MainLightSystemBars()
    }

    CompositionLocalProvider(
        LocalPlayerExpand provides expand,
        LocalUserAvatarHandoff provides userAvatarHandoff,
    ) {
    Box(
        modifier
            .fillMaxSize()
            .background(MainPalette.Page)
            .onGloballyPositioned {
                val origin = it.positionInWindow()
                expand.setShell(
                    Rect(0f, 0f, it.size.width.toFloat(), it.size.height.toFloat()),
                    origin,
                )
                wallpaperViewport = WallpaperViewport(
                    width = it.size.width.toFloat(),
                    height = it.size.height.toFloat(),
                    originInWindow = origin,
                )
            },
    ) {
        CompositionLocalProvider(
            LocalWallpaperViewport provides wallpaperViewport,
            LocalChromeWallpaperPainted provides (wallpaperFrame != null),
            LocalChromeWallpaperFrame provides wallpaperFrame,
            LocalChromeHaze provides itemHaze,
            LocalChromeBackdrop provides backdrop,
            LocalWallpaperItemChrome provides if (wallpaperFrame != null) wallpaper.itemChrome else null,
        ) {
        Box(
            Modifier.fillMaxSize(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (needLiquid && wallpaperFrame != null) {
                            Modifier.layerBackdrop(backdrop)
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (needItemFrosted || needDockFrosted) {
                            Modifier.hazeSource(state = itemHaze, zIndex = 0f)
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (needDockFrosted && wallpaperFrame != null) {
                            Modifier.hazeSource(state = dockHaze, zIndex = 0f)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                if (wallpaperFrame != null) {
                    ChromeWallpaperLayer(frame = wallpaperFrame)
                }
            }
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val loftIndicatorTop = if (landscape) {
            statusTop
        } else {
            statusTop + MainContentPadTop + MainPageHeaderHeight
        }
        CompositionLocalProvider(
            LocalHomeRefreshBridge provides homeRefresh,
            LocalHomeStagePagerBlock provides homeStageBlock,
            LocalHomeStagePose provides homeStagePose,
        ) {
        MainLoftHost(
            refreshing = homeRefresh.refreshing,
            onRefresh = { homeRefresh.refresh() },
            armed = homeLoftArmed(
                onHome = !probeSelected && currentDest == MainDestination.Home,
                overlayOpen = overlay != null,
                playerHeld = playerHeld,
                mvPlaying = mvActive,
            ),
            indicatorInset = loftIndicatorTop,
            floorLock = floorLock,
            modifier = Modifier.fillMaxSize(),
            overlay = { loftOpen, reveal ->
                val loftChrome = homeLoftChromeReveal(loftOpen, reveal)
                // 完全打开时不放进组合，避免透明底栏挡住二楼。开合过程跟圆一起淡入淡出。
                if (loftChrome > 0.01f) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .zIndex(46f)
                            .homeStageFollow(homeStagePose, density.density),
                    ) {
                    if (islandMusic) {
                        val music by remember(playback) {
                            playback.ui.map { it.currentTrack to it.playWhenReady }.distinctUntilChanged()
                        }.collectAsStateWithLifecycle(
                            playback.ui.value.currentTrack to playback.ui.value.playWhenReady,
                        )
                        val track = music.first
                        if (track != null) {
                            val leave = spaceChromeLeave(userSpaceProgress)
                            Box(
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .zIndex(45f)
                                    .windowInsetsPadding(
                                        WindowInsets.statusBars.union(WindowInsets.displayCutout),
                                    )
                                    .padding(top = if (landscape) 8.dp else 6.dp)
                                    .homeStageHorizontalContent()
                                    .graphicsLayer {
                                        alpha = ((1f - leave) * loftChrome).coerceIn(0f, 1f)
                                        translationY = leave * -28f + (1f - loftChrome) * -24.dp.toPx()
                                    },
                            ) {
                                PlaybackIsland(
                                    track = track,
                                    isPlaying = music.second,
                                    landscape = landscape,
                                    handoffNotices = leave < 0.2f && loftChrome > 0.8f,
                                    onOpen = { openFullPlayer() },
                                    onTogglePlay = { playback.togglePlayPause() },
                                    backdrop = backdrop,
                                )
                                if (loftOpen) {
                                    // 音乐岛画在二楼上面。打开过程里透明度近 0 时仍会接到播放。
                                    Box(Modifier.matchParentSize().loftHitBlock())
                                }
                            }
                        }
                    }
                    val railInset = if (landscape) {
                        LandscapeRailWidth * (1f - spaceChromeLeave(userSpaceProgress))
                    } else {
                        0.dp
                    }
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = railInset)
                            .zIndex(40f),
                    ) {
                        CompositionLocalProvider(LocalChromeHaze provides dockHaze) {
                        Column(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .homeStageHorizontalContent()
                                .fillMaxWidth()
                                .padding(
                                    start = if (landscape) 20.dp else FloatingChromeSide,
                                    end = if (landscape) 20.dp else FloatingChromeSide,
                                    bottom = chromeBottomGap,
                                )
                                .zIndex(40f)
                                .then(
                                    if (overlay is MainOverlay.Mv) {
                                        Modifier.pointerInput(Unit) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                                    event.changes.forEach { it.consume() }
                                                }
                                            }
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .graphicsLayer {
                                    val leave = spaceChromeLeave(userSpaceProgress)
                                    translationY = leave * 220f + (1f - loftChrome) * 32.dp.toPx()
                                    alpha = ((1f - leave) * loftChrome).coerceIn(0f, 1f)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (showMini || showManage) {
                                Box(
                                    Modifier
                                        .then(
                                            if (landscape) Modifier.fillMaxWidth()
                                            else Modifier.widthIn(max = MiniPlayerMaxWidth).fillMaxWidth(),
                                        )
                                        .height(MiniPlayerStackHeight),
                                ) {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = showMini,
                                        enter = if (loftChrome < 0.98f) {
                                            androidx.compose.animation.EnterTransition.None
                                        } else {
                                            fadeIn(tween(220, easing = FastOutSlowInEasing))
                                        },
                                        exit = fadeOut(tween(180)),
                                    ) {
                                        MiniPlayerSlot(
                                            playback = playback,
                                            mvPlayback = app.mvPlayback,
                                            backdrop = backdrop,
                                            onOpenFull = { openFullPlayer() },
                                            onOpenMv = { overlayMv ->
                                                if (overlay !is MainOverlay.Mv) {
                                                    pushOverlay(overlayMv)
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = showManage,
                                        enter = if (loftChrome < 0.98f) {
                                            androidx.compose.animation.EnterTransition.None
                                        } else {
                                            fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                                                slideInVertically(
                                                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                                                    initialOffsetY = { it / 3 },
                                                )
                                        },
                                        exit = fadeOut(tween(180)) +
                                            slideOutVertically(
                                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                                targetOffsetY = { it / 3 },
                                            ),
                                    ) {
                                        PlaylistManageBar(
                                            selectedCount = playlistManage.selectedCount,
                                            canRemove = playlistManage.canRemove,
                                            busy = playlistManage.busy,
                                            onRemove = {
                                                if (playlistManage.selectedCount <= 0) {
                                                    hint(t("请先选择歌曲"))
                                                } else {
                                                    playlistManage.onRemove()
                                                }
                                            },
                                            onDownload = {
                                                if (playlistManage.selectedCount <= 0) {
                                                    hint(t("请先选择歌曲"))
                                                } else {
                                                    playlistManage.onDownload()
                                                }
                                            },
                                            onCancel = { playlistManage.onCancel() },
                                            backdrop = backdrop,
                                            modifier = Modifier.fillMaxWidth(),
                                            canDownload = playlistManage.canDownload,
                                            removeLabel = when (overlay) {
                                                is MainOverlay.CachedSongs -> t("删除所选")
                                                is MainOverlay.CloudDisk -> t("从云盘删除")
                                                else -> t("全部移出歌单")
                                            },
                                        )
                                    }
                                }
                            }
                            if (!landscape) {
                                if ((showMini || showManage) && dockReveal > 0.001f) {
                                    Spacer(Modifier.height(FloatingChromeGap * dockReveal))
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(dockH)
                                        .graphicsLayer {
                                            alpha = dockReveal.coerceIn(0f, 1f)
                                            // 展开时不要裁剪：玻璃默认阴影/lens 溢出被矩形切开后，胶囊四角会留下水平黑线。
                                            clip = dockReveal < 0.999f
                                        },
                                    contentAlignment = Alignment.BottomCenter,
                                ) {
                                    if (dockReveal > 0.001f) {
                                        FloatingTabDock(
                                            pagerState = pagerState,
                                            onDestination = { dest -> goTo(dest) },
                                            onDragByTabs = ::dragDockByTabs,
                                            onDragSettled = ::settleDockPager,
                                            landscape = landscape,
                                            backdrop = backdrop,
                                            showProbeTab = showProbeTab,
                                            onOpenProbe = ::goToProbe,
                                        )
                                    }
                                }
                            }
                            }
                        }
                        if (loftOpen) {
                            // 底栏画在二楼上面。打开过程里点底部会进到迷你播放器，而不是二楼。
                            Box(Modifier.matchParentSize().loftHitBlock())
                        }
                    }
                    }
                }
            },
        ) {
        val stageGate = LocalHomeStageGate.current
        val loftLocked = LocalMainFloorLocked.current
        val pagingBackward = currentPagerPage > 0 ||
            (!landscape && abs(pagerState.currentPageOffsetFraction) >= 0.02f)
        SideEffect {
            val gate = stageGate ?: return@SideEffect
            gate.floorLocked = loftLocked
            gate.navCanScrollBackward = loftLocked || playerHeld || overlay != null || pagingBackward
        }
        LaunchedEffect(overlay != null, playerHeld) {
            if (overlay != null || playerHeld) stageGate?.requestClose()
        }
        Row(Modifier.fillMaxSize()) {
            if (landscape) {
                val spaceT = spaceChromeLeave(userSpaceProgress)
                val loftChrome = LocalLoftChromeReveal.current
                val railLayoutW = LandscapeRailWidth * (1f - spaceT)
                if (railLayoutW > 0.5.dp) {
                    val slidePx = with(density) { (LandscapeRailWidth - railLayoutW).toPx() }
                    Box(
                        Modifier
                            .width(railLayoutW)
                            .fillMaxHeight()
                            .clipToBounds(),
                    ) {
                        LandscapeNavRail(
                            selected = MainPagerDestinations.getOrElse(landscapePage) {
                                MainDestination.Home
                            },
                            settingsSelected = overlay is MainOverlay.Settings,
                            showProbeTab = showProbeTab,
                            probeSelected = probeSelected,
                            onDestination = ::goToFromRail,
                            onOpenProbe = ::goToProbe,
                            onOpenSettings = {
                                // 已在设置页时幂等，勿 pop 回主页
                                if (overlay !is MainOverlay.Settings) {
                                    pushOverlay(MainOverlay.Settings)
                                }
                            },
                            modifier = Modifier
                                .graphicsLayer {
                                    translationX = -slidePx - (1f - loftChrome) * 24.dp.toPx()
                                    alpha = ((1f - spaceT) * loftChrome).coerceIn(0f, 1f)
                                }
                                .homeStageHorizontalContent(),
                        )
                    }
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (needLiquid && wallpaperFrame == null) {
                        Modifier.layerBackdrop(backdrop)
                    } else {
                        Modifier
                    },
                )
                .then(
                    if (needDockFrosted) {
                        Modifier.hazeSource(state = dockHaze, zIndex = 1f)
                    } else {
                        Modifier
                    },
                ),
        ) {
            if (landscape) {
                LandscapeCoverPages(
                    currentIndex = landscapePage,
                    pageCount = pagerCount,
                    clipLayer = userSpaceProgress < 0.02f,
                    modifier = Modifier
                        .fillMaxSize()
                        .chromePage(),
                ) { index ->
                    if (showProbeTab && index == probePageIndex) {
                        PagerDestinationPane(
                            destination = MainDestination.Home,
                            currentDestination = currentDest,
                            wallpaper = wallpaper,
                            landscape = true,
                        ) {
                            DebugLogPage(
                                contentBottomInset = chromeInset,
                                viewing = debugLogViewing,
                                onViewingChange = { debugLogViewing = it },
                            )
                        }
                    } else {
                        val dest = MainPagerDestinations[index]
                        PagerDestinationPane(
                            destination = dest,
                            currentDestination = currentDest,
                            wallpaper = wallpaper,
                            landscape = true,
                        ) {
                            sectionContent(dest)
                        }
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .chromePage(),
                    beyondViewportPageCount = 1,
                    userScrollEnabled = !playerHeld && !overlayOpen && !spaceOpen &&
                        !debugLogViewing &&
                        !LocalMainFloorLocked.current &&
                        !homeStageBlock.blocked,
                ) { page ->
                    if (showProbeTab && page == probePageIndex) {
                        PagerDestinationPane(
                            destination = MainDestination.Home,
                            currentDestination = currentDest,
                            wallpaper = wallpaper,
                            landscape = false,
                        ) {
                            DebugLogPage(
                                contentBottomInset = chromeInset,
                                viewing = debugLogViewing,
                                onViewingChange = { debugLogViewing = it },
                            )
                        }
                    } else {
                        val dest = MainPagerDestinations[page]
                        PagerDestinationPane(
                            destination = dest,
                            currentDestination = currentDest,
                            wallpaper = wallpaper,
                            landscape = false,
                        ) {
                            sectionContent(dest)
                        }
                    }
                }
            }

            if (!playerOverlayLift) {
                ShellOverlays()
            }
        }

        } // weight 内容格
        } // 横竖 Row
        } // 二楼
        } // 首页刷新桥
        } // 整屏 backdrop / 壁纸采样
        } // 壁纸 CompositionLocal

        val liveMv = overlay as? MainOverlay.Mv
        var heldMv by remember { mutableStateOf<MainOverlay.Mv?>(null) }
        if (liveMv != null) heldMv = liveMv
        val renderMv = liveMv ?: heldMv
        val mvVisible = remember { MutableTransitionState(false) }
        mvVisible.targetState = liveMv != null
        LaunchedEffect(liveMv, mvVisible.currentState, mvVisible.targetState) {
            if (liveMv == null && !mvVisible.currentState && !mvVisible.targetState) {
                heldMv = null
            }
        }
        if (renderMv != null) {
            androidx.compose.animation.AnimatedVisibility(
                visibleState = mvVisible,
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(50f),
                enter = fadeIn(tween(280, easing = FastOutSlowInEasing)) +
                    slideInVertically(
                        animationSpec = tween(420, easing = FastOutSlowInEasing),
                        initialOffsetY = { it },
                    ),
                exit = fadeOut(tween(220)) +
                    slideOutVertically(
                        animationSpec = tween(340, easing = FastOutSlowInEasing),
                        targetOffsetY = { it },
                    ),
            ) {
                val mvUi by app.mvPlayback.ui.collectAsStateWithLifecycle()
                MvPlayerScreen(
                    overlay = renderMv,
                    playback = app.mvPlayback,
                    ui = mvUi,
                    onBack = { popOverlay() },
                    onOpenMv = { pushOverlay(it) },
                    onOpenArtist = { artist ->
                        if (artist.id > 0L) {
                            pushOverlay(MainOverlay.Artist(artist.id, artist.name, artist.avatarUrl))
                        } else {
                            hint(t("暂时无法打开这位歌手"))
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        if (expand.mounted && playingTrackId > 0L && !mvActive) {
            PluginSurfaceSlot(
                id = "stage/player",
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(130f),
            ) {
            Box(Modifier.fillMaxSize()) {
                PlayerExpandHost(
                    expand = expand,
                    stageColor = expand.look?.stageDest ?: TextTheme.PlayerStage,
                ) {
                    FullPlayerSlot(
                        playback = playback,
                        landscape = landscape,
                        onDismiss = { closeFullPlayer() },
                        onPlayInsertSong = { songId -> playLinkedSong(songId) },
                        onOpenSourcePlaylist = { id, title, cover ->
                            pushOverlay(MainOverlay.Playlist(id, title, cover))
                            closeFullPlayer()
                        },
                        onOpenAlbum = { id, title, _ ->
                            pushOverlay(MainOverlay.Album(id, title))
                            closeFullPlayer()
                        },
                        onOpenArtist = { id, name, cover ->
                            pushOverlay(MainOverlay.Artist(id, name, cover))
                            closeFullPlayer()
                        },
                        onOpenUser = { id, name, cover ->
                            // 评论头像进主页：主页盖在播放页上滑入，头像单独飞。
                            // 不要同时 closeFullPlayer，收起和横滑会断成两段。
                            val before = overlayStack.size
                            pushOverlay(MainOverlay.User(id, name, cover))
                            val opened = overlayStack.lastOrNull() as? MainOverlay.User
                            val openedThis = opened?.id == id && overlayStack.size > before
                            if (!openedThis || !expand.mounted) {
                                userAvatarHandoff.abandon()
                            } else {
                                playerOverlayLift = true
                            }
                        },
                    )
                }
                PlayerExpandFlightSlot(
                    expand = expand,
                    playback = playback,
                )
            }
            }
        }

        val flightUserId = userAvatarHandoff.userId
        val flightOnStack = flightUserId > 0L && overlayStack.any {
            it is MainOverlay.User && it.id == flightUserId
        }
        userAvatarHandoff.present = userAvatarHandoff.active && flightOnStack
        val drivingFlight = playerOverlayLift &&
            userAvatarHandoff.active &&
            userAvatarHandoff.origin != null &&
            (overlay as? MainOverlay.User)?.id == flightUserId
        if (playerOverlayLift) {
            ShellOverlays(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(145f),
                flightKey = if (userAvatarHandoff.active && userAvatarHandoff.origin != null) {
                    "user-$flightUserId"
                } else {
                    null
                },
                flightProgress = userAvatarHandoff.progress,
                backEnabled = !drivingFlight,
            )
        }
        UserAvatarFlightDriver(
            handoff = userAvatarHandoff,
            onExit = {
                popOverlay()
                playerOverlayLift = false
            },
        )
        // 返回键按注册顺序取（后注册的先拿到）。播放器里的评论/收起等 BackHandler
        // 是播放器打开时注册的，比这里晚；常驻注册会被它们先吃掉——用户主页盖在
        // 播放页上时连按 3 次返回才动（先悄悄关评论、再关播放器，最后落到主页）。
        // 所以飞行期才注册，让返回先走头像返程，回到评论。
        if (drivingFlight) {
            BackHandler {
                userAvatarHandoff.requestExit()
            }
        }
        if (debugLogViewing) {
            BackHandler { debugLogViewing = false }
        }
        UserAvatarFlightOverlay(
            handoff = userAvatarHandoff,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(160f),
        )
        val recognize = app.songRecognize
        LaunchedEffect(recognize.resultsToken) {
            if (recognize.resultsToken == 0) return@LaunchedEffect
            overlayStack = overlayStack.filter { it !is MainOverlay.RecognizeResults } +
                MainOverlay.RecognizeResults
        }
    }
    }
}

private data class PendingPlayRequest(
    val tracks: List<TrackRow>,
    val startIndex: Int,
    val playlistId: Long?,
    val playlistTitle: String?,
    val sceneId: String? = null,
)

private data class MiniMusicChrome(
    val track: TrackRow,
    val playWhenReady: Boolean,
    val loadPending: Boolean,
    val durationMs: Long,
)

private data class MiniMvChrome(
    val active: Boolean,
    val mvId: Long,
    val title: String,
    val artistLine: String,
    val coverUrl: String?,
    val playWhenReady: Boolean,
    val buffering: Boolean,
    val durationMs: Long,
    val loading: Boolean,
)

@Composable
private fun MiniPlayerSlot(
    playback: PlaybackViewModel,
    mvPlayback: MvPlayback,
    backdrop: Backdrop,
    onOpenFull: () -> Unit,
    onOpenMv: (MainOverlay.Mv) -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val quickSkip by app.miniQuickSkipStore.state.collectAsStateWithLifecycle()
    val mvChrome by remember(mvPlayback) {
        mvPlayback.ui.map {
            MiniMvChrome(
                active = it.active,
                mvId = it.mvId,
                title = it.title,
                artistLine = it.artistLine,
                coverUrl = it.coverUrl,
                playWhenReady = it.playWhenReady,
                buffering = it.buffering,
                durationMs = it.durationMs,
                loading = it.loading,
            )
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        MiniMvChrome(
            active = false,
            mvId = 0L,
            title = "",
            artistLine = "",
            coverUrl = null,
            playWhenReady = false,
            buffering = false,
            durationMs = 0L,
            loading = false,
        ),
    )
    if (mvChrome.active) {
        val mvPositions = remember(mvPlayback) {
            mvPlayback.ui.map { it.positionMs }.distinctUntilChanged()
        }
        MiniPlayerBar(
            track = TrackRow(
                id = -mvChrome.mvId,
                name = mvChrome.title.ifBlank { "MV" },
                artists = mvChrome.artistLine,
                album = null,
                durationMs = mvChrome.durationMs,
                coverUrl = mvChrome.coverUrl,
            ),
            isPlaying = mvChrome.playWhenReady,
            buffering = mvChrome.buffering || mvChrome.loading,
            durationMs = mvChrome.durationMs,
            positions = mvPositions,
            initialPositionMs = mvPlayback.ui.value.positionMs,
            loadPending = mvChrome.loading,
            onOpenFull = {
                onOpenMv(
                    MainOverlay.Mv(
                        id = mvChrome.mvId,
                        title = mvChrome.title,
                        coverUrl = mvChrome.coverUrl,
                        artist = mvChrome.artistLine,
                    ),
                )
            },
            onTogglePlay = { mvPlayback.togglePlayPause() },
            onSkipNext = { mvPlayback.skipNext() },
            onSkipPrev = { mvPlayback.skipPrevious() },
            quickSkip = quickSkip,
            backdrop = backdrop,
            modifier = modifier,
        )
        return
    }
    val music by remember(playback) {
        playback.ui.map { st ->
            st.currentTrack?.let { t ->
                MiniMusicChrome(
                    track = t,
                    playWhenReady = st.playWhenReady,
                    loadPending = st.loadPending,
                    durationMs = st.durationMs,
                )
            }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(null)
    val chrome = music ?: return
    val positions = remember(playback) {
        playback.ui.map { it.positionMs }.distinctUntilChanged()
    }
    MiniPlayerBar(
        track = chrome.track,
        isPlaying = chrome.playWhenReady,
        buffering = chrome.loadPending,
        durationMs = chrome.durationMs,
        positions = positions,
        initialPositionMs = playback.ui.value.positionMs,
        loadPending = chrome.loadPending,
        onOpenFull = onOpenFull,
        onTogglePlay = { playback.togglePlayPause() },
        onSkipNext = { playback.skipNext() },
        onSkipPrev = { playback.skipPrevious() },
        quickSkip = quickSkip,
        backdrop = backdrop,
        modifier = modifier,
    )
}

@Composable
private fun PlayerExpandFlightSlot(
    expand: PlayerExpandState,
    playback: PlaybackViewModel,
) {
    val flight by remember(playback) {
        playback.ui.map { st ->
            st.currentTrack?.let { track -> track to st.playWhenReady }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(null)
    val tick by remember(playback) {
        playback.ui.map { it.positionMs to it.durationMs }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(0L to 0L)
    if (expand.foliaHandoff) return
    val chrome = flight ?: return
    PlayerExpandFlightLayer(
        expand = expand,
        track = chrome.first,
        isPlaying = chrome.second,
        onTogglePlay = { playback.togglePlayPause() },
    )
    PlayerExpandFlightProgress(
        expand = expand,
        positionMs = tick.first,
        durationMs = if (tick.second > 0L) tick.second else chrome.first.durationMs,
    )
}

@Composable
private fun PagerDestinationPane(
    destination: MainDestination,
    currentDestination: MainDestination,
    wallpaper: ChromeWallpaperState,
    landscape: Boolean,
    content: @Composable () -> Unit,
) {
    val pageFrame = wallpaper.frame(destination.wallpaperSurface(), landscape)
    val showOwn = pagerPageShowsOwnWallpaper(
        pageIndex = MainPagerDestinations.indexOf(destination),
        currentPage = MainPagerDestinations.indexOf(currentDestination),
    )
    CompositionLocalProvider(
        LocalChromeWallpaperPainted provides (pageFrame != null),
        LocalChromeWallpaperFrame provides pageFrame,
    ) {
        Box(Modifier.fillMaxSize()) {
            if (pageFrame != null && pagerPageKeepsOwnWallpaperLayer()) {
                ChromeWallpaperLayer(
                    frame = pageFrame,
                    placeholder = Color.Transparent,
                    modifier = Modifier.graphicsLayer {
                        alpha = if (showOwn) 1f else 0f
                    },
                )
            }
            content()
        }
    }
}

private fun openPlayerArtist(
    preferred: TrackArtist,
    track: TrackRow?,
    app: ZMusicApplication,
    scope: kotlinx.coroutines.CoroutineScope,
    onOpenArtist: (Long, String, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val current = track ?: return
    if (preferred.id > 0L) {
        onOpenArtist(
            preferred.id,
            preferred.name.ifBlank { current.artists },
            current.coverUrl,
        )
        onDismiss()
        return
    }
    scope.launch {
        val cookie = app.sessionRepository.session.value?.cookie.orEmpty()
        val found = resolveTrackArtists(
            current,
            cookie,
            app.songRepository,
            allowNeteaseLookup = app.musicPlatformStore.current == com.kite.zmusic.data.platform.MusicPlatform.NETEASE,
        )
        val match = found.firstOrNull { it.name.equals(preferred.name, ignoreCase = true) }
            ?: found.singleOrNull()
        if (match == null || match.id <= 0L) {
            app.islandNoticeCenter.show(t("暂时无法打开这位歌手"), current.coverUrl)
        } else {
            onOpenArtist(match.id, match.name, current.coverUrl)
            onDismiss()
        }
    }
}

private var foliaMissingNoted = false

@Composable
private fun FullPlayerSlot(
    playback: PlaybackViewModel,
    landscape: Boolean,
    onDismiss: () -> Unit,
    onPlayInsertSong: (Long) -> Unit,
    onOpenSourcePlaylist: (Long, String, String?) -> Unit,
    onOpenAlbum: (Long, String, String?) -> Unit,
    onOpenArtist: (Long, String, String?) -> Unit,
    onOpenUser: (Long, String, String?) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as ZMusicApplication
    val foliaLandscape by app.foliaSupportStore.enabled.collectAsStateWithLifecycle()
    val foliaPackaged = remember { foliaPagePackaged(context) }
    val foliaSession = remember { FoliaWebSession() }
    DisposableEffect(foliaLandscape, foliaPackaged) {
        onDispose { foliaSession.destroy() }
    }
    val scope = rememberCoroutineScope()
    val expand = LocalPlayerExpand.current
    var foliaImmersive by remember { mutableStateOf(false) }
    val backUi = rememberPredictiveBackUi(
        enabled = !foliaImmersive,
        onGestureStart = { expand?.beginScrub() },
        onGestureProgress = { p ->
            expand?.scrub((1f - p).coerceIn(0f, 1f))
        },
        onGestureCancel = { expand?.open() },
        onBack = onDismiss,
    )
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (expand == null) {
                    Modifier.predictiveBackLayer(backUi, PredictiveBackAxis.Vertical)
                } else {
                    Modifier
                },
            ),
    ) {
    if (landscape && foliaLandscape && !foliaPackaged) {
        LaunchedEffect(Unit) {
            if (!foliaMissingNoted) {
                foliaMissingNoted = true
                app.islandNoticeCenter.show(t("这个安装包没有带上 Folia 页面，横屏先用原来的播放页"))
            }
        }
    }
    if (landscape && foliaLandscape && foliaPackaged) {
        PluginSurfaceSlot(
            id = "stage/landscape.folia",
            modifier = Modifier.fillMaxSize(),
        ) {
        FoliaLandscapePlayer(
            playback = playback,
            onTogglePlay = { playback.togglePlayPause() },
            onSkipNext = { playback.skipNext() },
            onSkipPrev = { playback.skipPrevious() },
            onCyclePlaybackMode = playback::cyclePlaybackMode,
            onToggleShuffle = {
                val ui = playback.ui.value
                if (ui.radioActive) return@FoliaLandscapePlayer
                val next = if (ui.playbackMode == PlaybackMode.SHUFFLE) {
                    PlaybackMode.ORDER
                } else {
                    PlaybackMode.SHUFFLE
                }
                playback.setPlaybackMode(next)
            },
            onToggleLoop = {
                val ui = playback.ui.value
                val next = if (ui.playbackMode == PlaybackMode.REPEAT_ONE) {
                    PlaybackMode.ORDER
                } else {
                    PlaybackMode.REPEAT_ONE
                }
                playback.setPlaybackMode(next)
            },
            onToggleLike = {
                val track = playback.ui.value.currentTrack ?: return@FoliaLandscapePlayer
                val repo = app.likedPlaylistRepository
                if (!repo.canSubmitLike()) {
                    app.islandNoticeCenter.show(t("请先登录"), track.coverUrl)
                    return@FoliaLandscapePlayer
                }
                val next = !(repo.isLiked(track.id) ?: false)
                repo.applyLocalLike(track, liked = next)
                repo.submitLike(track, next, repo.likeCredential())
            },
            onSeek = playback::seekTo,
            onPlayIndex = playback::playIndex,
            onDismiss = onDismiss,
            onImmersiveChange = { foliaImmersive = it },
            session = foliaSession,
            modifier = Modifier.fillMaxSize(),
        )
        }
        return@Box
    }
    val st by playback.ui.collectAsStateWithLifecycle()
    if (st.currentTrack == null) return@Box
    NowPlayingScreen(
        state = st,
        isLandscape = landscape,
        onDismiss = onDismiss,
        onTogglePlay = { playback.togglePlayPause() },
        onSeek = playback::seekTo,
        onSkipNext = { playback.skipNext() },
        onSkipPrev = { playback.skipPrevious() },
        onCyclePlaybackMode = playback::cyclePlaybackMode,
        onPlayQueueIndex = playback::playIndex,
        onMoveQueue = playback::moveQueueItem,
        onHoldAutoAdvanceChange = playback::setHoldAutoAdvance,
        modifier = Modifier.fillMaxSize(),
        landscapeStartInset = 0.dp,
        onPlayInsertSong = onPlayInsertSong,
        onOpenPlaylist = onOpenSourcePlaylist,
        onOpenAlbum = onOpenAlbum,
        onOpenArtist = {
            val track = st.currentTrack ?: return@NowPlayingScreen
            scope.launch {
                val cookie = app.sessionRepository.session.value?.cookie.orEmpty()
                val found = resolveTrackArtists(
                    track,
                    cookie,
                    app.songRepository,
                    allowNeteaseLookup = app.musicPlatformStore.current == com.kite.zmusic.data.platform.MusicPlatform.NETEASE,
                )
                val a = found.firstOrNull()
                if (a == null) {
                    app.islandNoticeCenter.show(t("暂时无法打开这位歌手"), track.coverUrl)
                } else {
                    onOpenArtist(a.id, a.name, track.coverUrl)
                    onDismiss()
                }
            }
        },
        onOpenPortraitArtist = { preferred ->
            openPlayerArtist(preferred, st.currentTrack, app, scope, onOpenArtist, onDismiss)
        },
        onOpenUser = { id, name, cover ->
            onOpenUser(id, name, cover)
        },
    )
    }
}

@Composable
private fun LandscapeCoverPages(
    currentIndex: Int,
    modifier: Modifier = Modifier,
    clipLayer: Boolean = true,
    pageCount: Int = MainPagerDestinations.size,
    page: @Composable (Int) -> Unit,
) {
    Box(modifier) {
        (0 until pageCount).forEach { index ->
            val visible = remember { MutableTransitionState(index == currentIndex) }
            visible.targetState = index == currentIndex
            androidx.compose.animation.AnimatedVisibility(
                visibleState = visible,
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (index == currentIndex) 1f else 0f),
                enter = LandscapeCoverEnter,
                exit = LandscapeCoverExit,
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (clipLayer) {
                                Modifier.graphicsLayer {
                                    clip = true
                                }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    page(index)
                }
            }
        }
    }
}
