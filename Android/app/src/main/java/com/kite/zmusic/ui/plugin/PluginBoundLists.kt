package com.kite.zmusic.ui.plugin

import androidx.compose.runtime.Composable
import com.kite.zmusic.data.CollectedAlbum
import com.kite.zmusic.data.LrcLine
import com.kite.zmusic.data.LyricWord
import com.kite.zmusic.data.HomeBanner
import com.kite.zmusic.data.LikedArtist
import com.kite.zmusic.data.PlaylistSummary
import com.kite.zmusic.data.RecommendMvCard
import com.kite.zmusic.data.RecommendPlaylistCard
import com.kite.zmusic.data.SongComment
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.UserProfileBrief
import com.kite.zmusic.data.VipKind
import com.kite.zmusic.plugin.PluginHostRuntime
import com.kite.zmusic.ui.home.HomeUiState
import com.kite.zmusic.ui.library.LibraryUiState

/** 插件 `set` 过的曲库路径优先于宿主名单。没有盖层时原样返回。 */
@Composable
internal fun LibraryUiState.withPluginLibrary(): LibraryUiState {
    PluginHostRuntime.revision()
    return copy(
        playlists = playlists.prefer("library.playlist") { it.asPlaylist() },
        albums = albums.prefer("library.album") { it.asAlbum() },
        profile = profile.withPluginAccount(),
    )
}

@Composable
internal fun HomeUiState.withPluginHomeFeed(): HomeUiState {
    PluginHostRuntime.revision()
    val raw = PluginHostRuntime.override("library.homeFeed") as? Map<*, *> ?: return this
    return copy(
        banners = raw.section("banners") { it.asBanner() } ?: banners,
        playlists = raw.section("playlists") { it.asRecommendPlaylist() } ?: playlists,
        dailyPlaylists = raw.section("dailyPlaylists") { it.asRecommendPlaylist() } ?: dailyPlaylists,
        dailySongs = raw.section("dailySongs") { it.asTrack() } ?: dailySongs,
        newSongs = raw.section("newSongs") { it.asTrack() } ?: newSongs,
        mvs = raw.section("mvs") { it.asMv() } ?: mvs,
    )
}

@Composable
internal fun List<String>.withPluginSearchHistory(): List<String> {
    PluginHostRuntime.revision()
    val raw = PluginHostRuntime.override("library.search") as? List<*> ?: return this
    return raw.mapNotNull { item ->
        when (item) {
            is String -> item
            is Map<*, *> -> item["text"] as? String ?: item["keyword"] as? String
            else -> null
        }
    }
}

@Composable
internal fun List<SongComment>.withPluginComments(): List<SongComment> {
    PluginHostRuntime.revision()
    val raw = PluginHostRuntime.override("library.comment") as? Map<*, *> ?: return this
    val list = raw["comments"] as? List<*> ?: return this
    return list.mapNotNull { item -> (item as? Map<*, *>)?.asComment() }
}

@Composable
internal fun List<LikedArtist>.withPluginArtists(): List<LikedArtist> {
    PluginHostRuntime.revision()
    val raw = PluginHostRuntime.override("library.artist") as? List<*> ?: return this
    return raw.mapNotNull { item -> (item as? Map<*, *>)?.asArtist() }
}

@Composable
internal fun pluginCloudTracks(): List<TrackRow>? {
    PluginHostRuntime.revision()
    val raw = PluginHostRuntime.override("library.cloud") as? Map<*, *> ?: return null
    val songs = raw["songs"] as? List<*> ?: return emptyList()
    return songs.mapNotNull { item -> (item as? Map<*, *>)?.asTrack() }
}

@Composable
internal fun List<TrackRow>.withPluginQueue(): List<TrackRow> {
    PluginHostRuntime.revision()
    val raw = PluginHostRuntime.override("queue.tracks") as? List<*> ?: return this
    return raw.mapNotNull { item -> (item as? Map<*, *>)?.asTrack() }
}

@Composable
internal fun pluginLyricLines(path: String, live: List<LrcLine>): List<LrcLine> {
    PluginHostRuntime.revision()
    val raw = PluginHostRuntime.override(path) as? List<*> ?: return live
    return raw.mapNotNull { item -> (item as? Map<*, *>)?.asLrcLine() }
}

