package com.kite.zmusic.data

/**
 * 屏幕已经拉到、但没有单独仓库的那一份。数据树读这里，不再重新请求。
 */
object LibraryHeld {
    @Volatile
    var artists: List<LikedArtist> = emptyList()

    @Volatile
    var commentSongId: Long = 0L

    @Volatile
    var comments: List<SongComment> = emptyList()
}
