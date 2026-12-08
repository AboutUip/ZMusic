package com.kite.zmusic.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.kite.zmusic.data.FoliaBenchBand
import com.kite.zmusic.data.FoliaBenchRecord
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.wallpaperItemChrome
import com.kite.zmusic.ui.player.FOLIA_PAGE
import com.kite.zmusic.ui.player.assetResponse
import com.kite.zmusic.ui.player.coverResponse
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private const val LIMIT_MS = 120_000L
private const val BUDGET_MS = 130_000L
private const val STAGE_MS = 36_000L

private val SOFTWARE_GPU = listOf("swiftshader", "llvmpipe", "softpipe", "lavapipe", "software")

internal class FoliaBenchmarkSession(context: Context) {
    private val app = context.applicationContext
    var score by mutableIntStateOf(0)
    var remainingMs by mutableLongStateOf(LIMIT_MS)
    var stage by mutableStateOf("准备画面")
    var finished by mutableStateOf<FoliaBenchRecord?>(null)
        private set

    private val samples = mutableListOf<FoliaFrameSample>()
    private var stageId = "lyric"
    private var closing = false
    private var web: WebView? = null
    private var ready = false
    private var gpuName = ""
    private var tempStart = Float.NaN
    private var tempNow = Float.NaN
    private var severe = false

    @SuppressLint("SetJavaScriptEnabled")
    fun attach(host: Context): WebView = WebView(host).apply {
        setBackgroundColor(android.graphics.Color.BLACK)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        addJavascriptInterface(BenchBridge(
            onReady = { ready = true },
            onFps = { _ -> },
        ), "ZMusicFolia")
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: android.webkit.WebResourceRequest,
            ) = assetResponse(host, request) ?: coverResponse(host, request)
        }
        loadUrl(FOLIA_PAGE)
        web = this
    }

    fun dispose() {
        web?.evaluateJavascript("window.foliaBench&&window.foliaBench.restore()", null)
        web = null
    }

    suspend fun run() {
        val start = SystemClock.elapsedRealtime()
        tempStart = readTemp()
        tempNow = tempStart
        severe = readSevere()
        val deadline = start + BUDGET_MS
        while (!ready && SystemClock.elapsedRealtime() < start + 10_000L && SystemClock.elapsedRealtime() < deadline) {
            tick(start)
            delay(50)
        }
        val view = web
        if (view != null && ready) {
            view.evaluateJavascript(CONFIG_JS, null)
            view.evaluateJavascript(FRAME_PROBE_JS, null)
            gpuName = eval(view, "window.foliaBench?window.foliaBench.gpu():''")
            val stages = listOf("lyric" to "流光", "webgl" to "商籁", "cinema" to "影厅")
            for ((id, label) in stages) {
                if (SystemClock.elapsedRealtime() >= deadline - 3_000L) break
                stageId = id
                stage = label
                view.evaluateJavascript("window.foliaBench&&window.foliaBench.setStage('$id')", null)
                view.evaluateJavascript("window.__zmusicFrameStats&&window.__zmusicFrameStats()", null)
                val until = SystemClock.elapsedRealtime() + STAGE_MS
                var nextPoll = SystemClock.elapsedRealtime() + 2_000L
                while (SystemClock.elapsedRealtime() < until && SystemClock.elapsedRealtime() < deadline) {
                    val played = SystemClock.elapsedRealtime() - start
                    view.evaluateJavascript(clockJs(played), null)
                    if (SystemClock.elapsedRealtime() >= nextPoll) {
                        nextPoll = SystemClock.elapsedRealtime() + 2_000L
                        takeSample(view)
                    }
                    tick(start)
                    delay(250)
                }
            }
            view.evaluateJavascript("window.foliaBench&&window.foliaBench.restore()", null)
            web = null
        }
        while (SystemClock.elapsedRealtime() < start + LIMIT_MS) {
            tick(start)
            delay(200)
        }
        closing = true
        val record = verdict()
        finished = record
        score = record.score
        remainingMs = 0
        stage = "测评完成"
    }

    private fun tick(start: Long) {
        val elapsed = SystemClock.elapsedRealtime() - start
        remainingMs = (LIMIT_MS - elapsed).coerceAtLeast(0L)
        tempNow = readTemp()
        if (readSevere()) severe = true
        publish()
    }

    private fun publish() {
        score = verdict().score
    }

    private suspend fun takeSample(view: WebView) {
        val raw = eval(view, "(window.__zmusicFrameStats&&window.__zmusicFrameStats())||''")
        val sample = parseFrameSample(raw, stageId) ?: return
        samples += sample
        publish()
    }

    private fun verdict(): FoliaBenchRecord {
        val known = !tempStart.isNaN() && !tempNow.isNaN()
        val delta = if (known) (tempNow - tempStart).coerceAtLeast(0f) else 0f
        return scoreFoliaBench(
            samples = samples,
            gpuName = gpuName,
            tempDelta = delta,
            tempKnown = known,
            severe = severe,
            closing = closing,
        )
    }

    private fun readTemp(): Float {
        val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val raw = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        return if (raw > 0) raw / 10f else Float.NaN
    }

    private fun readSevere(): Boolean {
        val power = app.getSystemService(PowerManager::class.java) ?: return false
        return power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
    }
}

