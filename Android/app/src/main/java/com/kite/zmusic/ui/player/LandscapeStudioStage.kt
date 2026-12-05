package com.kite.zmusic.ui.player

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.LrcLine
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.isEmptyLyricFiller
import com.kite.zmusic.studio.StudioArrangement
import com.kite.zmusic.studio.StudioBand
import com.kite.zmusic.studio.StudioClip
import com.kite.zmusic.ui.common.rememberUrlImageBitmap
import kotlinx.coroutines.flow.first
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val StudioBg = Color(0xFF07080A)
private val StudioRowEven = Color(0xFF0E1013)
private val StudioRowOdd = Color(0xFF0A0C0E)
private val StudioGrid = Color(0x1FFFFFFF)
private val StudioClipFill = Color(0xFFF3F4F6)
private val StudioStrip = Color(0xFF8B8E93)
private val StudioInk = Color(0xFF12141A)
private val StudioMeta = Color(0xFF7E848E)
private val StudioAuto = Color(0xFF272B33)
private val StudioAutoLine = Color(0xFF5C626E)
private val StudioCursor = Color(0xFFFF6A1A)
private val StudioCard = Color(0xF2111317)

/** 时间轴一屏能看到多少秒。越小拆得越碎、滚得越快。 */
private const val StudioVisibleSeconds = 26f
/** 字标里用户名最多取几个字符，太长会把字标带撑得过宽。 */
private const val StudioNameMaxChars = 10
/** 开场扫描总长（秒）。向右扫出 ZMusic，向左扫出用户名。 */
private const val StudioIntroSeconds = 2.7f
private const val StudioScanRightStart = 0.20f
private const val StudioScanRightEnd = 1.05f
private const val StudioScanLeftStart = 1.22f
private const val StudioScanLeftEnd = 2.05f
/**
 * 封面自己的进度条要走满这么久才收。
 * 解码提前完成不会把封面提前收掉；解码还没结束时，进度条停在末段，封面留到解码结束。
 */
private const val StudioCoverBarMs = 2_600L
private const val StudioCoverBarHold = 0.90f
private val StudioEase = CubicBezierEasing(0.22f, 0.8f, 0.28f, 1f)

/**
 * 横屏 FL Studio 播放页。
 *
 * 把正在播的那个音频文件真的拆成「频带 × 时间」的片段表，按时间轴滚动：
 * 顶部是整首的波形与起音点，中间是每个频带真实在响的那些片段，底部是低 / 中 / 高三条自动化曲线。
 * 播放仍然是播放器在放文件，这里只换显示。开场先向右扫出 ZMusic，再向左扫出当前用户名。
 * 拆解只在这个舞台挂着的时候跑：也就是横屏而且模式是 FL Studio。
 */
