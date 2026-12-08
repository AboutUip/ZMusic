@file:Suppress("UnusedBoxWithConstraintsScope")

package com.kite.zmusic.ui.player

import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.LrcLine
import com.kite.zmusic.data.LyricWord
import com.kite.zmusic.data.PlaybackChromeMode
import com.kite.zmusic.data.PlayerDisplayPrefs
import com.kite.zmusic.data.TrackArtist
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.isEmptyLyricFiller
import com.kite.zmusic.data.karaokeWords
import com.kite.zmusic.i18n.t
import com.kite.zmusic.playback.PlaybackMode
import com.kite.zmusic.ui.artist.portraitArtistTokens
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.icons.ZIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val DreamTitleSp = 17f
internal const val DreamTimeAlpha = 0.55f
internal const val DreamTrackOnAlpha = 0.9f
internal const val DreamTrackOffAlpha = 0.3f
/** 封面铺满屏宽，按 1080 宽解码才不糊。 */
internal const val DreamCoverMaxPx = 1080

private const val DreamArtistSp = 14f
private const val DreamTimeSp = 11f
private const val DreamPreludeMs = 2_500L
private const val DreamInterludeMs = 5_000L
private const val DreamInterludeHoldMs = 400L
private const val DreamDotsPopMs = 460L
private const val DreamEmphasisMs = 1_000L
private const val DreamEmphasisMaxChars = 14
private const val DreamStaggerMs = 45L
private const val DreamStaggerMaxRows = 6
private const val DreamBrowseIdleMs = 2_600L
private const val DreamSampleGrid = 24

private val DreamInkOnLight = Color(0xFF0E0E10)
private val DreamFlipSpring = spring<Float>(dampingRatio = 1f, stiffness = 210f)
private val DreamScrollSpring = spring<Float>(dampingRatio = 0.9f, stiffness = 170f)
private val DreamReturnSpring = spring<Float>(dampingRatio = 1f, stiffness = 120f)
private val DreamColorSpec = tween<Color>(durationMillis = 700, easing = FastOutSlowInEasing)
private val DreamToneSpec = tween<Float>(durationMillis = 700, easing = FastOutSlowInEasing)

/** 梦境取色：底色接封面下沿，两团光取自封面左右半边。 */
@Immutable
internal data class DreamPalette(
    val base: Color,
    val glowA: Color,
    val glowB: Color,
    /** 浅底深字。 */
    val light: Boolean,
    /** 封面顶部够亮，封面页状态栏要用深色图标。 */
    val topLight: Boolean,
) {
    /** 必须与 [dreamInks] 在两端给出的歌名色一致，飞层落点才不跳色。 */
    val title: Color get() = if (light) DreamInkOnLight.copy(alpha = 0.92f) else Color.White

    companion object {
        val Fallback = DreamPalette(
            base = Color(0xFFC3CCD5),
            glowA = Color(0xFFD8E0E8),
            glowB = Color(0xFFAEB9C5),
            light = true,
            topLight = true,
        )
    }
}

private val DreamPaletteCache = LruCache<String, DreamPalette>(32)

@Volatile
private var lastDreamPalette: DreamPalette = DreamPalette.Fallback

/**
 * [cover] 换歌时会先留着上一首的图，所以只在拿到新位图时取色，
 * 否则会把旧封面的颜色记到新地址上。
 */
@Composable
internal fun rememberDreamPalette(cover: ImageBitmap?, coverKey: String?): DreamPalette {
    var palette by remember {
        mutableStateOf(coverKey?.let { DreamPaletteCache.get(it) } ?: lastDreamPalette)
    }
    val seen = remember { arrayOfNulls<ImageBitmap>(1) }
    LaunchedEffect(cover, coverKey) {
        val key = coverKey.orEmpty()
        if (key.isNotEmpty()) {
            DreamPaletteCache.get(key)?.let { hit ->
                seen[0] = cover
                palette = hit
                lastDreamPalette = hit
                return@LaunchedEffect
            }
        }
        val img = cover ?: return@LaunchedEffect
        if (img === seen[0]) return@LaunchedEffect
        seen[0] = img
        val next = withContext(Dispatchers.Default) {
            runCatching { dreamPaletteOf(img) }.getOrNull()
        } ?: return@LaunchedEffect
        if (key.isNotEmpty()) DreamPaletteCache.put(key, next)
        palette = next
        lastDreamPalette = next
    }
    return palette
}

private fun dreamPaletteOf(image: ImageBitmap): DreamPalette? {
    val raw = image.asAndroidBitmap()
    if (raw.isRecycled || raw.width < 2 || raw.height < 2) return null
    val soft = if (raw.config == Bitmap.Config.HARDWARE) {
        raw.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else {
        raw
    }
    val n = DreamSampleGrid
    val tiny = Bitmap.createScaledBitmap(soft, n, n, true)
    val px = IntArray(n * n)
    tiny.getPixels(px, 0, n, 0, 0, n, n)
    if (tiny !== soft) tiny.recycle()
    if (soft !== raw) soft.recycle()
    fun avg(x0: Int, y0: Int, x1: Int, y1: Int): FloatArray {
        var r = 0f
        var g = 0f
        var b = 0f
        var c = 0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val v = px[y * n + x]
                r += (v shr 16 and 0xFF) / 255f
                g += (v shr 8 and 0xFF) / 255f
                b += (v and 0xFF) / 255f
                c++
            }
        }
        val d = c.coerceAtLeast(1).toFloat()
        return floatArrayOf(r / d, g / d, b / d)
    }
    val bottom = avg(0, n - 5, n, n)
    val all = avg(0, 0, n, n)
    val top = avg(0, 0, n, 4)
    val left = avg(0, 0, n / 2, n)
    val right = avg(n / 2, 0, n, n)
    val seed = FloatArray(3) { lerp(bottom[it], all[it], 0.3f) }
    val light = dreamHsl(seed)[2] >= 0.42f
    return DreamPalette(
        base = dreamTone(seed, light, 0f),
        glowA = dreamTone(left, light, 0.06f),
        glowB = dreamTone(right, light, -0.05f),
        light = light,
        topLight = ColorUtils.calculateLuminance(dreamArgb(top)) > 0.4,
    )
}

private fun dreamArgb(rgb: FloatArray): Int = android.graphics.Color.rgb(
    (rgb[0] * 255f).roundToInt().coerceIn(0, 255),
    (rgb[1] * 255f).roundToInt().coerceIn(0, 255),
    (rgb[2] * 255f).roundToInt().coerceIn(0, 255),
)

private fun dreamHsl(rgb: FloatArray): FloatArray {
    val out = FloatArray(3)
    ColorUtils.colorToHSL(dreamArgb(rgb), out)
    return out
}

