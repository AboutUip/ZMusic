package com.kite.zmusic.ui.player

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.net.Uri
import android.webkit.JsResult
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.BuildConfig
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.ui.common.UrlImageCache
import com.kite.zmusic.ui.notice.LocalIslandLiveCapture
import com.kite.zmusic.data.LrcLine
import com.kite.zmusic.data.PlayerDisplayPrefsStore
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.pickDisplayLyricBundle
import com.kite.zmusic.data.sanitizedForDisplay
import com.kite.zmusic.playback.AudioSpectrumBands
import com.kite.zmusic.playback.FoliaSpectrumHold
import com.kite.zmusic.playback.PlaybackMode
import com.kite.zmusic.playback.PlaybackViewModel
import com.kite.zmusic.plugin.PluginStylePresent
import com.kite.zmusic.plugin.PluginStyleSurface
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.notice.showIslandNotice
import com.kite.zmusic.ui.orientation.LocalSessionRotationLock
import com.kite.zmusic.ui.orientation.SessionRotationLockStore
import com.kite.zmusic.studio.studioLookaheadIds
import com.kite.zmusic.ui.orientation.rememberSystemAutoRotateEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject

internal const val FOLIA_PAGE =
    "https://appassets.androidplatform.net/assets/folia/zmusic-player.html"

/** 没带 `-Pfolia` / `assembleFoliaDebug` 的安装包里没有这页。这时不要打开 WebView。 */
internal fun foliaPagePackaged(context: android.content.Context): Boolean = try {
    context.assets.open("folia/zmusic-player.html").close()
    true
} catch (_: Exception) {
    false
}

/**
 * 播放页还开着时留着同一个 WebView。转屏和展开动画只把它从树上摘下，不再 destroy 后冷启动。
 * 播放页收起、或关掉 Folia 时由持有者 [destroy]。
 */
internal class FoliaWebSession {
    var webView: WebView? = null
        private set
    var started: Boolean = false
        private set

    fun obtain(context: android.content.Context): WebView {
        val existing = webView
        if (existing != null) {
            (existing.parent as? ViewGroup)?.removeView(existing)
            return existing
        }
        return WebView(context).also { webView = it }
    }

    fun markStarted() {
        started = true
    }

    fun destroy() {
        started = false
        val view = webView
        webView = null
        view?.destroy()
    }
}

/** https 和 http 都由应用代拉，响应带上跨域头，封面才能被取色。content 只放行队列里出现过的地址。 */
internal fun foliaCoverRoute(scheme: String?): String = when (scheme?.lowercase()) {
    "https", "http" -> "proxy"
    "content" -> "content"
    else -> "drop"
}

private const val COVER_CACHE_BYTES = 12 * 1024 * 1024
private const val COVER_SINGLE_MAX = 6 * 1024 * 1024

private class CoverBytes(val mime: String, val bytes: ByteArray)

internal object FoliaCoverGate {
    private val allowed = AtomicReference<Set<String>>(emptySet())
    private val cacheLock = Any()
    private val cache = LinkedHashMap<String, CoverBytes>()
    private var cacheBytes = 0

    private fun cached(key: String): CoverBytes? = synchronized(cacheLock) {
        val hit = cache.remove(key) ?: return null
        cache[key] = hit
        hit
    }

    private fun remember(key: String, stored: CoverBytes) {
        if (stored.bytes.size >= COVER_SINGLE_MAX) return
        synchronized(cacheLock) {
            val previous = cache.remove(key)
            if (previous != null) cacheBytes -= previous.bytes.size
            cache[key] = stored
            cacheBytes += stored.bytes.size
            val iterator = cache.entries.iterator()
            while (cacheBytes > COVER_CACHE_BYTES && iterator.hasNext()) {
                val eldest = iterator.next()
                cacheBytes -= eldest.value.bytes.size
                iterator.remove()
            }
        }
    }

    fun replace(urls: Collection<String?>) {
        val next = HashSet<String>()
        for (url in urls) {
            if (!url.isNullOrBlank()) next.add(url)
        }
        allowed.set(next)
    }

    fun allows(url: String): Boolean = url in allowed.get()

