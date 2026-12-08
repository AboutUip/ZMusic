package com.kite.zmusic.ui.main

sealed class MainOverlay {
    data object Daily : MainOverlay()
    data object Fm : MainOverlay()
    data object Charts : MainOverlay()
    data object CachedSongs : MainOverlay()
    data object RecentPlay : MainOverlay()
    data class RecentPlaySearch(val mvs: Boolean = false) : MainOverlay()
    data object CloudDisk : MainOverlay()
    data object CloudDiskSearch : MainOverlay()
    data class CloudMatch(
        val songId: Long,
        val title: String,
        val artists: String = "",
    ) : MainOverlay()
    data object AnnualReport : MainOverlay()
    data object CreativeWorkshop : MainOverlay()
    data object HumRecognize : MainOverlay()
    data object RecognizeResults : MainOverlay()
    data object Search : MainOverlay()
    data object Settings : MainOverlay()
    data object ProfileEdit : MainOverlay()
    data class Playlist(
        val id: Long,
        val title: String,
        val coverUrl: String? = null,
        val owned: Boolean = false,
        val heart: Boolean = false,
        val collected: Boolean? = null,
    ) : MainOverlay()
    data class PlaylistSearch(
        val playlistId: Long,
        val title: String,
        val heart: Boolean = false,
        val owned: Boolean = false,
    ) : MainOverlay()
    data class Album(val id: Long, val title: String) : MainOverlay()
    data class Mv(
        val id: Long,
        val title: String,
        val coverUrl: String? = null,
        val artist: String? = null,
    ) : MainOverlay()
    data class Artist(
        val id: Long,
        val name: String,
        val coverUrl: String? = null,
    ) : MainOverlay()
    data class ArtistSongs(
        val artistId: Long,
        val name: String,
        val coverUrl: String? = null,
    ) : MainOverlay()
    data class ArtistAlbums(
        val artistId: Long,
        val name: String,
        val coverUrl: String? = null,
    ) : MainOverlay()
    data class ArtistMvs(
        val artistId: Long,
        val name: String,
        val coverUrl: String? = null,
    ) : MainOverlay()
    data object LikedArtists : MainOverlay()
    data class LikedArtistsSearch(val users: Boolean = false) : MainOverlay()
    /** 个人页收藏「查看更多」：全部歌单或全部专辑（不可互切）。 */
    data class LibraryCollectionAll(val albums: Boolean) : MainOverlay()
    data class User(
        val id: Long,
        val name: String,
        val avatarUrl: String? = null,
    ) : MainOverlay()
    data class UserRelations(
        val userId: Long,
        val name: String,
        val fans: Boolean,
    ) : MainOverlay()
    data class PluginPage(
        val pluginId: String,
        val pageName: String,
        val instance: String,
    ) : MainOverlay()

    fun stackKey(): String = when (this) {
        Daily -> "daily"
        Fm -> "fm"
        Charts -> "charts"
        AnnualReport -> "annual-report"
        CachedSongs -> "cached-songs"
        RecentPlay -> "recent-play"
        is RecentPlaySearch -> if (mvs) "recent-play-search-mv" else "recent-play-search"
        CloudDisk -> "cloud-disk"
        CloudDiskSearch -> "cloud-disk-search"
        is CloudMatch -> "cloud-match-$songId"
        CreativeWorkshop -> "creative-workshop"
        HumRecognize -> "hum-recognize"
        RecognizeResults -> "recognize-results"
        Search -> "search"
        Settings -> "settings"
        ProfileEdit -> "profile-edit"
        is Playlist -> "playlist-$id"
        is PlaylistSearch -> "playlist-search-$playlistId"
        is Album -> "album-$id"
        is Mv -> "mv-$id"
        is Artist -> "artist-$id"
        is ArtistSongs -> "artist-songs-$artistId"
        is ArtistAlbums -> "artist-albums-$artistId"
        is ArtistMvs -> "artist-mvs-$artistId"
        LikedArtists -> "liked-artists"
        is LikedArtistsSearch -> if (users) "liked-artists-search-users" else "liked-artists-search-artists"
        is LibraryCollectionAll -> if (albums) "library-collection-albums" else "library-collection-playlists"
        is User -> "user-$id"
        is UserRelations -> if (fans) "user-fans-$userId" else "user-follows-$userId"
        is PluginPage -> "plugin-page-$pluginId-$pageName-$instance"
    }

    companion object {
        /** 把 `session.overlay` 里记下的栈键还原成叠层。空串表示清掉叠层。 */
        fun fromStackKey(raw: String): MainOverlay? {
            val key = raw.trim().lowercase()
            if (key.isEmpty() || key == "none" || key == "null") return null
            when (key) {
                "daily" -> return Daily
                "fm" -> return Fm
                "charts" -> return Charts
                "annual-report" -> return AnnualReport
                "cached-songs" -> return CachedSongs
                "recent-play" -> return RecentPlay
                "recent-play-search" -> return RecentPlaySearch(mvs = false)
                "recent-play-search-mv" -> return RecentPlaySearch(mvs = true)
                "cloud-disk", "cloud" -> return CloudDisk
                "cloud-disk-search" -> return CloudDiskSearch
                "creative-workshop", "workshop" -> return CreativeWorkshop
                "hum-recognize" -> return HumRecognize
                "recognize-results" -> return RecognizeResults
                "search" -> return Search
                "settings" -> return Settings
                "profile-edit" -> return ProfileEdit
                "liked-artists" -> return LikedArtists
                "liked-artists-search", "liked-artists-search-artists" ->
                    return LikedArtistsSearch(users = false)
                "liked-artists-search-users" -> return LikedArtistsSearch(users = true)
                "library-collection-albums" -> return LibraryCollectionAll(albums = true)
                "library-collection-playlists" -> return LibraryCollectionAll(albums = false)
            }
            fun tail(prefix: String): Long? =
                key.removePrefix(prefix).toLongOrNull()?.takeIf { it > 0L }
            return when {
                key.startsWith("playlist-search-") ->
                    tail("playlist-search-")?.let { PlaylistSearch(it, it.toString()) }
                key.startsWith("playlist-") ->
                    tail("playlist-")?.let { Playlist(it, it.toString()) }
                key.startsWith("cloud-match-") ->
                    tail("cloud-match-")?.let { CloudMatch(it, it.toString()) }
                key.startsWith("artist-songs-") ->
                    tail("artist-songs-")?.let { ArtistSongs(it, it.toString()) }
                key.startsWith("artist-albums-") ->
                    tail("artist-albums-")?.let { ArtistAlbums(it, it.toString()) }
                key.startsWith("artist-mvs-") ->
                    tail("artist-mvs-")?.let { ArtistMvs(it, it.toString()) }
                key.startsWith("artist-") ->
                    tail("artist-")?.let { Artist(it, it.toString()) }
                key.startsWith("album-") ->
                    tail("album-")?.let { Album(it, it.toString()) }
                key.startsWith("mv-") ->
                    tail("mv-")?.let { Mv(it, it.toString()) }
                key.startsWith("user-fans-") ->
                    tail("user-fans-")?.let { UserRelations(it, it.toString(), fans = true) }
                key.startsWith("user-follows-") ->
                    tail("user-follows-")?.let { UserRelations(it, it.toString(), fans = false) }
                key.startsWith("user-") ->
                    tail("user-")?.let { User(it, it.toString()) }
                else -> null
            }
        }
    }
}