@Composable
internal fun LandscapeStudioStage(
    track: TrackRow,
    lines: List<LrcLine>,
    lyricCompanions: List<LrcLine?>,
    originalOnTop: Boolean,
    positionMs: Long,
    durationMs: Long,
    clockRunning: Boolean,
    scrubbing: Boolean,
    lyricsOnTrack: Boolean,
    transportRevealT: Float,
    upcomingIds: List<Long>,
    modifier: Modifier = Modifier,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val store = app.studioStore
    val studio by store.state.collectAsStateWithLifecycle()
    val session by app.sessionRepository.session.collectAsStateWithLifecycle()
    val home by app.libraryHomeRepository.snapshot.collectAsStateWithLifecycle()
    // 账号名与分享海报同一套优先级：资料页昵称 → 会话里存的标签。
    val userName = remember(home, session) {
        home.profile?.nickname?.trim()?.takeIf { it.isNotEmpty() }
            ?: session?.displayLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: ""
    }
    val scanName = remember(userName) { userName.take(StudioNameMaxChars) }
    val wordmark = remember(scanName) { "ZMusic$scanName" }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // 舞台本身只在横屏 FL Studio 里挂载。转回竖屏或切走模式时这里会卸掉，解码一起停。
    LaunchedEffect(track.id, upcomingIds, clockRunning, landscape) {
        if (!landscape) {
            store.release()
            return@LaunchedEffect
        }
        store.engage(track.id, upcomingIds)
    }
    DisposableEffect(Unit) { onDispose { store.release() } }

    val matched = studio.trackId == track.id
    val arrangement = studio.arrangement?.takeIf { it.trackId == track.id }
    val analyzeFailed = matched && studio.failed && arrangement == null
    val analyzing = arrangement == null && !analyzeFailed
    val analyzeProgress = if (matched) studio.progress else 0f

    val smoothMs = rememberSmoothedLyricPositionMs(positionMs, clockRunning && !scrubbing)
    val clock = rememberStudioClock()
    val stageT = clock.floatValue
    val afterIntro = stageT >= StudioIntroSeconds

    // 封面进度条按固定时间走满才收。解码提前完成不提前收；解码没结束就停在末段，留到解码结束。
    val decodeSettled by rememberUpdatedState(arrangement != null || analyzeFailed)
    var coverGone by remember(track.id) { mutableStateOf(false) }
    val coverBar = remember(track.id) { Animatable(0f) }
    LaunchedEffect(track.id) {
        snapshotFlow { clock.floatValue >= StudioIntroSeconds }.first { it }
        val start = System.nanoTime()
        while (true) {
            val elapsedMs = (System.nanoTime() - start) / 1_000_000f
            val timeP = (elapsedMs / StudioCoverBarMs).coerceIn(0f, 1f)
            if (decodeSettled && elapsedMs >= StudioCoverBarMs) {
                if (coverBar.value < 1f) {
                    coverBar.animateTo(1f, tween(220, easing = StudioEase))
                }
                break
            }
            val target = if (decodeSettled) timeP else timeP.coerceAtMost(StudioCoverBarHold)
            coverBar.snapTo(target)
            withFrameNanos { }
        }
        coverGone = true
    }
    val cardShown = afterIntro && !coverGone
    val cardT = remember { Animatable(0f) }
    LaunchedEffect(cardShown) {
        cardT.animateTo(
            targetValue = if (cardShown) 1f else 0f,
            animationSpec = tween(if (cardShown) 460 else 360, easing = StudioEase),
        )
    }

    // 开场：工程视图先拉近压暗，字标打完再拉回全景。
    val sceneT = ((stageT - (StudioIntroSeconds - 0.6f)) / 0.6f).coerceIn(0f, 1f)
    val scene = sceneT * sceneT * (3f - 2f * sceneT)
    val zoom = lerp(2.3f, 1f, scene)
    val sceneAlpha = lerp(0.24f, 1f, scene)

    val measurer = rememberTextMeasurer(cacheSize = 160)
    val labelCache = remember { HashMap<String, TextLayoutResult>() }
    val cover = rememberUrlImageBitmap(track.coverUrl, 420)
    // 编排表到位时整片片段淡入，不硬跳。
    val clipReveal = remember(arrangement) { Animatable(0f) }
    LaunchedEffect(arrangement) {
        if (arrangement != null) clipReveal.animateTo(1f, tween(700, easing = StudioEase))
    }

    val trackLines = if (lyricsOnTrack && !isEmptyLyricFiller(lines)) lines else emptyList()
    val activeIndex = lyricActiveIndex(trackLines, smoothMs)
    val activeLine = trackLines.getOrNull(activeIndex)
    val companion = lyricCompanions.getOrNull(activeIndex)?.text?.trim().orEmpty()
    val lyricAlpha = rememberStudioLyricAlpha(trackLines, activeIndex, smoothMs, durationMs) *
        (if (afterIntro) 1f else 0f)
    val reveal = transportRevealT.coerceIn(0f, 1f)

    BoxWithConstraints(modifier.fillMaxSize().background(StudioBg)) {
        // 内层 Box 的作用域会盖住约束作用域，先把舞台高度取出来。
        val stageHeight = maxHeight
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = sceneAlpha }) {
            val geometry = StudioGeometry(
                w = size.width,
                h = size.height,
                bandCount = arrangement?.bands?.size ?: 16,
                density = this,
            )
            drawStudioScene(
                geometry = geometry,
                arrangement = arrangement,
                nowMs = smoothMs.toFloat(),
                zoom = zoom,
                wordmark = wordmark,
                measurer = measurer,
                labelCache = labelCache,
                clipReveal = clipReveal.value,
            )
        }

        if (scene < 0.999f) {
            Canvas(Modifier.fillMaxSize()) {
                drawStudioIntro(
                    t = stageT,
                    brand = "ZMusic",
                    userName = scanName,
                    measurer = measurer,
                    alpha = 1f - scene,
                )
            }
        }

        if (cardT.value > 0.004f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = cardT.value
                        alpha = (p * 1.6f).coerceIn(0f, 1f)
                        scaleX = lerp(1.14f, 1f, p)
                        scaleY = lerp(0.08f, 1f, p)
                        transformOrigin = TransformOrigin(0.5f, 0.42f)
                    },
                contentAlignment = Alignment.Center,
            ) {
                StudioCoverCard(
                    track = track,
                    cover = cover,
                    analyzing = analyzing,
                    progress = analyzeProgress,
                    failed = analyzeFailed,
                    lifetime = coverBar.value,
                    cardWidth = stageHeight * 0.40f,
                    modifier = Modifier.padding(bottom = stageHeight * 0.05f),
                )
            }
        }

        if (activeLine != null && lyricAlpha > 0.01f) {
            val primary = if (originalOnTop) activeLine.text else companion
            val secondary = if (originalOnTop) companion else activeLine.text
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = maxHeight * 0.045f + 46.dp * reveal)
                    .graphicsLayer { alpha = lyricAlpha },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (primary.isNotBlank()) {
                    Text(
                        text = primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            color = Color.White,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 21.sp,
                            lineHeight = 26.sp,
                            letterSpacing = 0.6.sp,
                            textAlign = TextAlign.Center,
                            shadow = Shadow(Color(0xCC000000), Offset.Zero, 10f),
                        ),
                    )
                }
                if (secondary.isNotBlank() && secondary != primary) {
                    Text(
                        text = secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                        style = TextStyle(
                            color = Color(0xFFE8EAEE),
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            letterSpacing = 1.2.sp,
                            textAlign = TextAlign.Center,
                            shadow = Shadow(Color(0xCC000000), Offset.Zero, 8f),
                        ),
                    )
                }
            }
        }
    }
}