    fun http(context: android.content.Context, uri: Uri): WebResourceResponse? {
        val raw = uri.toString()
        val target = raw.replaceFirst("http://", "https://")
        val path = uri.path?.lowercase().orEmpty()
        val known = isImagePath(path) ||
            UrlImageCache.needsNeteaseReferer(target) ||
            allows(raw) ||
            allows(target)
        if (!known) return null
        cached(target)?.let { return imageResponse(it) }
        val loaded = loadShared(context, target)
            ?: if (target != raw) loadShared(context, raw) else null
        if (loaded == null) return null
        return store(target, mimeFor(path), LoadedCover(loaded, loaded.size <= COVER_SINGLE_MAX))
    }

    fun content(context: android.content.Context, uri: Uri): WebResourceResponse? {
        val raw = uri.toString()
        if (!allows(raw)) return null
        cached(raw)?.let { return imageResponse(it) }
        return try {
            val resolver = context.contentResolver
            val declared = resolver.getType(uri)
            if (declared != null && !declared.startsWith("image/") && declared != "application/octet-stream") {
                return null
            }
            val loaded = resolver.openInputStream(uri)?.use { it.readCover() } ?: return null
            if (loaded.bytes.isEmpty()) return null
            val mime = if (declared != null && declared.startsWith("image/")) declared else "image/jpeg"
            store(raw, mime, loaded)
        } catch (_: Exception) {
            null
        }
    }

    private val inflight = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** 同一张图只打一次 ZMusic 缓存。歌曲墙会同时要很多张同一地址。 */
    private fun loadShared(context: android.content.Context, url: String): ByteArray? {
        val lock = inflight.getOrPut(url) { Any() }
        return synchronized(lock) {
            cached(url)?.bytes ?: UrlImageCache.loadBytesBlocking(context, url)
        }
    }

    private fun store(key: String, mime: String, loaded: LoadedCover): WebResourceResponse {
        val stored = CoverBytes(mime, loaded.bytes)
        if (loaded.cacheable) remember(key, stored)
        return imageResponse(stored)
    }
}

private fun isImagePath(path: String): Boolean =
    path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") || path.endsWith(".webp")

private fun mimeFor(path: String): String = when {
    path.endsWith(".png") -> "image/png"
    path.endsWith(".webp") -> "image/webp"
    else -> "image/jpeg"
}

private fun imageResponse(stored: CoverBytes): WebResourceResponse = WebResourceResponse(
    stored.mime,
    null,
    200,
    "OK",
    mapOf(
        "Access-Control-Allow-Origin" to "*",
        "Cache-Control" to "max-age=86400",
    ),
    ByteArrayInputStream(stored.bytes),
)

private class LoadedCover(val bytes: ByteArray, val cacheable: Boolean)

private fun java.io.InputStream.readCover(): LoadedCover {
    val buffer = ByteArray(8 * 1024)
    val out = java.io.ByteArrayOutputStream()
    var cacheable = true
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        if (cacheable && out.size() + count > COVER_SINGLE_MAX) cacheable = false
        out.write(buffer, 0, count)
    }
    return LoadedCover(out.toByteArray(), cacheable)
}

