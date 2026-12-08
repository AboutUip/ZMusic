package com.kite.zmusic.ui.player

import androidx.compose.foundation.background
import com.kite.zmusic.plugin.PluginHostRuntime
import com.kite.zmusic.plugin.PluginWiki
import com.kite.zmusic.ui.plugin.PluginRowSlots
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.NcmHomeParse
import com.kite.zmusic.data.SongWikiCoverItem
import com.kite.zmusic.data.SongWikiPage
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.plugin.PluginSurfaces
import com.kite.zmusic.plugin.PluginUiTarget
import com.kite.zmusic.ui.common.UrlImage
import com.kite.zmusic.ui.common.UrlImageCache
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.plugin.pluginSurface
import com.kite.zmusic.ui.theme.MainPalette
import com.kite.zmusic.ui.theme.TextTheme
import com.kite.zmusic.i18n.t

/** 少于此数量时双行横滑会空、不齐，改单行。 */
private const val WikiDualRowMinCount = 4
private val WikiCoverSize = 86.dp

/**
 * 竖屏黑胶上滑盖住的歌曲百科。舞台色 + onPhoto / player token，跟随插件主题。
 * 顶部为 `<` 顺时针 90° 的向上尖角；点按、系统返回，或「已在顶部再下拉」退回黑胶。
 */