/** 舞台自己的墙钟（秒）。所有动画都是它的纯函数，不挂在播放进度上。 */
@Composable
private fun rememberStudioClock(): FloatState {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            time.floatValue += dt
        }
    }
    return time
}

/** 当前这句歌词的淡入淡出：进场 260ms，句尾前 320ms 收掉。 */
@Composable
private fun rememberStudioLyricAlpha(
    lines: List<LrcLine>,
    index: Int,
    positionMs: Long,
    durationMs: Long,
): Float {
    if (index !in lines.indices) return 0f
    val start = lines[index].timeMs
    val span = lyricLineSpanMs(lines, index, durationMs)
    val into = (positionMs - start).toFloat()
    val fadeIn = (into / 260f).coerceIn(0f, 1f)
    val fadeOut = ((span - into) / 320f).coerceIn(0f, 1f)
    return min(fadeIn, fadeOut)
}

/** 竖向分区：顶部波形 / 字标带 / 频带片段 / 底部自动化 / 歌词。 */
private class StudioGeometry(
    val w: Float,
    val h: Float,
    bandCount: Int,
    density: Density,
) {
    val gutter = with(density) { 40.dp.toPx() }
    val timelineLeft = gutter
    val timelineW = (w - gutter).coerceAtLeast(1f)
    val playheadX = timelineLeft + timelineW * 0.14f
    val headerTop = h * 0.014f
    val headerH = h * 0.096f
    val headerRowH = headerH / 2f
    val stripTop = headerTop + headerH + h * 0.008f
    val stripH = h * 0.05f
    val clipsTop = stripTop + stripH + h * 0.008f
    val clipsH = h * 0.455f
    val rowH = clipsH / bandCount.coerceAtLeast(1)
    val autoTop = clipsTop + clipsH + h * 0.014f
    val autoH = h * 0.16f
    val autoRowH = autoH / 4f
    val pps = timelineW / StudioVisibleSeconds
}

// ---------------------------------------------------------------------- 时间轴