/**
 * 横屏 Folia 播放页。不进入原横屏舞台。
 * 右上角旋转按钮沿用播放页的会话锁 / 强制转回竖屏。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun FoliaLandscapePlayer(
    playback: PlaybackViewModel,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onCyclePlaybackMode: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleLoop: () -> Unit,
    onToggleLike: () -> Unit,
    onSeek: (Long) -> Unit,
    onPlayIndex: (Int) -> Unit,
    onDismiss: () -> Unit,
    onImmersiveChange: (Boolean) -> Unit = {},
    session: FoliaWebSession,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val modHost = remember {
        FoliaModHost(File(context.filesDir, "folia-mods"), BuildConfig.VERSION_NAME)
    }
    val fileCallback = remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val installGate = remember { FoliaModInstallGate() }
    val playerWeb = remember { mutableStateOf<WebView?>(null) }
    val scope = rememberCoroutineScope()
    val pickModZip = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val callback = fileCallback.value
        fileCallback.value = null
        val asZip = installGate.expectZip.getAndSet(false)
        if (!asZip) {
            callback?.onReceiveValue(if (uri == null) null else arrayOf(uri))
            return@rememberLauncherForActivityResult
        }
        callback?.onReceiveValue(null)
        val web = playerWeb.value
        if (uri == null || web == null) return@rememberLauncherForActivityResult
        scope.launch {
            val json = withContext(Dispatchers.IO) {
                modHost.installUri(context.contentResolver, uri)
            }
            val quoted = JSONObject.quote(json)
            try {
                web.evaluateJavascript(
                    "window.__zmusicDeliverInstall&&window.__zmusicDeliverInstall(JSON.parse($quoted))",
                    null,
                )
            } catch (_: Exception) {
                // 页面已经关掉时，安装结果留在磁盘上，下次打开列表还能看见。
            }
        }
    }
    val pickModZipRef = rememberUpdatedState(pickModZip)
    val activityRef = rememberUpdatedState(activity)
    val app = context.applicationContext as ZMusicApplication
    val rotationLock = LocalSessionRotationLock.current
    val rotationLocked = SessionRotationLockStore.locked
    val systemAutoRotate = rememberSystemAutoRotateEnabled()
    val actions = remember { FoliaHostActions() }
    actions.toggle = onTogglePlay
    actions.next = onSkipNext
    actions.prev = onSkipPrev
    actions.cycle = onCyclePlaybackMode
    actions.shuffle = onToggleShuffle
    actions.loop = onToggleLoop
    actions.like = onToggleLike
    actions.seek = onSeek
    actions.play = onPlayIndex
    actions.dismiss = onDismiss
    // 页面里开着覆盖层（设置抽屉）时，右上角的旋转按钮要让开：它正压在抽屉的标题行上。
    var overlayOpen by remember { mutableStateOf(false) }
    var immersive by remember { mutableStateOf(false) }
    actions.overlay = { overlayOpen = it }
    actions.immersiveBlocked = {
        context.showIslandNotice(t("请先手动退出沉浸式模式"))
    }
    DisposableEffect(Unit) {
        onDispose { onImmersiveChange(false) }
    }
    val islandCapture = LocalIslandLiveCapture.current
    DisposableEffect(islandCapture) {
        islandCapture.holds += 1
        onDispose { islandCapture.holds -= 1 }
    }

    val page = remember { FoliaPageState() }
    SideEffect {
        page.immersive = immersive
        onImmersiveChange(immersive)
    }
    val beatsOn by app.foliaSupportStore.beats.collectAsStateWithLifecycle()
    SideEffect { page.beatsEnabled = beatsOn }
    var wallOpen by remember { mutableStateOf(false) }
    actions.wall = {
        page.wallOpen = it
        wallOpen = it
    }
    val portraitPrefs = remember {
        PlayerDisplayPrefsStore(context, PlayerDisplayPrefsStore.PREFS_PORTRAIT).load()
    }
    val expand = LocalPlayerExpand.current
    val expandLook = remember {
        PlayerExpandLook.from(
            prefs = PluginStylePresent.paint(
                PluginStylePresent.paint(
                    PlayerDisplayPrefsStore(context).load(),
                    PluginStyleSurface.Focus,
                ),
                PluginStyleSurface.Dynamic,
            ),
            landscape = true,
        )
    }
    SideEffect { expand?.reportLook(expandLook) }

    val webViewHolder = remember { arrayOfNulls<WebView>(1) }

    // 沉浸期间返回键不收播放页，也不做别的事。后注册的先拿到，所以写在抽屉处理之后。
    BackHandler(enabled = immersive) { }
    // 页面里开着覆盖层（设置抽屉）时，返回手势先交给页面关掉它，而不是把整个播放页退掉。
    BackHandler(enabled = overlayOpen && !immersive) {
        webViewHolder[0]?.evaluateJavascript(
            "(function(){try{if(!window.foliaHost||!window.foliaHost.push)return 'no-host';" +
                "window.foliaHost.push({type:'back'});return 'ok';}catch(e){return 'err:'+String(e);}})()",
            null,
        )
    }

    // 和横屏 FL Studio 同一套预拆：当前这首优先，后面按真实播放顺序最多再拆 3 首。
    // 暂停、歌曲墙盖住舞台、离开这页都停。同一首在缓存里时重新 engage 不会再拆一遍。
    LaunchedEffect(beatsOn, wallOpen) {
        if (!beatsOn || wallOpen) {
            app.studioStore.release()
            return@LaunchedEffect
        }
        try {
            snapshotFlow {
                val st = playback.ui.value
                st.playWhenReady to FoliaBeatWindow(
                    currentId = st.currentTrack?.id ?: 0L,
                    queueIds = st.queue.map { it.id },
                    index = st.index,
                    mode = st.playbackMode,
                    peekNextId = st.peekNextTrack?.id ?: 0L,
                    radio = st.radioActive,
                )
            }.distinctUntilChanged().collect { (playing, window) ->
                if (!playing || window.currentId <= 0L) {
                    app.studioStore.release()
                    return@collect
                }
                val st = playback.ui.value
                app.studioStore.engage(
                    window.currentId,
                    studioLookaheadIds(
                        queue = st.queue,
                        index = st.index,
                        mode = st.playbackMode,
                        peekNextId = window.peekNextId,
                        radio = st.radioActive,
                        currentId = window.currentId,
                    ),
                )
            }
        } finally {
            app.studioStore.release()
        }
    }

    LaunchedEffect(Unit) {
        launch {
            var lyricKey = ""
            combine(
                playback.ui,
                app.likedPlaylistRepository.likeStatus,
                app.likedPlaylistRepository.snapshot,
            ) { st, _, _ -> st }.collect { st ->
                val track = st.currentTrack ?: return@collect
                page.track = track
                page.positionMs = st.lyricClockMs()
                page.positionSampledElapsed = SystemClock.elapsedRealtime()
                page.seekPositionMs = st.positionMs
                // 拖进度时 ExoPlayer 会短暂报 isPlaying=false，按钮会闪成暂停再变回。
                // 图标跟用户有没有按暂停，不跟这一下缓冲。
                page.playing = st.playWhenReady
                page.playbackMode = st.playbackMode
                page.radio = st.radioActive
                page.durationMs = if (st.durationMs > 0L) st.durationMs else track.durationMs
                page.queue = st.queue
                page.queueIndex = st.index
                val gateKey = coverGateKey(track.coverUrl, st.queue)
                if (gateKey != page.coverGateKey) {
                    page.coverGateKey = gateKey
                    FoliaCoverGate.replace(buildList {
                        add(track.coverUrl)
                        for (item in st.queue) add(item.coverUrl)
                    })
                }
                page.liked = app.likedPlaylistRepository.isLiked(track.id) ?: false
                val key = "${track.id}:${st.lyricTrackId}:${st.lyricLines.size}:${st.wordLyricLines.size}:${st.translatedLyricLines.size}:${st.translatedWordLyricLines.size}"
                if (key != lyricKey) {
                    lyricKey = key
                    val wordByWord = app.lyricRenderStore.wordRender.value.usesWordTiming
                    page.lines = pickDisplayLyricBundle(
                        original = st.lyricLines.mapNotNull { it.sanitizedForDisplay() },
                        translated = st.translatedLyricLines.mapNotNull { it.sanitizedForDisplay() },
                        wordOriginal = st.wordLyricLines.mapNotNull { it.sanitizedForDisplay() },
                        wordTranslated = st.translatedWordLyricLines.mapNotNull { it.sanitizedForDisplay() },
                        preferTranslation = portraitPrefs.portraitLyricPreferTranslation,
                        coexist = portraitPrefs.portraitLyricPreferTranslation &&
                            portraitPrefs.portraitLyricTranslationCoexist,
                        wordByWord = wordByWord,
                    ).lines
                }
                page.armed = true
            }
        }
        while (isActive) {
            val view = webViewHolder[0]
            if (view != null && page.ready && page.armed) {
                val key = "${page.track.id}:${page.lines.size}:${page.lines.firstOrNull()?.text}"
                if (page.sentKey != key) {
                    view.evaluateJavascript(pushCall("config", configJson(page)), null)
                    page.sentKey = key
                    // 换歌配置会清掉页面上的节拍表，同一份网格要再送一次。
                    page.sentBeatKey = null
                }
                val beatPush = FoliaBeatGrid.push(
                    enabled = page.beatsEnabled,
                    trackId = page.track.id,
                    arrangement = app.studioStore.state.value.arrangement,
                )
                if (page.sentBeatKey != beatPush.key) {
                    val events = beatPush.events
                    if (events != null) {
                        view.evaluateJavascript(
                            pushCall("beats", FoliaBeatGrid.payload(page.track.id, events)),
                            null,
                        )
                    }
                    page.sentBeatKey = beatPush.key
                }
                if (page.sentImmersive != page.immersive) {
                    view.evaluateJavascript(
                        pushCall("immersive", JSONObject().put("open", page.immersive)),
                        null,
                    )
                    page.sentImmersive = page.immersive
                }
                val queueKey = queueKeyOf(page)
                if (page.sentQueueKey != queueKey) {
                    view.evaluateJavascript(pushCall("queue", queueJson(page)), null)
                    page.sentQueueKey = queueKey
                }
                val held = FoliaSpectrumHold.consume()
                val live = page.playing && !page.wallOpen
                val signature = clockSignature(page)
                val clearSpectrum = !live && page.sentSpectrum
                if (live || clearSpectrum || signature != page.sentClockSignature) {
                    val bands = if (live) held else AudioSpectrumBands.ZERO
                    view.evaluateJavascript(
                        if (live || clearSpectrum) pushLive(page, bands) else pushClock(page),
                        null,
                    )
                    page.sentClockSignature = signature
                    page.sentSpectrum = live
                }
            } else {
                FoliaSpectrumHold.consume()
            }
            delay(100)
        }
    }

    Box(modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            onRelease = { web ->
                (web.parent as? ViewGroup)?.removeView(web)
                if (webViewHolder[0] === web) webViewHolder[0] = null
            },
            factory = { host ->
                session.obtain(host).apply {
                    onResume()
                    resumeTimers()
                    setBackgroundColor(Color.BLACK)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    settings.javaScriptEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    // 封面地址经常是 http。这一页只画本地播放器，允许混用内容才能把封面载进来。
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    settings.allowFileAccess = false
                    settings.setSupportZoom(false)
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    removeJavascriptInterface("ZMusicFolia")
                    removeJavascriptInterface("ZMusicFoliaMods")
                    addJavascriptInterface(FoliaJsBridge(actions) { page.ready = true }, "ZMusicFolia")
                    addJavascriptInterface(FoliaModsJs(modHost, installGate), "ZMusicFoliaMods")
                    playerWeb.value = this
                    webChromeClient = object : WebChromeClient() {
                        override fun onShowFileChooser(
                            webView: WebView?,
                            callback: ValueCallback<Array<Uri>>?,
                            fileChooserParams: FileChooserParams?,
                        ): Boolean {
                            val accept = fileChooserParams?.acceptTypes?.joinToString(" ").orEmpty()
                            if (accept.contains("zip", ignoreCase = true)) installGate.expectZip.set(true)
                            fileCallback.value?.onReceiveValue(null)
                            fileCallback.value = callback
                            pickModZipRef.value.launch("*/*")
                            return true
                        }

                        override fun onJsConfirm(
                            view: WebView?,
                            url: String?,
                            message: String?,
                            result: JsResult?,
                        ): Boolean {
                            val hostActivity = activityRef.value ?: return false
                            AlertDialog.Builder(hostActivity)
                                .setMessage(message)
                                .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
                                .setNegativeButton(android.R.string.cancel) { _, _ -> result?.cancel() }
                                .setOnCancelListener { result?.cancel() }
                                .show()
                            return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? = modResponse(modHost, request)
                            ?: assetResponse(host, request)
                            ?: coverResponse(host, request)
                    }
                    setOnTouchListener { view, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN,
                            MotionEvent.ACTION_MOVE,
                            MotionEvent.ACTION_POINTER_DOWN,
                            -> view.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        false
                    }
                    webViewHolder[0] = this
                    if (!session.started) {
                        session.markStarted()
                        loadUrl(FOLIA_PAGE)
                    } else {
                        evaluateJavascript(
                            "(function(){return !!(window.foliaHost&&window.foliaHost.push);})()",
                        ) { raw ->
                            if (raw == "true") {
                                page.ready = true
                            } else {
                                loadUrl(FOLIA_PAGE)
                            }
                        }
                    }
                }
            },
        )
        if (!overlayOpen) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(2f)
                    .statusBarsPadding()
                    .padding(top = 10.dp, end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(NowPlayingChromeIconGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NowPlayingImmersiveIconButton(
                    active = immersive,
                    onClick = { immersive = !immersive },
                )
                AnimatedVisibility(
                    visible = !immersive,
                    enter = fadeIn(tween(280, easing = FastOutSlowInEasing)) +
                        expandHorizontally(
                            tween(280, easing = FastOutSlowInEasing),
                            expandFrom = Alignment.End,
                        ),
                    exit = fadeOut(tween(280, easing = FastOutSlowInEasing)) +
                        shrinkHorizontally(
                            tween(280, easing = FastOutSlowInEasing),
                            shrinkTowards = Alignment.End,
                        ),
                ) {
                    NowPlayingRotationLockButton(
                        locked = rotationLocked,
                        forceToLandscape = if (systemAutoRotate) null else false,
                        onClick = {
                            if (systemAutoRotate) {
                                rotationLock.toggle(activity)
                            } else {
                                rotationLock.forceOrientation(activity, landscape = false)
                            }
                        },
                    )
                }
            }
        }
    }
}

