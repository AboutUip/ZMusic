package com.kite.zmusic.ui.catalog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Context
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.PlaylistSummary
import com.kite.zmusic.data.TrackArtist
import com.kite.zmusic.data.TrackExportException
import com.kite.zmusic.data.TrackExportLog
import com.kite.zmusic.data.TrackExportOptions
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.ui.artist.resolveTrackArtists
import com.kite.zmusic.ui.common.GlassActionSheet
import com.kite.zmusic.ui.common.GlassAlertDialog
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.common.GlassSheetAction
import com.kite.zmusic.ui.notice.showIslandNotice
import com.kite.zmusic.ui.player.NcmShare
import com.kite.zmusic.ui.player.NcmShareResult
import com.kite.zmusic.ui.player.NcmShareTarget
import com.kite.zmusic.ui.player.ShareSheet
import com.kite.zmusic.ui.player.ShareSongPoster
import com.kite.zmusic.playback.PlayNextResult
import com.kite.zmusic.plugin.PluginSurfaces
import com.kite.zmusic.plugin.PluginUiTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.kite.zmusic.i18n.t

@Composable
internal fun TrackOverflowMenu(
    track: TrackRow?,
    canRemove: Boolean,
    onDismiss: () -> Unit,
    onDownload: (TrackRow, TrackExportOptions) -> Unit,
    onRemove: (TrackRow) -> Unit,
    showDownload: Boolean = true,
    removeConfirmTitle: String = t("从歌单移除这首歌？"),
    removeConfirmMessage: String = t("这首歌会从当前歌单里拿掉，不会删除已下载的文件。"),
    currentPlaylistId: Long = 0L,
    showAddToPlaylist: Boolean = true,
    showSaveToCloud: Boolean = showAddToPlaylist,
    extraActions: List<GlassSheetAction> = emptyList(),
    onOpenArtist: ((Long, String, String?) -> Unit)? = null,
) {
    var confirmRemove by remember(track?.id) { mutableStateOf(false) }
    var pickingPlaylist by remember(track?.id) { mutableStateOf(false) }
    var pickingArtist by remember(track?.id) { mutableStateOf(false) }
    var pickingExport by remember(track?.id) { mutableStateOf(false) }
    var pickingShare by remember(track?.id) { mutableStateOf(false) }
    var artistChoices by remember(track?.id) { mutableStateOf<List<TrackArtist>>(emptyList()) }
    val current = track ?: return
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playlists by app.playlistCollectionRepository.playlists.collectAsStateWithLifecycle()
    val pluginActions by app.pluginEngine.ui.actions.collectAsStateWithLifecycle()
    val overflowPlugin = remember(pluginActions, current.id) {
        pluginActions.filter { it.surface == PluginSurfaces.TRACK_OVERFLOW }.take(8)
    }
    val trackTarget = remember(current.id, current.coverUrl, current.name, current.artists) {
        PluginUiTarget.track(current)
    }
    LaunchedEffect(current.id) {
        app.pluginEngine.emitUiMenu(PluginSurfaces.TRACK_OVERFLOW, trackTarget)
    }
    PluginSurfaceSlot(id = "sheet/track.overflow") {
    when {
        confirmRemove -> {
            PluginSurfaceSlot(id = "dialog/track.remove") {
            GlassAlertDialog(
                title = removeConfirmTitle,
                message = removeConfirmMessage,
                confirmLabel = t("删除"),
                confirmDestructive = true,
                onConfirm = {
                    onRemove(current)
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
            }
        }
        pickingExport -> {
            PluginSurfaceSlot(id = "dialog/track.export") {
            TrackExportOptionsDialog(
                title = t("下载"),
                message = current.name,
                onConfirm = { options ->
                    onDownload(current, options)
                    onDismiss()
                },
                onDismiss = { pickingExport = false },
            )
            }
        }
        pickingArtist -> {
            PluginSurfaceSlot(id = "sheet/track.artists") {
            GlassActionSheet(
                title = t("查看歌手"),
                message = current.name,
                coverUrl = current.coverUrl,
                contentKey = "pick-artist-${current.id}",
                onDismiss = onDismiss,
                actions = artistChoices.map { a ->
                    GlassSheetAction(a.name) {
                        onOpenArtist?.invoke(a.id, a.name, current.coverUrl)
                        onDismiss()
                    }
                },
            )
            }
        }
        pickingShare -> {
            PluginSurfaceSlot(id = "dialog/track.share") {
            ShareSheet(
                contentKey = "share-track-${current.id}",
                onDismiss = onDismiss,
                onPick = { target ->
                    shareTrackLikePlayer(context, app, current, target)
                    onDismiss()
                },
            )
            }
        }
        pickingPlaylist -> {
            PluginSurfaceSlot(id = "sheet/track.add-playlist") {
            val targets = playlists
                .filter { it.isOwned && it.id != currentPlaylistId }
                .sortedWith(
                    compareByDescending<PlaylistSummary> { it.isHeartPlaylist }
                        .thenBy { it.name },
                )
            GlassActionSheet(
                title = t("添加到歌单"),
                message = if (targets.isEmpty()) {
                    t("先在个人页创建歌单")
                } else {
                    current.name
                },
                coverUrl = current.coverUrl,
                contentKey = "add-to-playlist-${current.id}",
                onDismiss = onDismiss,
                actions = targets.map { pl ->
                    GlassSheetAction(
                        label = pl.name,
                        coverUrl = pl.resolvedCoverUrl(),
                        showCover = true,
                    ) {
                        scope.launch {
                            val msg = app.playlistEditor.addTrack(pl, current)
                            context.showIslandNotice(msg, current.coverUrl)
                            onDismiss()
                        }
                    }
                },
            )
            }
        }
        else -> {
            GlassActionSheet(
                title = current.name,
                message = current.artists,
                coverUrl = current.coverUrl,
                contentKey = "track-overflow-${current.id}",
                onDismiss = onDismiss,
                actions = buildList {
                    if (showDownload) {
                        add(
                            GlassSheetAction(t("下载")) {
                                pickingExport = true
                            },
                        )
                    }
                    add(
                        GlassSheetAction(t("分享")) {
                            pickingShare = true
                        },
                    )
                    if (current.id > 0L) {
                        add(
                            GlassSheetAction(t("添加到下一首播放")) {
                                app.playbackBridge.enqueuePlayNext(current) { result ->
                                    val msg = when (result) {
                                        PlayNextResult.Started -> t("已开始播放")
                                        PlayNextResult.Queued -> t("已添加到下一首播放")
                                        PlayNextResult.AlreadyPlaying -> t("正在播放这首歌")
                                        PlayNextResult.AlreadyNext -> t("已经是下一首")
                                        PlayNextResult.Unavailable -> t("这首歌暂时无法播放")
                                        PlayNextResult.Rejected -> null
                                    }
                                    if (msg != null) app.islandNoticeCenter.show(msg, current.coverUrl)
                                }
                                onDismiss()
                            },
                        )
                    }
                    if (showAddToPlaylist) {
                        add(
                            GlassSheetAction(t("添加到歌单")) {
                                pickingPlaylist = true
                            },
                        )
                    }
                    if (showSaveToCloud) {
                        add(
                            GlassSheetAction(t("保存到云盘")) {
                                scope.launch {
                                    val msg = app.cloudDiskRepository.importPublicTrack(current)
                                    context.showIslandNotice(msg, current.coverUrl)
                                    onDismiss()
                                }
                            },
                        )
                    }
                    extraActions.forEach { action ->
                        add(
                            GlassSheetAction(
                                label = action.label,
                                destructive = action.destructive,
                                coverUrl = action.coverUrl,
                                showCover = action.showCover,
                            ) {
                                action.onClick()
                                onDismiss()
                            },
                        )
                    }
                    if (onOpenArtist != null) {
                        add(
                            GlassSheetAction(t("查看歌手")) {
                                scope.launch {
                                    val cookie = app.sessionRepository.session.value?.cookie.orEmpty()
                                    val found = resolveTrackArtists(
                                        current,
                                        cookie,
                                        app.songRepository,
                                        allowNeteaseLookup = app.musicPlatformStore.current == com.kite.zmusic.data.platform.MusicPlatform.NETEASE,
                                    )
                                    when {
                                        found.isEmpty() -> {
                                            context.showIslandNotice(t("暂时无法打开这位歌手"), current.coverUrl)
                                            onDismiss()
                                        }
                                        found.size == 1 -> {
                                            val a = found.first()
                                            onOpenArtist(a.id, a.name, current.coverUrl)
                                            onDismiss()
                                        }
                                        else -> {
                                            artistChoices = found
                                            pickingArtist = true
                                        }
                                    }
                                }
                            },
                        )
                    }
                    if (canRemove) {
                        add(
                            GlassSheetAction(t("删除"), destructive = true) {
                                confirmRemove = true
                            },
                        )
                    }
                    overflowPlugin.forEach { action ->
                        add(
                            GlassSheetAction(
                                label = action.title,
                                destructive = action.destructive,
                            ) {
                                app.pluginEngine.ui.activateAction(
                                    action.pluginId,
                                    action.surface,
                                    action.id,
                                    trackTarget.toMap(),
                                )
                                onDismiss()
                            },
                        )
                    }
                },
            )
            }
        }
    }
}

/** 与播放页竖屏分享同一套目标与发送逻辑。走应用作用域，避免关掉菜单时把生成分享图取消掉。 */
internal fun shareTrackLikePlayer(
    context: Context,
    app: ZMusicApplication,
    track: TrackRow,
    target: NcmShareTarget,
) {
    if (target == NcmShareTarget.CopyLink) {
        when (NcmShare.send(context, track, target, app.musicPlatformStore.current == com.kite.zmusic.data.platform.MusicPlatform.QISHUI)) {
            NcmShareResult.Copied -> context.showIslandNotice(t("已复制链接"))
            NcmShareResult.NoLink -> context.showIslandNotice(t("当前歌曲无法分享"))
            else -> context.showIslandNotice(t("复制失败"))
        }
        return
    }
    if (track.id <= 0L) {
        context.showIslandNotice(t("当前歌曲无法分享"))
        return
    }
    app.appScope.launch {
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
}

private val trackExportIslandLock = Mutex()

internal fun launchTrackDownload(
    app: ZMusicApplication,
    track: TrackRow,
    options: TrackExportOptions,
) {
    app.appScope.launch {
        trackExportIslandLock.withLock {
            downloadOneTrack(app, track, options)
        }
    }
}

internal suspend fun launchTrackDownloads(
    app: ZMusicApplication,
    tracks: List<TrackRow>,
    options: TrackExportOptions,
) {
    if (tracks.isEmpty()) return
    trackExportIslandLock.withLock {
        var ok = 0
        try {
            tracks.forEachIndexed { i, track ->
                if (downloadOneTrack(
                        app,
                        track,
                        options,
                        notify = false,
                        index = i + 1,
                        totalTracks = tracks.size,
                    )
                ) {
                    ok++
                }
            }
        } finally {
            app.islandNoticeCenter.clearSticky()
        }
        app.islandNoticeCenter.show(
            if (ok == tracks.size) t("已保存 %s 首到 Download/ZMusic", ok)
            else t("已保存 %s/%s 首", ok, tracks.size),
            tracks.lastOrNull()?.coverUrl,
        )
    }
}

private fun exportStickyMessage(
    name: String,
    received: Long,
    total: Long,
    index: Int,
    totalTracks: Int,
): String {
    val head = if (totalTracks > 1) {
        t("正在下载 %s/%s · %s", index, totalTracks, name)
    } else {
        t("正在下载 %s", name)
    }
    if (total > 0L) {
        val pct = ((received * 100L) / total).toInt().coerceIn(0, 100)
        return "$head · $pct%"
    }
    return head
}

private suspend fun downloadOneTrack(
    app: ZMusicApplication,
    track: TrackRow,
    options: TrackExportOptions,
    notify: Boolean = true,
    index: Int = 1,
    totalTracks: Int = 1,
): Boolean {
    val cookie = app.sessionRepository.session.value?.cookie.orEmpty()
    if (cookie.isBlank()) {
        TrackExportLog.w("ui no cookie id=${track.id}")
        app.islandNoticeCenter.show(t("请先登录"), track.coverUrl)
        return false
    }
    val notices = app.islandNoticeCenter
    var lastPct = -1
    fun publish(received: Long, total: Long) {
        val pct = if (total > 0L) {
            ((received * 100L) / total).toInt().coerceIn(0, 100)
        } else {
            -1
        }
        if (pct == lastPct) return
        lastPct = pct
        notices.setSticky(
            exportStickyMessage(track.name, received, total, index, totalTracks),
            track.coverUrl,
        )
    }
    notices.setSticky(
        exportStickyMessage(track.name, 0L, 0L, index, totalTracks),
        track.coverUrl,
    )
    return try {
        app.trackExportRepository.export(
            track,
            cookie,
            options,
            onAudioProgress = { received, total -> publish(received, total) },
        )
        if (notify) {
            notices.clearSticky()
            notices.show(t("已保存到 Download/ZMusic"), track.coverUrl)
        }
        true
    } catch (e: CancellationException) {
        notices.clearSticky()
        throw e
    } catch (e: Exception) {
        val msg = (e as? TrackExportException)?.message?.takeIf { it.isNotBlank() }
            ?: t("下载失败")
        TrackExportLog.e("ui fail id=${track.id} notice=$msg", e)
        if (notify) {
            notices.clearSticky()
            notices.show(msg, track.coverUrl)
        }
        false
    }
}