/** 两秒窗口里的一档画面。spreadMs 是最慢 5% 帧比中位帧多出来的时间，hitch 是明显掉帧的占比。 */
internal data class FoliaFrameSample(
    val stage: String,
    val fps: Float,
    val spreadMs: Float,
    val hitch: Float,
)

private data class StageMark(val quality: Float, val medianFps: Int)

/**
 * 三档分开记分，未测到的档不加分，所以分数会跟着流光、商籁、影厅往上走。
 * 流光 18、商籁 42、影厅 30，发热最多 10。一档内部：帧率 62%，帧间隔是否齐 23%，明显卡顿 15%。
 * 满帧只说明跟上了屏幕刷新；帧间隔被拉开，或者复杂的那一档掉下去，分数就上不去。
 * 复杂画面中位数低于 27 不能开。稳定在 30 帧附近可以开，但到不了流畅。
 */
internal fun scoreFoliaBench(
    samples: List<FoliaFrameSample>,
    gpuName: String,
    tempDelta: Float,
    tempKnown: Boolean,
    severe: Boolean,
    closing: Boolean,
): FoliaBenchRecord {
    var earned = 0f
    var weakestName = "商籁"
    var weakestQ = 2f
    var weakestFps = 0
    val marks = LinkedHashMap<String, StageMark>()
    for ((id, budget) in STAGE_BUDGET) {
        val mark = stageMark(samples.filter { it.stage == id }) ?: continue
        marks[id] = mark
        earned += budget * mark.quality
        val heavier = id != "lyric"
        if (weakestQ > 1f || mark.quality < weakestQ - 0.015f || (heavier && mark.quality <= weakestQ + 0.015f)) {
            weakestQ = mark.quality
            weakestName = STAGE_NAME[id] ?: id
            weakestFps = mark.medianFps
        }
    }
    val heatBad = severe || (tempKnown && tempDelta >= 8f)
    val heatWarm = !heatBad && tempKnown && tempDelta >= 4f
    val heat = when {
        samples.isEmpty() -> 0f
        severe -> 0f
        !tempKnown -> 6f
        else -> (10f - tempDelta.coerceAtLeast(0f) * 1.5f).coerceIn(0f, 10f)
    }
    val raw = (earned + heat).roundToInt().coerceIn(0, 100)
    val gpuKnown = gpuName.isNotBlank()
    val gpu = hardwareGpu(gpuName)
    val webglFps = marks["webgl"]?.medianFps
    val cinemaFps = marks["cinema"]?.medianFps
    val heavyFps = listOfNotNull(webglFps, cinemaFps).minOrNull()
    val tooFew = webglFps == null || cinemaFps == null
    val slow = heavyFps != null && heavyFps < 27
    var total = raw
    if (gpuKnown && !gpu) total = total.coerceAtMost(35)
    if (heatBad) total = total.coerceAtMost(40)
    if (closing && (tooFew || slow || raw < 58)) total = total.coerceAtMost(49)
    val band = when {
        !closing -> FoliaBenchBand.MARGINAL
        !gpuKnown || !gpu -> FoliaBenchBand.REFUSED
        tooFew -> FoliaBenchBand.REFUSED
        heatBad -> FoliaBenchBand.REFUSED
        slow || raw < 58 -> FoliaBenchBand.REFUSED
        heatWarm -> FoliaBenchBand.WARM
        raw >= 85 && (heavyFps ?: 0) >= 50 -> FoliaBenchBand.SMOOTH
        else -> FoliaBenchBand.MARGINAL
    }
    val reported = heavyFps ?: if (samples.isEmpty()) 0 else median(samples.map { it.fps.roundToInt() })
    val rise = "%.1f".format(tempDelta)
    val summary = when (band) {
        FoliaBenchBand.SMOOTH ->
            "本机可以流畅开启 Folia。三档画面都有余量，综合分 $total。最吃重的是$weakestName，帧率中位数 $weakestFps。"
        FoliaBenchBand.MARGINAL ->
            "可以开启。综合分 $total。$weakestName 的帧率中位数是 $weakestFps，复杂画面不会更从容。"
        FoliaBenchBand.WARM ->
            "可以开启，但不建议长时间使用。帧率够用，测评期间温度上升了 ${rise}°C，继续开着会比较热。综合分 $total。"
        FoliaBenchBand.REFUSED -> when {
            !gpuKnown || !gpu -> "无法开启。这台机器没有可用的 GPU 硬件加速，Folia 的画面跑不起来。综合分 $total。"
            heatBad -> "无法开启。测评期间发热已经超过能接受的范围（上升 ${rise}°C）。综合分 $total。"
            tooFew -> "无法开启。测评没有采到足够的画面帧。综合分 $total。"
            else -> "无法开启。$weakestName 的帧率中位数是 $weakestFps，复杂画面撑不住。综合分 $total。"
        }
    }
    return FoliaBenchRecord(band, total, summary, reported)
}