private fun DrawScope.drawStudioScene(
    geometry: StudioGeometry,
    arrangement: StudioArrangement?,
    nowMs: Float,
    zoom: Float,
    wordmark: String,
    measurer: TextMeasurer,
    labelCache: MutableMap<String, TextLayoutResult>,
    clipReveal: Float,
) {
    val pps = geometry.pps * zoom
    val tLeft = nowMs - (geometry.playheadX - geometry.timelineLeft) / pps * 1000f
    val tRight = nowMs + (geometry.w - geometry.playheadX) / pps * 1000f

    fun xOf(ms: Float): Float = geometry.playheadX + (ms - nowMs) * pps / 1000f

    fun sample(values: FloatArray, ms: Float): Float {
        if (values.isEmpty()) return 0f
        val step = arrangement?.frameStepMs ?: return 0f
        val i = (ms / step).toInt()
        return if (i in values.indices) values[i] else 0f
    }

    drawRect(StudioBg)

    // 行底：交替深浅，让空轨道也读得出格子。
    val bandCount = arrangement?.bands?.size ?: 16
    for (b in 0 until bandCount) {
        val top = geometry.clipsTop + b * geometry.rowH
        drawRect(
            color = if (b % 2 == 0) StudioRowEven else StudioRowOdd,
            topLeft = Offset(geometry.timelineLeft, top),
            size = Size(geometry.timelineW, geometry.rowH),
        )
    }
    for (r in 0 until 4) {
        val top = geometry.autoTop + r * geometry.autoRowH
        drawRect(
            color = if (r % 2 == 0) StudioRowOdd else StudioRowEven,
            topLeft = Offset(geometry.timelineLeft, top),
            size = Size(geometry.timelineW, geometry.autoRowH),
        )
    }

    // 小节线 + 小节号（真正的拍点网格）。
    val period = arrangement?.beatPeriodMs ?: 500f
    val origin = (arrangement?.beatOriginMs ?: 0).toFloat()
    val barMs = period * 4f
    val barStyle = TextStyle(
        color = StudioMeta,
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 7.sp,
    )
    val firstBar = floor((tLeft - origin) / barMs).toInt()
    val lastBar = ceil((tRight - origin) / barMs).toInt()
    for (bar in firstBar..lastBar) {
        val x = xOf(origin + bar * barMs)
        if (x < geometry.timelineLeft || x > geometry.w) continue
        drawLine(
            color = StudioGrid,
            start = Offset(x, 0f),
            end = Offset(x, geometry.autoTop + geometry.autoH),
            strokeWidth = 1f,
        )
        if (bar >= 0 && bar % 2 == 0) {
            val label = labelCache.getOrPut("bar$bar") { measurer.measure((bar + 1).toString(), barStyle) }
            drawText(label, topLeft = Offset(x + 3f, geometry.headerTop - 1f))
        }
    }

    // 顶部第一行：整首的响度波形。
    if (arrangement != null) {
        val top = geometry.headerTop
        val bottom = top + geometry.headerRowH - 2f
        val midY = (top + bottom) / 2f
        val amp = (bottom - top) * 0.48f
        val path = Path()
        path.moveTo(geometry.timelineLeft, midY)
        var x = geometry.timelineLeft
        while (x <= geometry.w) {
            val v = sample(arrangement.mix, nowMs + (x - geometry.playheadX) / pps * 1000f)
            path.lineTo(x, midY - v * amp)
            x += 3f
        }
        x = geometry.w
        while (x >= geometry.timelineLeft) {
            val v = sample(arrangement.mix, nowMs + (x - geometry.playheadX) / pps * 1000f)
            path.lineTo(x, midY + v * amp)
            x -= 3f
        }
        path.close()
        drawPath(path, Color(0xFF3A3F48))

        // 顶部第二行：实测起音点。
        val tickTop = top + geometry.headerRowH + 2f
        val tickBottom = tickTop + geometry.headerRowH - 4f
        val ticks = Path()
        val onsets = arrangement.onsets
        var oi = onsets.indexOfFirst { it >= tLeft }.coerceAtLeast(0)
        while (oi < onsets.size) {
            val ms = onsets[oi]
            if (ms > tRight) break
            val ox = xOf(ms.toFloat())
            if (ox >= geometry.timelineLeft) {
                ticks.moveTo(ox, tickBottom)
                ticks.lineTo(ox, tickTop + (tickBottom - tickTop) * 0.35f)
            }
            oi++
        }
        drawPath(ticks, Color(0xFF6A707C), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f))
    }

    // 字标带：跟着时间轴一起滚的长片段。
    drawRect(
        color = StudioStrip,
        topLeft = Offset(geometry.timelineLeft, geometry.stripTop),
        size = Size(geometry.timelineW, geometry.stripH),
    )
    val stripStyle = TextStyle(
        color = Color.White,
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontStyle = FontStyle.Italic,
        fontSize = with(this) { (geometry.stripH * 0.60f).toSp() },
        letterSpacing = with(this) { (geometry.stripH * 0.07f).toSp() },
    )
    val stripLayout = labelCache.getOrPut("strip:$wordmark") { measurer.measure(wordmark, stripStyle) }
    val tileW = stripLayout.size.width + geometry.stripH * 1.1f
    if (tileW > 1f) {
        val anchor = xOf(0f)
        var tile = floor((geometry.timelineLeft - anchor) / tileW)
        val textTop = geometry.stripTop + (geometry.stripH - stripLayout.size.height) / 2f
        while (anchor + tile * tileW < geometry.w) {
            val tx = anchor + tile * tileW
            if (tx + stripLayout.size.width > geometry.timelineLeft) {
                drawText(stripLayout, topLeft = Offset(tx, textTop), alpha = 0.92f)
            }
            tile += 1f
        }
    }

    // 频带片段：每个频带真实在响的那些时间段。
    if (arrangement != null) {
        val clipStyle = TextStyle(
            color = StudioInk,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = with(this) { (geometry.rowH * 0.36f).coerceIn(6f, 11f).toSp() },
        )
        val gap = (geometry.rowH * 0.14f).coerceAtLeast(1.5f)
        val radius = CornerRadius(gap * 0.7f, gap * 0.7f)
        val envelope = Path()
        for (b in arrangement.bands.indices) {
            val band = arrangement.bands[b]
            val rowTop = geometry.clipsTop + b * geometry.rowH + gap / 2f
            val rowBottom = geometry.clipsTop + (b + 1) * geometry.rowH - gap / 2f
            drawStudioBandClips(
                band = band,
                rowTop = rowTop,
                rowBottom = rowBottom,
                radius = radius,
                tLeft = tLeft,
                tRight = tRight,
                nowMs = nowMs,
                xOf = ::xOf,
                left = geometry.timelineLeft,
                right = geometry.w,
                measurer = measurer,
                labelCache = labelCache,
                clipStyle = clipStyle,
                envelope = envelope,
                reveal = clipReveal,
            )
        }

        // 底部自动化：低 / 中 / 高 / 整首 四条真实包络。
        val rows = listOf(arrangement.low, arrangement.mid, arrangement.high, arrangement.mix)
        for (r in rows.indices) {
            val top = geometry.autoTop + r * geometry.autoRowH + 2f
            val bottom = geometry.autoTop + (r + 1) * geometry.autoRowH - 3f
            val curve = Path()
            curve.moveTo(geometry.timelineLeft, bottom)
            var x = geometry.timelineLeft
            while (x <= geometry.w) {
                val v = sample(rows[r], nowMs + (x - geometry.playheadX) / pps * 1000f)
                curve.lineTo(x, bottom - v * (bottom - top))
                x += 3f
            }
            curve.lineTo(geometry.w, bottom)
            curve.close()
            drawPath(curve, StudioAuto)
            drawPath(curve, StudioAutoLine, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f))
        }
    }

    // 左侧轨道名（固定不滚）：频带的中心频率。
    val gutterStyle = TextStyle(
        color = StudioMeta,
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 7.sp,
        textAlign = TextAlign.End,
    )
    drawRect(
        color = StudioBg,
        topLeft = Offset.Zero,
        size = Size(geometry.timelineLeft, geometry.h),
    )
    for (b in 0 until bandCount) {
        val label = arrangement?.bands?.getOrNull(b)?.label ?: "—"
        val layout = labelCache.getOrPut("band:$label") { measurer.measure(label, gutterStyle) }
        val top = geometry.clipsTop + b * geometry.rowH + (geometry.rowH - layout.size.height) / 2f
        drawText(layout, topLeft = Offset(geometry.timelineLeft - layout.size.width - 5f, top))
    }
    val rowNames = listOf("WAVE" to geometry.headerTop, "ONSET" to geometry.headerTop + geometry.headerRowH)
    for ((name, top) in rowNames) {
        val layout = labelCache.getOrPut("row:$name") { measurer.measure(name, gutterStyle) }
        drawText(layout, topLeft = Offset(geometry.timelineLeft - layout.size.width - 5f, top + 4f))
    }
    for (r in 0 until 4) {
        val name = listOf("LOW", "MID", "HIGH", "MIX")[r]
        val layout = labelCache.getOrPut("row:$name") { measurer.measure(name, gutterStyle) }
        val top = geometry.autoTop + r * geometry.autoRowH + (geometry.autoRowH - layout.size.height) / 2f
        drawText(layout, topLeft = Offset(geometry.timelineLeft - layout.size.width - 5f, top))
    }

    // 播放头：白色竖线，时间轴以它为「此刻」。
    drawLine(
        color = Color.White.copy(alpha = 0.16f),
        start = Offset(geometry.playheadX, 0f),
        end = Offset(geometry.playheadX, geometry.h),
        strokeWidth = 7f,
    )
    drawLine(
        color = Color.White.copy(alpha = 0.92f),
        start = Offset(geometry.playheadX, 0f),
        end = Offset(geometry.playheadX, geometry.h),
        strokeWidth = 1.4f,
    )

    // 左侧压暗（已播过的区域）与底部压暗（给歌词留出可读底）。
    drawRect(
        brush = Brush.horizontalGradient(
            0f to Color(0xCC000000),
            1f to Color(0x00000000),
            startX = geometry.timelineLeft,
            endX = geometry.playheadX,
        ),
        topLeft = Offset(geometry.timelineLeft, 0f),
        size = Size((geometry.playheadX - geometry.timelineLeft).coerceAtLeast(1f), geometry.h),
    )
    val fadeTop = geometry.autoTop + geometry.autoH * 0.35f
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color(0x00000000),
            1f to Color(0xE6000000),
            startY = fadeTop,
            endY = geometry.h,
        ),
        topLeft = Offset(0f, fadeTop),
        size = Size(geometry.w, (geometry.h - fadeTop).coerceAtLeast(1f)),
    )
}