private fun dreamTone(rgb: FloatArray, light: Boolean, shift: Float): Color {
    val hsl = dreamHsl(rgb)
    val s = hsl[1].coerceAtMost(if (light) 0.5f else 0.55f)
    val l = if (light) {
        (hsl[2] * 0.55f + 0.38f).coerceIn(0.66f, 0.86f)
    } else {
        (hsl[2] * 0.6f + 0.08f).coerceIn(0.12f, 0.28f)
    }
    return Color.hsl(hsl[0], s, (l + shift).coerceIn(0.04f, 0.94f))
}

/** 取色底 + 两团慢慢漂的光；只在播放时走帧。 */
@Composable
internal fun DreamBackdrop(
    palette: DreamPalette,
    moving: Boolean,
    modifier: Modifier = Modifier,
) {
    val base by animateColorAsState(palette.base, DreamColorSpec, label = "dreamBase")
    val glowA by animateColorAsState(palette.glowA, DreamColorSpec, label = "dreamGlowA")
    val glowB by animateColorAsState(palette.glowB, DreamColorSpec, label = "dreamGlowB")
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(moving) {
        if (!moving) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            clock.floatValue += (now - last).coerceIn(0L, 64L) / 1000f
            last = now
        }
    }
    Canvas(modifier) {
        val t = clock.floatValue
        drawRect(base)
        val span = max(size.width, size.height)
        val a = Offset(
            size.width * (0.22f + 0.10f * sin(t * 0.13f)),
            size.height * (0.34f + 0.07f * cos(t * 0.11f)),
        )
        val ra = span * 0.55f
        drawCircle(
            Brush.radialGradient(listOf(glowA.copy(alpha = 0.6f), glowA.copy(alpha = 0f)), a, ra),
            ra,
            a,
        )
        val b = Offset(
            size.width * (0.80f + 0.08f * cos(t * 0.12f)),
            size.height * (0.70f + 0.08f * sin(t * 0.15f)),
        )
        val rb = span * 0.5f
        drawCircle(
            Brush.radialGradient(listOf(glowB.copy(alpha = 0.55f), glowB.copy(alpha = 0f)), b, rb),
            rb,
            b,
        )
    }
}

@Immutable
private data class DreamInks(
    val title: Color,
    val artist: Color,
    val control: Color,
    val secondary: Color,
    val chipFill: Color,
    val chipGlyph: Color,
    val photoFill: Color,
    val photoGlyph: Color,
    val time: Color,
    val trackOn: Color,
    val trackOff: Color,
    val lyricOn: Color,
    val lyricOff: Color,
    val subOn: Color,
    val glow: Color,
    val placeholder: Color,
)

private fun dreamInks(lightT: Float): DreamInks {
    val ink = lerp(Color.White, DreamInkOnLight, lightT)
    fun a(v: Float) = ink.copy(alpha = v)
    return DreamInks(
        title = a(lerp(1f, 0.92f, lightT)),
        artist = a(lerp(0.62f, 0.5f, lightT)),
        control = ink,
        secondary = a(lerp(0.82f, 0.74f, lightT)),
        chipFill = a(lerp(0.2f, 0.5f, lightT)),
        chipGlyph = Color.White,
        photoFill = Color.White.copy(alpha = lerp(0.2f, 0.82f, lightT)),
        photoGlyph = lerp(Color.White, DreamInkOnLight.copy(alpha = 0.72f), lightT),
        time = a(DreamTimeAlpha),
        trackOn = a(DreamTrackOnAlpha),
        trackOff = a(DreamTrackOffAlpha),
        lyricOn = ink,
        lyricOff = a(lerp(0.32f, 0.26f, lightT)),
        subOn = a(lerp(0.72f, 0.62f, lightT)),
        glow = a(lerp(0.55f, 0.3f, lightT)),
        placeholder = a(0.08f),
    )
}

/** 以 480 宽设计稿为单位 u；封面页 C 和歌词页 L 两套落点。 */
private class DreamGeometry(
    val w: Float,
    val h: Float,
    statusTop: Float,
    navBottom: Float,
) {
    val u = min(w / 480f, h / 1000f)
    private val coverSide = min(w, h * 0.47f)
    val coverRect = Rect((w - coverSide) / 2f, 0f, (w + coverSide) / 2f, coverSide)
    val side = 42f * u
    val titleW = (w - 178f * u).coerceAtLeast(w * 0.4f)
    val blockC = coverSide + 84f * u
    val chip = 34f * u
    val chipY = coverSide + 82f * u
    val starX = w - 111f * u
    val moreX = w - 61f * u
    val photoX = w - 63f * u
    val photoY = coverSide + 25f * u
    val progressC = coverSide + 149f * u
    val timesC = coverSide + 178f * u
    private val navGap = max(navBottom, 28f * u)
    val rowC = h - navGap - 75f * u
    val transportC = timesC + 0.44f * (rowC - timesC)
    val thumb = Rect(28f * u, statusTop + 24f * u, 101f * u, statusTop + 97f * u)
    val blockL = thumb.center.y
    val titleLeftL = 115f * u
    val rowL = rowC + 12f * u
    val transportL = rowL - 96f * u
    val timesL = rowL - 162f * u
    val progressL = rowL - 191f * u
    val moreLY = progressL - 68f * u
    val lyricTop = thumb.bottom + 6f * u
    val lyricBottom = progressL - 40f * u
    val lyricAnchor = 63f * u
    val lyricLeft = 30f * u
    val lyricRight = 30f * u
    val transportGap = min(0.236f * w, 150f * u)
    val rowGap = min(0.269f * w, 170f * u)
    val playC = 80f * u
    val skipC = 72f * u
    val transportScaleL = 66f / 80f
    val rowIcon = 30f * u
    val trackH = 7.5f * u
}

private fun Modifier.dreamPlace(rect: Rect): Modifier = this
    .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
    .layout { measurable, _ ->
        val w = rect.width.roundToInt().coerceAtLeast(0)
        val h = rect.height.roundToInt().coerceAtLeast(0)
        val placeable = measurable.measure(Constraints.fixed(w, h))
        layout(w, h) { placeable.place(0, 0) }
    }

private fun Modifier.dreamCenter(cx: Float, cy: Float, box: Float): Modifier =
    dreamPlace(Rect(cx - box / 2f, cy - box / 2f, cx + box / 2f, cy + box / 2f))

private fun dreamEaseOut(x: Float): Float {
    val v = 1f - x.coerceIn(0f, 1f)
    return 1f - v * v * v
}

private fun dreamEaseIn(x: Float): Float {
    val v = x.coerceIn(0f, 1f)
    return v * v
}

/**
 * 竖屏梦境：封面铺满上半屏、底边融进取色背景；点歌词键封面缩成左上角缩略图，下面是逐字歌词。
 * 布局按参考视频 480 宽设计稿换算。
 */