internal fun pluginSongRows(): List<TrackRow>? {
    val raw = PluginHostRuntime.override("library.song") as? List<*> ?: return null
    return raw.mapNotNull { (it as? Map<*, *>)?.asTrack() }
}

private fun <T> List<T>.prefer(path: String, parse: (Map<*, *>) -> T?): List<T> {
    val raw = PluginHostRuntime.override(path) as? List<*> ?: return this
    return raw.mapNotNull { item -> (item as? Map<*, *>)?.let(parse) }
}

private fun <T> Map<*, *>.section(key: String, parse: (Map<*, *>) -> T?): List<T>? {
    if (!containsKey(key)) return null
    val raw = this[key] as? List<*> ?: return emptyList()
    return raw.mapNotNull { item -> (item as? Map<*, *>)?.let(parse) }
}

@Composable
internal fun UserProfileBrief?.withPluginAccount(): UserProfileBrief? {
    PluginHostRuntime.revision()
    val raw = PluginHostRuntime.override("account.profile") as? Map<*, *>
    fun pick(name: String): Any? {
        val leaf = PluginHostRuntime.override("account.profile.$name")
        if (leaf != null) return leaf
        if (raw != null && name in raw.keys.map { it?.toString() }) return raw[name]
        return null
    }
    val base = this
    if (base == null && raw == null && pick("userId") == null && pick("nickname") == null) return null
    val seed = base ?: UserProfileBrief(
        userId = 0L,
        nickname = "",
        avatarUrl = null,
        signature = null,
        level = null,
        listenSongs = null,
    )
    fun str(name: String, current: String?) = when (val value = pick(name)) {
        null -> current
        is String -> value
        else -> current
    }
    fun longOrNull(name: String, current: Long?): Long? = when (val value = pick(name)) {
        null -> current
        is Number -> value.toLong()
        is String -> value.toLongOrNull()
        else -> current
    }
    fun intOr(name: String, current: Int): Int = when (val value = pick(name)) {
        null -> current
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: current
        else -> current
    }
    val vipName = pick("vip") as? String
    val tags = pick("expertTags") as? List<*>
    return seed.copy(
        userId = longOrNull("userId", seed.userId) ?: seed.userId,
        nickname = str("nickname", seed.nickname).orEmpty(),
        avatarUrl = str("avatarUrl", seed.avatarUrl),
        signature = str("signature", seed.signature),
        level = when (val value = pick("level")) {
            null -> seed.level
            is Number -> value.toInt()
            else -> seed.level
        },
        listenSongs = longOrNull("listenSongs", seed.listenSongs),
        listenDurationMs = longOrNull("listenDurationMs", seed.listenDurationMs),
        backgroundUrl = str("backgroundUrl", seed.backgroundUrl),
        vipKind = vipName?.let { name ->
            VipKind.entries.firstOrNull { it.name.equals(name, true) }
        } ?: seed.vipKind,
        gender = intOr("gender", seed.gender),
        birthdayMs = longOrNull("birthdayMs", seed.birthdayMs) ?: seed.birthdayMs,
        follows = longOrNull("follows", seed.follows),
        followeds = longOrNull("followeds", seed.followeds),
        artistFollows = longOrNull("artistFollows", seed.artistFollows) ?: seed.artistFollows,
        followed = when (val value = pick("followed")) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            else -> seed.followed
        },
        artistId = longOrNull("artistId", seed.artistId) ?: seed.artistId,
        expertTags = tags?.mapNotNull { it as? String } ?: seed.expertTags,
        medalCount = when (val value = pick("medalCount")) {
            null -> seed.medalCount
            is Number -> value.toInt()
            else -> seed.medalCount
        },
    )
}

private fun Map<*, *>.asPlaylist(): PlaylistSummary? {
    val id = long("id") ?: return null
    return PlaylistSummary(
        id = id,
        name = text("name").orEmpty(),
        coverUrl = text("coverUrl"),
        trackCount = int("trackCount"),
        isHeartPlaylist = bool("heart") || bool("isHeartPlaylist"),
        isOwned = bool("owned") || bool("isOwned"),
        isSubscribed = bool("subscribed") || bool("isSubscribed"),
        playCount = long("playCount") ?: 0L,
        createTime = long("createTime") ?: 0L,
        subscribedTime = long("subscribedTime") ?: 0L,
    )
}