internal fun modResponse(host: FoliaModHost, request: WebResourceRequest): WebResourceResponse? {
    val url = request.url ?: return null
    if (url.scheme != "https" || url.host != "appassets.androidplatform.net") return null
    val raw = url.path ?: return null
    if (!raw.startsWith("/mods/")) return null
    val parts = raw.removePrefix("/mods/").split('/', limit = 3)
    if (parts.size < 3) return null
    val relative = try {
        java.net.URLDecoder.decode(parts[2], "UTF-8")
    } catch (_: Exception) {
        return null
    }
    val opened = host.open(parts[0], parts[1], relative) ?: return null
    val mime = opened.first
    val charset = if (mime.startsWith("text/") || mime == "application/json" || mime.endsWith("javascript")) {
        "utf-8"
    } else {
        null
    }
    return WebResourceResponse(
        mime,
        charset,
        200,
        "OK",
        mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Cache-Control" to "no-store",
        ),
        opened.second,
    )
}

internal fun assetResponse(context: android.content.Context, request: WebResourceRequest): WebResourceResponse? {
    val url = request.url
    if (url.host != "appassets.androidplatform.net") return null
    val raw = url.path ?: return null
    if (!raw.startsWith("/assets/")) return null
    val assetPath = java.net.URLDecoder.decode(raw.removePrefix("/assets/"), "UTF-8")
    if (assetPath.contains("..")) return null
    return try {
        val stream = context.assets.open(assetPath)
        val mime = when {
            assetPath.endsWith(".html") -> "text/html"
            assetPath.endsWith(".js") || assetPath.endsWith(".mjs") -> "text/javascript"
            assetPath.endsWith(".css") -> "text/css"
            assetPath.endsWith(".svg") -> "image/svg+xml"
            assetPath.endsWith(".png") -> "image/png"
            assetPath.endsWith(".jpg") || assetPath.endsWith(".jpeg") -> "image/jpeg"
            assetPath.endsWith(".webp") -> "image/webp"
            assetPath.endsWith(".woff2") -> "font/woff2"
            assetPath.endsWith(".woff") -> "font/woff"
            assetPath.endsWith(".json") -> "application/json"
            assetPath.endsWith(".wasm") -> "application/wasm"
            else -> "application/octet-stream"
        }
        val charset = if (mime.startsWith("text/") || mime == "application/json" || mime.endsWith("javascript")) {
            "utf-8"
        } else {
            null
        }
        // 模块脚本带 crossorigin。拦截回来的响应要自己带上允许头，否则脚本直接被丢掉，页面停在空背景上。
        WebResourceResponse(
            mime,
            charset,
            200,
            "OK",
            mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Cache-Control" to "no-store",
            ),
            stream,
        )
    } catch (_: Exception) {
        null
    }
}