@Composable
internal fun PortraitDreamBody(
    track: TrackRow,
    cover: ImageBitmap?,
    palette: DreamPalette,
    lines: List<LrcLine>,
    lyricCompanions: List<LrcLine?>,
    lyricsOnTrack: Boolean,
    positionMs: Long,
    seekPositionMs: Long,
    durationMs: Long,
    lyricsExpanded: Boolean,
    onOpenLyrics: () -> Unit,
    onCollapseLyrics: () -> Unit,
    playWhenReady: Boolean,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    playbackMode: PlaybackMode,
    onCyclePlaybackMode: () -> Unit,
    trackLiked: Boolean,
    onToggleLike: () -> Unit,
    sliderDragging: Boolean,
    sliderValue: Float,
    onSliderDragStart: () -> Unit,
    onSliderChange: (Float) -> Unit,
    onSliderDragEnd: (Float) -> Unit,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
    onOpenArtist: (TrackArtist) -> Unit,
    dismissSwipeThresholdPx: Float,
    sheets: PortraitPlayerSheetChrome,
    displayPrefs: PlayerDisplayPrefs,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as ZMusicApplication
    val playbackChrome by app.playbackChromeStore.mode.collectAsStateWithLifecycle()
    val islandGestures = playbackChrome == PlaybackChromeMode.Island
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val flip = remember { Animatable(if (lyricsExpanded) 1f else 0f) }
    LaunchedEffect(lyricsExpanded) {
        flip.animateTo(if (lyricsExpanded) 1f else 0f, DreamFlipSpring)
    }
    val lightT by animateFloatAsState(
        targetValue = if (palette.light) 1f else 0f,
        animationSpec = DreamToneSpec,
        label = "dreamTone",
    )
    val inks = dreamInks(lightT)
    val artist = remember(track) { track.portraitArtistTokens().firstOrNull() }
    val shownPos = if (sliderDragging) sliderValue.toLong() else seekPositionMs
    val fraction = if (durationMs > 0L) {
        (shownPos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val swipeDown = when {
        sheets.commentsOpen -> sheets.onCloseComments
        sheets.settingsOpen -> sheets.onCloseSettings
        sheets.scoreOpen -> sheets.onCloseScore
        sheets.qualityOpen -> sheets.onCloseQuality
        sheets.shareOpen -> sheets.onCloseShare
        islandGestures -> sheets.onOpenWiki
        else -> onDismiss
    }
    val swipeUp = when {
        lyricsExpanded || sheets.panelHold -> null
        islandGestures -> onDismiss
        else -> sheets.onOpenWiki
    }
    PluginSurfaceSlot(id = "stage/portrait.dream", modifier = modifier) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .nowPlayingBlankGestures(
                dismissThresholdPx = dismissSwipeThresholdPx,
                onTap = null,
                onSwipeDown = swipeDown,
                onSwipeUp = swipeUp,
            ),
    ) {
        val maxW = constraints.maxWidth
        val maxH = constraints.maxHeight
        val geo = remember(maxW, maxH, statusTop, navBottom, density) {
            with(density) {
                DreamGeometry(maxW.toFloat(), maxH.toFloat(), statusTop.toPx(), navBottom.toPx())
            }
        }
        val flipT = flip.value
        val chipA = (1f - flipT / 0.4f).coerceIn(0f, 1f)
        val moreLA = ((flipT - 0.6f) / 0.4f).coerceIn(0f, 1f)
        val lyricA = ((flipT - 0.55f) / 0.45f).coerceIn(0f, 1f)
        val cx = geo.w / 2f

        PluginSurfaceSlot(
            id = "component/portrait.dream.cover",
            modifier = Modifier
                .fillMaxSize()
                .playerExpandHideExtra(),
        ) {
        DreamCover(
            cover = cover,
            rect = lerpRect(geo.coverRect, geo.thumb, flipT),
            corner = 7f * geo.u * flipT,
            fade = 1f - flipT,
            placeholder = inks.placeholder,
            modifier = Modifier.fillMaxSize(),
        )
        }
        if (flipT < 0.5f) {
            Box(
                Modifier
                    .dreamPlace(geo.coverRect)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOpenLyrics,
                    ),
            )
        } else {
            Box(
                Modifier
                    .dreamPlace(
                        Rect(geo.thumb.left, geo.thumb.top, geo.w - geo.lyricRight, geo.thumb.bottom),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onCollapseLyrics,
                    ),
            )
        }

        if (flipT > 0.001f || lyricsExpanded) {
            PluginSurfaceSlot(
                id = "component/portrait.dream.lyrics",
                modifier = Modifier
                    .dreamPlace(Rect(0f, geo.lyricTop, geo.w, geo.lyricBottom))
                    .graphicsLayer {
                        alpha = lyricA
                        translationY = (1f - lyricA) * 28f * geo.u
                    }
                    .playerExpandHideExtra(),
            ) {
            DreamLyricsPane(
                lines = if (lyricsOnTrack) lines else emptyList(),
                companions = if (lyricsOnTrack) lyricCompanions else emptyList(),
                othersShowCompanion = displayPrefs.dreamShowTranslation,
                positionMs = positionMs,
                durationMs = durationMs,
                tracking = isPlaying && !sliderDragging,
                inks = inks,
                geo = geo,
                fontScale = displayPrefs.dreamLyricScale,
                onSeekLine = { ms ->
                    onSeek(ms)
                    if (displayPrefs.dreamLyricTapAutoPlay && !playWhenReady) onTogglePlay()
                },
                modifier = Modifier.fillMaxSize(),
            )
            }
        }

        val showArtist = displayPrefs.dreamArtistVisible
        val titleSp = DreamTitleSp * displayPrefs.dreamTitleScale
        val artistSp = DreamArtistSp * displayPrefs.dreamArtistScale
        val titleLine = with(density) { (titleSp * 1.25f).sp.toPx() }
        val artistLine = with(density) { (artistSp * 1.3f).sp.toPx() }
        val blockGap = if (showArtist) 3f * geo.u else 0f
        val blockH = titleLine + blockGap + if (showArtist) artistLine else 0f
        val blockLeft = lerp(geo.side, geo.titleLeftL, flipT)
        val blockTop = lerp(geo.blockC, geo.blockL, flipT) - blockH / 2f
        Column(
            Modifier
                .offset { IntOffset(blockLeft.roundToInt(), blockTop.roundToInt()) }
                .width(with(density) { geo.titleW.toDp() }),
        ) {
            Text(
                text = track.name.ifBlank { t("未知歌曲") },
                style = TextStyle(
                    color = inks.title,
                    fontSize = titleSp.sp,
                    lineHeight = (titleSp * 1.25f).sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .playerExpandAnchor(PlayerExpandSlot.FullTitle)
                    .playerExpandHideFull(),
            )
            if (showArtist) {
            Spacer(Modifier.height(with(density) { blockGap.toDp() }))
            Text(
                text = track.artists,
                style = TextStyle(
                    color = inks.artist,
                    fontSize = artistSp.sp,
                    lineHeight = (artistSp * 1.3f).sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .playerExpandHideExtra()
                    .then(
                        if (artist != null) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onOpenArtist(artist) }
                        } else {
                            Modifier
                        },
                    ),
            )
            }
        }

        if (chipA > 0.001f) {
            DreamChip(
                icon = ZIcons.PhotoLibrary,
                fill = inks.photoFill,
                tint = inks.photoGlyph,
                glyphPx = geo.chip * 0.56f,
                enabled = chipA > 0.5f,
                onClick = { sheets.onOpenShare?.invoke() },
                modifier = Modifier
                    .dreamCenter(geo.photoX, geo.photoY, geo.chip)
                    .graphicsLayer { alpha = chipA }
                    .playerExpandHideExtra(),
            )
            DreamChip(
                icon = if (trackLiked) ZIcons.Star else ZIcons.StarOutline,
                fill = inks.chipFill,
                tint = inks.chipGlyph,
                glyphPx = geo.chip * 0.6f,
                enabled = chipA > 0.5f,
                onClick = onToggleLike,
                modifier = Modifier
                    .dreamCenter(geo.starX, geo.chipY, geo.chip)
                    .graphicsLayer { alpha = chipA }
                    .playerExpandHideExtra(),
            )
            DreamChip(
                icon = ZIcons.MoreHoriz,
                fill = inks.chipFill,
                tint = inks.chipGlyph,
                glyphPx = geo.chip * 0.62f,
                enabled = chipA > 0.5f,
                onClick = { sheets.onOpenMore?.invoke() },
                modifier = Modifier
                    .dreamCenter(geo.moreX, geo.chipY, geo.chip)
                    .graphicsLayer { alpha = chipA }
                    .playerExpandHideExtra(),
            )
        }
        if (moreLA > 0.001f) {
            DreamChip(
                icon = ZIcons.MoreHoriz,
                fill = inks.chipFill,
                tint = inks.chipGlyph,
                glyphPx = geo.chip * 0.62f,
                enabled = moreLA > 0.5f,
                onClick = { sheets.onOpenMore?.invoke() },
                modifier = Modifier
                    .dreamCenter(geo.moreX, geo.moreLY, geo.chip)
                    .graphicsLayer { alpha = moreLA }
                    .playerExpandHideExtra(),
            )
        }

        val barY = lerp(geo.progressC, geo.progressL, flipT)
        val touchH = 30f * geo.u
        PluginSurfaceSlot(
            id = "component/portrait.dream.progress",
            modifier = Modifier
                .dreamPlace(Rect(geo.side, barY - touchH / 2f, geo.w - geo.side, barY + touchH / 2f))
                .playerExpandHideFull(),
        ) {
        DreamProgress(
            fraction = fraction,
            dragging = sliderDragging,
            on = inks.trackOn,
            off = inks.trackOff,
            trackPx = geo.trackH,
            durationMs = durationMs,
            onDragStart = onSliderDragStart,
            onDrag = onSliderChange,
            onDragEnd = onSliderDragEnd,
            onTapSeek = onSeek,
            modifier = Modifier.fillMaxSize(),
        )
        }
        val timesY = lerp(geo.timesC, geo.timesL, flipT)
        val timeH = with(density) { 14.sp.toPx() }
        val timeStyle = TextStyle(
            color = inks.time,
            fontSize = DreamTimeSp.sp,
            lineHeight = 14.sp,
            letterSpacing = 0.3.sp,
            fontWeight = FontWeight.Normal,
        )
        Row(
            Modifier.dreamPlace(Rect(geo.side, timesY - timeH / 2f, geo.w - geo.side, timesY + timeH / 2f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatTimeMs(shownPos),
                style = timeStyle,
                modifier = Modifier
                    .playerExpandAnchor(PlayerExpandSlot.FullElapsedTime)
                    .playerExpandHideFull(),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = formatTimeMs(durationMs),
                style = timeStyle.copy(textAlign = TextAlign.End),
                modifier = Modifier
                    .playerExpandAnchor(PlayerExpandSlot.FullDurationTime)
                    .playerExpandHideFull(),
            )
        }

        val trY = lerp(geo.transportC, geo.transportL, flipT)
        val trScale = lerp(1f, geo.transportScaleL, flipT)
        DreamGlyphButton(
            icon = ZIcons.SkipPrevious,
            tint = inks.control,
            iconPx = geo.skipC,
            onClick = onSkipPrev,
            modifier = Modifier
                .dreamCenter(cx - geo.transportGap, trY, geo.skipC * 1.25f)
                .graphicsLayer {
                    scaleX = trScale
                    scaleY = trScale
                }
                .playerExpandHideExtra(),
        )
        DreamGlyphButton(
            icon = if (playWhenReady) ZIcons.Pause else ZIcons.Play,
            tint = inks.control,
            iconPx = geo.playC,
            onClick = onTogglePlay,
            modifier = Modifier
                .dreamCenter(cx, trY, geo.playC * 1.25f)
                .graphicsLayer {
                    scaleX = trScale
                    scaleY = trScale
                }
                .playerExpandHideFull(),
        )
        // 飞层播放键是 36dp 盒子里 22dp 的图标，落点盒按同比例放大才能对上真图标。
        Box(
            Modifier
                .dreamCenter(cx, trY, geo.playC * 36f / 22f)
                .graphicsLayer {
                    scaleX = trScale
                    scaleY = trScale
                }
                .playerExpandAnchor(PlayerExpandSlot.FullPlay),
        )
        DreamGlyphButton(
            icon = ZIcons.SkipNext,
            tint = inks.control,
            iconPx = geo.skipC,
            onClick = onSkipNext,
            modifier = Modifier
                .dreamCenter(cx + geo.transportGap, trY, geo.skipC * 1.25f)
                .graphicsLayer {
                    scaleX = trScale
                    scaleY = trScale
                }
                .playerExpandHideExtra(),
        )

        val rowY = lerp(geo.rowC, geo.rowL, flipT)
        val rowBox = geo.rowIcon * 1.6f
        DreamGlyphButton(
            icon = when (playbackMode) {
                PlaybackMode.ORDER -> ZIcons.Repeat
                PlaybackMode.REPEAT_ONE -> ZIcons.RepeatOne
                PlaybackMode.SHUFFLE -> ZIcons.Shuffle
            },
            tint = inks.secondary,
            iconPx = geo.rowIcon,
            onClick = onCyclePlaybackMode,
            modifier = Modifier
                .dreamCenter(cx - geo.rowGap, rowY, rowBox)
                .playerExpandHideExtra(),
        )
        DreamGlyphButton(
            icon = ZIcons.MicExternal,
            tint = inks.secondary,
            iconPx = geo.rowIcon,
            onClick = { sheets.onOpenComments?.invoke() },
            modifier = Modifier
                .dreamCenter(cx, rowY, rowBox)
                .playerExpandHideExtra(),
        )
        DreamGlyphButton(
            icon = if (lyricsExpanded) ZIcons.Subtitles else ZIcons.SubtitlesOutline,
            tint = inks.secondary,
            iconPx = geo.rowIcon,
            onClick = { if (lyricsExpanded) onCollapseLyrics() else onOpenLyrics() },
            modifier = Modifier
                .dreamCenter(cx + geo.rowGap, rowY, rowBox)
                .playerExpandHideExtra(),
        )

        val activity = LocalActivity.current
        val rotationLock = com.kite.zmusic.ui.orientation.LocalSessionRotationLock.current
        val rotationLocked = com.kite.zmusic.ui.orientation.SessionRotationLockStore.locked
        val systemAutoRotate =
            com.kite.zmusic.ui.orientation.rememberSystemAutoRotateEnabled()
        val coverTint = if (palette.topLight) {
            DreamInkOnLight.copy(alpha = 0.92f)
        } else {
            Color.White
        }
        NowPlayingRotationLockButton(
            locked = rotationLocked,
            forceToLandscape = if (systemAutoRotate) null else true,
            chromeBackground = false,
            tint = lerp(coverTint, inks.control, flipT),
            onClick = {
                if (systemAutoRotate) {
                    rotationLock.toggle(activity)
                } else {
                    rotationLock.forceOrientation(activity, landscape = true)
                }
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End),
                )
                .padding(top = 6.dp, end = 16.dp)
                .zIndex(6f),
        )
    }
    }
}