private fun Map<*, *>.asAlbum(): CollectedAlbum? {
    val id = long("id") ?: return null
    return CollectedAlbum(
        id = id,
        name = text("name").orEmpty(),
        coverUrl = text("coverUrl"),
        artist = text("artist"),
        artistId = long("artistId") ?: 0L,
        size = int("size"),
        publishTime = long("publishTime") ?: 0L,
        company = text("company"),
        type = text("type"),
        subTime = long("subTime") ?: 0L,
    )
}

private fun Map<*, *>.asBanner(): HomeBanner? {
    val pic = text("picUrl") ?: return null
    return HomeBanner(
        picUrl = pic,
        title = text("title"),
        targetId = long("targetId") ?: 0L,
        targetType = int("targetType"),
        url = text("url"),
    )
}

private fun Map<*, *>.asRecommendPlaylist(): RecommendPlaylistCard? {
    val id = long("id") ?: return null
    return RecommendPlaylistCard(
        id = id,
        name = text("name").orEmpty(),
        coverUrl = text("coverUrl"),
        playCount = long("playCount") ?: 0L,
    )
}

private fun Map<*, *>.asMv(): RecommendMvCard? {
    val id = long("id") ?: return null
    return RecommendMvCard(
        id = id,
        name = text("name").orEmpty(),
        coverUrl = text("coverUrl"),
        artist = text("artist"),
        playCount = long("playCount") ?: 0L,
    )
}

private fun Map<*, *>.asComment(): SongComment? {
    val id = long("commentId") ?: return null
    return SongComment(
        commentId = id,
        content = text("content").orEmpty(),
        timeMs = long("timeMs") ?: 0L,
        timeLabel = text("timeLabel").orEmpty(),
        likedCount = int("likedCount"),
        liked = bool("liked"),
        replyCount = int("replyCount"),
        userId = long("userId") ?: 0L,
        nickname = text("nickname").orEmpty(),
        avatarUrl = text("avatarUrl"),
        repliedContent = text("repliedContent"),
        repliedNickname = text("repliedNickname"),
    )
}

private fun Map<*, *>.asArtist(): LikedArtist? {
    val id = long("id") ?: return null
    return LikedArtist(
        id = id,
        name = text("name").orEmpty(),
        coverUrl = text("coverUrl"),
        musicSize = int("musicSize"),
        albumSize = int("albumSize"),
    )
}

private fun Map<*, *>.asLrcLine(): LrcLine? {
    val text = text("text") ?: return null
    val words = (this["words"] as? List<*>)?.mapNotNull { item ->
        val map = item as? Map<*, *> ?: return@mapNotNull null
        LyricWord(
            timeMs = map.long("timeMs") ?: 0L,
            durationMs = map.long("durationMs") ?: 0L,
            text = map.text("text").orEmpty(),
        )
    }.orEmpty()
    return LrcLine(
        timeMs = long("timeMs") ?: 0L,
        text = text,
        words = words,
    )
}

private fun Map<*, *>.asTrack(): TrackRow? {
    val id = long("id") ?: return null
    return TrackRow(
        id = id,
        name = text("name").orEmpty(),
        artists = text("artists").orEmpty(),
        album = text("album"),
        durationMs = long("durationMs") ?: 0L,
        coverUrl = text("coverUrl"),
        sourceId = text("sourceId"),
        sourceHash = text("sourceHash"),
        albumMid = text("albumMid"),
        sourceSongId = long("sourceSongId") ?: 0L,
        localAudioUri = text("localAudioUri"),
        localLyricUri = text("localLyricUri"),
        fee = int("fee"),
        fromCloudDisk = bool("fromCloudDisk"),
    )
}

private fun Map<*, *>.text(key: String): String? = this[key] as? String

private fun Map<*, *>.long(key: String): Long? = when (val value = this[key]) {
    is Number -> value.toLong()
    is String -> value.toLongOrNull()
    else -> null
}

private fun Map<*, *>.int(key: String): Int = when (val value = this[key]) {
    is Number -> value.toInt()
    is String -> value.toIntOrNull() ?: 0
    else -> 0
}

private fun Map<*, *>.bool(key: String): Boolean = when (val value = this[key]) {
    is Boolean -> value
    is Number -> value.toInt() != 0
    is String -> value.equals("true", true) || value == "1"
    else -> false
}
