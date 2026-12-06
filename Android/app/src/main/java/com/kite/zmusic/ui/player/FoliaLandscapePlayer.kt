package com.kite.zmusic.ui.player

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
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
import androidx.compose.foundation.layout.Box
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
import com.kite.zmusic.data.LrcLine
import com.kite.zmusic.data.PlayerDisplayPrefsStore
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.pickDisplayLyricBundle
import com.kite.zmusic.data.sanitizedForDisplay
import com.kite.zmusic.playback.AudioSpectrumBands
import com.kite.zmusic.playback.PlaybackMode
import com.kite.zmusic.playback.PlaybackViewModel
import com.kite.zmusic.plugin.PluginStylePresent
import com.kite.zmusic.plugin.PluginStyleSurface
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
import java.io.File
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
    val spectrum = app.playbackBridge.spectrum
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
    actions.overlay = { overlayOpen = it }

    val page = remember { FoliaPageState() }
    val beatsOn by app.foliaSupportStore.beats.collectAsStateWithLifecycle()
    SideEffect { page.beatsEnabled = beatsOn }
    actions.wall = { page.wallOpen = it }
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

    // 页面里开着覆盖层（设置抽屉）时，返回手势先交给页面关掉它，而不是把整个播放页退掉。
    BackHandler(enabled = overlayOpen) {
        webViewHolder[0]?.evaluateJavascript(
            "(function(){try{if(!window.foliaHost||!window.foliaHost.push)return 'no-host';" +
                "window.foliaHost.push({type:'back'});return 'ok';}catch(e){return 'err:'+String(e);}})()",
            null,
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewHolder[0]?.destroy()
            webViewHolder[0] = null
        }
    }

    // 和横屏 FL Studio 同一套预拆：当前这首优先，后面按真实播放顺序最多再拆 3 首。离开这页就停。
    LaunchedEffect(beatsOn) {
        if (!beatsOn) {
            app.studioStore.release()
            return@LaunchedEffect
        }
        try {
            snapshotFlow {
                val st = playback.ui.value
                FoliaBeatWindow(
                    currentId = st.currentTrack?.id ?: 0L,
                    queueIds = st.queue.map { it.id },
                    index = st.index,
                    mode = st.playbackMode,
                    peekNextId = st.peekNextTrack?.id ?: 0L,
                    radio = st.radioActive,
                )
            }.distinctUntilChanged().collect { window ->
                if (window.currentId <= 0L) {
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
                page.seekPositionMs = st.positionMs
                // 拖进度时 ExoPlayer 会短暂报 isPlaying=false，按钮会闪成暂停再变回。
                // 图标跟用户有没有按暂停，不跟这一下缓冲。
                page.playing = st.playWhenReady
                page.playbackMode = st.playbackMode
                page.radio = st.radioActive
                page.durationMs = if (st.durationMs > 0L) st.durationMs else track.durationMs
                page.queue = st.queue
                page.queueIndex = st.index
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
                val queueKey = queueKeyOf(page)
                if (page.sentQueueKey != queueKey) {
                    view.evaluateJavascript(pushCall("queue", queueJson(page)), null)
                    page.sentQueueKey = queueKey
                }
                page.spectrum = spectrum.value
                val bands = if (page.playing && !page.wallOpen) page.spectrum else com.kite.zmusic.playback.AudioSpectrumBands.ZERO
                view.evaluateJavascript(if (page.wallOpen) pushClock(page) else pushLive(page, bands), null)
            }
            delay(100)
        }
    }

    Box(modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { host ->
                WebView(host).apply {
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
                            ?: coverResponse(request)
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
                    loadUrl(FOLIA_PAGE)
                    webViewHolder[0] = this
                }
            },
        )
        if (!overlayOpen) {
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
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(2f)
                    .statusBarsPadding()
                    .padding(top = 10.dp, end = 16.dp),
            )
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

/** 封面走应用自己的网络栈。WebView 会拦页面里的 http 图片。 */
internal fun coverResponse(request: WebResourceRequest): WebResourceResponse? {
    if (!request.method.equals("GET", ignoreCase = true)) return null
    val url = request.url ?: return null
    val scheme = url.scheme ?: return null
    if (scheme != "http" && scheme != "https") return null
    val path = url.path?.lowercase() ?: return null
    val image = path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") || path.endsWith(".webp")
    if (!image) return null
    val target = url.toString().replaceFirst("http://", "https://")
    return try {
        val connection = java.net.URL(target).openConnection() as java.net.HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.setRequestProperty("User-Agent", "ZMusic")
        connection.connect()
        val code = connection.responseCode
        if (code !in 200..299) {
            connection.disconnect()
            return null
        }
        val type = when {
            path.endsWith(".png") -> "image/png"
            path.endsWith(".webp") -> "image/webp"
            else -> "image/jpeg"
        }
        WebResourceResponse(
            type,
            null,
            200,
            "OK",
            mapOf("Access-Control-Allow-Origin" to "*"),
            connection.inputStream,
        )
    } catch (_: Exception) {
        null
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
    var seekPositionMs: Long = 0
    var playing: Boolean = false
    var playbackMode: PlaybackMode = PlaybackMode.ORDER
    var radio: Boolean = false
    var liked: Boolean = false
    var durationMs: Long = 0
    var queue: List<TrackRow> = emptyList()
    var queueIndex: Int = -1
    var sentQueueKey: String? = null
    var beatsEnabled: Boolean = false
    var sentBeatKey: String? = null
    var spectrum: AudioSpectrumBands = AudioSpectrumBands.ZERO
    /** 队列墙开着时不推频谱。歌词时钟仍要。 */
    var wallOpen: Boolean = false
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

private fun queueKeyOf(page: FoliaPageState): String = buildString {
    append(page.queueIndex)
    append('|')
    page.queue.forEach { track ->
        append(track.id)
        append('\t')
        append(track.coverUrl)
        append('\t')
        append(track.name)
        append('\n')
    }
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
    .put("positionMs", page.positionMs)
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
