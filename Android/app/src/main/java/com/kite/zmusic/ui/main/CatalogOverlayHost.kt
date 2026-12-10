package com.kite.zmusic.ui.main

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.NetworkPhase
import com.kite.zmusic.data.SessionRepository
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.ui.artist.ArtistAlbumsScreen
import com.kite.zmusic.ui.artist.ArtistMvsScreen
import com.kite.zmusic.ui.artist.ArtistScreen
import com.kite.zmusic.ui.catalog.CatalogCollectionPage
import com.kite.zmusic.ui.catalog.CloudDiskScreen
import com.kite.zmusic.ui.catalog.CloudDiskSearchScreen
import com.kite.zmusic.ui.catalog.CloudMatchScreen
import com.kite.zmusic.ui.catalog.PlaylistManageBridge
import com.kite.zmusic.ui.catalog.PlaylistSearchScreen
import com.kite.zmusic.ui.chrome.ChromeWallpaperBackdrop
import com.kite.zmusic.ui.chrome.chromePage
import com.kite.zmusic.ui.common.BACK_EDGE_RIGHT
import com.kite.zmusic.ui.common.predictiveBackLayer
import com.kite.zmusic.ui.common.rememberPredictiveBackUi
import com.kite.zmusic.ui.library.LibraryCollectionAllScreen
import com.kite.zmusic.ui.recent.RecentPlayScreen
import com.kite.zmusic.ui.recent.RecentPlaySearchScreen
import com.kite.zmusic.ui.library.LikedArtistsScreen
import com.kite.zmusic.ui.library.LikedArtistsSearchScreen
import com.kite.zmusic.ui.library.ProfileEditScreen
import com.kite.zmusic.ui.mv.MvPlayerScreen
import com.kite.zmusic.ui.offline.OfflineEmptyPage
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.search.SearchScreen
import com.kite.zmusic.ui.search.SearchViewModel
import com.kite.zmusic.ui.search.SearchViewModelFactory
import com.kite.zmusic.ui.settings.SettingsScreen
import com.kite.zmusic.ui.workshop.CreativeWorkshopScreen
import com.kite.zmusic.ui.user.UserRelationsScreen
import com.kite.zmusic.ui.user.UserScreen
import kotlinx.coroutines.delay
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.recognize.HumRecognizeScreen
import com.kite.zmusic.ui.recognize.RecognizeResultsScreen

private val OverlaySlideSpec = tween<IntOffset>(durationMillis = 320, easing = FastOutSlowInEasing)
private val OverlayFadeSpec = tween<Float>(durationMillis = 220)