/** 封面字节走 ZMusic 自己的磁盘缓存。content 只放行当前队列里出现过的地址。 */
internal fun coverResponse(
    context: android.content.Context,
    request: WebResourceRequest,
): WebResourceResponse? {
    if (!request.method.equals("GET", ignoreCase = true)) return null
    val url = request.url ?: return null
    return when (foliaCoverRoute(url.scheme)) {
        "webview" -> null
        "proxy" -> FoliaCoverGate.http(context, url)
        "content" -> FoliaCoverGate.content(context, url)
        else -> null
    }
}

private data class FoliaBeatWindow(
    val currentId: Long,
    val queueIds: List<Long>,
    val index: Int,
    val mode: PlaybackMode,
    val peekNextId: Long,
    val radio: Boolean,
)

private class FoliaPageState {
    var ready: Boolean = false
    var sentKey: String? = null
    lateinit var track: TrackRow
    var armed: Boolean = false
    var lines: List<LrcLine> = emptyList()
    var positionMs: Long = 0
    var positionSampledElapsed: Long = 0
    var seekPositionMs: Long = 0
    var playing: Boolean = false
    var playbackMode: PlaybackMode = PlaybackMode.ORDER
    var radio: Boolean = false
    var liked: Boolean = false
    var durationMs: Long = 0
    var queue: List<TrackRow> = emptyList()
    var queueIndex: Int = -1
    var sentQueueKey: String? = null
    var coverGateKey: Int = 0
    var beatsEnabled: Boolean = false
    var sentBeatKey: String? = null
    var sentClockSignature: String? = null
    /** 上一拍有没有把频谱推进页面。暂停或打开歌曲墙时要再送一帧全零，否则峰值会停在画面上。 */
    var sentSpectrum: Boolean = false
    /** 队列墙开着时不推频谱。歌词时钟仍要。 */
    var wallOpen: Boolean = false
    var immersive: Boolean = false
    var sentImmersive: Boolean? = null
}