private fun DrawScope.drawStudioBandClips(
    band: StudioBand,
    rowTop: Float,
    rowBottom: Float,
    radius: CornerRadius,
    tLeft: Float,
    tRight: Float,
    nowMs: Float,
    xOf: (Float) -> Float,
    left: Float,
    right: Float,
    measurer: TextMeasurer,
    labelCache: MutableMap<String, TextLayoutResult>,
    clipStyle: TextStyle,
    envelope: Path,
    reveal: Float,
) {
    val clips = band.clips
    if (clips.isEmpty() || reveal <= 0.004f) return
    var i = studioFirstVisible(clips, tLeft)
    val height = rowBottom - rowTop
    val midY = rowTop + height * 0.62f
    val amp = height * 0.30f
    while (i < clips.size) {
        val clip = clips[i]
        i++
        if (clip.startMs > tRight) break
        val x0 = max(xOf(clip.startMs.toFloat()), left)
        val x1 = min(xOf(clip.endMs.toFloat()), right)
        val width = x1 - x0
        if (width < 0.8f) continue
        val live = clip.startMs <= nowMs && clip.endMs > nowMs
        val played = clip.endMs <= nowMs
        val base = when {
            live -> 1f
            played -> 0.60f
            else -> 0.92f
        }
        drawRoundRect(
            color = StudioClipFill.copy(alpha = base * (0.42f + 0.58f * clip.level) * reveal),
            topLeft = Offset(x0, rowTop),
            size = Size(width, height),
            cornerRadius = radius,
        )
        if (live) {
            drawRoundRect(
                color = Color.White.copy(alpha = reveal),
                topLeft = Offset(x0, rowTop),
                size = Size(width, height),
                cornerRadius = radius,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f),
            )
        }
        // 片段里画它自己的真实包络。
        val env = clip.envelope
        if (width > 20f && env.size >= 2) {
            envelope.reset()
            envelope.moveTo(x0, midY)
            for (k in env.indices) {
                val px = x0 + width * (k + 0.5f) / env.size
                envelope.lineTo(px, midY - env[k] * amp)
            }
            envelope.lineTo(x1, midY)
            for (k in env.indices.reversed()) {
                val px = x0 + width * (k + 0.5f) / env.size
                envelope.lineTo(px, midY + env[k] * amp * 0.55f)
            }
            envelope.close()
            drawPath(envelope, StudioInk.copy(alpha = 0.22f * reveal))
        }
        // 片段左上角写它的音名；长片段像参考片那样沿着片段重复。
        if (width > 30f) {
            val layout = labelCache.getOrPut("clip:${clip.note}") {
                measurer.measure(clip.note, clipStyle)
            }
            val labelW = layout.size.width.toFloat()
            if (labelW + 8f < width) {
                clipRect(x0, rowTop, x1, rowBottom) {
                    var lx = x0 + 5f
                    val ly = rowTop + 1f
                    while (lx + labelW < x1 - 3f) {
                        drawText(layout, topLeft = Offset(lx, ly), alpha = 0.62f * reveal)
                        lx += labelW + 16f
                    }
                }
            }
        }
    }
}

