package com.kite.zmusic.data.ai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.kite.zmusic.R
import com.kite.zmusic.data.CatalogRepository
import com.kite.zmusic.data.LikedPlaylistRepository
import com.kite.zmusic.data.NcmHomeParse
import com.kite.zmusic.data.NcmJson
import com.kite.zmusic.data.NcmLibraryParse
import com.kite.zmusic.data.NcmUserClient
import com.kite.zmusic.data.PlaylistCollectionRepository
import com.kite.zmusic.data.PlaylistEditor
import com.kite.zmusic.data.PlaylistSummary
import com.kite.zmusic.data.SessionRepository
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.platform.MusicPlatform
import com.kite.zmusic.data.platform.MusicPlatformStore
import com.kite.zmusic.data.platform.OpenMusicCatalog
import com.kite.zmusic.listen.ListenTogetherController
import com.kite.zmusic.playback.PlaybackBridge
import com.kite.zmusic.studio.StudioArrangementStore
import com.kite.zmusic.ui.notice.showIslandNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class CompanionLine(
    val id: Long,
    val fromAi: Boolean,
    val text: String,
    val pending: Boolean,
    val hidden: Boolean = false,
    val svg: String? = null,
)

data class CompanionDialog(
    val title: String,
    val message: String,
)

/**
 * 陪伴会话只活在这次进程里。关掉陪伴或进程结束就清空。
 * 工具登记在单独的注册表里，普通 AI 对话看不到。
 */
