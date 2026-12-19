package com.kite.zmusic.data.platform

import com.kite.zmusic.config.QishuiApiConfig
import com.kite.zmusic.data.PlaylistSummary
import com.kite.zmusic.data.RecommendPlaylistCard
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.UserProfileBrief
import com.kite.zmusic.data.VipKind
import com.kite.zmusic.i18n.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 汽水只访问本机配置的车机服务，不再直连汽水或抖音开放接口。
 * 登录凭证留在服务端，这里只保存服务发下的会话令牌。
 */
class QishuiCatalog(
    private val http: OkHttpClient,
    private val session: QishuiSessionStore,
) {
    suspend fun recommendPlaylists(): List<RecommendPlaylistCard> = withContext(Dispatchers.IO) {
        val list = get("/v1/home").optJSONObject("data")?.optJSONArray("playlists")
        val out = ArrayList<RecommendPlaylistCard>()
        if (list == null) return@withContext out
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id").toLongOrNull() ?: continue
            out.add(
                RecommendPlaylistCard(
                    id = id,
                    name = item.optString("name").ifBlank { t("场景电台") },
                    coverUrl = item.optString("coverUrl").takeIf { it.startsWith("http") },
                    playCount = item.optLong("playCount", 0L),
                    sceneId = item.optString("sceneId").takeIf { it.isNotBlank() },
                ),
            )
        }
        out
    }

    suspend fun sceneTracks(sceneId: String, first: Boolean = true): List<TrackRow> = withContext(Dispatchers.IO) {
        val id = sceneId.trim()
        if (!id.all { it.isDigit() }) error(t("暂时无法打开"))
        val auth = !session.cookie.isNullOrBlank()
        tracks(get("/v1/scene/$id/tracks?first=${if (first) 1 else 0}", auth = auth))
    }

    suspend fun playlistTracks(playlistId: Long): List<TrackRow> = withContext(Dispatchers.IO) {
        tracks(get("/v1/playlist/$playlistId/tracks", auth = true))
    }

    suspend fun searchSongs(query: String, offset: Int = 0): List<TrackRow> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        tracks(get("/v1/search?q=$q&type=track&offset=$offset"))
    }

    suspend fun searchArtists(query: String, offset: Int = 0): List<com.kite.zmusic.data.SearchArtistHit> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        val list = get("/v1/search?q=$q&type=artist&offset=$offset").optJSONObject("data")?.optJSONArray("artists")
        val out = ArrayList<com.kite.zmusic.data.SearchArtistHit>()
        if (list == null) return@withContext out
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id").toLongOrNull() ?: continue
            out.add(
                com.kite.zmusic.data.SearchArtistHit(
                    id = id,
                    name = item.optString("name").ifBlank { t("歌手") },
                    coverUrl = item.optString("coverUrl").takeIf { it.startsWith("http") },
                ),
            )
        }
        out
    }

    suspend fun artistDetail(artistId: Long): QishuiArtistDetail? = withContext(Dispatchers.IO) {
        if (artistId <= 0L) return@withContext null
        val data = get("/v1/artist/$artistId").optJSONObject("data") ?: return@withContext null
        val id = data.optString("id").toLongOrNull() ?: return@withContext null
        QishuiArtistDetail(
            id = id,
            name = data.optString("name").ifBlank { t("歌手") },
            coverUrl = data.optString("coverUrl").takeIf { it.startsWith("http") },
            alias = data.optString("alias").takeIf { it.isNotBlank() },
            translation = data.optString("translation").takeIf { it.isNotBlank() },
            intro = data.optString("intro").takeIf { it.isNotBlank() },
            trackCount = data.optInt("trackCount", 0),
            albumCount = data.optInt("albumCount", 0),
        )
    }

    suspend fun artistSongs(artistId: Long): List<TrackRow> = withContext(Dispatchers.IO) {
        if (artistId <= 0L) return@withContext emptyList()
        tracks(get("/v1/artist/$artistId/tracks"))
    }

    suspend fun searchPlaylists(query: String, offset: Int = 0): List<com.kite.zmusic.data.SearchPlaylistHit> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        val list = get("/v1/search?q=$q&type=playlist&offset=$offset").optJSONObject("data")?.optJSONArray("playlists")
        val out = ArrayList<com.kite.zmusic.data.SearchPlaylistHit>()
        if (list == null) return@withContext out
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id").toLongOrNull() ?: continue
            out.add(
                com.kite.zmusic.data.SearchPlaylistHit(
                    id = id,
                    name = item.optString("name").ifBlank { t("歌单") },
                    coverUrl = item.optString("coverUrl").takeIf { it.startsWith("http") },
                    playCount = 0L,
                    trackCount = item.optInt("trackCount", 0),
                    creator = null,
                ),
            )
        }
        out
    }

    suspend fun editPlaylist(playlistId: Long, trackIds: List<Long>, add: Boolean): Boolean = withContext(Dispatchers.IO) {
        val ids = org.json.JSONArray()
        trackIds.filter { it > 0L }.forEach { ids.put(it.toString()) }
        if (ids.length() == 0) return@withContext false
        post(
            "/v1/playlist/$playlistId/tracks",
            JSONObject().put("op", if (add) "add" else "remove").put("ids", ids),
            auth = true,
        )
        true
    }

    suspend fun playUrl(trackId: Long): String? = withContext(Dispatchers.IO) {
        val data = get("/v1/track/$trackId/audio").optJSONObject("data") ?: return@withContext null
        data.optString("url").takeIf { it.startsWith("http") }
    }

    suspend fun lyric(trackId: Long): String? = withContext(Dispatchers.IO) {
        get("/v1/track/$trackId/lyric").optJSONObject("data")?.optString("text")?.takeIf { it.isNotBlank() }
    }

    suspend fun likeSong(trackId: Long, liked: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (trackId <= 0L) return@withContext false
        post("/v1/track/$trackId/like", JSONObject().put("liked", liked), auth = true)
        true
    }

    suspend fun likedIds(): Set<Long> = withContext(Dispatchers.IO) {
        val list = get("/v1/liked-ids", auth = true).optJSONObject("data")?.optJSONArray("ids")
            ?: return@withContext emptySet()
        buildSet {
            for (i in 0 until list.length()) {
                list.optString(i).toLongOrNull()?.takeIf { it > 0L }?.let(::add)
            }
        }
    }

    suspend fun profile(): UserProfileBrief? = withContext(Dispatchers.IO) {
        val data = get("/v1/me", auth = true).optJSONObject("data") ?: return@withContext null
        val rawId = data.optString("id")
        if (rawId.isBlank()) return@withContext null
        UserProfileBrief(
            userId = qishuiUserId(rawId),
            nickname = data.optString("nickname").ifBlank { t("汽水音乐") },
            avatarUrl = data.optString("avatar").takeIf { it.startsWith("http") },
            signature = null,
            level = null,
            listenSongs = null,
            vipKind = if (data.optBoolean("isVip")) VipKind.Vip else VipKind.None,
        )
    }

    suspend fun myPlaylists(): List<PlaylistSummary> = withContext(Dispatchers.IO) {
        val list = get("/v1/playlists", auth = true).optJSONObject("data")?.optJSONArray("playlists")
        val out = ArrayList<PlaylistSummary>()
        if (list == null) return@withContext out
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id").toLongOrNull() ?: continue
            val heart = item.optBoolean("isHeart")
            out.add(
                PlaylistSummary(
                    id = id,
                    name = item.optString("name").ifBlank { t("歌单") },
                    coverUrl = item.optString("coverUrl").takeIf { it.startsWith("http") },
                    trackCount = item.optInt("trackCount", 0),
                    isHeartPlaylist = heart,
                    isOwned = item.optBoolean("isOwned", true),
                    isSubscribed = !item.optBoolean("isOwned", true) && !heart,
                    playCount = 0L,
                ),
            )
        }
        out
    }

    suspend fun startQr(): QrTicket = withContext(Dispatchers.IO) {
        val data = post("/v1/login/start", JSONObject()).optJSONObject("data")
            ?: error(t("二维码请求失败"))
        val loginId = data.optString("loginId")
        val image = data.optString("imageBase64")
        if (loginId.isBlank() || image.isBlank()) error(t("没有拿到登录二维码"))
        QrTicket(loginId = loginId, imageBase64 = image)
    }

    suspend fun pollQr(ticket: QrTicket): QrPoll = withContext(Dispatchers.IO) {
        val data = post("/v1/login/poll", JSONObject().put("loginId", ticket.loginId)).optJSONObject("data")
            ?: return@withContext QrPoll(status = "error", sessionToken = null)
        val state = data.optString("state")
        QrPoll(
            status = state,
            sessionToken = data.optString("sessionToken").takeIf { it.isNotBlank() },
            description = data.optJSONObject("user")?.optString("nickname").orEmpty(),
        )
    }

    /** 汽水账号 id 不是纯数字。资料页要一个正的 Long，这里收成稳定值。 */
    private fun qishuiUserId(raw: String): Long {
        raw.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        var hash = 1125899906842597L
        for (ch in raw) hash = 31L * hash + ch.code
        val positive = hash and Long.MAX_VALUE
        return if (positive == 0L) 1L else positive
    }

    private fun tracks(body: JSONObject): List<TrackRow> {
        val list = body.optJSONObject("data")?.optJSONArray("tracks") ?: return emptyList()
        val out = ArrayList<TrackRow>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id").toLongOrNull() ?: continue
            val refs = ArrayList<com.kite.zmusic.data.TrackArtist>()
            val rawRefs = item.optJSONArray("artistRefs")
            if (rawRefs != null) {
                for (r in 0 until rawRefs.length()) {
                    val ref = rawRefs.optJSONObject(r) ?: continue
                    val artistId = ref.optString("id").toLongOrNull() ?: continue
                    val artistName = ref.optString("name").trim()
                    if (artistId > 0L && artistName.isNotBlank()) {
                        refs.add(com.kite.zmusic.data.TrackArtist(artistId, artistName))
                    }
                }
            }
            out.add(
                TrackRow(
                    id = id,
                    name = item.optString("name").ifBlank { t("未命名") },
                    artists = item.optString("artists").ifBlank { t("未知艺术家") },
                    album = item.optString("album").takeIf { it.isNotBlank() && it != "null" },
                    durationMs = item.optLong("durationMs", 0L),
                    coverUrl = item.optString("coverUrl").takeIf { it.startsWith("http") },
                    sourceId = item.optString("id"),
                    artistRefs = refs,
                ),
            )
        }
        return out
    }

    private fun get(path: String, auth: Boolean = false): JSONObject = exchange("GET", path, null, auth)

    private fun post(path: String, body: JSONObject, auth: Boolean = false): JSONObject =
        exchange("POST", path, body, auth)

    private fun exchange(method: String, path: String, body: JSONObject?, auth: Boolean): JSONObject {
        val root = QishuiApiConfig.baseUrl.trim().trimEnd('/')
        if (root.isBlank()) error(t("未配置汽水音乐服务器"))
        val request = Request.Builder()
            .url(root + path)
            .header("Accept", "application/json")
            .header("X-ZMusic-Client", session.clientId)
        if (auth) {
            val token = session.cookie?.trim().orEmpty()
            if (token.isBlank()) error(t("请先登录"))
            request.header("Authorization", "Bearer $token")
        }
        if (method == "POST") {
            request.post((body ?: JSONObject()).toString().toRequestBody(JSON))
        } else {
            request.get()
        }
        http.newCall(request.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (!response.isSuccessful || json?.optBoolean("ok") == false) {
                val message = json?.optJSONObject("error")?.optString("message").orEmpty()
                error(message.ifBlank { t("汽水音乐服务器无响应") })
            }
            return json ?: error(t("汽水音乐服务器无响应"))
        }
    }

    data class QishuiArtistDetail(
        val id: Long,
        val name: String,
        val coverUrl: String?,
        val alias: String?,
        val translation: String?,
        val intro: String?,
        val trackCount: Int,
        val albumCount: Int,
    )

    data class QrTicket(
        val loginId: String,
        val imageBase64: String,
    )

    data class QrPoll(
        val status: String,
        val sessionToken: String?,
        val description: String = "",
        val errorCode: Int = 0,
    )

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        val homeUnavailable = setOf(
            HomeBlock.Banner,
            HomeBlock.DailySongs,
            HomeBlock.DailyPlaylists,
            HomeBlock.NewSongs,
            HomeBlock.Mvs,
        )

        val libraryUnavailable = listOf("收藏的专辑", "听歌时长", "关注与粉丝")
    }
}