private class FoliaHostActions {
    var toggle: () -> Unit = {}
    var next: () -> Unit = {}
    var prev: () -> Unit = {}
    var cycle: () -> Unit = {}
    var shuffle: () -> Unit = {}
    var loop: () -> Unit = {}
    var like: () -> Unit = {}
    var seek: (Long) -> Unit = {}
    var play: (Int) -> Unit = {}
    var dismiss: () -> Unit = {}
    /** 页面里开着覆盖层（设置抽屉）：原生右上角的按钮让开。 */
    var overlay: (Boolean) -> Unit = {}
    /** 队列墙是否开着。开着时宿主不再推频谱。 */
    var wall: (Boolean) -> Unit = {}
    /** 沉浸期间下滑退出：不收播放页，只提示先手动退出。 */
    var immersiveBlocked: () -> Unit = {}
}

private class FoliaJsBridge(
    private val actions: FoliaHostActions,
    private val onReady: () -> Unit,
) {
    @JavascriptInterface
    fun postMessage(raw: String) {
        val type = try {
            JSONObject(raw).optString("type")
        } catch (_: Exception) {
            return
        }
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        main.post {
            when (type) {
                "ready" -> onReady()
                "toggle" -> actions.toggle()
                "next" -> actions.next()
                "prev" -> actions.prev()
                "cycle" -> actions.cycle()
                "shuffle" -> actions.shuffle()
                "loop" -> actions.loop()
                "like" -> actions.like()
                "dismiss" -> actions.dismiss()
                "seek" -> {
                    val ms = JSONObject(raw).optLong("ms")
                    actions.seek(ms)
                }
                "play" -> actions.play(JSONObject(raw).optInt("index", -1))
                "overlay" -> actions.overlay(JSONObject(raw).optBoolean("open", false))
                "wall" -> actions.wall(JSONObject(raw).optBoolean("open", false))
                "immersiveBlocked" -> actions.immersiveBlocked()
            }
        }
    }
}