class AiCompanionEngine(
    private val app: Application,
    private val enabled: AiCompanionStore,
    private val persona: AiCompanionPersonaStore,
    private val models: AiModelStore,
    private val client: AiChatClient,
    private val playback: PlaybackBridge,
    private val session: SessionRepository,
    private val users: NcmUserClient,
    private val auth: com.kite.zmusic.data.NcmAuthClient,
    private val platforms: MusicPlatformStore,
    private val openCatalog: OpenMusicCatalog,
    private val catalog: CatalogRepository,
    private val playlists: PlaylistCollectionRepository,
    private val editor: PlaylistEditor,
    private val liked: LikedPlaylistRepository,
    private val studio: StudioArrangementStore,
    private val listen: ListenTogetherController,
    private val library: com.kite.zmusic.data.LibraryHomeRepository,
) {
    val registry: AiMcpRegistry = AiMcpRegistry().also { install(it) }

    private val _lines = MutableStateFlow<List<CompanionLine>>(emptyList())
    val lines: StateFlow<List<CompanionLine>> = _lines.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _dialog = MutableStateFlow<CompanionDialog?>(null)
    val dialog: StateFlow<CompanionDialog?> = _dialog.asStateFlow()

    private val ids = AtomicLong(1)
    private val history = mutableListOf<AiOutgoingTurn>()
    private val known = LinkedHashMap<Long, TrackRow>()
    private val turnLock = Mutex()
    private val budget = CompanionSurfaceBudget()
    private val wakeLock = Any()
    private val burstLock = Any()
    private val pendingWake = AtomicReference<String?>(null)
    private var scope: CoroutineScope? = null
    private var transportBurst: TransportBurst? = null
    private var skipBurst: SkipBurst? = null
    private var transportQuiet: Job? = null
    private var skipQuiet: Job? = null
    private var transportGen = 0
    private var skipGen = 0
    private var positionWake: ArmedWake? = null
    private var lyricWake: ArmedWake? = null
    private var trackId = 0L
    private var uid = 0L

    @Volatile
    private var muteWakeUntil = 0L
    private var acceptingSay = false
    private var said = 0
    private var drawn = 0

    fun attach(scope: CoroutineScope) {
        this.scope = scope
        scope.launch {
            enabled.enabled.collect { on ->
                if (!on) {
                    turnLock.withLock {
                        _dialog.value = null
                        clear()
                        listen.dismissCompanion()
                    }
                } else {
                    if (listen.ui.value.inRoom && !listen.ui.value.companionLocal) {
                        listen.stop(hostEnd = listen.ui.value.hosting)
                    }
                    refreshCompanionRoom()
                }
            }
        }
        listen.onCompanionUserChat = { text ->
            if (text.isNotBlank()) enqueue(text, showUser = false)
        }
        listen.onCompanionLeave = { enabled.setEnabled(false) }
        scope.launch {
            library.snapshot.collect {
                if (enabled.current()) refreshCompanionRoom()
            }
        }
        scope.launch {
            var lastPos = 0L
            var lastAt = 0L
            var lastPlaying: Boolean? = null
            playback.ui.collect { ui ->
                val track = ui.currentTrack
                val id = track?.id ?: 0L
                val previous = trackId
                val now = SystemClock.elapsedRealtime()
                val playing = ui.playWhenReady
                if (companionTrackChanged(previous, id) && track != null) {
                    trackId = id
                    synchronized(wakeLock) {
                        positionWake = wakeForTrack(positionWake, id)
                        lyricWake = wakeForTrack(lyricWake, id)
                    }
                    lastPos = ui.positionMs
                    lastAt = now
                    lastPlaying = playing
                    if (enabled.current() && !selfEcho()) noteSkip(track)
                    return@collect
                }
                if (companionStopped(previous, id)) {
                    trackId = id
                    synchronized(wakeLock) {
                        positionWake = null
                        lyricWake = null
                    }
                    lastPos = ui.positionMs
                    lastAt = now
                    lastPlaying = playing
                    if (enabled.current() && !selfEcho()) {
                        postWake(noteTransport(playing = false, positionMs = ui.positionMs, toggle = true, seek = false))
                    }
                    return@collect
                }
                trackId = id
                val wakeNote = synchronized(wakeLock) {
                    val (nextPos, firePos) = tickWake(positionWake, id, ui.positionMs)
                    positionWake = nextPos
                    if (firePos) return@synchronized "播放进度到了 ${nextPos?.atMs ?: ui.positionMs} 毫秒"
                    val lyric = lyricWake ?: return@synchronized null
                    if (ui.lyricTrackId != id) return@synchronized null
                    val line = ui.lyricLines.getOrNull(lyric.lineIndex)
                    if (!lyricStillMatches(lyric, line?.text)) {
                        lyricWake = null
                        return@synchronized null
                    }
                    val (nextLyric, fireLyric) = tickWake(lyric, id, ui.lyricClockMs())
                    lyricWake = nextLyric
                    if (fireLyric) "歌词到了：${lyric.lineText}" else null
                }
                val seeked = lastAt > 0L && id > 0L &&
                    companionSeeked(lastPos, ui.positionMs, now - lastAt)
                val toggled = lastPlaying != null && lastPlaying != playing
                lastPos = ui.positionMs
                lastAt = now
                lastPlaying = playing
                val transport = if (enabled.current() && !selfEcho() && (seeked || toggled)) {
                    noteTransport(playing, ui.positionMs, toggle = toggled, seek = seeked)
                } else {
                    null
                }
                val note = listOfNotNull(wakeNote, transport).filter { it.isNotBlank() }.joinToString("。")
                if (enabled.current() && note.isNotBlank()) postWake(note)
            }
        }
    }

    private fun refreshCompanionRoom() {
        if (!enabled.current()) return
        val profile = library.peek().profile
        val name = profile?.nickname?.trim()?.takeIf { it.isNotEmpty() && it != "null" }.orEmpty()
        val avatar = profile?.avatarUrl?.trim()?.takeIf { it.isNotEmpty() && it != "null" }.orEmpty()
        listen.syncCompanionRoom(name, avatar)
    }

    fun send(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || !enabled.current()) return
        enqueue(clean, showUser = true)
    }

    fun dismissDialog() {
        _dialog.value = null
    }

    private fun selfEcho(): Boolean = SystemClock.elapsedRealtime() < muteWakeUntil

    private fun noteSelfPlayback() {
        muteWakeUntil = SystemClock.elapsedRealtime() + 800L
    }

    private fun postWake(text: String?) {
        val clean = text?.trim().orEmpty()
        if (clean.isEmpty() || !enabled.current()) return
        pendingWake.set(clean)
        enqueue(null, showUser = false)
    }

    private fun enqueue(userText: String?, showUser: Boolean) {
        val jobScope = scope ?: return
        jobScope.launch {
            turnLock.withLock {
                if (!enabled.current()) return@withLock
                if (userText != null) runTurn(userText, showUser = showUser)
                while (enabled.current()) {
                    val wake = pendingWake.getAndSet(null) ?: break
                    runTurn(wake, showUser = false)
                }
            }
        }
    }

    private fun noteSkip(track: TrackRow) {
        remember(track)
        val gen = synchronized(burstLock) {
            skipBurst = pushSkip(skipBurst, track.id, track.name, track.artists)
            ++skipGen
        }
        skipQuiet?.cancel()
        skipQuiet = scope?.launch {
            delay(COMPANION_SKIP_QUIET_MS)
            val text = synchronized(burstLock) {
                if (gen != skipGen) return@launch
                val burst = skipBurst ?: return@launch
                skipBurst = null
                skipQuietText(burst)
            }
            postWake(text)
        }
    }

    private fun noteTransport(
        playing: Boolean,
        positionMs: Long,
        toggle: Boolean,
        seek: Boolean,
    ): String? {
        val immediate = synchronized(burstLock) {
            val first = transportBurst == null
            transportBurst = pushTransport(transportBurst, playing, positionMs, toggle, seek)
            if (first) transportImmediate(toggle, seek, playing, positionMs) else null
        }
        val gen = synchronized(burstLock) { ++transportGen }
        transportQuiet?.cancel()
        transportQuiet = scope?.launch {
            delay(COMPANION_TRANSPORT_QUIET_MS)
            val summary = synchronized(burstLock) {
                if (gen != transportGen) return@launch
                val burst = transportBurst ?: return@launch
                transportBurst = null
                transportQuietSummary(burst)
            }
            postWake(summary)
        }
        return immediate
    }

    private suspend fun runTurn(text: String, showUser: Boolean) {
        val model = models.enabled()
        if (model == null) {
            if (showUser) addLine(fromAi = false, text = text, pending = false)
            addLine(fromAi = true, text = "还没有启用模型。", pending = false)
            return
        }
        if (showUser) addLine(fromAi = false, text = text, pending = false)
        history += AiOutgoingTurn(AiChatRole.User, text)
        budget.reset()
        said = 0
        drawn = 0
        acceptingSay = true
        _busy.value = true
        try {
            val profile = model.copy(
                streaming = true,
                thinking = true,
                systemPrompt = companionSystemPrompt(
                    resolveAiSystemPrompt(model.systemPrompt),
                    persona.layer(),
                ),
            )
            var answer = ""
            var failed: String? = null
            var acted = false
            withContext(Dispatchers.IO) {
                repeat(10) {
                    if (!enabled.current()) return@withContext
                    val found = mutableListOf<AiToolCall>()
                    var drafted = ""
                    var reasoning = ""
                    var signature = ""
                    val result = client.converse(
                        profile = profile,
                        history = history.toList(),
                        tools = AiMcpRegistry.baseSpecs(),
                        toolCalls = found,
                    ) { piece ->
                        when (piece) {
                            is AiStreamPiece.Text -> drafted += piece.value
                            is AiStreamPiece.Thinking -> reasoning += piece.value
                            is AiStreamPiece.Signature -> signature += piece.value
                            else -> Unit
                        }
                    }
                    if (result is AiRemote.Err) {
                        failed = result.message
                        return@withContext
                    }
                    if (found.isEmpty()) {
                        answer = drafted.trim()
                        return@withContext
                    }
                    acted = true
                    history += AiOutgoingTurn(
                        AiChatRole.Assistant,
                        drafted,
                        toolCalls = found,
                        reasoning = reasoning,
                        reasoningSignature = signature,
                    )
                    for (call in found) {
                        if (!enabled.current()) return@withContext
                        val output = registry.call(call.name, call.arguments)
                        history += AiOutgoingTurn(
                            AiChatRole.User,
                            "",
                            toolResult = AiToolResult(call.id, call.name, output),
                        )
                    }
                }
            }
            if (showUser && said == 0) {
                val fallback = answer.ifBlank { failed.orEmpty() }
                if (fallback.isNotBlank()) sayText(fallback)
                else if (!acted) sayText("没说上")
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (showUser && said == 0) sayText("没说上")
        } finally {
            acceptingSay = false
            muteWakeUntil = SystemClock.elapsedRealtime() + 400L
            _busy.value = false
            if (!enabled.current()) clear()
        }
    }

    private fun clear() {
        history.clear()
        known.clear()
        pendingWake.set(null)
        synchronized(wakeLock) {
            positionWake = null
            lyricWake = null
        }
        synchronized(burstLock) {
            transportGen++
            skipGen++
            transportBurst = null
            skipBurst = null
        }
        transportQuiet?.cancel()
        skipQuiet?.cancel()
        _lines.value = emptyList()
        _busy.value = false
    }

    private fun addLine(
        fromAi: Boolean,
        text: String,
        pending: Boolean,
        hidden: Boolean = false,
        svg: String? = null,
    ): Long {
        val id = ids.incrementAndGet()
        _lines.value = _lines.value + CompanionLine(id, fromAi, text, pending, hidden, svg)
        return id
    }

    private fun install(registry: AiMcpRegistry) {
        installMetaMcp(registry)
        fun tool(
            name: String,
            summary: String,
            description: String,
            parameters: JSONObject = obj(),
            example: JSONObject? = null,
            call: suspend (JSONObject) -> String,
        ) {
            registry.register(AiMcpTool(name, summary, description, parameters, example, call))
        }
        tool(
            "chat.say",
            "发一条消息",
            "发给对方的一条短消息。像朋友聊天，一次一句。想说几句就调用几次。不想说就不要调用。",
            obj("text" to str("这一条消息", "在听")),
        ) { args -> say(args) }
        tool(
            "svg.render",
            "渲染 SVG",
            "传入完整 svg 源码，在评论里画出图。支持 animate、animateTransform、animateMotion 和 style 里的 CSS 动画。不要写脚本。",
            obj("svg" to str("完整的 svg 源码", "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 64 64\"></svg>")),
        ) { args -> renderSvg(args) }
        tool("playback.now", "当前播放", "正在播的歌、进度和暂停状态。") { playbackNow() }
        tool("queue.read", "播放列表", "当前播放列表，每行是序号、歌曲 id、歌名、歌手。") { queueRead() }
        tool(
            "song.search",
            "搜索歌曲",
            "按关键词搜索歌曲。",
            obj(
                "query" to str("关键词", "晴天"),
                "page" to num("页码，从 1 开始", 1),
                "size" to num("条数，最大 20", 5),
            ),
        ) { args -> searchSongs(args) }
        tool(
            "song.info",
            "歌曲信息",
            "查看一首歌。",
            obj("id" to num("歌曲 id", 186016)),
        ) { args -> songInfo(args) }
        tool(
            "song.play",
            "立刻播放",
            "把这首歌插到当前后面并马上播放。",
            obj("id" to num("歌曲 id", 186016)),
        ) { args -> playNow(args) }
        tool(
            "song.like",
            "点赞",
            "点赞或取消。",
            obj(
                "id" to num("歌曲 id", 186016),
                "like" to bool("true 点赞，false 取消", true),
            ),
        ) { args -> likeSong(args) }
        tool(
            "song.lyric",
            "歌词",
            "查看一首歌的歌词。不传 id 就是当前这首。",
            obj("id" to num("歌曲 id，可省略", 186016)),
        ) { args -> lyricOf(args) }
        tool(
            "song.climax",
            "高潮",
            "用 FL Studio 拆解找高潮，返回起止毫秒。不传 id 就是当前这首。",
            obj("id" to num("歌曲 id，可省略", 186016)),
        ) { args -> climaxOf(args) }
        tool(
            "queue.insert",
            "插入播放列表",
            "把歌插到播放列表的某个位置。",
            obj(
                "id" to num("歌曲 id", 186016),
                "index" to num("插入位置", 1),
            ),
        ) { args -> insertQueue(args) }
        tool(
            "queue.edit",
            "修改播放列表",
            "op 为 move、remove、clear、replace。move 用 from、to；remove 用 index；replace 用 ids。",
            obj(
                "op" to str("move、remove、clear 或 replace", "remove"),
                "from" to num("move 的起点", 0),
                "to" to num("move 的终点", 1),
                "index" to num("remove 的位置", 0),
                "ids" to JSONObject()
                    .put("type", "array")
                    .put("description", "replace 时的歌曲 id 列表")
                    .put("example", org.json.JSONArray().put(186016)),
            ),
            JSONObject().put("op", "remove").put("index", 0),
        ) { args -> queueEdit(args) }
        tool("playback.pause", "暂停", "暂停当前音乐。") { pause() }
        tool(
            "playback.seek",
            "播放进度",
            "把当前这首调到毫秒位置。",
            obj("ms" to num("目标毫秒", 30_000)),
        ) { args -> seek(args) }
        tool(
            "album.search",
            "搜索专辑",
            "按关键词搜索专辑。",
            obj(
                "query" to str("关键词", "范特西"),
                "page" to num("页码，从 1 开始", 1),
                "size" to num("条数，最大 20", 5),
            ),
        ) { args -> searchAlbums(args) }
        tool(
            "album.info",
            "专辑信息",
            "查看专辑和里面的歌。",
            obj("id" to num("专辑 id", 186016)),
        ) { args -> albumInfo(args) }
        tool("playlist.list", "我的歌单", "列出账号里的歌单。") { listPlaylists() }
        tool(
            "playlist.add",
            "加入歌单",
            "把歌加入歌单。",
            obj(
                "playlistId" to num("歌单 id", 123456),
                "id" to num("歌曲 id", 186016),
            ),
        ) { args -> addPlaylist(args) }
        tool(
            "playlist.search",
            "歌单内搜索",
            "在一个歌单里按歌名或歌手找歌。",
            obj(
                "playlistId" to num("歌单 id", 123456),
                "query" to str("歌名或歌手", "周杰伦"),
            ),
        ) { args -> searchPlaylist(args) }
        tool(
            "playlist.delete",
            "删除歌单",
            "删除自己创建的歌单。喜欢的音乐不能删。",
            obj("playlistId" to num("歌单 id", 123456)),
        ) { args -> deletePlaylist(args) }
        tool(
            "playlist.remove",
            "移出歌单",
            "从歌单移除一首歌。",
            obj(
                "playlistId" to num("歌单 id", 123456),
                "id" to num("歌曲 id", 186016),
            ),
        ) { args -> removePlaylist(args) }
        tool(
            "wake.position",
            "进度唤醒",
            "在当前这首的某个毫秒设一次唤醒，切歌就没了。",
            obj("ms" to num("目标毫秒", 30_000)),
        ) { args -> armPosition(args) }
        tool(
            "wake.lyric",
            "歌词唤醒",
            "在当前这首的某一行歌词设一次唤醒，切歌或歌词变了就没了。",
            obj("line" to num("歌词行号，从 0 开始", 0)),
        ) { args -> armLyric(args) }
        tool(
            "ui.island",
            "灵动岛",
            "发一条灵动岛。每一轮一次。",
            obj("text" to str("要显示的字", "副歌到了")),
        ) { args -> island(args) }
        tool(
            "ui.dialog",
            "弹窗",
            "弹一个只有知道了的窗口。每一轮一次。",
            obj(
                "title" to str("标题", "小萱"),
                "message" to str("正文", "要删掉这个歌单吗"),
            ),
        ) { args -> dialog(args) }
        tool(
            "ui.notify",
            "系统通知",
            "发一条系统通知。每一轮一次。",
            obj(
                "title" to str("标题", "小萱"),
                "text" to str("正文", "这首播完了"),
            ),
        ) { args -> notify(args) }
    }

    private fun say(args: JSONObject): String {
        val text = args.optString("text").trim().ifBlank { args.optString("message").trim() }
        return sayText(text)
    }

    private fun sayText(text: String): String {
        if (!acceptingSay) return "现在不能发消息"
        val clean = text.trim()
        if (clean.isEmpty()) return "没有内容"
        if (said >= AI_COMPANION_SAY_MAX) return "这一轮消息够多了"
        said++
        listen.appendCompanionPeer(clean, svg = null)
        return "已发出"
    }

    private fun renderSvg(args: JSONObject): String {
        if (!acceptingSay) return "现在不能渲染"
        if (drawn >= AI_COMPANION_SVG_MAX) return "这一轮图够多了"
        val raw = args.optString("svg").ifBlank { args.optString("code") }
        val svg = prepareCompanionSvg(raw) ?: return "这不是能渲染的 svg"
        drawn++
        listen.appendCompanionPeer("", svg)
        return "已渲染"
    }

    private fun playbackNow(): String {
        val ui = playback.ui.value
        val track = ui.currentTrack ?: return "没有正在播放的歌"
        remember(track)
        val state = if (ui.playWhenReady) "播放中" else "暂停"
        return "${track.id}\t${track.name}\t${track.artists}\t${ui.positionMs}/${ui.durationMs}\t$state"
    }

    private fun queueRead(): String {
        val queue = playback.ui.value.queue
        if (queue.isEmpty()) return "播放列表是空的"
        queue.forEach(::remember)
        return queue.mapIndexed { index, track ->
            "$index\t${track.id}\t${track.name}\t${track.artists}"
        }.take(80).joinToString("\n")
    }

    private suspend fun searchSongs(args: JSONObject): String {
        val query = companionSearchQuery(args)
        if (query.isEmpty()) return "关键词是空的"
        val (page, size) = companionPage(
            args.optInt("page", 1),
            args.optInt("size", args.optInt("limit", 20)),
        )
        return when (val platform = platforms.current) {
            MusicPlatform.NETEASE -> {
                val json = users.search(query, cookie(), type = 1, limit = size, offset = (page - 1) * size)
                if (NcmJson.apiCode(json) != 200) return NcmJson.userFacingMessage(json, "搜索失败")
                val tracks = NcmHomeParse.searchTracks(json)
                tracks.forEach(::remember)
                if (tracks.isEmpty()) "没有歌曲" else tracks.joinToString("\n", transform = ::trackLine)
            }
            MusicPlatform.QISHUI -> "汽水音乐的搜索还不能给陪伴用"
            else -> {
                val tracks = openCatalog.searchSongs(platform, query, page).take(size)
                tracks.forEach(::remember)
                if (tracks.isEmpty()) "没有歌曲" else tracks.joinToString("\n", transform = ::trackLine)
            }
        }
    }

    private suspend fun songInfo(args: JSONObject): String {
        val id = companionSongId(args) ?: return "缺少歌曲 id"
        if (platforms.current == MusicPlatform.NETEASE) {
            val json = users.songDetail(listOf(id), cookie())
            val track = NcmLibraryParse.tracksFromSongDetail(json).firstOrNull()
            if (track != null) remember(track)
            val row = track ?: known[id] ?: return "没有这首歌"
            val likedText = likeState(id)
            return trackLine(row) + "\t" + likedText
        }
        val row = known[id] ?: return "先搜索这首歌"
        return trackLine(row)
    }

    private suspend fun playNow(args: JSONObject): String {
        val track = resolve(companionSongId(args)) ?: return "先搜索或查看这首歌"
        noteSelfPlayback()
        val ui = playback.ui.value
        if (ui.queue.isEmpty()) playback.playQueue(listOf(track), 0)
        else playback.playInsertAfterCurrent(track)
        return "已开始播放 ${track.name}"
    }

    private suspend fun likeSong(args: JSONObject): String {
        if (platforms.current != MusicPlatform.NETEASE && platforms.current != MusicPlatform.QISHUI) {
            return "当前音源不能点赞"
        }
        val track = resolve(companionSongId(args)) ?: return "先搜索或查看这首歌"
        if (!liked.canSubmitLike()) return "请先登录"
        val cookie = liked.likeCredential()
        val on = args.optBoolean("like", true)
        liked.applyLocalLike(track, on)
        if (!liked.pushLike(track, on, cookie)) {
            liked.applyLocalLike(track, !on, scheduleSync = false)
            return if (on) "点赞失败" else "取消点赞失败"
        }
        return if (on) "已点赞 ${track.name}" else "已取消点赞 ${track.name}"
    }

    private suspend fun lyricOf(args: JSONObject): String {
        val id = companionSongId(args) ?: playback.ui.value.currentTrack?.id ?: return "没有歌曲"
        val pack = playback.lyricRepository().loadBestEffort(id, cookie(), known[id])
        if (pack.original.isEmpty()) return "这首没有歌词"
        return pack.original.take(60).mapIndexed { index, line ->
            "$index\t${line.timeMs}\t${line.text}"
        }.joinToString("\n")
    }

    private suspend fun climaxOf(args: JSONObject): String {
        val id = companionSongId(args) ?: playback.ui.value.currentTrack?.id ?: return "没有歌曲"
        val table = studio.cachedArrangement(id) ?: studio.analyzeForCompanion(id)
            ?: return "这首还没有可拆的音频"
        val window = table.climaxWindow() ?: return "这首没有明显的高潮"
        return "高潮\t${window.first}\t${window.second}"
    }

    private suspend fun insertQueue(args: JSONObject): String {
        val track = resolve(companionSongId(args)) ?: return "先搜索或查看这首歌"
        val index = args.optInt("index", playback.ui.value.queue.size)
        if (index < 0) return "位置不对"
        noteSelfPlayback()
        playback.insertQueueItem(index, track)
        return "已插入播放列表 $index"
    }

    private fun queueEdit(args: JSONObject): String {
        noteSelfPlayback()
        val ui = playback.ui.value
        return when (args.optString("op")) {
            "clear" -> {
                playback.clearQueue()
                "已清空播放列表"
            }
            "remove" -> {
                val index = args.optInt("index", -1)
                if (index !in ui.queue.indices) return "位置不对"
                playback.removeQueueItem(index)
                "已移除第 $index 首"
            }
            "move" -> {
                val from = args.optInt("from", -1)
                val to = args.optInt("to", -1)
                if (from !in ui.queue.indices || to !in ui.queue.indices) return "位置不对"
                playback.moveQueueItem(from, to)
                "已调整顺序"
            }
            "replace" -> {
                val ids = args.longs("ids")
                if (ids.isEmpty()) return "缺少 ids"
                val byId = ui.queue.associateBy { it.id }
                if (ids.any { it !in byId }) return "只能重排当前播放列表里的歌"
                playback.replaceQueueOrder(ids.map { byId.getValue(it) })
                "已重排播放列表"
            }
            else -> "op 要用 move、remove、clear 或 replace"
        }
    }

    private fun pause(): String {
        if (playback.ui.value.currentTrack == null) return "没有正在播放的歌"
        noteSelfPlayback()
        playback.setPlayWhenReady(false)
        return "已暂停"
    }

    private fun seek(args: JSONObject): String {
        val ui = playback.ui.value
        if (ui.currentTrack == null) return "没有正在播放的歌"
        val ms = args.long("ms") ?: return "缺少 ms"
        if (ms < 0L || (ui.durationMs > 0L && ms > ui.durationMs)) return "进度不在这首歌里"
        noteSelfPlayback()
        playback.seekTo(ms)
        return "已调到 $ms 毫秒"
    }

    private suspend fun searchAlbums(args: JSONObject): String {
        val query = companionSearchQuery(args)
        if (query.isEmpty()) return "关键词是空的"
        val (page, size) = companionPage(
            args.optInt("page", 1),
            args.optInt("size", args.optInt("limit", 20)),
        )
        return when (val platform = platforms.current) {
            MusicPlatform.NETEASE -> {
                val json = users.search(query, cookie(), type = 10, limit = size, offset = (page - 1) * size)
                if (NcmJson.apiCode(json) != 200) return NcmJson.userFacingMessage(json, "搜索失败")
                val albums = NcmHomeParse.searchAlbums(json)
                if (albums.isEmpty()) "没有专辑" else albums.joinToString("\n") {
                    "${it.id}\t${it.name}\t${it.artist.orEmpty()}\t${it.size}"
                }
            }
            MusicPlatform.QISHUI -> "汽水音乐的专辑搜索还不能给陪伴用"
            else -> {
                val albums = openCatalog.searchAlbums(platform, query, page).take(size)
                if (albums.isEmpty()) "没有专辑" else albums.joinToString("\n") {
                    "${it.id}\t${it.name}\t${it.artist.orEmpty()}\t${it.size}"
                }
            }
        }
    }

    private suspend fun albumInfo(args: JSONObject): String {
        val id = args.long("id") ?: return "缺少专辑 id"
        val brief = if (platforms.current == MusicPlatform.NETEASE) {
            catalog.loadAlbum(id, cookie()).album
        } else {
            openCatalog.album(platforms.current, id)
        } ?: return "没有这张专辑"
        brief.songs.forEach(::remember)
        val songs = brief.songs.take(30).joinToString("\n", transform = ::trackLine)
        return "${brief.id}\t${brief.name}\t${brief.artist.orEmpty()}\n$songs"
    }

    private suspend fun listPlaylists(): String {
        if (platforms.current != MusicPlatform.NETEASE) return "当前音源没有歌单列表"
        val lists = ensurePlaylists()
        if (lists.isEmpty()) return "没有歌单"
        return lists.take(40).joinToString("\n") { pl ->
            "${pl.id}\t${pl.name}\t${pl.trackCount}\t${if (pl.isOwned) "自己的" else "收藏的"}"
        }
    }

    private suspend fun addPlaylist(args: JSONObject): String {
        if (platforms.current != MusicPlatform.NETEASE) return "当前音源不能改歌单"
        val playlist = playlist(args.long("playlistId")) ?: return "没有这个歌单"
        val track = resolve(companionSongId(args)) ?: return "先搜索或查看这首歌"
        return editor.addTrack(playlist, track)
    }

    private suspend fun searchPlaylist(args: JSONObject): String {
        if (platforms.current != MusicPlatform.NETEASE) return "当前音源不能查歌单里的歌"
        val id = args.long("playlistId") ?: return "缺少歌单 id"
        val cookie = loginCookie() ?: return "请先登录"
        val tracks = NcmLibraryParse.tracksFromPlaylistDetail(users.playlistDetail(id, cookie, limit = 500))
        tracks.forEach(::remember)
        val query = args.optString("query").trim()
        val matched = if (query.isEmpty()) tracks else tracks.filter { track ->
            track.name.contains(query, true) || track.artists.contains(query, true)
        }
        if (matched.isEmpty()) return "歌单里没有匹配的歌"
        return matched.take(30).joinToString("\n", transform = ::trackLine)
    }

    private suspend fun deletePlaylist(args: JSONObject): String {
        if (platforms.current != MusicPlatform.NETEASE) return "当前音源不能删歌单"
        val playlist = playlist(args.long("playlistId")) ?: return "没有这个歌单"
        return editor.deleteOwned(playlist)
    }

    private suspend fun removePlaylist(args: JSONObject): String {
        if (platforms.current != MusicPlatform.NETEASE) return "当前音源不能改歌单"
        val playlist = playlist(args.long("playlistId")) ?: return "没有这个歌单"
        val songId = companionSongId(args) ?: return "缺少歌曲 id"
        if (playlist.isHeartPlaylist) return likeSong(JSONObject().put("id", songId).put("like", false))
        if (!playlist.isOwned) return "只能改自己创建的歌单"
        val cookie = loginCookie() ?: return "请先登录"
        val json = users.playlistTracks("del", playlist.id, listOf(songId), cookie)
        if (NcmJson.apiCode(json) != 200) return NcmJson.userFacingMessage(json, "移除失败")
        return "已从「${playlist.name}」移除"
    }

    private fun armPosition(args: JSONObject): String {
        val ui = playback.ui.value
        val id = ui.currentTrack?.id ?: return "没有正在播放的歌"
        val ms = args.long("ms") ?: return "缺少 ms"
        val armed = armPositionWake(id, ms, ui.positionMs, ui.durationMs)
            ?: return "这个进度不能设唤醒"
        synchronized(wakeLock) { positionWake = armed }
        return "已在 $ms 毫秒设置唤醒"
    }

    private suspend fun armLyric(args: JSONObject): String {
        val ui = playback.ui.value
        val id = ui.currentTrack?.id ?: return "没有正在播放的歌"
        val index = args.optInt("line", -1)
        val lines = if (ui.lyricTrackId == id && ui.lyricLines.isNotEmpty()) {
            ui.lyricLines
        } else {
            playback.lyricRepository().loadBestEffort(id, cookie(), known[id]).original
        }
        val line = lines.getOrNull(index) ?: return "没有这一行歌词"
        val armed = armLyricWake(id, index, line.text, line.timeMs, ui.lyricClockMs())
            ?: return "这句已经唱过了"
        synchronized(wakeLock) { lyricWake = armed }
        return "已在第 $index 行设置唤醒"
    }

    private suspend fun island(args: JSONObject): String {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return "内容是空的"
        if (!budget.takeIsland()) return "这一轮已经发过灵动岛"
        withContext(Dispatchers.Main) { app.showIslandNotice(text.take(80)) }
        return "已发送灵动岛"
    }

    private fun dialog(args: JSONObject): String {
        val message = args.optString("message").trim()
        if (message.isEmpty()) return "内容是空的"
        if (!budget.takeDialog()) return "这一轮已经发过弹窗"
        if (_dialog.value != null) return "已经有一个弹窗"
        _dialog.value = CompanionDialog(
            title = args.optString("title").trim().ifBlank { AI_COMPANION_NAME }.take(40),
            message = message.take(280),
        )
        return "已弹出"
    }

    private fun notify(args: JSONObject): String {
        val text = args.optString("text").trim()
        if (text.isEmpty()) return "内容是空的"
        if (!budget.takeNotice()) return "这一轮已经发过系统通知"
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return "没有通知权限"
        val manager = app.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL, "AI 陪伴", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val title = args.optString("title").trim().ifBlank { AI_COMPANION_NAME }.take(40)
        val notification = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(text.take(120))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(app).notify(NOTICE_ID, notification)
        return "已发送系统通知"
    }

    private suspend fun resolve(id: Long?): TrackRow? {
        if (id == null || id <= 0L) return null
        known[id]?.let { return it }
        if (platforms.current != MusicPlatform.NETEASE) return null
        val track = NcmLibraryParse.tracksFromSongDetail(users.songDetail(listOf(id), cookie())).firstOrNull()
        if (track != null) remember(track)
        return track
    }

    private suspend fun playlist(id: Long?): PlaylistSummary? {
        if (id == null || id <= 0L) return null
        playlists.playlists.value.firstOrNull { it.id == id }?.let { return it }
        return ensurePlaylists().firstOrNull { it.id == id }
    }

    private suspend fun ensurePlaylists(): List<PlaylistSummary> {
        val cached = playlists.playlists.value
        if (cached.isNotEmpty()) return cached
        val cookie = loginCookie() ?: return emptyList()
        val userId = userId(cookie)
        if (userId <= 0L) return emptyList()
        val json = users.userPlaylist(userId, cookie, limit = 60, offset = 0)
        return NcmLibraryParse.playlistsFromUserPlaylist(json, userId)
    }

    private suspend fun userId(cookie: String): Long {
        if (uid > 0L) return uid
        uid = NcmJson.userIdFromLoginStatus(auth.loginStatus(cookie)) ?: 0L
        return uid
    }

    private suspend fun likeState(id: Long): String {
        val cookie = loginCookie() ?: return "未登录"
        val json = users.songLikeCheck(listOf(id), cookie)
        val on = NcmLibraryParse.isTrackLiked(json, id)
        return if (on) "已点赞" else "未点赞"
    }

    private fun remember(track: TrackRow) {
        if (track.id <= 0L) return
        known[track.id] = track
        if (known.size > 200) known.remove(known.keys.first())
    }

    private fun loginCookie(): String? =
        session.session.value?.takeIf { !it.isGuest }?.cookie?.takeIf { it.isNotBlank() }

    private fun cookie(): String = session.session.value?.cookie.orEmpty()

    private fun trackLine(track: TrackRow): String =
        "${track.id}\t${track.name}\t${track.artists}\t${track.album.orEmpty()}\t${track.durationMs}"

    private fun JSONObject.long(name: String): Long? = when (val raw = opt(name)) {
        is Number -> raw.toLong()
        is String -> raw.toLongOrNull()
        else -> null
    }

    private fun JSONObject.longs(name: String): List<Long> {
        val raw = opt(name)
        val array = raw as? JSONArray ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                when (val item = array.opt(index)) {
                    is Number -> add(item.toLong())
                    is String -> item.toLongOrNull()?.let(::add)
                }
            }
        }
    }

    private fun obj(vararg fields: Pair<String, JSONObject>): JSONObject {
        val properties = JSONObject()
        fields.forEach { (key, schema) -> properties.put(key, schema) }
        return JSONObject().put("type", "object").put("properties", properties)
    }

    private fun str(description: String, example: String = ""): JSONObject =
        JSONObject().put("type", "string").put("description", description).apply {
            if (example.isNotEmpty()) put("example", example)
        }

    private fun num(description: String, example: Int): JSONObject =
        JSONObject().put("type", "integer").put("description", description).put("example", example)

    private fun bool(description: String, example: Boolean): JSONObject =
        JSONObject().put("type", "boolean").put("description", description).put("example", example)

    companion object {
        private const val CHANNEL = "zmusic.companion"
        private const val NOTICE_ID = 42_001
    }
}