private val STAGE_BUDGET = linkedMapOf("lyric" to 18f, "webgl" to 42f, "cinema" to 30f)
private val STAGE_NAME = mapOf("lyric" to "流光", "webgl" to "商籁", "cinema" to "影厅")

private fun stageMark(samples: List<FoliaFrameSample>): StageMark? {
    if (samples.size < 4) return null
    val fps = medianFloat(samples.map { it.fps })
    val spread = medianFloat(samples.map { it.spreadMs })
    val hitch = samples.map { it.hitch }.average().toFloat()
    val quality = (
        0.62f * fpsCurve(fps) +
            0.23f * spreadCurve(spread) +
            0.15f * hitchCurve(hitch)
        ).coerceIn(0f, 1f)
    return StageMark(quality, fps.roundToInt())
}

private fun fpsCurve(fps: Float): Float = when {
    fps >= 58f -> 1f
    fps >= 48f -> span(fps, 48f, 58f, 0.84f, 1f)
    fps >= 36f -> span(fps, 36f, 48f, 0.66f, 0.84f)
    fps >= 27f -> span(fps, 27f, 36f, 0.50f, 0.66f)
    fps >= 18f -> span(fps, 18f, 27f, 0.22f, 0.50f)
    else -> (fps / 18f).coerceAtLeast(0f) * 0.22f
}

private fun spreadCurve(spreadMs: Float): Float = (1f - (spreadMs - 3f) / 22f).coerceIn(0f, 1f)

private fun hitchCurve(hitch: Float): Float = (1f - hitch / 0.12f).coerceIn(0f, 1f)

private fun span(x: Float, lo: Float, hi: Float, loV: Float, hiV: Float): Float {
    val t = ((x - lo) / (hi - lo)).coerceIn(0f, 1f)
    return loV + (hiV - loV) * t
}

private fun medianFloat(values: List<Float>): Float {
    if (values.isEmpty()) return 0f
    val ordered = values.sorted()
    return ordered[ordered.size / 2]
}

internal fun parseFrameSample(raw: String, stage: String): FoliaFrameSample? {
    val text = raw.trim().removeSurrounding("\"").replace("\\\"", "\"")
    if (!text.startsWith("{")) return null
    val json = try {
        JSONObject(text)
    } catch (_: Exception) {
        return null
    }
    val fps = json.optDouble("fps", -1.0).toFloat()
    val p50 = json.optDouble("p50", -1.0).toFloat()
    val p95 = json.optDouble("p95", -1.0).toFloat()
    if (fps < 0f || p50 < 0f || p95 < 0f) return null
    val hitch = json.optDouble("hitch", 0.0).toFloat().coerceIn(0f, 1f)
    return FoliaFrameSample(stage, fps, (p95 - p50).coerceAtLeast(0f), hitch)
}

private class BenchBridge(
    private val onReady: () -> Unit,
    private val onFps: (Int) -> Unit,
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
                "fps" -> onFps(JSONObject(raw).optInt("fps"))
            }
        }
    }
}

private fun hardwareGpu(name: String): Boolean {
    val folded = name.lowercase()
    if (folded.isBlank()) return false
    return SOFTWARE_GPU.none { folded.contains(it) }
}

private fun median(values: List<Int>): Int {
    if (values.isEmpty()) return 0
    val ordered = values.sorted()
    return ordered[ordered.size / 2]
}

private suspend fun eval(view: WebView, script: String): String = suspendCancellableCoroutine { cont ->
    view.evaluateJavascript(script) { raw ->
        val text = raw
            ?.trim()
            ?.removeSurrounding("\"")
            ?.replace("\\\"", "\"")
            ?.takeUnless { it == "null" }
            .orEmpty()
        if (cont.isActive) cont.resume(text)
    }
}