/** 队列墙没有频谱场景，只推时钟。 */
private fun pushClock(page: FoliaPageState): String {
    val clock = JSONObject().put("type", "clock").put("payload", clockJson(page))
    return "(function(){try{if(!window.foliaHost||!window.foliaHost.push)return 'no-host';" +
        "window.foliaHost.push($clock);return 'ok';}catch(e){return 'err:'+String(e);}})()"
}

/** 时钟和频谱合成一次进页面。各走一次 evaluateJavascript 会在播放时把 WebView 的桥打满。 */
private fun pushLive(page: FoliaPageState, bands: com.kite.zmusic.playback.AudioSpectrumBands): String {
    val clock = JSONObject().put("type", "clock").put("payload", clockJson(page))
    val audio = JSONObject().put("type", "audio").put("payload", audioJson(bands))
    return "(function(){try{if(!window.foliaHost||!window.foliaHost.push)return 'no-host';" +
        "window.foliaHost.push($clock);window.foliaHost.push($audio);return 'ok';}catch(e){return 'err:'+String(e);}})()"
}

private fun pushCall(type: String, payload: JSONObject): String {
    val message = JSONObject()
        .put("type", type)
        .put("payload", payload)
    return "(function(){try{if(!window.foliaHost||!window.foliaHost.push)return 'no-host';" +
        "window.foliaHost.push($message);return 'ok';}catch(e){return 'err:'+String(e);}})()"
}

