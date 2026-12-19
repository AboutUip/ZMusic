package com.kite.zmusic.listen

import android.app.Application
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import android.util.Log
import com.kite.zmusic.R
import com.kite.zmusic.data.SessionRepository
import com.kite.zmusic.data.SongRepository
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.ZMusicListenLink
import com.kite.zmusic.data.uapipro.UApiProClient
import com.kite.zmusic.i18n.I18n
import com.kite.zmusic.playback.PlaybackBridge
import com.kite.zmusic.playback.PlaybackUiState
import com.kite.zmusic.ui.notice.IslandNoticeCenter
import com.kite.zmusic.workshop.WorkshopApiError
import com.kite.zmusic.workshop.WorkshopAuthStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import com.kite.zmusic.i18n.t

/**
 * 一起听：房间状态走 LWW/HLC；进度只按 origin 插值，不传实时秒数。
 */
class ListenTogetherController(
    private val app: Application,
    private val client: ListenTogetherClient,
    private val auth: WorkshopAuthStore,
    private val playback: PlaybackBridge,
    private val songs: SongRepository,
    private val session: SessionRepository,
    private val notices: IslandNoticeCenter,
    private val uapiPro: UApiProClient,
    private val companionOccupied: () -> Boolean = { false },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val opMutex = Mutex()
    private val stickerFileMutex = Mutex()
    private val _ui = MutableStateFlow(ListenTogetherUi())
    val ui: StateFlow<ListenTogetherUi> = _ui.asStateFlow()

    /** 聊天室翻译：仅本机；键为 toastKey / 内容指纹。结束一起听后清空。 */
    private val _chatTranslations =
        MutableStateFlow<Map<String, ListenChatTranslateEntry>>(emptyMap())
    val chatTranslations: StateFlow<Map<String, ListenChatTranslateEntry>> =
        _chatTranslations.asStateFlow()
    private val translateJobs = ConcurrentHashMap<String, Job>()

    @Volatile private var pollJob: Job? = null
    @Volatile private var started = false
    @Volatile private var suppressLocalUntil = 0L
    @Volatile private var appliedHlc = 0L
    @Volatile private var lastPostedHlc = 0L
    @Volatile private var recvElapsed = 0L
    @Volatile private var applyingRemote = false
    private val postMutex = Mutex()
    private val pendingLock = Any()
    private var pendingOp: ListenPostedOp? = null
    private var pendingQueue: JSONObject? = null
    @Volatile private var appliedQueueHlc = 0L
    @Volatile private var seededQueueRoomId = ""
    @Volatile private var localMemory = ListenLocalMemory()
    @Volatile private var lastDriftAt = 0L
    @Volatile private var lastNotifiedChatId = 0L
    @Volatile private var overlayedChat: Set<String> = emptySet()
    @Volatile private var playerForeground = false
    @Volatile private var chatForeground = false
    @Volatile private var appForeground = true
    @Volatile private var applyGen = 0
    @Volatile private var applyingHlc = 0L
    @Volatile private var pollAfter = 0L
    @Volatile private var leavingRoom = false
    @Volatile private var postedChatReadRoom = ""
    @Volatile private var postedChatReadId = 0L
    @Volatile private var inflightChatReadId = 0L
    private var chatReadJob: Job? = null
    private var historyJob: Job? = null
    private var historyRoomId = ""
    private var historyExhausted = false
    private var stuckHoleBefore = 0L
    private var pendingOlder = false
    private var matchJob: Job? = null
    private val matchSkipUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var incomingQuietUntil = 0L
    private val localChatSeq = AtomicLong(0L)

    fun start() {
        if (started) return
        started = true
        playback.setQueueReorderListener { tracks -> publishQueueOrder(tracks) }
        scope.launch {
            auth.session.collectLatest { sess ->
                _ui.update { cur ->
                    if (cur.companionLocal) cur else cur.copy(selfUid = sess?.uid.orEmpty())
                }
                val pending = _ui.value.pendingJoinId
                if (sess != null && pending != null && !_ui.value.inRoom) {
                    join(pending, notice = true)
                }
                if (sess == null) {
                    if (_ui.value.inRoom && !_ui.value.companionLocal) dropLocal(t("社区登录已失效"))
                    clearMatchState(clearIncoming = true)
                    matchSkipUntil.clear()
                    incomingQuietUntil = 0L
                    runCatching { client.leavePresence() }
                    return@collectLatest
                }
                coroutineScope {
                    launch { presenceLoop() }
                    launch { inboxLoop() }
                    awaitCancellation()
                }
            }
        }
        scope.launch {
            playback.ui.collect { snap ->
                onPlayback(snap)
            }
        }
        scope.launch {
            _ui.map { it.inRoom && !it.companionLocal }.distinctUntilChanged().collect { locked ->
                playback.setPlaybackClockLocked(locked)
                playback.setListenTogetherActive(locked)
            }
        }
        scope.launch {
            _ui.map { ListenTogetherClock.followRemoteAdvance(it.inRoom && !it.companionLocal, it.hosting) }
                .distinctUntilChanged()
                .collect { playback.setListenFollowRemoteAdvance(it) }
        }
    }

    fun rememberPendingJoin(roomId: String) {
        val id = roomId.trim()
        if (!ZMusicListenLink.validId(id)) return
        _ui.update { it.copy(pendingJoinId = id) }
    }

    fun clearPendingJoin() {
        _ui.update { it.copy(pendingJoinId = null) }
    }

    fun setPlayerForeground(held: Boolean) {
        val opened = held && !playerForeground
        playerForeground = held
        if (opened) publishVisibleChatRead()
    }

    fun setChatForeground(open: Boolean) {
        chatForeground = open
        if (open) {
            markChatRead()
            return
        }
        _ui.update { cur ->
            val mine = cur.room?.chat.orEmpty().lastOrNull { listenChatIsSelf(it, cur.selfUid) }
            val replay = listenChatSelfToastForClosedSheet(
                lastSelf = mine,
                current = cur.chatToasts,
                overlayed = overlayedChat,
                nowMs = System.currentTimeMillis(),
            ) ?: return@update cur
            rememberOverlayed(listOf(replay))
            cur.copy(chatToasts = pushListenChatToasts(cur.chatToasts, listOf(replay)))
        }
    }

    fun setAppForeground(held: Boolean) {
        appForeground = held
    }

    fun toggleMatch() {
        if (_ui.value.matching) {
            stopMatch(t("已停止匹配"))
        } else {
            startMatch()
        }
    }

    fun startMatch() {
        if (refuseCompanion()) return
        if (!auth.hasToken()) {
            notices.show(t("请先授权登录社区"))
            return
        }
        if (!_ui.value.hosting) {
            notices.show(t("开启一起听后再匹配"))
            return
        }
        _ui.update { it.copy(matching = true, matchPeer = null, rejectedInvite = null) }
        if (matchJob?.isActive == true) return
        matchJob = scope.launch {
            while (isActive && _ui.value.matching) {
                if (_ui.value.matchPeer != null ||
                    _ui.value.outgoingPending ||
                    _ui.value.rejectedInvite != null
                ) {
                    delay(300)
                    continue
                }
                try {
                    val peer = client.match(wait = true, skipUids = activeSkipUids())
                    if (!_ui.value.matching) return@launch
                    if (listenUidSkipped(peer.uid, matchSkipUntil, nowElapsed())) {
                        rememberSkip(peer.uid)
                        runCatching { client.skipMatch(peer.uid) }
                        continue
                    }
                    _ui.update { it.copy(matchPeer = peer) }
                } catch (e: SocketTimeoutException) {
                    continue
                } catch (e: IOException) {
                    delay(1_200)
                } catch (e: WorkshopApiError.Unauthorized) {
                    notices.show(t("请先授权登录社区"))
                    stopMatch(null)
                    return@launch
                } catch (e: WorkshopApiError.Message) {
                    when (e.message) {
                        "nobody" -> continue
                        "busy" -> delay(800)
                        "full" -> {
                            notices.show(t("一起听人数已满"))
                            stopMatch(null)
                            return@launch
                        }
                        "forbidden" -> {
                            notices.show(t("开启一起听后再匹配"))
                            stopMatch(null)
                            return@launch
                        }
                        else -> {
                            fail(e)
                            stopMatch(null)
                            return@launch
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "match", e)
                    delay(1_200)
                }
            }
        }
    }

    fun stopMatch(notice: String?) {
        matchJob?.cancel()
        matchJob = null
        _ui.update {
            it.copy(
                matching = false,
                matchPeer = null,
                outgoingPending = false,
            )
        }
        if (!notice.isNullOrBlank()) notices.show(notice)
    }

    fun dismissMatchPeer() {
        val uid = _ui.value.matchPeer?.uid.orEmpty()
        val gate = listenHostCancel(uid, nowElapsed(), matchSkipUntil)
        matchJob?.cancel()
        matchJob = null
        matchSkipUntil.clear()
        matchSkipUntil.putAll(gate.skipUntil)
        _ui.update {
            it.copy(
                matching = gate.matching,
                matchPeer = null,
            )
        }
        if (uid.isNotBlank()) {
            scope.launch { runCatching { client.skipMatch(uid) } }
        }
    }

    fun skipMatchPeerAndContinue() {
        val uid = _ui.value.matchPeer?.uid.orEmpty()
        val gate = listenHostContinue(uid, nowElapsed(), matchSkipUntil)
        matchSkipUntil.clear()
        matchSkipUntil.putAll(gate.skipUntil)
        _ui.update {
            it.copy(
                matching = true,
                matchPeer = null,
            )
        }
        if (uid.isNotBlank()) {
            scope.launch { runCatching { client.skipMatch(uid) } }
        }
        if (matchJob?.isActive != true) startMatch()
    }

    fun inviteMatchedPeer() {
        val peer = _ui.value.matchPeer ?: return
        scope.launch {
            try {
                client.invite(peer.uid)
                _ui.update { it.copy(matchPeer = null, outgoingPending = true) }
            } catch (e: WorkshopApiError.Message) {
                when (e.message) {
                    "nobody" -> {
                        notices.show(t("对方已离线"))
                        _ui.update { it.copy(matchPeer = null) }
                    }
                    "busy" -> {
                        notices.show(t("对方正忙"))
                        _ui.update { it.copy(matchPeer = null) }
                    }
                    else -> fail(e)
                }
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun continueMatch() {
        if (refuseCompanion()) return
        _ui.update { it.copy(rejectedInvite = null, matching = true) }
        if (matchJob?.isActive != true) startMatch()
    }

    fun dismissRejected() {
        matchJob?.cancel()
        matchJob = null
        _ui.update {
            it.copy(
                rejectedInvite = null,
                matching = false,
                outgoingPending = false,
                matchPeer = null,
            )
        }
    }

    fun respondInvite(accept: Boolean, today: Boolean) {
        val inv = _ui.value.incomingInvite ?: return
        if (accept && refuseCompanion()) return
        scope.launch {
            try {
                if (accept) {
                    val snap = client.acceptInvite(inv.id)
                    _ui.update { it.copy(incomingInvite = null) }
                    adopt(snap, seedClock = false)
                    notices.show(t("已加入一起听"))
                } else {
                    client.declineInvite(inv.id, today)
                    val gate = listenGuestReject(inv.from.uid, nowElapsed(), matchSkipUntil)
                    matchSkipUntil.clear()
                    matchSkipUntil.putAll(gate.skipUntil)
                    incomingQuietUntil = maxOf(incomingQuietUntil, gate.quietUntilMs)
                    _ui.update { it.copy(incomingInvite = null) }
                }
            } catch (e: Exception) {
                _ui.update { it.copy(incomingInvite = null) }
                fail(e)
            }
        }
    }

    private suspend fun presenceLoop() {
        try {
            while (currentCoroutineContext().isActive) {
                try {
                    client.presence()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                delay(20_000)
            }
        } finally {
            runCatching { client.leavePresence() }
        }
    }

    private suspend fun inboxLoop() {
        var backoffMs = INVITE_BACKOFF_MIN_MS
        while (currentCoroutineContext().isActive) {
            if (_ui.value.incomingInvite != null || _ui.value.rejectedInvite != null) {
                delay(400)
                continue
            }
            try {
                val hidden = applyInviteBox(client.getInvites(wait = true))
                backoffMs = INVITE_BACKOFF_MIN_MS
                if (hidden) delay(800)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocketTimeoutException) {
                backoffMs = INVITE_BACKOFF_MIN_MS
                continue
            } catch (e: IOException) {
                delay(1_200)
            } catch (e: WorkshopApiError.Unauthorized) {
                return
            } catch (_: WorkshopApiError.RateLimited) {
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(INVITE_BACKOFF_MAX_MS)
            } catch (e: Exception) {
                Log.w(TAG, "invites", e)
                delay(1_600)
            }
        }
    }

    private fun applyInviteBox(box: ListenInviteBox): Boolean {
        val incoming = listenIncomingVisible(
            box.incoming,
            nowElapsed(),
            incomingQuietUntil,
            matchSkipUntil,
        )
        var hiddenIncoming = box.incoming != null &&
            box.incoming.status == "pending" &&
            incoming == null
        if (incoming != null) {
            val first = _ui.value.incomingInvite?.id != incoming.id
            _ui.update { it.copy(incomingInvite = incoming) }
            if (first && !appForeground) playChatPing()
            hiddenIncoming = false
        } else if (hiddenIncoming) {
            val hid = box.incoming
            if (hid != null) {
                rememberSkip(hid.from.uid)
                scope.launch { runCatching { client.declineInvite(hid.id, today = false) } }
            }
        }
        val outgoing = box.outgoing ?: return hiddenIncoming
        when {
            listenInviteIsRejected(outgoing.status) -> {
                rememberSkip(outgoing.to.uid)
                _ui.update {
                    it.copy(
                        outgoingPending = false,
                        matching = false,
                        matchPeer = null,
                        rejectedInvite = outgoing,
                    )
                }
            }
            outgoing.status == "accepted" -> {
                _ui.update {
                    it.copy(
                        outgoingPending = false,
                        matching = false,
                        matchPeer = null,
                        rejectedInvite = null,
                    )
                }
                notices.show(t("对方已加入一起听"))
            }
        }
        return hiddenIncoming
    }

    private fun nowElapsed(): Long = SystemClock.elapsedRealtime()

    private fun rememberSkip(uid: String) {
        val id = uid.trim()
        if (id.isEmpty()) return
        matchSkipUntil[id] = listenSkipUntil(nowElapsed())
    }

    private fun activeSkipUids(): List<String> =
        listenActiveSkipUids(matchSkipUntil, nowElapsed())

    private fun clearMatchState(clearIncoming: Boolean) {
        matchJob?.cancel()
        matchJob = null
        _ui.update {
            it.copy(
                matching = false,
                matchPeer = null,
                outgoingPending = false,
                rejectedInvite = null,
                incomingInvite = if (clearIncoming) null else it.incomingInvite,
            )
        }
    }

    fun loadOlderChat() {
        startChatHistory(older = true)
    }

    private fun repairChatHoles() {
        val room = _ui.value.room ?: return
        val hole = listenChatHoleBefore(room.chat) ?: return
        if (hole == stuckHoleBefore) return
        startChatHistory(older = false)
    }

    private fun startChatHistory(older: Boolean) {
        if (_ui.value.companionLocal) return
        val room = _ui.value.room ?: return
        if (room.closed || room.id.isBlank()) return
        if (historyRoomId != room.id) {
            historyRoomId = room.id
            historyExhausted = false
            stuckHoleBefore = 0L
        }
        if (historyJob?.isActive == true) {
            if (older) pendingOlder = true
            return
        }
        val hole = listenChatHoleBefore(room.chat)?.takeIf { it != stuckHoleBefore }
        val oldest = room.chat.asSequence().map { it.id }.filter { it > 0L }.minOrNull()
        if (hole == null) {
            if (!older || historyExhausted) return
            if (oldest == null || oldest <= 1L) {
                historyExhausted = true
                return
            }
        }
        val roomId = room.id
        historyJob = scope.launch {
            try {
            val allowOlder = older
            var guard = 0
            while (isActive && guard++ < 40) {
                if (!isActive) return@launch
                val cur = _ui.value.room ?: return@launch
                if (cur.id != roomId) return@launch
                val gap = listenChatHoleBefore(cur.chat)?.takeIf { it != stuckHoleBefore }
                val oldestId = cur.chat.asSequence().map { it.id }.filter { it > 0L }.minOrNull()
                if (gap == null && allowOlder && !historyExhausted && oldestId != null && oldestId <= 1L) {
                    historyExhausted = true
                }
                val before = when {
                    gap != null -> gap
                    allowOlder && !historyExhausted && oldestId != null && oldestId > 1L -> oldestId
                    else -> return@launch
                }
                val fillingGap = gap != null
                val page = try {
                    client.chatBefore(roomId, before)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "chat history", e)
                    return@launch
                }
                if (_ui.value.room?.id != roomId) return@launch
                if (page.messages.isEmpty()) {
                    if (fillingGap) stuckHoleBefore = before else historyExhausted = true
                    return@launch
                }
                var grew = false
                _ui.update { state ->
                    val current = state.room ?: return@update state
                    if (current.id != roomId) return@update state
                    val merged = mergeListenRoomChat(
                        previous = current.chat,
                        incoming = page.messages,
                        incomingIncluded = true,
                        selfUid = state.selfUid,
                    )
                    grew = merged.size > current.chat.size
                    state.copy(room = current.copy(chat = merged))
                }
                if (!grew) {
                    if (fillingGap) stuckHoleBefore = before else historyExhausted = true
                    return@launch
                }
                if (fillingGap) {
                    val still = listenChatHoleBefore(_ui.value.room?.chat.orEmpty())
                    if (still != null && still != stuckHoleBefore) continue
                    if (!allowOlder) return@launch
                    continue
                }
                if (!page.hasMore) historyExhausted = true
                return@launch
            }
            } finally {
                historyJob = null
                val again = pendingOlder && isActive
                pendingOlder = false
                if (again) startChatHistory(older = true)
            }
        }
    }

    fun markChatRead() {
        val chat = _ui.value.room?.chat.orEmpty()
        if (chat.isNotEmpty()) {
            lastNotifiedChatId = maxOf(lastNotifiedChatId, chat.maxOf { it.id.coerceAtLeast(0L) })
            rememberOverlayed(chat)
        }
        _ui.update { cur ->
            cur.copy(
                lastReadChatId = maxOf(
                    cur.lastReadChatId,
                    chat.maxOfOrNull { it.id.coerceAtLeast(0L) } ?: 0L,
                ),
                chatToasts = listenChatKeepToastsWhileReading(cur.chatToasts, cur.selfUid),
            )
        }
        val roomId = _ui.value.room?.id.orEmpty()
        val upTo = _ui.value.room?.chat.orEmpty().maxOfOrNull { it.id.coerceAtLeast(0L) } ?: 0L
        publishChatRead(roomId, upTo, force = true)
    }

    /** 人在播放页时就把已读游标推上去。聊天页没拉开也算看见，否则多人房间几乎永远凑不齐。 */
    private fun publishVisibleChatRead() {
        val room = _ui.value.room ?: return
        val upTo = room.chat.maxOfOrNull { it.id.coerceAtLeast(0L) } ?: 0L
        publishChatRead(room.id, upTo)
    }

    private fun publishChatRead(roomId: String, upTo: Long, force: Boolean = false) {
        if (_ui.value.companionLocal) return
        val id = roomId.trim()
        if (id.isEmpty() || upTo <= 0L || leavingRoom) return
        if (postedChatReadRoom != id) {
            postedChatReadRoom = id
            postedChatReadId = 0L
            inflightChatReadId = 0L
        }
        if (upTo <= postedChatReadId) return
        if (chatReadJob?.isActive == true && upTo <= inflightChatReadId) return
        if (!force && upTo <= inflightChatReadId) return
        val self = auth.current()?.uid.orEmpty().ifBlank { _ui.value.selfUid }
        val already = _ui.value.room?.chatReads.orEmpty().entries
            .firstOrNull { listenChatUidEquals(it.key, self) }
            ?.value ?: 0L
        if (upTo <= already) {
            postedChatReadId = maxOf(postedChatReadId, already)
            return
        }
        inflightChatReadId = upTo
        chatReadJob?.cancel()
        chatReadJob = scope.launch {
            try {
                val snap = client.markChatRead(id, upTo)
                if (leavingRoom || postedChatReadRoom != id) return@launch
                val stored = if (snap.chatReadsIncluded) {
                    val uid = auth.current()?.uid.orEmpty().ifBlank { _ui.value.selfUid }
                    snap.chatReads.entries
                        .firstOrNull { listenChatUidEquals(it.key, uid) }
                        ?.value ?: 0L
                } else {
                    0L
                }
                postedChatReadId = maxOf(postedChatReadId, upTo, stored)
                if (inflightChatReadId == upTo) inflightChatReadId = postedChatReadId
                applySnapshot(snap, applyPlayer = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "chat read", e)
            }
        }
    }

    private fun rememberOverlayed(msgs: Iterable<ListenChatMsg>) {
        overlayedChat = listenChatOverlayedTokens(msgs, overlayedChat)
    }

    fun clearChatToast(key: String) {
        _ui.update { cur ->
            if (cur.chatToasts.any { it.key == key }) {
                cur.copy(chatToasts = dismissListenChatToast(cur.chatToasts, key))
            } else {
                cur
            }
        }
    }

    fun hideChatTranslation(msg: ListenChatMsg) {
        _chatTranslations.update { hideListenChatTranslate(it, msg) }
    }

    /**
     * 长按翻译：仅本机。已有缓存则直接再显示；否则走 UApiPro AI 翻译。
     * source_lang 不传；style=academic / context=general / preserve_format=true。
     */
    fun translateChat(msg: ListenChatMsg) {
        if (_ui.value.companionLocal) return
        val body = msg.text.trim()
        if (body.isEmpty()) return
        val key = listenChatToastKey(msg)
        val existing = listenChatTranslateLookup(_chatTranslations.value, msg)
        if (existing != null && existing.text.isNotBlank() && !existing.loading) {
            _chatTranslations.update {
                putListenChatTranslate(
                    it,
                    msg,
                    existing.copy(visible = true, loading = false, error = null),
                )
            }
            return
        }
        if (existing?.loading == true) return

        _chatTranslations.update {
            putListenChatTranslate(
                it,
                msg,
                ListenChatTranslateEntry(loading = true, visible = true),
            )
        }
        translateJobs[key]?.cancel()
        translateJobs[key] = scope.launch {
            val target = I18n.language.tag
            val result = uapiPro.translate(
                text = listenChatVisibleBody(body),
                targetLang = target,
                sourceLang = null,
                style = "academic",
                context = "general",
                preserveFormat = true,
            )
            result.fold(
                onSuccess = { ok ->
                    _chatTranslations.update {
                        commitListenChatTranslate(
                            it,
                            msg,
                            ListenChatTranslateEntry(
                                text = ok.translatedText,
                                visible = true,
                                loading = false,
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    _chatTranslations.update {
                        commitListenChatTranslate(
                            it,
                            msg,
                            ListenChatTranslateEntry(
                                visible = false,
                                loading = false,
                                error = err.message,
                            ),
                        )
                    }
                    notices.show(
                        err.message?.takeIf { it.isNotBlank() } ?: t("翻译失败"),
                    )
                },
            )
        }.also { job ->
            job.invokeOnCompletion { translateJobs.remove(key, job) }
        }
    }

    private fun clearChatTranslations() {
        translateJobs.values.forEach { it.cancel() }
        translateJobs.clear()
        _chatTranslations.value = emptyMap()
    }

    var onCompanionUserChat: ((String) -> Unit)? = null
    var onCompanionLeave: (() -> Unit)? = null
    private val peerChatSeq = java.util.concurrent.atomic.AtomicLong(1)

    fun syncCompanionRoom(selfName: String, selfAvatar: String) {
        val uid = auth.current()?.uid.orEmpty().ifBlank { _ui.value.selfUid }.ifBlank { "me" }
        val self = ListenMember(
            uid = uid,
            nickname = selfName.ifBlank { t("我") },
            avatarUrl = selfAvatar,
            host = true,
        )
        val peer = ListenMember(
            uid = "xiaoxuan",
            nickname = com.kite.zmusic.data.ai.AI_COMPANION_NAME,
            avatarUrl = com.kite.zmusic.data.ai.AI_COMPANION_AVATAR,
            host = false,
        )
        _ui.update { cur ->
            val existing = cur.room?.takeIf { cur.companionLocal && !it.closed }
            val room = (existing ?: ListenRoomSnapshot(
                id = "local-companion",
                hostUid = uid,
                maxMembers = 2,
                members = listOf(self, peer),
                clock = ListenPlaybackClock(),
                rev = 0L,
                serverNow = 0L,
                closed = false,
                qrText = "",
            )).copy(
                hostUid = uid,
                members = listOf(self, peer),
                closed = false,
                maxMembers = 2,
            )
            cur.copy(room = room, selfUid = uid, companionLocal = true, matching = false)
        }
    }

    fun dismissCompanion() {
        if (!_ui.value.companionLocal && _ui.value.room?.id != "local-companion") return
        pollJob?.cancel()
        val uid = auth.current()?.uid.orEmpty()
        _ui.update {
            it.copy(
                room = null,
                selfUid = uid,
                companionLocal = false,
                chatToasts = emptyList(),
                matching = false,
                matchPeer = null,
            )
        }
    }

    fun appendCompanionPeer(text: String, svg: String?) {
        if (!_ui.value.companionLocal) return
        val clean = text.trim()
        if (clean.isEmpty() && svg.isNullOrBlank()) return
        val msg = ListenChatMsg(
            id = peerChatSeq.incrementAndGet(),
            uid = "xiaoxuan",
            nickname = com.kite.zmusic.data.ai.AI_COMPANION_NAME,
            avatarUrl = com.kite.zmusic.data.ai.AI_COMPANION_AVATAR,
            text = clean,
            at = System.currentTimeMillis(),
            svg = svg,
        )
        _ui.update { cur ->
            val room = cur.room ?: return@update cur
            if (!cur.companionLocal) return@update cur
            cur.copy(
                room = room.copy(chat = room.chat + msg),
                chatToasts = if (chatForeground) {
                    cur.chatToasts
                } else {
                    pushListenChatToasts(cur.chatToasts, listOf(msg))
                },
            )
        }
    }

    private fun appendLocalSelf(room: ListenRoomSnapshot, body: String) {
        val self = _ui.value.selfUid.ifBlank { room.hostUid }
        val me = room.members.firstOrNull { listenChatUidEquals(it.uid, self) }
        val localId = -localChatSeq.incrementAndGet()
        val local = ListenChatMsg(
            id = localId,
            uid = self,
            nickname = me?.nickname.orEmpty(),
            avatarUrl = me?.avatarUrl.orEmpty(),
            text = body,
            at = System.currentTimeMillis(),
        )
        _ui.update { cur ->
            val current = cur.room ?: return@update cur
            if (current.id != room.id) return@update cur
            cur.copy(room = current.copy(chat = current.chat + local))
        }
    }

    fun sendChat(text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        val room = _ui.value.room ?: return
        if (_ui.value.companionLocal) {
            appendLocalSelf(room, body)
            onCompanionUserChat?.invoke(body)
            return
        }
        val self = auth.current()?.uid.orEmpty().ifBlank { _ui.value.selfUid }.trim()
        val me = room.members.firstOrNull { listenChatUidEquals(it.uid, self) }
        val localId = -localChatSeq.incrementAndGet()
        val local = ListenChatMsg(
            id = localId,
            uid = self.ifBlank { me?.uid.orEmpty() },
            nickname = me?.nickname.orEmpty(),
            avatarUrl = me?.avatarUrl.orEmpty(),
            text = body,
            at = System.currentTimeMillis(),
        )
        rememberOverlayed(listOf(local))
        _ui.update { cur ->
            val current = cur.room ?: return@update cur
            if (current.id != room.id) return@update cur
            cur.copy(
                room = current.copy(chat = current.chat + local),
                chatToasts = if (chatForeground) {
                    cur.chatToasts
                } else {
                    pushListenChatToasts(cur.chatToasts, listOf(local))
                },
            )
        }
        scope.launch {
            try {
                val snap = client.postChat(room.id, body)
                applySnapshot(snap, applyPlayer = false)
            } catch (e: WorkshopApiError.Unauthorized) {
                dropPendingChat(room.id, localId)
                notices.show(t("社区登录已失效"))
            } catch (e: WorkshopApiError.RateLimited) {
                dropPendingChat(room.id, localId)
                notices.show(t("发送太快了"))
            } catch (e: WorkshopApiError.Message) {
                dropPendingChat(room.id, localId)
                when (e.message) {
                    "closed", "missing" -> dropLocal(t("一起听已结束"))
                    "forbidden" -> notices.show(t("无法发送"))
                    else -> notices.show(e.message?.ifBlank { t("发送失败") } ?: t("发送失败"))
                }
            } catch (e: Exception) {
                dropPendingChat(room.id, localId)
                Log.w(TAG, "chat", e)
                notices.show(t("发送失败"))
            }
        }
    }

    private fun dropPendingChat(roomId: String, localId: Long) {
        _ui.update { cur ->
            val room = cur.room ?: return@update cur
            if (room.id != roomId) return@update cur
            cur.copy(
                room = room.copy(chat = room.chat.filter { it.id != localId }),
                chatToasts = dismissListenChatToastById(cur.chatToasts, localId),
            )
        }
    }

    fun setDraftSeats(n: Int) {
        _ui.update { it.copy(draftSeats = n.coerceIn(2, 8)) }
    }

    suspend fun enable(): Boolean {
        if (refuseCompanion()) return false
        if (!auth.hasToken()) return false
        val seats = _ui.value.draftSeats
        return opMutex.withLock {
            _ui.update { it.copy(busy = true) }
            try {
                val snap = client.create(seats)
                adopt(snap, seedClock = true)
                notices.show(t("一起听已开启"))
                true
            } catch (e: Exception) {
                fail(e)
                false
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    suspend fun join(roomId: String, notice: Boolean = true): Boolean {
        if (refuseCompanion()) return false
        val id = ZMusicListenLink.parse(roomId) ?: roomId.trim().takeIf { ZMusicListenLink.validId(it) }
            ?: return false
        if (!auth.hasToken()) {
            rememberPendingJoin(id)
            return false
        }
        if (_ui.value.inRoom && _ui.value.room?.id == id) {
            if (notice) notices.show(t("你已经在这间一起听"))
            return true
        }
        return opMutex.withLock {
            _ui.update { it.copy(busy = true) }
            try {
                val snap = client.join(id)
                adopt(snap, seedClock = false)
                _ui.update { it.copy(pendingJoinId = null) }
                if (notice) notices.show(t("已加入一起听"))
                true
            } catch (e: Exception) {
                fail(e)
                false
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    fun leave() {
        scope.launch { runCatching { stop() } }
    }

    private fun refuseCompanion(): Boolean {
        if (!companionOccupied()) return false
        notices.show(t("AI 陪伴占用了一起听。需要一起听时，请关闭 AI 陪伴。"))
        return true
    }

    suspend fun stop(hostEnd: Boolean = _ui.value.hosting) {
        if (_ui.value.companionLocal) {
            dismissCompanion()
            onCompanionLeave?.invoke()
            return
        }
        val room = _ui.value.room ?: return
        freezeLocalPlayback()
        opMutex.withLock {
            _ui.update { it.copy(busy = true) }
            try {
                if (hostEnd || room.hostUid == _ui.value.selfUid) {
                    runCatching { client.close(room.id) }
                } else {
                    runCatching { client.leave(room.id) }
                }
            } finally {
                clearMatchState(clearIncoming = false)
                dropLocal(if (hostEnd) t("一起听已结束") else t("已离开一起听"))
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun adopt(snap: ListenRoomSnapshot, seedClock: Boolean) {
        applySnapshot(snap, applyPlayer = !seedClock)
        if (seedClock) {
            val ui = playback.ui.value
            val track = ui.currentTrack
            if (track != null && track.id > 0L && !track.fromCloudDisk) {
                enqueueOp(
                    ListenPostedOp.track(
                        trackId = track.id,
                        title = track.name,
                        artists = track.artists,
                        coverUrl = track.coverUrl.orEmpty(),
                        durationMs = track.durationMs.coerceAtLeast(0L),
                        originMs = ui.positionMs.coerceAtLeast(0L),
                        playing = ui.playWhenReady,
                    ),
                )
            }
        }
        restartPoll()
    }

    private fun applySnapshot(snap: ListenRoomSnapshot, applyPlayer: Boolean) {
        if (leavingRoom) return
        if (snap.id.isBlank()) return
        recvElapsed = SystemClock.elapsedRealtime()
        val prevId = _ui.value.room?.id
        var ping = false
        val previousChat = _ui.value.room?.chat.orEmpty()
        _ui.update { cur ->
            val self = auth.current()?.uid.orEmpty().ifBlank { cur.selfUid }
            val sameRoom = cur.room?.id == snap.id
            val members = resolveListenMembers(
                previous = if (sameRoom) cur.room?.members.orEmpty() else emptyList(),
                incoming = snap.members,
                incomingIncluded = snap.membersIncluded,
            )
            val merged = mergeListenRoomChat(
                previous = cur.room?.chat.orEmpty(),
                incoming = snap.chat,
                incomingIncluded = snap.chatIncluded,
                selfUid = self,
            )
            var lastRead = cur.lastReadChatId
            var toasts = retargetListenChatToasts(cur.chatToasts, merged, previousChat)
            lastNotifiedChatId = maxOf(
                lastNotifiedChatId,
                toasts.maxOfOrNull { it.msg.id.coerceAtLeast(0L) } ?: 0L,
            )
            if (prevId != snap.id) {
                lastRead = merged.maxOfOrNull { it.id.coerceAtLeast(0L) } ?: 0L
                lastNotifiedChatId = lastRead
                overlayedChat = listenChatOverlayedTokens(merged)
                toasts = emptyList()
            } else if (chatForeground) {
                lastRead = maxOf(lastRead, merged.maxOfOrNull { it.id.coerceAtLeast(0L) } ?: 0L)
                lastNotifiedChatId = maxOf(lastNotifiedChatId, lastRead)
                rememberOverlayed(merged)
                toasts = listenChatKeepToastsWhileReading(toasts, self)
            } else {
                val newer = listenChatIncomingOverlay(
                    merged.filter { it.id > lastNotifiedChatId },
                    overlayedChat,
                )
                if (newer.isNotEmpty()) {
                    lastNotifiedChatId = maxOf(lastNotifiedChatId, newer.maxOf { it.id.coerceAtLeast(0L) })
                    rememberOverlayed(newer)
                    toasts = pushListenChatToasts(toasts, newer)
                    ping = !playerForeground && newer.any { !listenChatIsSelf(it, self) }
                }
            }
            val reads = when {
                prevId != snap.id -> if (snap.chatReadsIncluded) snap.chatReads else emptyMap()
                else -> mergeListenChatReads(
                    cur.room?.chatReads.orEmpty(),
                    snap.chatReads,
                    snap.chatReadsIncluded,
                )
            }
            val faced = preserveListenChatFaces(
                chat = merged,
                previous = if (sameRoom) previousChat else emptyList(),
                members = members,
            )
            cur.copy(
                room = snap.copy(members = members, chat = faced, chatReads = reads),
                selfUid = self,
                lastReadChatId = lastRead,
                chatToasts = toasts,
            )
        }
        if ((chatForeground || playerForeground) && !snap.closed && prevId == snap.id) {
            publishVisibleChatRead()
        }
        if (prevId != snap.id) {
            clearChatTranslations()
            historyRoomId = snap.id
            historyExhausted = false
            stuckHoleBefore = 0L
            appliedQueueHlc = 0L
            seededQueueRoomId = ""
        } else {
            val merged = _ui.value.room?.chat.orEmpty()
            _chatTranslations.update {
                retargetListenChatTranslations(it, previousChat, merged)
            }
        }
        if (!snap.closed) repairChatHoles()
        if (ping) playChatPing()
        if (snap.closed) {
            dropLocal(t("一起听已结束"))
            return
        }
        applySharedQueue(snap)
        maybeSeedSharedQueue()
        if (!applyPlayer) {
            appliedHlc = maxOf(appliedHlc, snap.clock.hlc)
            return
        }
        val self = auth.current()?.uid.orEmpty().ifBlank { _ui.value.selfUid }
        val local = playback.ui.value
        val mismatch = ListenTogetherClock.playerNeedsClock(
            snap.clock,
            local.currentTrack?.id ?: 0L,
            local.playWhenReady,
        )
        val isMine = ListenTogetherClock.isOwnClock(snap.clock.actor, self)
        if (!ListenTogetherClock.takeRemoteClock(
                remoteHlc = snap.clock.hlc,
                appliedHlc = appliedHlc,
                isMine = isMine,
                mismatch = mismatch,
                applyingRemote = applyingRemote,
            )
        ) {
            appliedHlc = maxOf(appliedHlc, snap.clock.hlc)
            return
        }
        appliedHlc = maxOf(appliedHlc, snap.clock.hlc)
        applyClockToPlayer(snap)
    }

    private fun applyClockToPlayer(snap: ListenRoomSnapshot) {
        if (leavingRoom) return
        val clock = snap.clock
        if (clock.trackId <= 0L) return
        val localId = playback.ui.value.currentTrack?.id ?: 0L
        if (listenRemoteCloudTrackIgnored(clock, localId)) return
        if (applyingRemote && applyingHlc == clock.hlc) return
        applyingHlc = clock.hlc
        if (localId == clock.trackId) {
            val gen = ++applyGen
            applyingRemote = true
            val nowElapsed = SystemClock.elapsedRealtime()
            suppressLocalUntil = nowElapsed + 2_000L
            val pos = ListenTogetherClock.positionMs(clock, snap.serverNow, recvElapsed, nowElapsed)
            playback.seekTo(pos)
            playback.setPlayWhenReady(clock.playing)
            rememberAppliedClock(clock.trackId, clock.playing, pos, nowElapsed)
            scope.launch {
                try {
                    awaitPlayerAligned(clock.trackId, clock.playing, gen, pos, timeoutMs = 2_000L)
                } finally {
                    if (gen == applyGen) {
                        val ui = playback.ui.value
                        val landed = ui.positionMs
                        val keep = if (
                            ui.buffering &&
                            kotlin.math.abs(landed - pos) > ListenTogetherClock.DRIFT_MS
                        ) {
                            pos
                        } else {
                            landed
                        }
                        rememberAppliedClock(clock.trackId, clock.playing, keep, SystemClock.elapsedRealtime())
                        applyingRemote = false
                        suppressLocalUntil = SystemClock.elapsedRealtime() + 600L
                    }
                }
            }
            return
        }
        val gen = ++applyGen
        applyingRemote = true
        suppressLocalUntil = SystemClock.elapsedRealtime() + 15_000L
        val nowElapsed = SystemClock.elapsedRealtime()
        val pos = ListenTogetherClock.positionMs(clock, snap.serverNow, recvElapsed, nowElapsed)
        scope.launch {
            try {
                val track = resolveTrack(clock)
                if (gen != applyGen || leavingRoom) return@launch
                playback.playListenTrack(track, pos, clock.playing)
                awaitPlayerAligned(clock.trackId, clock.playing, gen, pos)
            } catch (t: Throwable) {
                Log.w(TAG, "apply clock", t)
            } finally {
                if (gen == applyGen) {
                    val ui = playback.ui.value
                    rememberAppliedClock(
                        ui.currentTrack?.id ?: 0L,
                        ui.playWhenReady,
                        ui.positionMs,
                        SystemClock.elapsedRealtime(),
                    )
                    applyingRemote = false
                    suppressLocalUntil = SystemClock.elapsedRealtime() + 500L
                }
            }
        }
    }

    private suspend fun awaitPlayerAligned(
        trackId: Long,
        playing: Boolean,
        gen: Int,
        expectedPos: Long? = null,
        timeoutMs: Long = 12_000L,
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline && gen == applyGen) {
            val ui = playback.ui.value
            val id = ui.currentTrack?.id ?: 0L
            val posOk = expectedPos == null ||
                kotlin.math.abs(ui.positionMs - expectedPos) <= ListenTogetherClock.DRIFT_MS
            if (id == trackId && !ui.loadPending && !ui.buffering && ui.playWhenReady == playing && posOk) {
                return
            }
            delay(50)
        }
    }

    private suspend fun resolveTrack(clock: ListenPlaybackClock): TrackRow {
        val cookie = session.session.value?.cookie.orEmpty()
        val fetched = withContext(Dispatchers.IO) {
            runCatching { songs.trackById(clock.trackId, cookie) }.getOrNull()
        }
        if (fetched != null) return fetched
        return TrackRow(
            id = clock.trackId,
            name = clock.title.ifBlank { t("一起听") },
            artists = clock.artists,
            album = null,
            durationMs = clock.durationMs,
            coverUrl = clock.coverUrl.ifBlank { null },
        )
    }

    private fun restartPoll() {
        pollJob?.cancel()
        val id = _ui.value.room?.id ?: return
        pollJob = scope.launch {
            var after = maxOf(_ui.value.room?.rev ?: 0L, pollAfter)
            var failStreak = 0
            while (isActive && _ui.value.room?.id == id) {
                try {
                    val snap = client.get(id, after, wait = true)
                    if (_ui.value.room?.id != id) return@launch
                    failStreak = 0
                    after = maxOf(after, snap.rev, pollAfter)
                    applySnapshot(snap, applyPlayer = true)
                    maybeCorrectDrift(snap)
                    if (snap.closed) return@launch
                } catch (e: SocketTimeoutException) {
                    failStreak = 0
                    continue
                } catch (e: IOException) {
                    failStreak = (failStreak + 1).coerceAtMost(4)
                    delay(1_000L shl (failStreak - 1))
                } catch (e: WorkshopApiError.Unauthorized) {
                    dropLocal(t("社区登录已失效"))
                    return@launch
                } catch (e: WorkshopApiError.Missing) {
                    dropLocal(t("一起听已结束"))
                    return@launch
                } catch (e: WorkshopApiError.Message) {
                    if (e.message == "closed") {
                        dropLocal(t("一起听已结束"))
                        return@launch
                    }
                    if (e.message == "forbidden") {
                        dropLocal(t("已离开一起听"))
                        return@launch
                    }
                    failStreak = (failStreak + 1).coerceAtMost(4)
                    delay(1_000L shl (failStreak - 1))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "poll", e)
                    failStreak = (failStreak + 1).coerceAtMost(4)
                    delay(1_000L shl (failStreak - 1))
                }
            }
        }
    }

    private fun maybeCorrectDrift(snap: ListenRoomSnapshot) {
        if (leavingRoom) return
        val clock = snap.clock
        if (clock.trackId <= 0L || applyingRemote) return
        if (clock.hlc < appliedHlc) return
        val ui = playback.ui.value
        val localId = ui.currentTrack?.id ?: 0L
        if (listenRemoteCloudTrackIgnored(clock, localId)) return
        if (ui.buffering || ui.loadPending) return
        if (ListenTogetherClock.playerNeedsClock(clock, localId, ui.playWhenReady)) {
            applyClockToPlayer(snap)
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastDriftAt < ListenTogetherClock.DRIFT_CHECK_MS) return
        lastDriftAt = now
        val expect = ListenTogetherClock.positionMs(
            clock,
            snap.serverNow,
            recvElapsed,
            now,
        )
        if (kotlin.math.abs(ui.positionMs - expect) <= ListenTogetherClock.DRIFT_MS) return
        applyClockToPlayer(snap)
    }

    private fun onPlayback(snap: PlaybackUiState) {
        if (_ui.value.companionLocal) return
        val now = SystemClock.elapsedRealtime()
        val local = snap.toListenLocalSnap()
        if (leavingRoom) {
            localMemory = localMemory.copy(
                lastTrackId = local.trackId,
                lastPlayWhenReady = local.playWhenReady,
                lastPosMs = local.positionMs,
                lastPosAt = now,
                lastHasQueue = local.hasQueue,
            )
            return
        }
        val room = _ui.value.room
        val (next, effect) = decideLocalPlayback(
            inRoom = room != null && !room.closed,
            applyingRemote = applyingRemote,
            nowElapsed = now,
            suppressUntil = suppressLocalUntil,
            hosting = _ui.value.hosting,
            memory = localMemory,
            snap = local,
        )
        localMemory = next
        when (effect) {
            ListenLocalEffect.Hold -> Unit
            ListenLocalEffect.EndHostRoom -> scope.launch { stop(hostEnd = true) }
            is ListenLocalEffect.Post -> enqueueOp(effect.op)
        }
    }

    private fun rememberAppliedClock(trackId: Long, playing: Boolean, pos: Long, at: Long) {
        val mem = localMemory
        localMemory = mem.copy(
            lastTrackId = trackId,
            lastPlayWhenReady = playing,
            lastPosMs = pos,
            lastPosAt = at,
            carryOverMs = -1L,
        )
    }

    private fun enqueueOp(op: ListenPostedOp) {
        if (leavingRoom) return
        synchronized(pendingLock) {
            pendingOp = mergeListenOp(pendingOp, op)
        }
        scope.launch { drainOps() }
    }

    private fun publishQueueOrder(tracks: List<TrackRow>) {
        if (leavingRoom || !_ui.value.inRoom || _ui.value.companionLocal) return
        val body = listenQueueOpJson(tracks) ?: return
        synchronized(pendingLock) { pendingQueue = body }
        scope.launch { drainOps() }
    }

    private fun applySharedQueue(snap: ListenRoomSnapshot) {
        if (!snap.queueIncluded || snap.queueHlc <= appliedQueueHlc) return
        val rows = snap.queue.orEmpty().map { it.toTrackRow() }
        if (rows.isEmpty()) return
        appliedQueueHlc = snap.queueHlc
        playback.replaceQueueOrder(rows)
    }

    /** 房主进房时把本机曲谱交给房间。客人只收，避免后进的人用自己的列表盖掉。 */
    private fun maybeSeedSharedQueue() {
        val room = _ui.value.room ?: return
        if (!_ui.value.hosting) return
        if (room.queueIncluded && !room.queue.isNullOrEmpty()) return
        if (seededQueueRoomId == room.id) return
        if (playback.ui.value.queue.isEmpty()) return
        seededQueueRoomId = room.id
        publishQueueOrder(playback.ui.value.queue)
    }

    private suspend fun drainOps() {
        postMutex.withLock {
            while (!leavingRoom) {
                val queue = synchronized(pendingLock) {
                    val body = pendingQueue
                    pendingQueue = null
                    body
                }
                val next = synchronized(pendingLock) {
                    val op = pendingOp
                    pendingOp = null
                    op
                }
                if (queue == null && next == null) break
                if (queue != null) postQueueUnlocked(queue)
                if (next != null) postOpUnlocked(next)
            }
        }
    }

    private suspend fun postQueueUnlocked(body: JSONObject) {
        if (leavingRoom) return
        val id = _ui.value.room?.id ?: return
        var last: Exception? = null
        repeat(3) { attempt ->
            if (leavingRoom || _ui.value.room?.id != id) return
            try {
                val snap = client.postOp(id, body)
                pollAfter = maxOf(pollAfter, snap.rev)
                applySnapshot(snap, applyPlayer = false)
                return
            } catch (e: WorkshopApiError.Message) {
                if (e.message == "closed" || e.message == "missing") {
                    dropLocal(t("一起听已结束"))
                    return
                }
                last = e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
            delay(400L * (attempt + 1))
        }
        if (_ui.value.room?.id == id && _ui.value.room?.queueIncluded != true) {
            seededQueueRoomId = ""
        }
        if (last != null) Log.w(TAG, "queue", last)
    }

    private suspend fun postOpUnlocked(op: ListenPostedOp) {
        if (leavingRoom) return
        val id = _ui.value.room?.id ?: return
        val body = op.toJson()
        var last: Exception? = null
        repeat(3) { attempt ->
            if (leavingRoom || _ui.value.room?.id != id) return
            try {
                val snap = client.postOp(id, body)
                lastPostedHlc = snap.clock.hlc
                pollAfter = maxOf(pollAfter, snap.rev)
                applySnapshot(snap, applyPlayer = false)
                return
            } catch (e: WorkshopApiError.Message) {
                if (e.message == "closed" || e.message == "missing") {
                    dropLocal(t("一起听已结束"))
                    return
                }
                last = e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
            delay(400L * (attempt + 1))
        }
        if (last != null) Log.w(TAG, "op", last)
    }

    private fun dropLocal(message: String?) {
        freezeLocalPlayback()
        pollJob?.cancel()
        pollJob = null
        appliedHlc = 0L
        appliedQueueHlc = 0L
        seededQueueRoomId = ""
        lastPostedHlc = 0L
        recvElapsed = 0L
        localMemory = ListenLocalMemory()
        synchronized(pendingLock) {
            pendingOp = null
            pendingQueue = null
        }
        applyingRemote = false
        suppressLocalUntil = 0L
        lastDriftAt = 0L
        lastNotifiedChatId = 0L
        overlayedChat = emptySet()
        postedChatReadRoom = ""
        postedChatReadId = 0L
        inflightChatReadId = 0L
        chatReadJob?.cancel()
        chatReadJob = null
        historyJob?.cancel()
        historyJob = null
        historyRoomId = ""
        historyExhausted = false
        stuckHoleBefore = 0L
        pendingOlder = false
        applyGen++
        applyingHlc = 0L
        pollAfter = 0L
        clearChatTranslations()
        val had = _ui.value.inRoom
        clearMatchState(clearIncoming = false)
        _ui.update { it.copy(room = null, lastReadChatId = 0L, chatToasts = emptyList()) }
        leavingRoom = false
        if (had && !message.isNullOrBlank()) {
            notices.show(message)
        }
    }

    /**
     * 结束一起听：立刻停掉远端对齐。有同伴时本机暂停；空房间保持播放。
     * 不 seek、不换歌。须在关房网络请求之前调用，避免最后一次 poll/pause 再把进度或播放状态推出去。
     */
    private fun freezeLocalPlayback() {
        leavingRoom = true
        applyGen++
        applyingRemote = false
        synchronized(pendingLock) {
            pendingOp = null
            pendingQueue = null
        }
        pollJob?.cancel()
        pollJob = null
        suppressLocalUntil = SystemClock.elapsedRealtime() + 8_000L
        if (listenShouldPauseOnRoomEnd(_ui.value.memberCount)) {
            playback.setPlayWhenReady(false)
        }
    }

    private fun fail(e: Exception) {
        val msg = when (e) {
            is WorkshopApiError.Unauthorized -> t("请先授权登录社区")
            is WorkshopApiError.RateLimited -> t("操作太快，请稍后再试")
            is WorkshopApiError.Missing -> t("一起听不存在或已结束")
            is WorkshopApiError.Message -> when (e.message) {
                "full" -> t("一起听人数已满")
                "closed" -> t("一起听已结束")
                "forbidden" -> t("无法加入该一起听")
                "bad_request" -> t("邀请已失效")
                "nobody" -> t("暂时没有可匹配的用户")
                "busy" -> t("对方正忙")
                else -> t("一起听暂时不可用")
            }
            else -> t("一起听暂时不可用")
        }
        notices.show(msg)
        Log.w(TAG, msg, e)
    }

    private fun playChatPing() {
        scope.launch(Dispatchers.IO) {
            var player: MediaPlayer? = null
            try {
                val mp = MediaPlayer()
                player = mp
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                app.resources.openRawResourceFd(R.raw.listen_chat_ping).use { afd ->
                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                }
                mp.setOnCompletionListener { it.release() }
                mp.setOnErrorListener { p, _, _ ->
                    p.release()
                    true
                }
                mp.prepare()
                mp.start()
            } catch (t: Throwable) {
                Log.w(TAG, "ping", t)
                runCatching { player?.release() }
            }
        }
    }

    suspend fun listStickers(): List<ListenSticker> {
        if (_ui.value.companionLocal) return emptyList()
        return client.listStickers()
    }

    suspend fun uploadSticker(bytes: ByteArray): ListenSticker {
        if (refuseCompanion()) throw CancellationException()
        return client.uploadSticker(bytes)
    }

    suspend fun saveSticker(id: String): ListenSticker {
        if (refuseCompanion()) throw CancellationException()
        return client.saveSticker(id)
    }

    suspend fun deleteSticker(id: String) {
        if (refuseCompanion()) return
        client.deleteSticker(id)
    }

    suspend fun cachedStickerFile(id: String): File? = stickerFileMutex.withLock {
        withContext(Dispatchers.IO) {
        val clean = id.trim()
        if (!listenChatStickerIdOk(clean)) return@withContext null
        val dir = File(app.cacheDir, "listen-stickers")
        if (!dir.isDirectory && !dir.mkdirs()) return@withContext null
        val dest = File(dir, clean)
        if (dest.isFile && dest.length() > 0L) return@withContext dest
        val bytes = runCatching { client.downloadSticker(clean) }.getOrNull() ?: return@withContext null
        if (listenChatStickerMime(bytes) == null) return@withContext null
        val part = File(dir, "$clean.part")
        part.writeBytes(bytes)
        if (!part.renameTo(dest)) {
            dest.writeBytes(bytes)
            part.delete()
        }
            dest.takeIf { it.isFile && it.length() > 0L }
        }
    }

    companion object {
        private const val TAG = "ZMusicListen"
        private const val INVITE_BACKOFF_MIN_MS = 8_000L
        private const val INVITE_BACKOFF_MAX_MS = 60_000L
    }
}

private fun PlaybackUiState.toListenLocalSnap(): ListenLocalSnap {
    val track = currentTrack
    return ListenLocalSnap(
        trackId = track?.id ?: 0L,
        title = track?.name.orEmpty(),
        artists = track?.artists.orEmpty(),
        coverUrl = track?.coverUrl.orEmpty(),
        durationMs = (track?.durationMs ?: durationMs).coerceAtLeast(0L),
        positionMs = positionMs,
        playWhenReady = playWhenReady,
        loadPending = loadPending,
        hasQueue = hasQueue,
        buffering = buffering,
        fromCloudDisk = track?.fromCloudDisk == true,
    )
}

private fun ListenPostedOp.toJson(): JSONObject {
    val o = JSONObject().put("kind", kind)
    if (trackId > 0L) o.put("track_id", trackId)
    when (kind) {
        "track" -> {
            o.put("title", title)
            o.put("artists", artists)
            o.put("cover_url", coverUrl)
            o.put("duration_ms", durationMs.coerceAtLeast(0L))
            o.put("origin_ms", originMs.coerceAtLeast(0L))
            o.put("playing", playing)
            if (cloudDisk) o.put("cloud_disk", true)
        }
        "play", "pause" -> o.put("origin_ms", originMs.coerceAtLeast(0L))
        "seek" -> {
            o.put("origin_ms", originMs.coerceAtLeast(0L))
            o.put("playing", playing)
        }
    }
    return o
}