/** 跟页面同一条刷新回调。Folia 把主线程堵住时，这里的帧间隔会一起变长。 */
private val FRAME_PROBE_JS = """
(function(){
  if (window.__zmusicFrameStats) return;
  var deltas = [];
  var last = performance.now();
  var pump = function(now) {
    var d = now - last;
    last = now;
    if (d > 0 && d < 1000) deltas.push(d);
    if (deltas.length > 480) deltas.splice(0, deltas.length - 480);
    requestAnimationFrame(pump);
  };
  requestAnimationFrame(pump);
  window.__zmusicFrameStats = function() {
    var n = deltas.length;
    if (n < 8) return '';
    var copy = deltas.slice().sort(function(a, b) { return a - b; });
    deltas.length = 0;
    var at = function(q) { return copy[Math.min(n - 1, Math.floor(q * (n - 1)))]; };
    var p50v = at(0.5);
    var lateCut = Math.max(p50v + 12, 32);
    var sum = 0;
    var hitchN = 0;
    for (var i = 0; i < n; i++) {
      sum += copy[i];
      if (copy[i] > lateCut) hitchN++;
    }
    var fps = sum > 0 ? Math.round(n * 1000 / sum) : 0;
    return JSON.stringify({
      fps: fps,
      p50: Math.round(at(0.5) * 10) / 10,
      p95: Math.round(at(0.95) * 10) / 10,
      hitch: Math.round(hitchN / n * 1000) / 1000
    });
  };
})();
""".trimIndent()

private fun clockJs(playedMs: Long): String {
    val payload = JSONObject()
        .put("positionMs", playedMs)
        .put("durationMs", 180_000)
        .put("playing", true)
        .put("playbackMode", "ORDER")
        .put("liked", false)
    val message = JSONObject().put("type", "clock").put("payload", payload)
    val audio = JSONObject().put("type", "audio").put(
        "payload",
        JSONObject()
            .put("audioPower", 0.45)
            .put("bass", 0.4)
            .put("lowMid", 0.35)
            .put("mid", 0.3)
            .put("vocal", 0.28)
            .put("treble", 0.2),
    )
    return "(function(){if(!window.foliaHost)return;window.foliaHost.push($message);window.foliaHost.push($audio);})()"
}

private val CONFIG_JS: String = run {
    val lines = JSONArray()
    repeat(8) { index ->
        lines.put(
            JSONObject()
                .put("timeMs", index * 4_000)
                .put("text", "Folia")
                .put("words", JSONArray().put(JSONObject().put("timeMs", index * 4_000).put("durationMs", 3_000).put("text", "Folia"))),
        )
    }
    val payload = JSONObject()
        .put("songKey", "bench")
        .put("title", "Folia")
        .put("artist", "")
        .put("album", "")
        .put("coverUrl", JSONObject.NULL)
        .put("lines", lines)
    val message = JSONObject().put("type", "config").put("payload", payload)
    "(function(){if(window.foliaHost)window.foliaHost.push($message);})()"
}

@Composable
internal fun FoliaBenchmarkOverlay(onFinished: (FoliaBenchRecord) -> Unit) {
    val context = LocalContext.current
    val session = remember { FoliaBenchmarkSession(context.applicationContext) }
    DisposableEffect(session) {
        onDispose { session.dispose() }
    }
    LaunchedEffect(session) { session.run() }
    val done = session.finished
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
    Box(Modifier.fillMaxSize().zIndex(20f)) {
        if (done == null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { session.attach(it) },
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        )
        Column(
            Modifier
                .align(Alignment.Center)
                .padding(horizontal = 28.dp)
                .widthIn(max = 420.dp)
                .wallpaperItemChrome(RoundedCornerShape(28.dp))
                .padding(horizontal = 22.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = t(if (done == null) "正在测评 Folia" else "测评完成"),
                style = TextStyle(color = MainPalette.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = (done?.score ?: session.score).toString(),
                style = TextStyle(color = MainPalette.Ink, fontSize = 56.sp, fontWeight = FontWeight.Bold),
            )
            Text(
                text = t("综合分"),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp),
            )
            Spacer(Modifier.height(14.dp))
            if (done == null) {
                val seconds = ((session.remainingMs + 999L) / 1000L).toInt()
                Text(
                    text = t("剩余 %d:%02d", seconds / 60, seconds % 60),
                    style = TextStyle(color = MainPalette.Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = t("当前：%s", session.stage),
                    style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp),
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    text = done.summary,
                    style = TextStyle(color = MainPalette.Secondary, fontSize = 14.sp, lineHeight = 20.sp),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                Text(
                    text = t("知道了"),
                    color = MainPalette.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .wallpaperItemChrome(RoundedCornerShape(16.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onFinished(done) },
                        )
                        .padding(vertical = 12.dp),
                )
            }
        }
    }
    }
}