private fun configJson(page: FoliaPageState): JSONObject {
    val track = page.track
    val lyricLines = JSONArray()
    page.lines.forEach { line ->
        val words = JSONArray()
        line.words.forEach { word ->
            words.put(
                JSONObject()
                    .put("timeMs", word.timeMs)
                    .put("durationMs", word.durationMs)
                    .put("text", word.text),
            )
        }
        lyricLines.put(
            JSONObject()
                .put("timeMs", line.timeMs)
                .put("text", line.text)
                .put("words", words),
        )
    }
    return JSONObject()
        .put("songKey", track.id.toString())
        .put("title", track.name)
        .put("artist", track.artists)
        .put("album", track.album ?: "")
        .put("coverUrl", track.coverUrl ?: JSONObject.NULL)
        .put("lines", lyricLines)
}

private fun queueKeyOf(page: FoliaPageState): String {
    var hash = page.queueIndex.toLong()
    hash = hash * 31 + page.queue.size
    for (track in page.queue) {
        hash = hash * 131 + track.id
        hash = hash xor (track.coverUrl?.hashCode()?.toLong() ?: 0L)
        hash = hash * 31 + track.name.hashCode()
    }
    return hash.toString()
}

private fun coverGateKey(current: String?, queue: List<TrackRow>): Int {
    var hash = current?.hashCode() ?: 0
    hash = hash * 31 + queue.size
    for (track in queue) hash = hash * 31 + (track.coverUrl?.hashCode() ?: 0)
    return hash
}

private fun clockSignature(page: FoliaPageState): String = buildString {
    append(page.playing)
    append('|')
    append(page.durationMs)
    append('|')
    append(page.playbackMode.name)
    append('|')
    append(page.radio)
    append('|')
    append(page.liked)
    append('|')
    append(page.positionMs)
    append('|')
    append(page.seekPositionMs)
}

private fun extrapolatedPosition(page: FoliaPageState): Long {
    if (!page.playing) return page.positionMs
    val age = (SystemClock.elapsedRealtime() - page.positionSampledElapsed).coerceIn(0L, 2_000L)
    val advanced = page.positionMs + age
    return if (page.durationMs > 0L) advanced.coerceAtMost(page.durationMs) else advanced
}

private fun queueJson(page: FoliaPageState): JSONObject {
    val tracks = JSONArray()
    page.queue.forEach { track ->
        tracks.put(
            JSONObject()
                .put("id", track.id.toString())
                .put("name", track.name)
                .put("artist", track.artists)
                .put("album", track.album ?: "")
                .put("coverUrl", track.coverUrl ?: JSONObject.NULL)
                .put("durationMs", track.durationMs),
        )
    }
    return JSONObject()
        .put("index", page.queueIndex)
        .put("tracks", tracks)
}

private fun clockJson(page: FoliaPageState): JSONObject = JSONObject()
    .put("positionMs", extrapolatedPosition(page))
    .put("seekMs", page.seekPositionMs)
    .put("durationMs", page.durationMs)
    .put("playing", page.playing)
    .put("playbackMode", page.playbackMode.name)
    .put("radio", page.radio)
    .put("liked", page.liked)

private fun audioJson(bands: AudioSpectrumBands): JSONObject {
    val power = maxOf(bands.low, bands.mid, bands.high, bands.foliaBass, bands.foliaTreble)
    return JSONObject()
        .put("audioPower", power.toDouble())
        .put("bass", bands.foliaBass.toDouble())
        .put("lowMid", bands.foliaLowMid.toDouble())
        .put("mid", bands.foliaMid.toDouble())
        .put("vocal", bands.foliaVocal.toDouble())
        .put("treble", bands.foliaTreble.toDouble())
}