/** 第一个结束时间不早于 [fromMs] 的片段下标。 */
private fun studioFirstVisible(clips: List<StudioClip>, fromMs: Float): Int {
    var lo = 0
    var hi = clips.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (clips[mid].endMs < fromMs) lo = mid + 1 else hi = mid
    }
    return lo
}

// ---------------------------------------------------------------------- 开场

/**
 * 开场扫描：橙色扫描线先从左向右扫过，扫出来的是 ZMusic；
 * 再从右向左扫回来，扫出来的是当前登录用户名。没有用户名就只扫右边这一趟。
 */
private fun DrawScope.drawStudioIntro(
    t: Float,
    brand: String,
    userName: String,
    measurer: TextMeasurer,
    alpha: Float,
) {
    if (alpha <= 0.004f || brand.isEmpty()) return
    val w = size.width
    val h = size.height
    val frame = (t * 24f).toInt()

    fun styleOf(px: Float) = TextStyle(
        color = Color.White,
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = px.toSp(),
        letterSpacing = (px * 0.045f).toSp(),
    )

    fun fit(text: String, px: Float): TextLayoutResult {
        val layout = measurer.measure(text, styleOf(px))
        val limit = w * 0.78f
        val width = layout.size.width.toFloat()
        if (width <= limit) return layout
        return measurer.measure(text, styleOf(px * limit / width))
    }

    val brandLayout = fit(brand, h * 0.088f)
    val nameLayout = if (userName.isNotEmpty()) fit(userName, h * 0.062f) else null
    val brandW = brandLayout.size.width.toFloat()
    val brandH = brandLayout.size.height.toFloat()
    val nameW = nameLayout?.size?.width?.toFloat() ?: 0f
    val nameH = nameLayout?.size?.height?.toFloat() ?: 0f
    val gap = if (nameLayout != null) h * 0.02f else 0f
    val blockH = brandH + gap + nameH
    val brandTop = h * 0.46f - blockH / 2f
    val brandLeft = (w - brandW) / 2f
    val nameTop = brandTop + brandH + gap
    val nameLeft = (w - nameW) / 2f
    val brandMidY = brandTop + brandH / 2f
    val nameMidY = if (nameLayout != null) nameTop + nameH / 2f else brandMidY

    for (i in 0 until 7) {
        val r1 = studioHash01(i * 131 + frame * 17)
        val r2 = studioHash01(i * 71 + frame * 29 + 5)
        val barY = h * (0.24f + 0.48f * r1)
        val barX = w * (0.28f + 0.30f * r2)
        val barW = w * (0.06f + 0.16f * studioHash01(i * 17 + frame))
        drawRect(
            color = Color.White.copy(alpha = 0.05f + 0.06f * r2),
            topLeft = Offset(barX, barY),
            size = Size(barW, h * 0.012f),
        )
    }

    val barGroupRight = brandLeft - h * 0.035f
    val railH = brandH * 1.05f
    for (i in 0 until 5) {
        val bx = barGroupRight - (i + 1) * h * 0.016f
        val flick = 0.55f + 0.45f * studioHash01(i * 13 + frame * 7)
        drawRect(
            color = Color.White.copy(alpha = (0.10f + 0.10f * i) * flick),
            topLeft = Offset(bx, brandTop - railH * 0.02f),
            size = Size(h * 0.007f, railH),
        )
        var dotY = brandTop
        var k = 0
        while (dotY < brandTop + railH - h * 0.01f) {
            if (studioHash01(i * 977 + k * 31 + frame) > 0.55f) {
                drawRect(
                    color = Color.White.copy(alpha = 0.35f * flick),
                    topLeft = Offset(bx, dotY),
                    size = Size(h * 0.007f, h * 0.006f),
                )
            }
            dotY += h * 0.012f
            k++
        }
    }

    val leftX = w * 0.07f
    val rightX = w * 0.93f
    val rightP = ((t - StudioScanRightStart) / (StudioScanRightEnd - StudioScanRightStart)).coerceIn(0f, 1f)
    val scanRightX = lerp(leftX, rightX, studioSmooth(rightP))
    val brandCut = if (t >= StudioScanRightEnd) brandLeft + brandW else scanRightX
    if (brandCut > brandLeft) {
        clipRect(brandLeft, brandTop, min(brandLeft + brandW, brandCut), brandTop + brandH) {
            drawText(brandLayout, topLeft = Offset(brandLeft, brandTop), alpha = alpha)
        }
    }

    val hasName = nameLayout != null
    val leftP = ((t - StudioScanLeftStart) / (StudioScanLeftEnd - StudioScanLeftStart)).coerceIn(0f, 1f)
    val scanLeftX = lerp(rightX, leftX, studioSmooth(leftP))
    if (nameLayout != null && t >= StudioScanLeftStart) {
        val nameRight = nameLeft + nameW
        val visibleLeft = max(nameLeft, scanLeftX)
        if (visibleLeft < nameRight) {
            clipRect(visibleLeft, nameTop, nameRight, nameTop + nameH) {
                drawText(nameLayout, topLeft = Offset(nameLeft, nameTop), alpha = alpha)
            }
        }
    }

    drawRect(
        brush = Brush.radialGradient(
            0f to Color(0x00000000),
            0.55f to Color(0x99000000),
            1f to Color(0xFF000000),
            center = Offset(w / 2f, h * 0.46f),
            radius = max(w, h) * 0.62f,
        ),
        size = size,
    )

    val yShift = if (!hasName) {
        0f
    } else {
        studioSmooth(((t - StudioScanRightEnd) / (StudioScanLeftStart - StudioScanRightEnd)).coerceIn(0f, 1f))
    }
    val cursorH = h * 0.15f
    val cursorW = h * 0.012f
    val cursorX = if (t < StudioScanLeftStart || !hasName) scanRightX else scanLeftX
    val cursorY = lerp(brandMidY, nameMidY, yShift) - cursorH / 2f
    val cursorAlpha = when {
        t < StudioScanRightStart -> (t / StudioScanRightStart).coerceIn(0f, 1f)
        !hasName && t > StudioScanRightEnd -> 1f - ((t - StudioScanRightEnd) / 0.28f).coerceIn(0f, 1f)
        hasName && t > StudioScanLeftEnd -> 1f - ((t - StudioScanLeftEnd) / 0.28f).coerceIn(0f, 1f)
        else -> 1f
    } * alpha
    if (cursorAlpha > 0.01f) {
        drawRoundRect(
            color = StudioCursor.copy(alpha = 0.22f * cursorAlpha),
            topLeft = Offset(cursorX - cursorW * 1.4f, cursorY - cursorW),
            size = Size(cursorW * 3.8f, cursorH + cursorW * 2f),
            cornerRadius = CornerRadius(cursorW * 2f, cursorW * 2f),
        )
        drawRoundRect(
            color = StudioCursor.copy(alpha = cursorAlpha),
            topLeft = Offset(cursorX, cursorY),
            size = Size(cursorW, cursorH),
            cornerRadius = CornerRadius(cursorW * 0.45f, cursorW * 0.45f),
        )
    }
}

