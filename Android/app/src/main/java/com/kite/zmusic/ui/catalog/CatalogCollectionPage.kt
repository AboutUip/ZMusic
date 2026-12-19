package com.kite.zmusic.ui.catalog

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.SessionRepository
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.i18n.t

import com.kite.zmusic.ui.main.MainOverlay
@Composable
internal fun CatalogCollectionPage(
    overlay: MainOverlay,
    sessionRepository: SessionRepository,
    contentBottomInset: Dp,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackRow>, Int, Long?, String?) -> Unit,
    onOpenPlaylist: (Long, String, String?) -> Unit,
    onPushOverlay: (MainOverlay) -> Unit,
    playingTrackId: Long,
    playingSourceId: Long,
    isPlaying: Boolean,
    manageBridge: PlaylistManageBridge? = null,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    if (overlay is MainOverlay.CachedSongs) {
        val cachedVm: CachedSongsViewModel = viewModel(
            key = overlay.stackKey(),
            factory = CachedSongsViewModelFactory(app.trackExportRepository),
        )
        LaunchedEffect(Unit) { cachedVm.load() }
        val ui by cachedVm.list.collectAsStateWithLifecycle()
        PluginSurfaceSlot(id = "route/cached-songs") {
        TrackCollectionScreen(
            state = ui,
            contentBottomInset = contentBottomInset,
            onBack = onBack,
            onPlayAt = { i ->
                if (ui.tracks.isNotEmpty()) {
                    onPlayTracks(ui.tracks, i, null, t("缓存的歌曲"))
                }
            },
            onRetry = cachedVm::load,
            playingTrackId = playingTrackId,
            playingSourceId = playingSourceId,
            isPlaying = isPlaying,
            onRemoveTrack = cachedVm::removeTrack,
            onRemoveTracks = cachedVm::removeTracks,
            manageBridge = manageBridge,
            overflowDeleteOnly = true,
            removeConfirmTitle = t("删除这首缓存？"),
            removeConfirmMessage = t("会从下载目录删掉整份文件，不可恢复。"),
            removeSelectedTitle = t("删除这些缓存？"),
            removeSelectedMessage = t("将从下载目录删除已选歌曲的全部文件，不可恢复。"),
            removeSelectedConfirmLabel = t("删除"),
            emptyHint = t("还没有符合规范的缓存歌曲。从歌单下载后，会出现在 Download/ZMusic。"),
        )
        }
        return
    }
    val vm: CatalogViewModel = viewModel(
        key = overlay.stackKey(),
        factory = CatalogViewModelFactory(
            overlay,
            sessionRepository,
            app.playlistTracksCache,
            app.albumTracksCache,
            app.homeFeedRepository,
            app.likedPlaylistRepository,
            app.playlistCollectionRepository,
            app.albumCollectionRepository,
            app.islandNoticeCenter,
            app.catalogRepository,
            app.musicPlatformStore,
        ),
    )
    when (overlay) {
        MainOverlay.Search, MainOverlay.Settings, MainOverlay.ProfileEdit, MainOverlay.CreativeWorkshop,
        MainOverlay.CloudDisk, MainOverlay.CloudDiskSearch, is MainOverlay.CloudMatch,
        is MainOverlay.PlaylistSearch, is MainOverlay.Mv,
        is MainOverlay.Artist, is MainOverlay.ArtistAlbums, is MainOverlay.ArtistMvs,
        MainOverlay.LikedArtists, is MainOverlay.LikedArtistsSearch, is MainOverlay.LibraryCollectionAll,
        MainOverlay.CachedSongs, MainOverlay.RecentPlay, is MainOverlay.RecentPlaySearch,
        MainOverlay.AnnualReport,
        MainOverlay.HumRecognize, MainOverlay.RecognizeResults,
        is MainOverlay.User, is MainOverlay.UserRelations,
        is MainOverlay.PluginPage,
        -> Unit
        MainOverlay.Daily -> {
            LaunchedEffect(Unit) { vm.loadDaily() }
            val ui by vm.list.collectAsStateWithLifecycle()
            PluginSurfaceSlot(id = "route/daily", modifier = Modifier.fillMaxSize()) {
            TrackCollectionScreen(
                state = ui,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayAt = { i ->
                    if (ui.tracks.isNotEmpty()) {
                        onPlayTracks(ui.tracks, i, null, t("每日推荐"))
                    }
                },
                onRetry = { vm.loadDaily(force = true) },
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
            )
            }
        }
        MainOverlay.Fm -> {
            LaunchedEffect(Unit) { vm.loadFm() }
            val ui by vm.list.collectAsStateWithLifecycle()
            PluginSurfaceSlot(id = "route/fm", modifier = Modifier.fillMaxSize()) {
            TrackCollectionScreen(
                state = ui,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayAt = { i ->
                    if (ui.tracks.isNotEmpty()) {
                        onPlayTracks(ui.tracks, i, null, t("私人漫游"))
                    }
                },
                onRetry = vm::loadFm,
                extraActionLabel = t("换一批"),
                extraActionIcon = ZIcons.SkipNext,
                onExtraAction = vm::loadMoreFm,
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
            )
            }
        }
        MainOverlay.Charts -> {
            LaunchedEffect(Unit) { vm.loadCharts() }
            val ui by vm.charts.collectAsStateWithLifecycle()
            ChartsScreen(
                state = ui,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onOpen = { onOpenPlaylist(it.id, it.name, it.coverUrl) },
                onRetry = vm::loadCharts,
            )
        }
        is MainOverlay.Playlist -> {
            LaunchedEffect(overlay.id) {
                vm.loadPlaylist(
                    overlay.id,
                    overlay.title,
                    overlay.coverUrl,
                    seedOwned = overlay.owned,
                    seedHeart = overlay.heart,
                    seedSubscribed = overlay.collected,
                )
            }
            val ui by vm.list.collectAsStateWithLifecycle()
            PluginSurfaceSlot(id = "route/playlist", modifier = Modifier.fillMaxSize()) {
            TrackCollectionScreen(
                state = ui,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayAt = { i ->
                    if (ui.tracks.isNotEmpty()) {
                        onPlayTracks(ui.tracks, i, overlay.id, ui.title)
                    }
                },
                onRetry = {
                    vm.loadPlaylist(
                        overlay.id,
                        overlay.title,
                        overlay.coverUrl,
                        force = true,
                        seedOwned = overlay.owned,
                        seedHeart = overlay.heart,
                        seedSubscribed = overlay.collected,
                    )
                },
                onLoadMore = vm::loadMorePlaylist,
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
                onSubscribe = if (ui.canSubscribe) vm::subscribe else null,
                onUnsubscribe = vm::unsubscribe,
                onRemoveTrack = vm::removeTrack,
                onRemoveTracks = vm::removeTracks,
                onSearch = {
                    onPushOverlay(
                        MainOverlay.PlaylistSearch(
                            playlistId = overlay.id,
                            title = ui.title.ifBlank { overlay.title },
                            heart = overlay.heart || ui.isHeartPlaylist,
                            owned = overlay.owned || ui.isOwnedPlaylist,
                        ),
                    )
                },
                manageBridge = manageBridge,
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
                onOpenCreator = ui.creatorId.takeIf { it > 0L }?.let { uid ->
                    {
                        onPushOverlay(
                            MainOverlay.User(
                                uid,
                                ui.creatorName ?: t("用户"),
                                ui.creatorAvatarUrl,
                            ),
                        )
                    }
                },
            )
            }
        }
        is MainOverlay.ArtistSongs -> {
            LaunchedEffect(overlay.artistId) {
                vm.loadArtistSongs(overlay.artistId, overlay.name, overlay.coverUrl)
            }
            val ui by vm.list.collectAsStateWithLifecycle()
            PluginSurfaceSlot(id = "route/artist-songs", modifier = Modifier.fillMaxSize()) {
            TrackCollectionScreen(
                state = ui,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayAt = { i ->
                    if (ui.tracks.isNotEmpty()) {
                        onPlayTracks(ui.tracks, i, null, overlay.name)
                    }
                },
                onRetry = {
                    vm.loadArtistSongs(overlay.artistId, overlay.name, overlay.coverUrl, force = true)
                },
                onLoadMore = vm::loadMorePlaylist,
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
                onOpenCreator = if (overlay.artistId > 0L) {
                    { onPushOverlay(MainOverlay.Artist(overlay.artistId, overlay.name, overlay.coverUrl)) }
                } else {
                    null
                },
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
            )
            }
        }
        is MainOverlay.Album -> {
            LaunchedEffect(overlay.id) { vm.loadAlbum(overlay.id, overlay.title) }
            val ui by vm.list.collectAsStateWithLifecycle()
            PluginSurfaceSlot(id = "route/album", modifier = Modifier.fillMaxSize()) {
            TrackCollectionScreen(
                state = ui,
                contentBottomInset = contentBottomInset,
                onBack = onBack,
                onPlayAt = { i ->
                    if (ui.tracks.isNotEmpty()) {
                        // 专辑 id 不是歌单 id：传过去会触发歌单灌列，把队列换成无关歌曲。
                        if (app.albumCollectionRepository.isSubscribed(overlay.id) == true) {
                            app.recentCollectionStore.touchAlbum(overlay.id)
                        }
                        onPlayTracks(ui.tracks, i, null, ui.title)
                    }
                },
                onRetry = { vm.loadAlbum(overlay.id, overlay.title, force = true) },
                playingTrackId = playingTrackId,
                playingSourceId = playingSourceId,
                isPlaying = isPlaying,
                onSubscribe = if (ui.canSubscribe) vm::subscribe else null,
                onUnsubscribe = vm::unsubscribe,
                onOpenCreator = ui.creatorId.takeIf { it > 0L }?.let { aid ->
                    {
                        onPushOverlay(
                            MainOverlay.Artist(
                                aid,
                                ui.creatorName ?: overlay.title,
                                ui.creatorAvatarUrl ?: ui.coverUrl,
                            ),
                        )
                    }
                },
                onOpenArtist = { id, name, cover ->
                    onPushOverlay(MainOverlay.Artist(id, name, cover))
                },
            )
            }
        }
    }
}