@Composable
fun CatalogOverlayHost(
    overlayStack: List<MainOverlay>,
    sessionRepository: SessionRepository,
    contentBottomInset: Dp,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackRow>, Int, Long?, String?) -> Unit,
    onOpenPlaylist: (Long, String, String?) -> Unit,
    modifier: Modifier = Modifier,
    onPushOverlay: (MainOverlay) -> Unit = {},
    onHint: (String) -> Unit = {},
    onLogout: () -> Unit = {},
    onPlaySong: ((Long) -> Unit)? = null,
    searchInStack: Boolean = overlayStack.any { it is MainOverlay.Search },
    playingTrackId: Long = 0L,
    playingSourceId: Long = 0L,
    isPlaying: Boolean = false,
    manageBridge: PlaylistManageBridge? = null,
    includeMv: Boolean = true,
    /**
     * 评论头像飞入主页时，这一页的横滑跟 [flightProgress] 走，
     * 不再另播一段 enter，避免和头像进度断开。
     */
    flightKey: String? = null,
    flightProgress: Float = 1f,
    backEnabled: Boolean = true,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val searchVm: SearchViewModel = viewModel(
        factory = SearchViewModelFactory(
            sessionRepository,
            app.searchHistoryRepository,
            app.searchRepository,
            app.likedPlaylistRepository,
            app.musicPlatformStore,
            app.openMusicCatalog,
        ),
    )
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    LaunchedEffect(searchInStack) {
        if (!searchInStack) {
            keyboard?.hide()
            focus.clearFocus(force = true)
            delay(340)
            searchVm.resetToIdle()
        }
    }
    var held by remember { mutableStateOf<List<MainOverlay>>(emptyList()) }
    val stackKeys = overlayStack.map { it.stackKey() }
    val pushing = overlayStack.size >= held.size
    var snapPop by remember { mutableStateOf(false) }
    val backUi = rememberPredictiveBackUi(
        enabled = overlayStack.isNotEmpty() && backEnabled,
        onPeekCommit = { peeked -> snapPop = peeked },
        onBack = onBack,
    )
    val render = if (pushing || snapPop) overlayStack else held
    LaunchedEffect(stackKeys) {
        if (overlayStack.size >= held.size || snapPop) {
            held = overlayStack
            snapPop = false
        } else {
            delay(340)
            held = overlayStack
        }
    }
    val landscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // 退场方向跟随手势边缘（右缘侧滑页面被推向左侧，退场也须向左，避免横扫回屏）；
    // 手势提交后 progress 停在 1，按钮/其他路径关闭时 progress 为 0。
    val exitDir = if (backUi.swipeEdge == BACK_EDGE_RIGHT && backUi.progress > 0f) -1f else 1f
    val enter = slideInHorizontally(OverlaySlideSpec) { it } + fadeIn(OverlayFadeSpec)
    val exit = slideOutHorizontally(OverlaySlideSpec) { (exitDir * it).toInt() } + fadeOut(OverlayFadeSpec)
    if (render.isEmpty()) return
    Box(modifier.fillMaxSize()) {
        render.forEachIndexed { index, item ->
            if (!includeMv && item is MainOverlay.Mv) return@forEachIndexed
            key(item.stackKey()) {
                val visibleState = remember { MutableTransitionState(false) }
                visibleState.targetState = overlayStack.any { it.stackKey() == item.stackKey() }
                val isTop = overlayStack.lastOrNull()?.stackKey() == item.stackKey()
                val cover = landscape && item is MainOverlay.Settings
                val manualFlight = flightKey != null && item.stackKey() == flightKey
                AnimatedVisibility(
                    visibleState = visibleState,
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(index.toFloat())
                        .then(
                            if (isTop && backEnabled) Modifier.predictiveBackLayer(backUi)
                            else Modifier,
                        )
                        .then(
                            if (manualFlight) {
                                Modifier.graphicsLayer {
                                    val p = flightProgress.coerceIn(0f, 1f)
                                    translationX = size.width * (1f - p)
                                    alpha = (p / (220f / 320f)).coerceIn(0f, 1f)
                                }
                            } else {
                                Modifier
                            },
                        ),
                    enter = when {
                        manualFlight -> EnterTransition.None
                        cover -> LandscapeCoverEnter
                        else -> enter
                    },
                    exit = when {
                        manualFlight -> ExitTransition.None
                        cover -> LandscapeCoverExit
                        else -> exit
                    },
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            ),
                    ) {
                        ChromeWallpaperBackdrop()
                        CatalogOverlayPage(
                            overlay = item,
                            isTop = isTop,
                            sessionRepository = sessionRepository,
                            contentBottomInset = contentBottomInset,
                            onBack = onBack,
                            onPlayTracks = onPlayTracks,
                            onOpenPlaylist = onOpenPlaylist,
                            onPushOverlay = onPushOverlay,
                            onHint = onHint,
                            onLogout = onLogout,
                            onPlaySong = onPlaySong,
                            playingTrackId = playingTrackId,
                            playingSourceId = playingSourceId,
                            isPlaying = isPlaying,
                            manageBridge = manageBridge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogOverlayPage(
    overlay: MainOverlay,
    isTop: Boolean,
    sessionRepository: SessionRepository,
    contentBottomInset: Dp,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackRow>, Int, Long?, String?) -> Unit,
    onOpenPlaylist: (Long, String, String?) -> Unit,
    onPushOverlay: (MainOverlay) -> Unit,
    onHint: (String) -> Unit,
    onLogout: () -> Unit,
    onPlaySong: ((Long) -> Unit)?,
    playingTrackId: Long,
    playingSourceId: Long,
    isPlaying: Boolean,
    manageBridge: PlaylistManageBridge? = null,
) {
    when (overlay) {
        MainOverlay.Search -> {
            val overlayApp = LocalContext.current.applicationContext as ZMusicApplication
            val net by overlayApp.networkMode.state.collectAsStateWithLifecycle()
            if (net.phase == NetworkPhase.Offline) {
                OfflineEmptyPage(
                    modifier = Modifier
                        .fillMaxSize()
                        .chromePage()
                        .statusBarsPadding(),
                    title = t("搜索需要网络"),
                    caption = t("联网后即可继续找歌"),
                    actionLabel = null,
                    onBack = onBack,
                    contentBottomInset = contentBottomInset,
                )
            } else {
                PluginSurfaceSlot(id = "route/search", modifier = Modifier.fillMaxSize()) {
                SearchScreen(
                    sessionRepository = sessionRepository,
                    contentBottomInset = contentBottomInset,
                    isTop = isTop,
                    onBack = onBack,
                    onPlayTracks = onPlayTracks,
                    onOpenPlaylist = onOpenPlaylist,
                    onOpenAlbum = { id, title ->
                        onPushOverlay(MainOverlay.Album(id, title))
                    },
                    onOpenMv = { id, title, cover, artist ->
                        onPushOverlay(MainOverlay.Mv(id, title, cover, artist))
                    },
                    onOpenArtist = { hit ->
                        if (hit.id > 0L) {
                            onPushOverlay(MainOverlay.Artist(hit.id, hit.name, hit.coverUrl))
                        } else {
                            onHint(t("暂时无法打开这位歌手"))
                        }
                    },
                    onOpenUser = { hit ->
                        if (hit.id > 0L) {
                            onPushOverlay(MainOverlay.User(hit.id, hit.name, hit.avatarUrl))
                        } else {
                            onHint(t("暂时无法打开这位用户"))
                        }
                    },
                )
                }
            }
        }
        MainOverlay.Settings -> {
            PluginSurfaceSlot(id = "route/settings", modifier = Modifier.fillMaxSize()) {
            SettingsScreen(
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onLogout = onLogout,
            )
            }
        }
        MainOverlay.ProfileEdit -> {
            ProfileEditScreen(
                contentBottomInset = contentBottomInset,
                onBack = onBack,
            )
        }
        MainOverlay.HumRecognize -> {
            HumRecognizeScreen(
                contentBottomInset = contentBottomInset,
                onBack = onBack,
            )
        }
        MainOverlay.RecognizeResults -> {
            RecognizeResultsScreen(
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayTracks = onPlayTracks,
            )
        }
        MainOverlay.CreativeWorkshop -> {
            CreativeWorkshopScreen(
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlaySong = onPlaySong,
            )
        }
        MainOverlay.CloudDisk -> {
            CloudDiskScreen(
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayTracks = onPlayTracks,
                onPushOverlay = onPushOverlay,
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
                manageBridge = manageBridge,
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
            )
        }
        MainOverlay.CloudDiskSearch -> {
            CloudDiskSearchScreen(
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                isTop = isTop,
                onBack = onBack,
                onPlayTracks = onPlayTracks,
                onPushOverlay = onPushOverlay,
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
            )
        }
        is MainOverlay.CloudMatch -> {
            CloudMatchScreen(
                overlay = overlay,
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                isTop = isTop,
                onBack = onBack,
            )
        }
        is MainOverlay.PlaylistSearch -> {
            PlaylistSearchScreen(
                overlay = overlay,
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                isTop = isTop,
                onBack = onBack,
                onPlayTracks = onPlayTracks,
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
            )
        }
        is MainOverlay.Mv -> {
            val app = LocalContext.current.applicationContext as ZMusicApplication
            val mvUi by app.mvPlayback.ui.collectAsStateWithLifecycle()
            MvPlayerScreen(
                overlay = overlay,
                playback = app.mvPlayback,
                ui = mvUi,
                onBack = onBack,
                onOpenMv = { onPushOverlay(it) },
                onOpenArtist = { artist ->
                    if (artist.id > 0L) {
                        onPushOverlay(MainOverlay.Artist(artist.id, artist.name, artist.avatarUrl))
                    } else {
                        onHint(t("暂时无法打开这位歌手"))
                    }
                },
            )
        }
        is MainOverlay.Artist -> {
            ArtistScreen(
                overlay = overlay,
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayTracks = onPlayTracks,
                onOpenAlbum = { id, title ->
                    onPushOverlay(MainOverlay.Album(id, title))
                },
                onOpenMv = { id, title, cover, artist ->
                    onPushOverlay(MainOverlay.Mv(id, title, cover, artist))
                },
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
                onOpenSongs = { name, cover ->
                    onPushOverlay(MainOverlay.ArtistSongs(overlay.id, name, cover))
                },
                onOpenAlbums = { name, cover ->
                    onPushOverlay(MainOverlay.ArtistAlbums(overlay.id, name, cover))
                },
                onOpenMvs = { name, cover ->
                    onPushOverlay(MainOverlay.ArtistMvs(overlay.id, name, cover))
                },
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
            )
        }
        is MainOverlay.ArtistAlbums -> {
            ArtistAlbumsScreen(
                overlay = overlay,
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onOpenAlbum = { id, title ->
                    onPushOverlay(MainOverlay.Album(id, title))
                },
            )
        }
        is MainOverlay.ArtistMvs -> {
            ArtistMvsScreen(
                overlay = overlay,
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onOpenMv = { id, title, cover, artist ->
                    onPushOverlay(MainOverlay.Mv(id, title, cover, artist))
                },
            )
        }
        MainOverlay.LikedArtists -> {
            LikedArtistsScreen(
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onSearch = { users ->
                    onPushOverlay(MainOverlay.LikedArtistsSearch(users = users))
                },
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
                onOpenUser = { id, name, cover ->
                    onPushOverlay(MainOverlay.User(id, name, cover))
                },
            )
        }
        is MainOverlay.LikedArtistsSearch -> {
            LikedArtistsSearchScreen(
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                isTop = isTop,
                searchUsers = overlay.users,
                onBack = onBack,
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
                onOpenUser = { id, name, cover ->
                    onPushOverlay(MainOverlay.User(id, name, cover))
                },
            )
        }
        is MainOverlay.LibraryCollectionAll -> {
            LibraryCollectionAllScreen(
                albums = overlay.albums,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onOpenPlaylist = { pl ->
                    onPushOverlay(
                        MainOverlay.Playlist(
                            id = pl.id,
                            title = pl.name,
                            coverUrl = pl.resolvedCoverUrl(),
                            owned = pl.isOwned,
                            heart = pl.isHeartPlaylist,
                            collected = pl.isSubscribed,
                        ),
                    )
                },
                onOpenAlbum = { album ->
                    onPushOverlay(MainOverlay.Album(album.id, album.name))
                },
            )
        }
        is MainOverlay.User -> {
            UserScreen(
                overlay = overlay,
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onOpenPlaylist = onOpenPlaylist,
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
                onOpenRelations = { fans ->
                    onPushOverlay(
                        MainOverlay.UserRelations(overlay.id, overlay.name, fans),
                    )
                },
                onPlayTracks = onPlayTracks,
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
            )
        }
        is MainOverlay.UserRelations -> {
            UserRelationsScreen(
                overlay = overlay,
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onOpenUser = { person ->
                    onPushOverlay(MainOverlay.User(person.id, person.name, person.avatarUrl))
                },
            )
        }
        is MainOverlay.PluginPage -> {
            com.kite.zmusic.ui.plugin.PluginPageScreen(
                pluginId = overlay.pluginId,
                pageName = overlay.pageName,
                instance = overlay.instance,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
            )
        }
        MainOverlay.RecentPlay -> {
            RecentPlayScreen(
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayTracks = onPlayTracks,
                onOpenMv = { mv ->
                    onPushOverlay(
                        MainOverlay.Mv(
                            id = mv.id,
                            title = mv.name,
                            coverUrl = mv.coverUrl,
                            artist = mv.artist,
                        ),
                    )
                },
                playingTrackId = playingTrackId,
                isPlaying = isPlaying,
                onSearch = { searchingMvs ->
                    onPushOverlay(MainOverlay.RecentPlaySearch(mvs = searchingMvs))
                },
            )
        }
        is MainOverlay.RecentPlaySearch -> {
            RecentPlaySearchScreen(
                mvs = overlay.mvs,
                contentBottomInset = contentBottomInset,
                isTop = isTop,
                onBack = onBack,
                onPlayTracks = onPlayTracks,
                onOpenMv = { mv ->
                    onPushOverlay(
                        MainOverlay.Mv(
                            id = mv.id,
                            title = mv.name,
                            coverUrl = mv.coverUrl,
                            artist = mv.artist,
                        ),
                    )
                },
                playingTrackId = playingTrackId,
                isPlaying = isPlaying,
            )
        }
        MainOverlay.AnnualReport -> {
            com.kite.zmusic.ui.report.AnnualReportScreen(
                sessionRepository = sessionRepository,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayTracks = onPlayTracks,
                onOpenArtist = { id, name, cover ->
                    if (id > 0L) {
                        onPushOverlay(MainOverlay.Artist(id, name, cover))
                    } else {
                        onHint(t("暂时无法打开这位歌手"))
                    }
                },
            )
        }
        else -> CatalogCollectionPage(
            overlay = overlay,
            sessionRepository = sessionRepository,
            contentBottomInset = contentBottomInset,
            onBack = onBack,
            onPlayTracks = onPlayTracks,
            onOpenPlaylist = onOpenPlaylist,
            onPushOverlay = onPushOverlay,
            playingTrackId = playingTrackId,
            playingSourceId = playingSourceId,
            isPlaying = isPlaying,
            manageBridge = manageBridge,
        )
    }
}