@Composable
private fun DreamCover(
    cover: ImageBitmap?,
    rect: Rect,
    corner: Float,
    fade: Float,
    placeholder: Color,
    modifier: Modifier = Modifier,
) {
    var shown by remember { mutableStateOf(cover) }
    var leaving by remember { mutableStateOf<ImageBitmap?>(null) }
    val swap = remember { Animatable(1f) }
    LaunchedEffect(cover) {
        if (cover == null || cover === shown) return@LaunchedEffect
        leaving = shown
        shown = cover
        swap.snapTo(0f)
        swap.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
        leaving = null
    }
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        if (rect.width < 1f || rect.height < 1f) return@Canvas
        val clip = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(corner))) }
        clipPath(clip) {
            val back = leaving
            val front = shown
            if (front == null) drawRect(placeholder, rect.topLeft, rect.size)
            if (back != null) drawDreamImage(back, rect, 1f)
            if (front != null) drawDreamImage(front, rect, if (back != null) swap.value else 1f)
        }
        if (fade > 0.001f) {
            val fadeTop = rect.bottom - rect.height * 0.26f
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Black, Color.Black.copy(alpha = 1f - fade)),
                    startY = fadeTop,
                    endY = rect.bottom,
                ),
                topLeft = Offset(rect.left, fadeTop),
                size = Size(rect.width, rect.bottom - fadeTop),
                blendMode = BlendMode.DstIn,
            )
        }
    }
}

