package com.kite.zmusic.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import com.kite.zmusic.data.platform.MusicPlatform
import com.kite.zmusic.data.platform.MusicPlatformStore
import com.kite.zmusic.data.platform.OpenMusicCatalog
import com.kite.zmusic.data.platform.QishuiCatalog
import com.kite.zmusic.data.platform.QishuiSessionStore
import com.kite.zmusic.i18n.t

data class LibraryHomeSnapshot(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val isGuest: Boolean = false,
    val profile: UserProfileBrief? = null,
    val subcount: SubcountBrief? = null,
    val likedTrackCount: Int = 0,
    val unavailable: List<String> = emptyList(),
) {
    val isWarm: Boolean get() = profile != null
}

/**
 * 个人页资料 / 歌单列表预加载：进主壳即拉，切到「个人」时直接有数据。
 */
class LibraryHomeRepository(
    private val sessionRepository: SessionRepository,
    private val likedPlaylistRepository: LikedPlaylistRepository,
    private val playlistCollection: PlaylistCollectionRepository,
    private val albumCollection: AlbumCollectionRepository,
    private val authClient: NcmAuthClient,
    private val userClient: NcmUserClient,
    private val platformStore: MusicPlatformStore,
    private val qishui: QishuiCatalog,
    private val qishuiSession: QishuiSessionStore,
    private val openCatalog: OpenMusicCatalog,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()
    private var loadJob: Job? = null

    private val _snapshot = MutableStateFlow(LibraryHomeSnapshot())
    val snapshot: StateFlow<LibraryHomeSnapshot> = _snapshot.asStateFlow()
    val albums: StateFlow<AlbumCollectionSnapshot> get() = albumCollection.snapshot

    private fun platformTitle(platform: MusicPlatform): String = when (platform) {
        MusicPlatform.NETEASE -> t("网易云音乐")
        MusicPlatform.QISHUI -> t("汽水音乐")
        MusicPlatform.KUWO -> t("酷我音乐")
        MusicPlatform.KUGOU -> t("酷狗音乐")
        MusicPlatform.QQ -> t("QQ音乐")
    }

    private fun loadGuestPlatform() {
        playlistCollection.clear()
        albumCollection.clear()
        _snapshot.value = LibraryHomeSnapshot(
            profile = UserProfileBrief(
                userId = 0L,
                nickname = platformTitle(platformStore.current),
                avatarUrl = null,
                signature = t("此平台不使用登录"),
                level = null,
                listenSongs = null,
            ),
            unavailable = OpenMusicCatalog.libraryUnavailable,
        )
    }

    private suspend fun loadQishui() {
        val cookie = qishuiSession.cookie
        if (cookie.isNullOrBlank()) {
            playlistCollection.clear()
            albumCollection.clear()
            _snapshot.value = LibraryHomeSnapshot(
                error = t("请先登录"),
                unavailable = QishuiCatalog.libraryUnavailable,
            )
            return
        }
        _snapshot.update {
            it.copy(loading = it.profile == null, refreshing = it.profile != null, error = null)
        }
        try {
            val profile = qishui.profile()
            val playlists = qishui.myPlaylists()
            if (profile != null) playlistCollection.setSelfUserId(profile.userId)
            playlistCollection.replaceAll(playlists)
            albumCollection.clear()
            _snapshot.value = LibraryHomeSnapshot(
                profile = profile,
                unavailable = QishuiCatalog.libraryUnavailable,
                error = if (profile == null) t("无法获取用户信息") else null,
            )
        } catch (e: CancellationException) {
            _snapshot.update { it.copy(loading = false, refreshing = false) }
            throw e
        } catch (e: Exception) {
            _snapshot.update {
                it.copy(
                    loading = false,
                    refreshing = false,
                    unavailable = QishuiCatalog.libraryUnavailable,
                    error = e.message ?: t("加载失败"),
                )
            }
        }
    }

    fun peek(): LibraryHomeSnapshot = _snapshot.value

    fun prefetchOnAppReady() {
        if (_snapshot.value.isWarm) return
        val job = loadJob
        if (job?.isActive == true) return
        loadJob = scope.launch {
            runCatching { refresh(force = false) }
        }
    }

    fun clear() {
        loadJob?.cancel()
        loadJob = null
        _snapshot.value = LibraryHomeSnapshot()
        playlistCollection.clear()
        albumCollection.clear()
    }

    suspend fun refresh(force: Boolean = false) {
        mutex.withLock {
            if (platformStore.current == MusicPlatform.QISHUI) {
                loadQishui()
                return
            }
            if (platformStore.current != MusicPlatform.NETEASE) {
                loadGuestPlatform()
                return
            }
            val session = sessionRepository.session.value
            if (session == null) {
                playlistCollection.clear()
                albumCollection.clear()
                _snapshot.value = LibraryHomeSnapshot(error = t("未登录"))
                return
            }
            if (!force && _snapshot.value.isWarm && playlistCollection.playlists.value.isNotEmpty()) {
                return
            }
            _snapshot.update {
                it.copy(
                    loading = it.profile == null,
                    refreshing = it.profile != null,
                    error = null,
                    isGuest = session.isGuest,
                )
            }
            try {
                val status = authClient.loginStatus(session.cookie)
                val uid = NcmJson.userIdFromLoginStatus(status)
                if (uid == null) {
                    _snapshot.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            error = t("无法获取用户信息：登录状态里缺少用户 ID，请重新登录或检查 API 返回格式"),
                            isGuest = session.isGuest,
                        )
                    }
                    return
                }
                playlistCollection.setSelfUserId(uid)
                val fetched = coroutineScope {
                    val detailDef = async {
                        runCatching { userClient.userDetail(uid, session.cookie) }.getOrNull()
                    }
                    val levelDef = async {
                        runCatching { userClient.userLevel(session.cookie) }.getOrNull()
                    }
                    val vipDef = async {
                        runCatching { userClient.vipInfo(session.cookie, uid) }.getOrNull()
                            ?: runCatching { userClient.vipInfoLegacy(session.cookie, uid) }.getOrNull()
                    }
                    val plDef = async {
                        userClient.userPlaylist(uid, session.cookie, limit = 80, offset = 0)
                    }
                    val subDef = async {
                        runCatching { userClient.userSubcount(session.cookie) }.getOrNull()
                    }
                    val albumsDef = async {
                        if (session.isGuest) {
                            null
                        } else {
                            runCatching {
                                userClient.albumSublist(session.cookie, limit = AlbumPage, offset = 0)
                            }.getOrNull()
                        }
                    }
                    val listenMsDef = async {
                        if (session.isGuest) return@async null
                        val total = runCatching { userClient.listenDataTotal(session.cookie) }.getOrNull()
                        total?.let { NcmLibraryParse.listenDurationMsFromJson(it) }?.let { return@async it }
                        val month = runCatching {
                            userClient.listenDataRealtimeReport(session.cookie, "month")
                        }.getOrNull()
                        month?.let { NcmLibraryParse.listenDurationMsFromJson(it) }
                    }
                    val detail = detailDef.await()
                    val level = levelDef.await()
                    val vip = vipDef.await()
                    val playlists = plDef.await()
                    val subcount = subDef.await()
                    val albums = albumsDef.await()
                    LibraryRawHold.note("home", detail)
                    LibraryRawHold.note("playlist", playlists)
                    LibraryRawHold.notePage("album", albums, reset = true)
                    HomeFetch(
                        detail = detail,
                        level = level,
                        vip = vip,
                        playlists = playlists,
                        subcount = subcount,
                        albums = albums,
                        listenDurationMs = listenMsDef.await(),
                    )
                }
                var profile = fetched.detail?.let { NcmLibraryParse.userProfileFromDetail(it) }
                    ?: UserProfileBrief(
                        userId = uid,
                        nickname = session.displayLabel?.trim().orEmpty().ifBlank { t("用户") },
                        avatarUrl = null,
                        signature = null,
                        level = null,
                        listenSongs = null,
                    )
                fetched.level?.let { profile = NcmLibraryParse.mergeLevelIntoProfile(profile, it) }
                fetched.vip?.let { vipJson ->
                    if (NcmJson.apiCode(vipJson) == 200) {
                        val vip = NcmLibraryParse.vipBriefFromInfo(vipJson)
                        profile = profile.copy(vipKind = vip.kind, vipIconUrl = vip.iconUrl)
                    }
                }
                val playlists = NcmLibraryParse.playlistsFromUserPlaylist(fetched.playlists, uid)
                val likedSnap = likedPlaylistRepository.peek()
                val playlistsMerged = mergeHeartTrackCount(playlists, likedSnap)
                playlistCollection.replaceAll(playlistsMerged)
                val subcount = fetched.subcount?.let { NcmLibraryParse.subcountFromJson(it) }
                applyAlbumPage(fetched.albums)
                subcount?.let { sc ->
                    profile = profile.copy(artistFollows = sc.subArtistCount.toLong().coerceAtLeast(0L))
                }
                fetched.listenDurationMs?.let { ms ->
                    profile = profile.copy(listenDurationMs = ms)
                }
                val prevProfile = _snapshot.value.profile
                if (prevProfile != null && prevProfile.userId == profile.userId) {
                    val prevAvatar = prevProfile.avatarUrl
                    val nextAvatar = profile.avatarUrl
                    profile = when {
                        nextAvatar.isNullOrBlank() && !prevAvatar.isNullOrBlank() ->
                            profile.copy(avatarUrl = prevAvatar)
                        // 同路径不同 query（param=xxx）时沿用旧 URL，避免个人页头像闪一下重载
                        !prevAvatar.isNullOrBlank() &&
                            sameAvatarIdentity(prevAvatar, nextAvatar) ->
                            profile.copy(avatarUrl = prevAvatar)
                        else -> profile
                    }
                }
                _snapshot.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        error = null,
                        isGuest = session.isGuest,
                        profile = profile,
                        subcount = subcount,
                        likedTrackCount = likedSnap?.trackCount ?: _snapshot.value.likedTrackCount,
                    )
                }
                if (!session.isGuest) {
                    likedPlaylistRepository.prefetchOnAppReady()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _snapshot.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        error = NcmJson.userFacingThrowable(e, "加载失败"),
                    )
                }
            }
        }
    }

    fun applyLikedTrackCount(count: Int) {
        if (count < 0) return
        _snapshot.update { it.copy(likedTrackCount = count) }
    }

    suspend fun unsubscribeAlbum(album: CollectedAlbum): String {
        val session = sessionRepository.session.value ?: return t("请先登录")
        albumCollection.setSubscribed(album.id, false)
        return try {
            val json = userClient.albumSub(album.id, false, session.cookie)
            if (NcmJson.apiCode(json) != 200) {
                albumCollection.setSubscribed(album.id, true, album)
                NcmJson.userFacingMessage(json, "取消收藏失败")
            } else {
                t("已取消收藏")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            albumCollection.setSubscribed(album.id, true, album)
            NcmJson.userFacingThrowable(e, "取消收藏失败")
        }
    }

    suspend fun loadMoreAlbums() {
        val session = sessionRepository.session.value ?: return
        val cur = albumCollection.peek()
        if (!cur.hasMore || cur.loadingMore || cur.loading) return
        albumCollection.markLoading(more = true)
        try {
            val json = userClient.albumSublist(
                session.cookie,
                limit = AlbumPage,
                offset = cur.albums.size,
            )
            LibraryRawHold.notePage("album", json, reset = false)
            val (page, total, more) = NcmHomeParse.collectedAlbumPage(json, AlbumPage)
            if (NcmJson.apiCode(json) != 200 && page.isEmpty()) {
                albumCollection.fail(
                    NcmJson.userFacingMessage(json, "专辑加载失败"),
                    more = true,
                )
                return
            }
            albumCollection.appendPage(page, total, more && page.isNotEmpty())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            albumCollection.fail(NcmJson.userFacingThrowable(e, "专辑加载失败"), more = true)
        }
    }

    private fun applyAlbumPage(json: JSONObject?) {
        if (json == null) {
            if (albumCollection.peek().albums.isEmpty()) {
                albumCollection.replacePage(emptyList(), 0, false)
            }
            return
        }
        if (NcmJson.apiCode(json) != 200) {
            albumCollection.fail(
                NcmJson.userFacingMessage(json, "专辑加载失败"),
                more = false,
            )
            return
        }
        val (albums, total, more) = NcmHomeParse.collectedAlbumPage(json, AlbumPage)
        albumCollection.replacePage(albums, total, more)
    }

    suspend fun updateSelfProfile(
        nickname: String,
        signature: String,
        gender: Int,
        birthdayMs: Long,
    ): CatalogApiAck {
        val session = sessionRepository.session.value
            ?: return CatalogApiAck(false, t("未登录"))
        val current = _snapshot.value.profile
        val json = runCatching {
            userClient.userUpdate(
                cookie = session.cookie,
                nickname = nickname.trim(),
                signature = signature,
                gender = gender,
                birthdayMs = birthdayMs,
                province = current?.province ?: 0,
                city = current?.city ?: 0,
            )
        }.getOrElse {
            return CatalogApiAck(false, NcmJson.userFacingThrowable(it, "保存失败"))
        }
        if (NcmJson.apiCode(json) != 200) {
            return CatalogApiAck(false, NcmJson.userFacingMessage(json, "保存失败"))
        }
        runCatching { refresh(force = true) }
        return CatalogApiAck(true, "")
    }

    suspend fun checkNicknameAvailable(nickname: String): CatalogApiAck {
        val session = sessionRepository.session.value
            ?: return CatalogApiAck(false, t("未登录"))
        val json = runCatching {
            userClient.nicknameCheck(nickname.trim(), session.cookie)
        }.getOrElse {
            return CatalogApiAck(true, "")
        }
        if (NcmJson.apiCode(json) != 200) {
            return CatalogApiAck(false, NcmJson.userFacingMessage(json, "昵称不可用"))
        }
        if (NcmJson.nicknameDuplicated(json)) {
            return CatalogApiAck(false, t("这个昵称已被占用"))
        }
        return CatalogApiAck(true, "")
    }

    suspend fun uploadSelfAvatar(file: File): CatalogApiAck {
        val session = sessionRepository.session.value
            ?: return CatalogApiAck(false, t("未登录"))
        val json = runCatching {
            userClient.avatarUpload(session.cookie, file)
        }.getOrElse {
            return CatalogApiAck(false, NcmJson.userFacingThrowable(it, "头像更新失败"))
        }
        if (NcmJson.apiCode(json) != 200) {
            return CatalogApiAck(false, NcmJson.userFacingMessage(json, "头像更新失败"))
        }
        runCatching { refresh(force = true) }
        return CatalogApiAck(true, "")
    }

    private data class HomeFetch(
        val detail: JSONObject?,
        val level: JSONObject?,
        val vip: JSONObject?,
        val playlists: JSONObject,
        val subcount: JSONObject?,
        val albums: JSONObject?,
        val listenDurationMs: Long?,
    )

    companion object {
        private const val AlbumPage = 20

        private fun sameAvatarIdentity(a: String?, b: String?): Boolean {
            val pa = avatarPathKey(a) ?: return false
            val pb = avatarPathKey(b) ?: return false
            return pa == pb
        }

        private fun avatarPathKey(url: String?): String? {
            val raw = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return raw.substringBefore('#').substringBefore('?').trim()
                .takeIf { it.isNotEmpty() }
                ?.lowercase()
        }

        fun mergeHeartTrackCount(
            playlists: List<PlaylistSummary>,
            snap: LikedPlaylistRepository.Snapshot?,
        ): List<PlaylistSummary> {
            if (snap == null) return playlists
            val heartId = snap.playlistId.takeIf { it > 0L }
                ?: playlists.firstOrNull { it.isHeartPlaylist && it.isOwned }?.id
                ?: return playlists
            return playlists.map { pl ->
                if (pl.id == heartId) pl.copy(trackCount = snap.trackCount) else pl
            }
        }
    }
}