@Composable
internal fun PortraitSongWikiOverlay(
    track: TrackRow,
    cookie: String,
    dismissSwipeThresholdPx: Float,
    onClose: () -> Unit,
    onPlayInsertSong: (Long) -> Unit,
    onOpenPlaylist: (Long, String, String?) -> Unit,
    onOpenAlbum: (Long, String, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repo = (context.applicationContext as ZMusicApplication).songRepository
    val peeked = remember(track.id, cookie) { repo.peekWiki(track.id, cookie) }
    var loading by remember(track.id) { mutableStateOf(peeked == null) }
    var page by remember(track.id) { mutableStateOf(peeked) }
    var failed by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(track.id, cookie) {
        val hit = repo.peekWiki(track.id, cookie)
        if (hit != null) {
            page = hit
            failed = false
            loading = false
            return@LaunchedEffect
        }
        loading = page == null
        failed = false
        val result = runCatching { repo.wiki(track.id, cookie) }
        page = result.getOrNull()
        failed = result.isFailure
        loading = false
    }
    LaunchedEffect(page, track.id) {
        PluginHostRuntime.noteSection("library.wiki", page?.toDataMap(track.id) ?: mapOf("songId" to track.id))
    }
    val wikiAction by PluginWiki.action.collectAsState()
    LaunchedEffect(wikiAction) {
        val fields = wikiAction ?: return@LaunchedEffect
        PluginWiki.consume()
        when (fields["name"]) {
            "close" -> onClose()
            "album" -> {
                val id = (fields["id"] as? Number)?.toLong() ?: return@LaunchedEffect
                onOpenAlbum(id, fields["title"] as? String ?: "", fields["coverUrl"] as? String)
            }
            "playlist" -> {
                val id = (fields["id"] as? Number)?.toLong() ?: return@LaunchedEffect
                onOpenPlaylist(id, fields["title"] as? String ?: "", fields["coverUrl"] as? String)
            }
            "similar" -> {
                val id = (fields["id"] as? Number)?.toLong() ?: return@LaunchedEffect
                onClose()
                onPlayInsertSong(id)
            }
        }
    }

    val title = TextTheme.OnPhotoTitle
    val subtitle = TextTheme.OnPhotoSubtitle
    val meta = TextTheme.OnPhotoMeta
    val stage = TextTheme.PlayerStage
    val card = TextTheme.PlayerPlayFill
    val accent = TextTheme.Accent
    val listState = rememberLazyListState()
    val trackAlbumFallback = remember(track.id, track.album, track.artists, track.coverUrl) {
        track.album?.takeIf { it.isNotBlank() }?.let { name ->
            SongWikiCoverItem(
                id = 0L,
                title = name,
                subtitle = track.artists,
                coverUrl = track.coverUrl,
            )
        }
    }

    PluginSurfaceSlot(id = "sheet/player.wiki", modifier = modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .background(stage)
            .wikiTopDownDismiss(
                dismissThresholdPx = dismissSwipeThresholdPx,
                atTop = { !listState.canScrollBackward },
                onDismiss = onClose,
            ),
    ) {
        Spacer(
            Modifier.height(
                WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
            ),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginSurfaceSlot(id = "component/player.wiki.close") {
            NowPlayingDismissIconButton(
                onClick = onClose,
                chromeBackground = false,
                tint = title,
                pointingUp = true,
            )
            }
            Text(
                text = t("百科"),
                style = TextStyle(
                    color = title,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 19.sp,
                    letterSpacing = 0.2.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        when {
            loading -> {
                PluginSurfaceSlot(id = "component/player.wiki.loading", modifier = Modifier.weight(1f).fillMaxWidth()) {
                Box(
                    Modifier
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = accent,
                        strokeWidth = 2.dp,
                    )
                }
                }
            }
            failed -> {
                PluginSurfaceSlot(id = "component/player.wiki.failed", modifier = Modifier.weight(1f).fillMaxWidth()) {
                Box(
                    Modifier
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    WikiEmptyHint(text = t("百科加载失败"), color = meta)
                }
                }
            }
            else -> {
                PluginHostRuntime.revision()
                val wikiOverride = PluginHostRuntime.override("library.wiki") as? Map<*, *>
                val wiki = page
                val albumItem = wikiCovers(wikiOverride?.get("album"))?.firstOrNull()
                    ?: wiki?.album
                    ?: trackAlbumFallback
                val similarItems = wikiCovers(wikiOverride?.get("similar")) ?: wiki?.similar.orEmpty()
                val playlistItems = wikiCovers(wikiOverride?.get("playlists")) ?: wiki?.playlists.orEmpty()
                if ((wiki == null || wiki.isEmpty) && albumItem == null) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        WikiEmptyHint(text = t("暂无这首歌的百科"), color = meta)
                    }
                    return@Column
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        top = 8.dp,
                        bottom = 28.dp + WindowInsets.navigationBars
                            .asPaddingValues()
                            .calculateBottomPadding(),
                    ),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "wiki-header-${track.id}") {
                        PluginSurfaceSlot(
                            id = "component/player.wiki.header",
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        ) {
                        WikiTrackHeader(
                            track = track,
                            titleColor = title,
                            subtitleColor = subtitle,
                            showAlbumLine = albumItem == null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        }
                    }
                    if (albumItem != null) {
                        item(key = "wiki-album-${track.id}-${albumItem.id}") {
                            WikiAlbumSection(
                                item = albumItem,
                                titleColor = title,
                                subtitleColor = subtitle,
                                metaColor = meta,
                                cardColor = card,
                                onOpen = if (albumItem.id > 0L) {
                                    { onOpenAlbum(albumItem.id, albumItem.title, albumItem.coverUrl) }
                                } else {
                                    null
                                },
                                modifier = Modifier.padding(horizontal = 20.dp),
                            )
                        }
                    }
                    if (wiki != null && wiki.hasInfo) {
                        item(key = "wiki-info-${track.id}") {
                            WikiInfoCard(
                                page = wiki,
                                titleColor = title,
                                bodyColor = subtitle,
                                metaColor = meta,
                                cardColor = card,
                                accent = accent,
                                modifier = Modifier.padding(horizontal = 20.dp),
                            )
                        }
                    }
                    if (similarItems.isNotEmpty()) {
                        item(key = "wiki-similar-${track.id}") {
                            WikiCoverStripSection(
                                surfaceId = "component/player.wiki.similar",
                                title = t("相似歌曲"),
                                items = similarItems,
                                titleColor = title,
                                subtitleColor = subtitle,
                                onOpen = {
                                    onClose()
                                    onPlayInsertSong(it.id)
                                },
                                coverKind = WikiCoverKind.Track,
                            )
                        }
                    }
                    if (playlistItems.isNotEmpty()) {
                        item(key = "wiki-playlist-${track.id}") {
                            WikiCoverStripSection(
                                surfaceId = "component/player.wiki.playlists",
                                title = t("相关歌单"),
                                items = playlistItems,
                                titleColor = title,
                                subtitleColor = subtitle,
                                onOpen = { onOpenPlaylist(it.id, it.title, it.coverUrl) },
                                coverKind = WikiCoverKind.Playlist,
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun WikiEmptyHint(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 14.sp,
        fontFamily = FontFamily.SansSerif,
    )
}

@Composable
private fun WikiTrackHeader(
    track: TrackRow,
    titleColor: Color,
    subtitleColor: Color,
    showAlbumLine: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        UrlImage(
            url = track.coverUrl,
            contentDescription = track.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MainPalette.Placeholder),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = track.name,
                color = titleColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.SansSerif,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (track.artists.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = track.artists,
                    color = subtitleColor,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showAlbumLine) {
                track.album?.takeIf { it.isNotBlank() }?.let { album ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = album,
                        color = subtitleColor.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun WikiAlbumSection(
    item: SongWikiCoverItem,
    titleColor: Color,
    subtitleColor: Color,
    metaColor: Color,
    cardColor: Color,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val clickable = onOpen != null
    PluginSurfaceSlot(id = "component/player.wiki.album", modifier = modifier) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = t("所属专辑"),
            color = titleColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.SansSerif,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cardColor)
                .then(
                    if (onOpen != null) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onOpen,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            UrlImage(
                url = item.coverUrl,
                contentDescription = item.title,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MainPalette.Placeholder)
                    .pluginSurface(
                        PluginSurfaces.ALBUM_COVER,
                        PluginUiTarget.album(item.id, item.title, item.coverUrl, item.subtitle),
                    ),
                contentScale = ContentScale.Crop,
                maxPx = UrlImageCache.THUMB_MAX_PX,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    color = titleColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.SansSerif,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.subtitle,
                        color = subtitleColor,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (clickable) {
                Icon(
                    imageVector = ZIcons.ChevronRight,
                    contentDescription = t("所属专辑"),
                    tint = metaColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WikiInfoCard(
    page: SongWikiPage,
    titleColor: Color,
    bodyColor: Color,
    metaColor: Color,
    cardColor: Color,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    PluginSurfaceSlot(id = "component/player.wiki.info", modifier = modifier) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cardColor)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = t("歌曲信息"),
            color = titleColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.SansSerif,
        )
        page.facts.forEachIndexed { index, fact ->
            PluginRowSlots(
                templateId = "row/wiki-fact",
                instanceId = "row/wiki-fact/wiki/$index",
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = fact.label,
                    color = metaColor,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(0.28f),
                )
                Text(
                    text = fact.value,
                    color = bodyColor,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(0.72f),
                )
            }
            }
        }
        if (page.chips.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                page.chips.forEachIndexed { index, chip ->
                    PluginSurfaceSlot(id = "component/player.wiki.chip/wiki/$index") {
                    Text(
                        text = chip,
                        color = accent,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(accent.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                    }
                }
            }
        }
        page.notes.forEach { note ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = note.label,
                    color = metaColor,
                    fontSize = 12.sp,
                )
                Text(
                    text = note.value,
                    color = bodyColor,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    fontFamily = FontFamily.SansSerif,
                )
            }
        }
        page.paragraphs.forEach { paragraph ->
            Text(
                text = paragraph,
                color = bodyColor,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                fontFamily = FontFamily.SansSerif,
            )
        }
    }
    }
}

private enum class WikiCoverKind { Track, Playlist }

private fun wikiCoverSubtitle(item: SongWikiCoverItem, coverKind: WikiCoverKind): String {
    if (item.subtitle.isNotBlank()) return item.subtitle
    if (coverKind == WikiCoverKind.Playlist && item.playCount > 0L) {
        return t("%s次播放", NcmHomeParse.formatPlayCount(item.playCount))
    }
    return " "
}

@Composable
private fun WikiCoverStripSection(
    surfaceId: String,
    title: String,
    items: List<SongWikiCoverItem>,
    titleColor: Color,
    subtitleColor: Color,
    onOpen: (SongWikiCoverItem) -> Unit,
    coverKind: WikiCoverKind,
) {
    PluginSurfaceSlot(id = surfaceId, modifier = Modifier.fillMaxWidth()) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            color = titleColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.SansSerif,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        val dual = items.size >= WikiDualRowMinCount
        if (!dual) {
            WikiCoverRow(
                items = items,
                subtitleColor = subtitleColor,
                onOpen = onOpen,
                coverKind = coverKind,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WikiCoverRow(
                    items = items.filterIndexed { index, _ -> index % 2 == 0 },
                    subtitleColor = subtitleColor,
                    onOpen = onOpen,
                    coverKind = coverKind,
                )
                WikiCoverRow(
                    items = items.filterIndexed { index, _ -> index % 2 == 1 },
                    subtitleColor = subtitleColor,
                    onOpen = onOpen,
                    coverKind = coverKind,
                )
            }
        }
    }
    }
}

@Composable
private fun WikiCoverRow(
    items: List<SongWikiCoverItem>,
    subtitleColor: Color,
    onOpen: (SongWikiCoverItem) -> Unit,
    coverKind: WikiCoverKind,
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        items(items, key = { it.id }) { item ->
            WikiCoverTile(
                item = item,
                subtitleColor = subtitleColor,
                onOpen = { onOpen(item) },
                coverKind = coverKind,
            )
        }
    }
}

@Composable
private fun WikiCoverTile(
    item: SongWikiCoverItem,
    subtitleColor: Color,
    onOpen: () -> Unit,
    coverKind: WikiCoverKind,
) {
    val target = when (coverKind) {
        WikiCoverKind.Track -> PluginUiTarget.track(
            TrackRow(
                id = item.id,
                name = item.title,
                artists = item.subtitle,
                album = null,
                durationMs = 0L,
                coverUrl = item.coverUrl,
            ),
        )
        WikiCoverKind.Playlist -> PluginUiTarget.playlist(
            id = item.id,
            name = item.title,
            coverUrl = item.coverUrl,
            subtitle = item.subtitle,
        )
    }
    val surface = when (coverKind) {
        WikiCoverKind.Track -> PluginSurfaces.TRACK_COVER
        WikiCoverKind.Playlist -> PluginSurfaces.PLAYLIST_COVER
    }
    val rowKind = if (coverKind == WikiCoverKind.Track) "wiki-similar" else "wiki-playlist"
    PluginRowSlots(
        templateId = "row/$rowKind",
        instanceId = "row/$rowKind/wiki/${item.id}",
        modifier = Modifier.width(WikiCoverSize),
    ) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onOpen,
            ),
    ) {
        UrlImage(
            url = item.coverUrl,
            contentDescription = item.title,
            modifier = Modifier
                .size(WikiCoverSize)
                .clip(RoundedCornerShape(10.dp))
                .background(MainPalette.Placeholder)
                .pluginSurface(surface, target),
            contentScale = ContentScale.Crop,
            maxPx = UrlImageCache.THUMB_MAX_PX,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            color = TextTheme.OnPhotoTitle,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = wikiCoverSubtitle(item, coverKind),
            color = subtitleColor,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    }
}

private fun wikiCovers(raw: Any?): List<SongWikiCoverItem>? {
    val list = when (raw) {
        is List<*> -> raw
        is Map<*, *> -> listOf(raw)
        else -> return null
    }
    return list.mapNotNull { item ->
        val map = item as? Map<*, *> ?: return@mapNotNull null
        val id = (map["id"] as? Number)?.toLong() ?: return@mapNotNull null
        SongWikiCoverItem(
            id = id,
            title = map["title"] as? String ?: "",
            subtitle = map["subtitle"] as? String ?: "",
            coverUrl = map["coverUrl"] as? String,
            playCount = (map["playCount"] as? Number)?.toLong() ?: 0L,
        )
    }
}