private fun DrawScope.drawDreamImage(img: ImageBitmap, rect: Rect, alpha: Float) {
    val side = min(img.width, img.height)
    if (side <= 0) return
    drawImage(
        image = img,
        srcOffset = IntOffset((img.width - side) / 2, (img.height - side) / 2),
        srcSize = IntSize(side, side),
        dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
        dstSize = IntSize(
            rect.width.roundToInt().coerceAtLeast(1),
            rect.height.roundToInt().coerceAtLeast(1),
        ),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}

@Composable
private fun DreamChip(
    icon: ImageVector,
    fill: Color,
    tint: Color,
    glyphPx: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val density = LocalDensity.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(if (pressed) 80 else 260),
        label = "dreamChipPress",
    )
    Box(
        modifier
            .graphicsLayer {
                val s = 1f - 0.08f * press
                scaleX = s
                scaleY = s
            }
            .drawBehind { drawCircle(fill) }
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(with(density) { glyphPx.toDp() }),
        )
    }
}

@Composable
private fun DreamGlyphButton(
    icon: ImageVector,
    tint: Color,
    iconPx: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val density = LocalDensity.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(if (pressed) 80 else 280),
        label = "dreamGlyphPress",
    )
    Box(
        modifier
            .drawBehind {
                if (press > 0.01f) {
                    drawCircle(
                        tint.copy(alpha = tint.alpha * 0.12f * press),
                        radius = size.minDimension * 0.5f,
                    )
                }
            }
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(with(density) { iconPx.toDp() })
                .graphicsLayer {
                    val s = 1f - 0.12f * press
                    scaleX = s
                    scaleY = s
                },
        )
    }
}

