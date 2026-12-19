package com.kite.zmusic.studio

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import kotlin.coroutines.coroutineContext

/** FL Studio 舞台当前这首拆到了哪一步。预拆的后面几首不进这里。 */
data class StudioState(
    val trackId: Long = 0L,
    val loading: Boolean = false,
    val progress: Float = 0f,
    val arrangement: StudioArrangement? = null,
    val failed: Boolean = false,
)

/**
 * 按曲目拆解并在这次进程里留住结果。
 *
 * 只有横屏 FL Studio 舞台挂着的时候才会 [engage]；竖屏、别的横屏模式、离开舞台都走 [release]，
 * 进行中的解码会停掉。同一首歌在缓存还在时不会再拆一次。当前这首优先，后面最多再拆
 * [STUDIO_LOOKAHEAD] 首，并且同一时间只拆一首，拆完就丢掉整首音频文件。
 * 缓存有数量和体积上限，撑住时丢掉不在当前窗口里的旧结果。
 */
class StudioArrangementStore(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val audioUri: suspend (trackId: Long) -> String?,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val cache = LinkedHashMap<Long, StudioArrangement>(16, 0.75f, true)
    private val failedAt = HashMap<Long, Long>()
    private val commands = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var armed = false
    private var window: List<Long> = emptyList()
    private var runningId = 0L
    private var restart = false

    private val _state = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = _state.asStateFlow()

    init {
        scope.launch {
            supervisorScope {
                var child: Job? = null
                while (isActive) {
                    commands.receive()
                    if (!armed) {
                        synchronized(lock) { restart = false }
                        child?.cancelAndJoin()
                        child = null
                        continue
                    }
                    val takeOver = synchronized(lock) {
                        val need = restart
                        restart = false
                        need
                    }
                    if (takeOver) {
                        child?.cancelAndJoin()
                        child = null
                    }
                    if (!isActive || !armed) continue
                    if (child?.isActive != true) {
                        child = launch { drain() }
                    }
                }
            }
        }
    }

    /**
     * 舞台在横屏且模式是 FL Studio 时调用。
     * [upcomingIds] 是当前这首之后要预拆的，最多用前 [STUDIO_LOOKAHEAD] 个。
     */
    fun engage(currentId: Long, upcomingIds: List<Long>) {
        val ids = buildWindow(currentId, upcomingIds)
        synchronized(lock) {
            armed = true
            if (currentId > 0L) failedAt.remove(currentId)
            window = ids
            val running = runningId
            val currentMiss = currentId > 0L && cache[currentId] == null
            val runningGone = running != 0L && running !in ids
            restart = restart || runningGone || (currentMiss && running != 0L && running != currentId)
        }
        publishHead()
        commands.trySend(Unit)
    }

    fun cachedArrangement(trackId: Long): StudioArrangement? =
        synchronized(lock) { cache[trackId] }

    /** 陪伴要高潮点、舞台还没拆过这首时，按现成的音频地址拆一次。 */
    suspend fun analyzeForCompanion(trackId: Long): StudioArrangement? {
        cachedArrangement(trackId)?.let { return it }
        if (trackId <= 0L) return null
        val uri = resolveUri(trackId)
        if (uri.isNullOrBlank()) return null
        val result = StudioAnalyzer.analyze(context, httpClient, uri, trackId) ?: return null
        rememberArrangement(trackId, result)
        return result
    }

    /** 离开横屏 FL Studio 舞台：停掉解码，已经拆好的表留着。 */
    fun release() {
        synchronized(lock) {
            armed = false
            window = emptyList()
            restart = true
        }
        commands.trySend(Unit)
        _state.update { if (it.loading) it.copy(loading = false) else it }
    }

    private fun buildWindow(currentId: Long, upcomingIds: List<Long>): List<Long> {
        if (currentId <= 0L) return emptyList()
        val out = ArrayList<Long>(1 + STUDIO_LOOKAHEAD)
        out.add(currentId)
        for (id in upcomingIds) {
            if (out.size >= 1 + STUDIO_LOOKAHEAD) break
            if (id <= 0L || id in out) continue
            out.add(id)
        }
        return out
    }

    private fun publishHead() {
        val head = synchronized(lock) { if (armed) window.firstOrNull() ?: 0L else 0L }
        if (head <= 0L) return
        val hit = synchronized(lock) { cache[head] }
        if (hit != null) {
            _state.value = StudioState(trackId = head, progress = 1f, arrangement = hit)
            return
        }
        val cooling = synchronized(lock) { cooling(head) }
        if (cooling) {
            _state.value = StudioState(trackId = head, failed = true)
            return
        }
        val cur = _state.value
        if (cur.trackId == head && cur.loading) return
        _state.value = StudioState(
            trackId = head,
            loading = true,
            progress = if (cur.trackId == head) cur.progress else 0f,
        )
    }

    private suspend fun drain() {
        while (coroutineContext.isActive && armed) {
            val id = synchronized(lock) { nextUncached() } ?: return
            synchronized(lock) { runningId = id }
            try {
                analyzeOne(id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Exception) {
                Log.w(TAG, "drain track=$id ${t.javaClass.simpleName}")
                if (coroutineContext.isActive) markFailed(id)
            } finally {
                synchronized(lock) { if (runningId == id) runningId = 0L }
            }
        }
    }

    /** 调用方持有 [lock]。 */
    private fun nextUncached(): Long? {
        if (!armed) return null
        for (id in window) {
            if (cache.containsKey(id)) continue
            if (cooling(id)) continue
            return id
        }
        return null
    }

    /** 调用方持有 [lock]。 */
    private fun cooling(id: Long): Boolean {
        val at = failedAt[id] ?: return false
        return SystemClock.elapsedRealtime() - at < FAIL_COOLDOWN_MS
    }

    private suspend fun analyzeOne(id: Long) {
        if (!stillWanted(id)) return
        if (isHead(id)) {
            _state.update { cur ->
                if (cur.trackId == id && cur.arrangement != null) cur
                else StudioState(
                    trackId = id,
                    loading = true,
                    progress = if (cur.trackId == id) cur.progress else 0f,
                )
            }
        }
        val uri = resolveUri(id)
        coroutineContext.ensureActive()
        if (!stillWanted(id)) return
        if (uri.isNullOrBlank()) {
            Log.w(TAG, "no audio uri for track=$id")
            markFailed(id)
            return
        }
        Log.i(TAG, "analyze start track=$id")
        val result = try {
            StudioAnalyzer.analyze(context, httpClient, uri, id) { progress ->
                if (!isHead(id)) return@analyze
                _state.update { s ->
                    if (s.trackId == id && s.loading) s.copy(progress = progress) else s
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Exception) {
            Log.w(TAG, "analyze failed track=$id ${t.javaClass.simpleName}")
            null
        }
        if (result == null) {
            if (!coroutineContext.isActive || !stillWanted(id)) return
            Log.w(TAG, "analyze returned null track=$id")
            markFailed(id)
            return
        }
        withContext(NonCancellable) {
            rememberArrangement(id, result)
            if (isHead(id)) {
                _state.value = StudioState(trackId = id, progress = 1f, arrangement = result)
            }
        }
        Log.i(
            TAG,
            "arranged track=$id clips=${result.clipCount} bpm=${result.bpm} " +
                "conf=${result.tempoConfidence} dur=${result.durationMs}",
        )
    }

    private suspend fun resolveUri(id: Long): String? {
        val attempts = if (isHead(id)) URI_ATTEMPTS else 1
        repeat(attempts) { attempt ->
            coroutineContext.ensureActive()
            if (!stillWanted(id)) return null
            val uri = try {
                audioUri(id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Exception) {
                Log.w(TAG, "uri lookup track=$id ${t.javaClass.simpleName}")
                null
            }
            if (!uri.isNullOrBlank()) return uri
            if (attempt < attempts - 1) delay(URI_RETRY_MS)
        }
        return null
    }

    private fun stillWanted(id: Long): Boolean = synchronized(lock) { armed && id in window }

    private fun isHead(id: Long): Boolean = synchronized(lock) { armed && window.firstOrNull() == id }

    private fun markFailed(id: Long) {
        synchronized(lock) {
            if (failedAt.size > 48) {
                val oldest = failedAt.entries.minByOrNull { it.value }?.key
                if (oldest != null) failedAt.remove(oldest)
            }
            failedAt[id] = SystemClock.elapsedRealtime()
        }
        if (isHead(id)) _state.value = StudioState(trackId = id, failed = true)
    }

    private fun rememberArrangement(id: Long, value: StudioArrangement) {
        synchronized(lock) {
            cache[id] = value
            failedAt.remove(id)
            trimLocked(protect = id)
        }
        StudioAnalyzer.discardAudio(context, id)
    }

    /** 调用方持有 [lock]。当前窗口和刚拆完的那首不丢。 */
    private fun trimLocked(protect: Long) {
        val pin = HashSet<Long>(window.size + 2)
        pin.addAll(window)
        if (protect > 0L) pin.add(protect)
        if (runningId > 0L) pin.add(runningId)
        var guard = 0
        while (overBudget() && guard++ < 64) {
            val victim = cache.keys.firstOrNull { it !in pin } ?: break
            cache.remove(victim)
            Log.i(TAG, "evict arrangement track=$victim")
        }
        while (retainedBytes() > MAX_BYTES && cache.size > 1 && guard++ < 64) {
            val head = window.firstOrNull()
            val victim = window.asReversed().firstOrNull { it != head && it != protect && cache.containsKey(it) }
                ?: cache.keys.firstOrNull { it != head && it != protect }
                ?: break
            cache.remove(victim)
            Log.i(TAG, "evict arrangement track=$victim")
        }
    }

    /** 调用方持有 [lock]。 */
    private fun overBudget(): Boolean = cache.size > MAX_COUNT || retainedBytes() > MAX_BYTES

    /** 调用方持有 [lock]。 */
    private fun retainedBytes(): Int = cache.values.sumOf { it.retainedBytes() }

    private companion object {
        const val MAX_COUNT = 10
        const val MAX_BYTES = 32 * 1024 * 1024
        const val FAIL_COOLDOWN_MS = 20_000L
        const val TAG = "ZMusicStudio"
        const val URI_ATTEMPTS = 6
        const val URI_RETRY_MS = 900L
    }
}