private fun studioSmooth(p: Float): Float {
    val x = p.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun studioHash01(seed: Int): Float {
    var x = seed * 0x9E3779B1.toInt()
    x = x xor (x ushr 15)
    x *= 0x85EBCA6B.toInt()
    x = x xor (x ushr 13)
    return (x and 0xFFFFFF) / 0xFFFFFF.toFloat()
}

// ---------------------------------------------------------------------- 封面卡片

@Composable
private fun StudioCoverCard(
    track: TrackRow,
    cover: ImageBitmap?,
    analyzing: Boolean,
    progress: Float,
    failed: Boolean,
    lifetime: Float,
    cardWidth: Dp,
    modifier: Modifier = Modifier,
) {
    Column(modifier.width(cardWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(StudioCard),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.artists.ifBlank { "ZMusic" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            color = StudioMeta,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Medium,
                            fontSize = 9.sp,
                            letterSpacing = 0.6.sp,
                        ),
                    )
                    Text(
                        text = track.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            color = Color.White,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        ),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(13.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Z",
                            style = TextStyle(
                                color = StudioInk,
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Black,
                                fontSize = 9.sp,
                            ),
                        )
                    }
                    Text(
                        text = "ZMusic",
                        modifier = Modifier.padding(start = 5.dp),
                        style = TextStyle(
                            color = Color.White,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Black,
                            fontSize = 10.sp,
                            letterSpacing = 0.4.sp,
                        ),
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(cardWidth)
                    .background(Color(0xFF15181D)),
            ) {
                if (cover != null) {
                    Image(
                        bitmap = cover,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }
        Text(
            text = "《${track.name}》",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp),
            style = TextStyle(
                color = Color.White,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 22.sp,
                letterSpacing = 1.sp,
                shadow = Shadow(Color(0xE6000000), Offset.Zero, 12f),
            ),
        )
        Text(
            text = when {
                failed -> "这个音频拆不开"
                analyzing && progress > 0.01f -> "正在拆解音频 ${(progress * 100f).roundToInt()}%"
                analyzing -> "正在拆解音频"
                else -> "已拆成片段"
            },
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
            style = TextStyle(
                color = StudioMeta,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
                shadow = Shadow(Color(0xE6000000), Offset.Zero, 8f),
            ),
        )
        Box(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.16f)),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(lifetime.coerceIn(0f, 1f))
                    .background(StudioCursor),
            )
        }
    }
}