/** 无手柄的圆角粗进度条；拖动时变粗。 */
@Composable
private fun DreamProgress(
    fraction: Float,
    dragging: Boolean,
    on: Color,
    off: Color,
    trackPx: Float,
    durationMs: Long,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    onTapSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val grow by animateFloatAsState(
        targetValue = if (dragging) 1.75f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "dreamTrackGrow",
    )
    val startRef = rememberUpdatedState(onDragStart)
    val dragRef = rememberUpdatedState(onDrag)
    val endRef = rememberUpdatedState(onDragEnd)
    val tapRef = rememberUpdatedState(onTapSeek)
    val last = remember { floatArrayOf(0f) }
    Box(
        modifier
            .pointerInput(durationMs) {
                val dur = durationMs.coerceAtLeast(1L).toFloat()
                fun at(x: Float): Float =
                    (x / size.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) * dur
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        last[0] = at(o.x)
                        startRef.value()
                        dragRef.value(last[0])
                    },
                    onDragEnd = { endRef.value(last[0]) },
                    onDragCancel = { endRef.value(last[0]) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        last[0] = at(change.position.x)
                        dragRef.value(last[0])
                    },
                )
            }
            .pointerInput(durationMs) {
                detectTapGestures { o ->
                    if (durationMs > 0L) {
                        val f = (o.x / size.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        tapRef.value((f * durationMs).toLong())
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(with(density) { trackPx.toDp() })
                .playerExpandAnchor(PlayerExpandSlot.FullProgress),
        ) {
            val hh = size.height * grow
            val top = (size.height - hh) / 2f
            val corner = CornerRadius(hh / 2f)
            drawRoundRect(off, Offset(0f, top), Size(size.width, hh), corner)
            val fw = size.width * fraction.coerceIn(0f, 1f)
            if (fw > 0.5f) {
                clipRect(right = fw) {
                    drawRoundRect(on, Offset(0f, top), Size(size.width, hh), corner)
                }
            }
        }
    }
}

private class DreamRow(
    val key: Int,
    val line: Int,
    val dots: Boolean,
    val main: TextLayoutResult?,
    val sub: TextLayoutResult?,
    val words: List<LyricWord>,
    val startMs: Long,
    val endMs: Long,
)

private class DreamRows(
    val list: List<DreamRow>,
    val lineRow: IntArray,
    val dotsAfter: IntArray,
    val prelude: Int,
)

private class DreamPiece(
    val layout: TextLayoutResult,
    val x: Float,
    val top: Float,
    val word: LyricWord,
    val emphasized: Boolean,
    val last: Boolean,
)

private fun buildDreamRows(
    lines: List<LrcLine>,
    companions: List<LrcLine?>,
    filler: Boolean,
    measurer: TextMeasurer,
    mainStyle: TextStyle,
    subStyle: TextStyle,
    width: Int,
): DreamRows {
    val list = ArrayList<DreamRow>(lines.size + 4)
    val lineRow = IntArray(lines.size)
    val dotsAfter = IntArray(lines.size) { -1 }
    var prelude = -1
    val box = Constraints(maxWidth = width)
    if (!filler && lines.isNotEmpty() && lines[0].timeMs >= DreamPreludeMs) {
        prelude = 0
        list += DreamRow(
            key = -1,
            line = -1,
            dots = true,
            main = null,
            sub = null,
            words = emptyList(),
            startMs = 0L,
            endMs = lines[0].timeMs,
        )
    }
    lines.forEachIndexed { i, line ->
        val words = if (filler) emptyList() else line.karaokeWords().filter { it.text.isNotEmpty() }
        val text = if (words.isNotEmpty()) words.joinToString("") { it.text } else line.text
        val main = measurer.measure(text, mainStyle, constraints = box)
        val subText = companions.getOrNull(i)?.text?.takeIf { it.isNotBlank() && it != text }
        val sub = subText?.let { measurer.measure(it, subStyle, constraints = box) }
        val next = lines.getOrNull(i + 1)
        val end = words.lastOrNull()?.let { it.timeMs + it.durationMs }
            ?: next?.timeMs
            ?: (line.timeMs + 4_000L)
        lineRow[i] = list.size
        list += DreamRow(
            key = i,
            line = i,
            dots = false,
            main = main,
            sub = sub,
            words = words,
            startMs = line.timeMs,
            endMs = end,
        )
        if (!filler && words.isNotEmpty() && next != null && next.timeMs - end >= DreamInterludeMs) {
            dotsAfter[i] = list.size
            list += DreamRow(
                key = 1_000_000 + i,
                line = i,
                dots = true,
                main = null,
                sub = null,
                words = emptyList(),
                startMs = end,
                endMs = next.timeMs,
            )
        }
    }
    return DreamRows(list, lineRow, dotsAfter, prelude)
}

private fun buildDreamPieces(
    row: DreamRow,
    measurer: TextMeasurer,
    style: TextStyle,
): List<DreamPiece> {
    val main = row.main ?: return emptyList()
    val total = main.layoutInput.text.length
    if (total == 0) return emptyList()
    var offset = 0
    return row.words.mapIndexed { k, word ->
        val start = offset
        offset += word.text.length
        // 词首空格落在折行处时会挂在上一行末尾，按第一个可见字定位。
        val leading = word.text.length - word.text.trimStart().length
        val shown = word.text.substring(leading).ifEmpty { word.text }
        val at = (start + leading).coerceIn(0, total - 1)
        val piece = measurer.measure(shown, style, softWrap = false, maxLines = 1)
        val baseline = main.getLineBaseline(main.getLineForOffset(at))
        val trimmed = word.text.trim()
        DreamPiece(
            layout = piece,
            x = main.getHorizontalPosition(at, usePrimaryDirection = true),
            top = baseline - piece.firstBaseline,
            word = word,
            emphasized = word.durationMs >= DreamEmphasisMs &&
                trimmed.isNotEmpty() &&
                trimmed.length <= DreamEmphasisMaxChars,
            last = k == row.words.lastIndex,
        )
    }
}

@Composable
private fun DreamLyricsPane(
    lines: List<LrcLine>,
    companions: List<LrcLine?>,
    othersShowCompanion: Boolean,
    positionMs: Long,
    durationMs: Long,
    tracking: Boolean,
    inks: DreamInks,
    geo: DreamGeometry,
    fontScale: Float,
    onSeekLine: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val scale = fontScale.coerceIn(0.75f, 1.5f)
    val mainPx = 35f * geo.u * scale
    val mainStyle = remember(mainPx, density) {
        with(density) {
            TextStyle(
                fontSize = mainPx.toSp(),
                lineHeight = (mainPx * 1.286f).toSp(),
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.01f).em,
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.None,
                ),
            )
        }
    }
    val subStyle = remember(mainPx, density) {
        with(density) {
            TextStyle(
                fontSize = (mainPx * 0.56f).toSp(),
                lineHeight = (mainPx * 0.56f * 1.35f).toSp(),
                fontWeight = FontWeight.Medium,
            )
        }
    }
    val textW = (geo.w - geo.lyricLeft - geo.lyricRight).roundToInt().coerceAtLeast(1)
    val filler = remember(lines) { isEmptyLyricFiller(lines) }
    val rows = remember(lines, companions, filler, mainStyle, subStyle, textW) {
        buildDreamRows(lines, companions, filler, measurer, mainStyle, subStyle, textW)
    }
    val enter = remember(lines) { Animatable(0f) }
    LaunchedEffect(lines) {
        enter.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
    }
    val smooth = rememberSmoothedLyricPositionMs(positionMs, tracking)
    val paneH = geo.lyricBottom - geo.lyricTop
    val scope = rememberCoroutineScope()
    val offset = remember(lines) { mutableFloatStateOf(0f) }
    var touching by remember(lines) { mutableStateOf(false) }
    var idleTick by remember(lines) { mutableIntStateOf(0) }
    val motion = remember(lines) { arrayOfNulls<Job>(1) }
    val browsing by remember(lines) {
        derivedStateOf { touching || abs(offset.floatValue) > 0.5f }
    }
    val browseStep by remember(lines, paneH) {
        derivedStateOf { (offset.floatValue / (paneH * 0.5f)).roundToInt() }
    }
    // 动画按增量写偏移，换句时的同帧补偿才不会被覆盖；补偿过的余量再收一轮。
    suspend fun settleBrowse() {
        while (abs(offset.floatValue) > 0.5f) {
            val from = offset.floatValue
            var prev = from
            animate(from, 0f, 0f, DreamReturnSpring) { v, _ ->
                offset.floatValue += v - prev
                prev = v
            }
        }
        offset.floatValue = 0f
    }

    Box(
        modifier
            .graphicsLayer {
                clip = true
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = enter.value
            }
            .drawWithContent {
                drawContent()
                val h = size.height.coerceAtLeast(1f)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        (16f * geo.u / h).coerceIn(0.01f, 0.3f) to Color.Black,
                        0.7f to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        if (rows.list.isNotEmpty()) {
        val lead = lyricAnimTiming(lines, smooth, durationMs).leadMs
        val probe = smooth + lead
        val active = lyricActiveIndex(lines, probe)
        val focus = when {
            filler -> rows.lineRow[0]
            active < 0 -> if (rows.prelude >= 0) rows.prelude else rows.lineRow[0]
            else -> {
                val dots = rows.dotsAfter[active]
                if (dots >= 0 && probe >= rows.list[dots].startMs + DreamInterludeHoldMs) {
                    dots
                } else {
                    rows.lineRow[active]
                }
            }
        }
        val sweepLead = if (active >= 0) lyricSweepLeadMs(lines, active, durationMs) else 0L
        val gap = 39f * geo.u * scale
        val subGap = 6f * geo.u * scale
        val dotsH = 34f * geo.u
        val n = rows.list.size
        val heights = FloatArray(n)
        val tops = FloatArray(n)
        val ord = IntArray(n)
        var acc = 0f
        var seen = 0
        for (r in 0 until n) {
            val row = rows.list[r]
            val h = if (row.dots) {
                if (r == focus) dotsH else 0f
            } else {
                val main = row.main?.size?.height?.toFloat() ?: 0f
                val sub = row.sub
                if (sub != null && (othersShowCompanion || r == focus)) {
                    main + subGap + sub.size.height
                } else {
                    main
                }
            }
            heights[r] = h
            tops[r] = acc
            if (h > 0f) {
                acc += h + gap
                seen++
            }
            ord[r] = seen
        }
        val focusTop = tops[focus]
        val lo = -(tops[n - 1] - focusTop)
        val hi = focusTop

        // 浏览中歌词照常往下走：同帧补偿偏移，让手指下的内容不动。
        val lastFocusTop = remember(lines) { floatArrayOf(Float.NaN) }
        SideEffect {
            val prev = lastFocusTop[0]
            if (!prev.isNaN() && prev != focusTop && browsing) {
                offset.floatValue += focusTop - prev
            }
            lastFocusTop[0] = focusTop
        }
        var lastFocus by remember(lines) { mutableIntStateOf(focus) }
        val step = ord[focus] - ord[lastFocus.coerceIn(0, n - 1)]
        SideEffect { lastFocus = focus }
        val natural = step in 1..2

        val boundsRef = rememberUpdatedState(lo to hi)
        val seekRef = rememberUpdatedState(onSeekLine)
        val hitRef = rememberUpdatedState { y: Float ->
            val contentY = y - offset.floatValue - geo.lyricAnchor + focusTop
            var hit = -1
            for (r in 0 until n) {
                if (heights[r] <= 0f) continue
                if (contentY >= tops[r] - gap / 2f && contentY < tops[r] + heights[r] + gap / 2f) {
                    hit = r
                    break
                }
            }
            hit
        }
        LaunchedEffect(lines, touching, idleTick) {
            if (touching) return@LaunchedEffect
            delay(DreamBrowseIdleMs)
            motion[0]?.cancel()
            settleBrowse()
        }

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(lines) {
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            motion[0]?.cancel()
                            tracker.resetTracking()
                            touching = true
                        },
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val (lower, upper) = boundsRef.value
                            val cur = offset.floatValue
                            val outside = (cur > upper && dy > 0f) || (cur < lower && dy < 0f)
                            offset.floatValue = cur + if (outside) dy * 0.35f else dy
                        },
                        onDragEnd = {
                            val v = tracker.calculateVelocity().y
                            val (lower, upper) = boundsRef.value
                            val cur = offset.floatValue
                            val target = exponentialDecay<Float>()
                                .calculateTargetValue(cur, v)
                                .coerceIn(lower, upper)
                            motion[0] = scope.launch {
                                var prev = cur
                                animate(
                                    cur,
                                    target,
                                    v,
                                    spring(dampingRatio = 1f, stiffness = Spring.StiffnessVeryLow),
                                ) { value, _ ->
                                    offset.floatValue += value - prev
                                    prev = value
                                }
                            }
                            touching = false
                            idleTick++
                        },
                        onDragCancel = {
                            touching = false
                            idleTick++
                        },
                    )
                }
                .pointerInput(lines, filler) {
                    detectTapGestures { o ->
                        if (filler) return@detectTapGestures
                        val r = hitRef.value(o.y)
                        val row = rows.list.getOrNull(r) ?: return@detectTapGestures
                        if (row.dots) return@detectTapGestures
                        val ms = lines.getOrNull(row.line)?.timeMs ?: return@detectTapGestures
                        seekRef.value(ms)
                        motion[0]?.cancel()
                        motion[0] = scope.launch {
                            delay(260)
                            settleBrowse()
                        }
                    }
                },
        ) {
            val shift = browseStep * paneH * 0.5f
            val jumpPx = paneH * 1.5f
            val pad = 24f * geo.u
            val offsetRead = { offset.floatValue }
            for (r in 0 until n) {
                val row = rows.list[r]
                val target = geo.lyricAnchor + tops[r] - focusTop
                val h = heights[r]
                val distance = ord[r] - ord[focus]
                val keep = r == focus || (row.dots && abs(r - focus) <= 1)
                val visible = target + shift + h > -paneH * 0.75f && target + shift < paneH * 1.75f
                if (!visible && !keep) continue
                if (row.dots && r != focus && h <= 0f && abs(r - focus) > 1) continue
                key(row.key) {
                    DreamLyricRow(
                        row = row,
                        heightPx = if (row.dots) dotsH else h,
                        targetY = target,
                        staggerMs = if (natural && distance > 0) {
                            min(distance, DreamStaggerMaxRows) * DreamStaggerMs
                        } else {
                            0L
                        },
                        focus = r == focus && !filler,
                        distance = distance,
                        prelude = r == rows.prelude,
                        browsing = browsing,
                        positionMs = if (r == focus) smooth else 0L,
                        probeMs = if (r == focus) probe else 0L,
                        sweepLeadMs = if (r == focus) sweepLead else 0L,
                        showSub = othersShowCompanion || r == focus,
                        inks = inks,
                        geo = geo,
                        measurer = measurer,
                        mainStyle = mainStyle,
                        subGap = subGap,
                        pad = pad,
                        jumpPx = jumpPx,
                        offset = offsetRead,
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun DreamLyricRow(
    row: DreamRow,
    heightPx: Float,
    targetY: Float,
    staggerMs: Long,
    focus: Boolean,
    distance: Int,
    prelude: Boolean,
    browsing: Boolean,
    positionMs: Long,
    probeMs: Long,
    sweepLeadMs: Long,
    showSub: Boolean,
    inks: DreamInks,
    geo: DreamGeometry,
    measurer: TextMeasurer,
    mainStyle: TextStyle,
    subGap: Float,
    pad: Float,
    jumpPx: Float,
    offset: () -> Float,
) {
    val density = LocalDensity.current
    val y = remember { Animatable(targetY) }
    LaunchedEffect(targetY, browsing) {
        if (browsing || abs(y.value - targetY) > jumpPx) {
            y.snapTo(targetY)
            return@LaunchedEffect
        }
        if (staggerMs > 0L) delay(staggerMs)
        y.animateTo(targetY, DreamScrollSpring)
    }
    val act by animateFloatAsState(
        targetValue = if (focus) 1f else 0f,
        animationSpec = tween(if (focus) 300 else 480, easing = FastOutSlowInEasing),
        label = "dreamRowAct",
    )
    val alphaTarget = when {
        row.dots -> if (focus) 1f else 0f
        browsing -> 1f
        distance < 0 -> 0f
        else -> 1f
    }
    val alpha by animateFloatAsState(
        targetValue = alphaTarget,
        animationSpec = tween(if (alphaTarget > 0.5f) 380 else 460, easing = FastOutSlowInEasing),
        label = "dreamRowAlpha",
    )
    val blurStep = with(density) { 1.6.dp.toPx() }
    val blurTarget = if (browsing || focus || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        0f
    } else {
        min(abs(distance), 4) * blurStep
    }
    val blur by animateFloatAsState(blurTarget, tween(460), label = "dreamRowBlur")
    val past = Long.MAX_VALUE / 4
    val future = Long.MIN_VALUE / 4
    val wordPos = when {
        focus -> positionMs
        distance < 0 -> past
        else -> future
    }
    val dotsPos = when {
        focus -> probeMs
        distance < 0 -> past
        else -> future
    }
    val pieces = remember(row, mainStyle) {
        lazy(LazyThreadSafetyMode.NONE) { buildDreamPieces(row, measurer, mainStyle) }
    }
    val lift = 2.4f * geo.u
    val emphLift = 2.6f * geo.u
    val feather = 14f * geo.u
    val glowR = 12f * geo.u
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(with(density) { (heightPx + pad * 2f).toDp() })
            .graphicsLayer {
                translationY = (if (browsing) targetY else y.value) + offset() - pad
                this.alpha = alpha
                renderEffect = if (blur > 0.3f) BlurEffect(blur, blur, TileMode.Decal) else null
            },
    ) {
        if (alpha <= 0.002f) return@Canvas
        translate(geo.lyricLeft, pad) {
            if (row.dots) {
                drawDreamDots(row, dotsPos, prelude, heightPx, inks.lyricOn, inks.lyricOff, geo.u)
            } else {
                drawDreamLine(
                    row = row,
                    pieces = pieces,
                    act = act,
                    wordPos = wordPos,
                    sweepLeadMs = sweepLeadMs,
                    inks = inks,
                    showSub = showSub,
                    subGap = subGap,
                    lift = lift,
                    emphLift = emphLift,
                    feather = feather,
                    glowR = glowR,
                )
            }
        }
    }
}

private fun DrawScope.drawDreamLine(
    row: DreamRow,
    pieces: Lazy<List<DreamPiece>>,
    act: Float,
    wordPos: Long,
    sweepLeadMs: Long,
    inks: DreamInks,
    showSub: Boolean,
    subGap: Float,
    lift: Float,
    emphLift: Float,
    feather: Float,
    glowR: Float,
) {
    val main = row.main ?: return
    val on = inks.lyricOn
    val off = inks.lyricOff
    if (row.words.isEmpty() || act <= 0.001f) {
        drawText(main, color = if (row.words.isEmpty()) lerp(off, on, act) else off)
    } else {
        val sung = lerp(off, on, act)
        for (piece in pieces.value) {
            val p = lyricSweepProgress(piece.word, wordPos, if (piece.last) sweepLeadMs else 0L)
            val bump = if (piece.emphasized && p > 0f && p < 1f) {
                sin(PI * p).toFloat().coerceAtLeast(0f).pow(0.6f)
            } else {
                0f
            }
            val dy = -(lift * dreamEaseOut(p) + emphLift * bump) * act
            val topLeft = Offset(piece.x, piece.top + dy)
            val w = piece.layout.size.width.toFloat()
            val s = 1f + 0.06f * bump * act
            val glow = if (bump > 0.01f) {
                Shadow(inks.glow.copy(alpha = inks.glow.alpha * bump), Offset.Zero, glowR)
            } else {
                null
            }
            withTransform({
                if (s != 1f) {
                    scale(s, s, pivot = Offset(piece.x + w / 2f, topLeft.y + piece.layout.firstBaseline))
                }
            }) {
                when {
                    p <= 0f -> drawText(piece.layout, color = off, topLeft = topLeft)
                    p >= 1f -> drawText(piece.layout, color = sung, topLeft = topLeft, shadow = glow)
                    else -> {
                        val f = max(w * 0.35f, feather)
                        val edge = -f + (w + f) * p
                        drawText(
                            piece.layout,
                            brush = Brush.horizontalGradient(
                                colors = listOf(sung, off),
                                startX = edge,
                                endX = edge + f,
                            ),
                            topLeft = topLeft,
                            shadow = glow,
                        )
                    }
                }
            }
        }
    }
    val sub = row.sub ?: return
    if (!showSub) return
    drawText(
        sub,
        color = lerp(off, inks.subOn, act),
        topLeft = Offset(0f, main.size.height + subGap),
    )
}

private fun DrawScope.drawDreamDots(
    row: DreamRow,
    pos: Long,
    prelude: Boolean,
    heightPx: Float,
    on: Color,
    off: Color,
    u: Float,
) {
    val start = row.startMs + if (prelude) 0L else DreamInterludeHoldMs
    val fillEnd = (row.endMs - DreamDotsPopMs).coerceAtLeast(start + 1L)
    val e = ((pos - start).toFloat() / (fillEnd - start).toFloat()).coerceIn(0f, 1f)
    val pop = ((pos - fillEnd).toFloat() / DreamDotsPopMs.toFloat()).coerceIn(0f, 1f)
    val groupScale = when {
        pop <= 0f -> 1f + 0.05f * sin(2.0 * PI * (pos % 1_600L) / 1_600.0).toFloat()
        pop < 0.4f -> 1f + 0.16f * dreamEaseOut(pop / 0.4f)
        else -> 1.16f * (1f - dreamEaseIn((pop - 0.4f) / 0.6f))
    }
    if (groupScale <= 0.01f) return
    val rMin = 5.4f * u
    val rMax = 7.6f * u
    val step = 30f * u
    val cy = heightPx / 2f
    withTransform({ scale(groupScale, groupScale, pivot = Offset(0f, cy)) }) {
        for (k in 0..2) {
            val f = (e * 3f - k).coerceIn(0f, 1f)
            drawCircle(
                color = lerp(off, on, f),
                radius = lerp(rMin, rMax, dreamEaseOut(f)),
                center = Offset(rMax + k * step, cy),
            )
        }
    }
}
