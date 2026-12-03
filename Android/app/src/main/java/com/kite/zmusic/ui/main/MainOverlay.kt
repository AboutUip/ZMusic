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
}
