package com.kite.zmusic.ui.player

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix as AndroidColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint as AndroidPaint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.ui.common.UrlImageCache
import com.kite.zmusic.ui.common.rememberUrlImageBitmap
import com.kite.zmusic.data.LrcLine
import com.kite.zmusic.data.LyricMotion
import com.kite.zmusic.data.LyricWord
import com.kite.zmusic.data.PlayerBackgroundPreset
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.isEmptyLyricFiller
import com.kite.zmusic.data.karaokeWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 横屏电影。每句歌词是摆在三维空间里的一块字幕板，彼此错开深度和角度，板子本身不动。
 * 换句时摄像机推到下一块前面。落到这一句之后按播放进度继续运镜，终点是这句自己的随机机位，不收回画面正中。
 * 句子比画面宽时，镜头从句首跟到句尾，两头都会进画面。镜头在这一句里不会停住。
 * 背景是用户的自定义背景（没开就是暗场），点阵立体和几何碎片散在同一空间里各自漂。
 */
@Composable
internal fun LandscapeMovieStage(
    track: TrackRow,
    lines: List<LrcLine>,
    lyricCompanions: List<LrcLine?>,
    originalOnTop: Boolean,
    positionMs: Long,
    durationMs: Long,
    clockRunning: Boolean,
    scrubbing: Boolean,
    lyricsOnTrack: Boolean = true,
    dotShapes: Boolean,
    spectrumPulse: Boolean,
    upcomingLines: Boolean,
    transportRevealT: Float,
    chromeSidePad: Dp,
    chromeTopPad: Dp,
    customBg: PlayerBackgroundPreset?,
    customBgProgress: Float,
    modifier: Modifier = Modifier,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val spectrum = app.playbackBridge.spectrum.collectAsStateWithLifecycle()
    val pulse = rememberUpdatedState(spectrumPulse)
    // 平滑后的播放进度。画面真正用哪个时间由下面的调度每帧决定：
    // 拖动时停住，松手、跳进度、换歌都先把镜头接好，再放开时间。
    val clock = remember { mutableLongStateOf(positionMs) }
    MovieClockPump(positionMs, clockRunning && !scrubbing, clock)
    val time = rememberMovieTime(clockRunning)

    // 歌词还挂在上一首、新词没到或确认没有词时不上台，先用歌名占位；切歌时就停在封面上。
    val trackLines = if (lyricsOnTrack && !isEmptyLyricFiller(lines)) lines else emptyList()
    val noLyrics = trackLines.isEmpty()
    val stageLines = remember(trackLines, track.name) {
        trackLines.ifEmpty { listOf(LrcLine(0L, track.name.ifBlank { " " })) }
    }
    val stageCompanions = remember(noLyrics, lyricCompanions, track.artists) {
        if (noLyrics) {
            listOf(track.artists.takeIf { it.isNotBlank() }?.let { LrcLine(0L, it) })
        } else {
            lyricCompanions
        }
    }

    val backPath = customBg?.imagePath.orEmpty()
    var accent by remember { mutableStateOf(MovieAccentFallback) }
    LaunchedEffect(backPath) {
        accent = if (backPath.isBlank()) {
            MovieAccentFallback
        } else {
            withContext(Dispatchers.IO) {
                decodeBackgroundThumb(backPath, 48)?.let { movieAccent(it) } ?: MovieAccentFallback
            }
        }
    }
    val accentState = animateColorAsState(accent, tween(900), label = "movie_accent")
    val coverShot = rememberUrlImageBitmap(track.coverUrl, 72)
    val lyricAccent = remember(coverShot) { coverShot?.let(::movieAccent) ?: MovieAccentFallback }
    val particleGather = rememberLyricExitMotion() == LyricMotion.Scatter
    val gatherClock = remember { MovieGatherClock() }

    val models = remember { movieDotModels() }
    val decoPaths = remember { movieDecoPaths() }
    val dotPaint = remember {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            style = AndroidPaint.Style.STROKE
            strokeCap = AndroidPaint.Cap.ROUND
        }
    }
    val dotBuffers = remember(models) { MovieDotBuffers(models.maxOf { it.count } * MovieDotActors) }
    val measurer = rememberTextMeasurer(cacheSize = 24)

    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().background(MovieNight)) {
        val density = LocalDensity.current
        val w = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val h = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val f = h * MovieFocalK
        val arts = remember(stageLines, stageCompanions, originalOnTop, w, h, density) {
            MovieArtCache(stageLines, stageCompanions, originalOnTop, measurer, density, w, h)
        }
        val script = remember(arts, track.id) { MovieScript(track.id, stageLines, arts, noLyrics) }
        val rig = remember(w, h) {
            val start = lyricFocusIndex(script.lines, lyricAnimActiveIndex(script.lines, positionMs, durationMs))
                .coerceIn(0, script.lines.lastIndex)
            val world = MovieWorld(script.arts, script.lines, script.trackId, script.placeholder, w, h, f)
            world.durationMs = durationMs
            world.leaveMs = positionMs
            MovieRig(world, start, positionMs)
        }
        val swarm = remember(models) { MovieSwarm(track.id, models) }
        val trackIdState = rememberUpdatedState(track.id)
        val scrubState = rememberUpdatedState(scrubbing)
        val runningState = rememberUpdatedState(clockRunning)
        val posState = rememberUpdatedState(positionMs)
        val durState = rememberUpdatedState(durationMs)
        val scriptState = rememberUpdatedState(script)
        rememberUrlImageBitmap(track.coverUrl, MovieCoverPx)
        val coverPlate = track.coverUrl?.let { UrlImageCache.memoryGet(it, MovieCoverPx) }
        val caption = remember(track.id, track.name, track.artists, w, h, density) {
            val right = Random(track.id * 31L + 7L).nextBoolean()
            movieCoverCaption(measurer, track.name, track.artists, right, w, h, density)
        }
        val captionState = rememberUpdatedState(caption)
        // 调度跟着每一帧走，不挂在某个状态变化上。换歌、拖动、跳进度、后台回来都在同一处判断，
        // 先把镜头和字幕接好，最后才放开这一帧的画面时间。画面时间只在这里写。
        LaunchedEffect(rig) {
            var job: Job? = null
            var act = MovieAct.Intro
            var songTo = trackIdState.value
            var down = false
            var lastRaw = posState.value
            var lastNs = 0L
            var quietUntil = 0L
            var stale = false
            var fresh = true

            fun turnDir(): Int = if (rig.hasLeftovers) 0 else Random.nextInt(2)

            suspend fun halt() {
                rig.freezeAtShown()
                job?.cancelAndJoin()
                job = null
            }

            fun begin(kind: MovieAct, block: suspend () -> Unit) {
                act = kind
                job = launch { block() }
            }

            /** 跳到别处：从当前机位原地水平转 90°，落到此刻正在唱的那一句。 */
            suspend fun turnToNow() {
                val world = rig.world
                val lines = world.lines
                val pos = posState.value
                val index = if (world.placeholder) 0 else lyricActiveIndex(lines, pos).coerceIn(0, lines.lastIndex)
                val align = if (world.placeholder) 0f else movieLineProgress(lines, index, pos, world.durationMs)
                val fromMs = rig.pictureMs
                val dir = turnDir()
                halt()
                val epoch = rig.beginTurn(index, dir, fromMs, align)
                begin(MovieAct.Turn) { rig.playArmedTurn(epoch, MovieSeekTurnMs) }
                fresh = true
                stale = false
                quietUntil = lastNs + MovieSeekQuietNs
            }

            /** 换一整套字幕（切歌落词、歌名换成歌词），从此刻正在唱的那一句开始。 */
            fun stageInto(s: MovieScript, dir: Int, keepNext: Boolean): Int {
                val pos = posState.value
                val next = MovieWorld(s.arts, s.lines, s.trackId, s.placeholder, w, h, f)
                next.durationMs = durState.value
                next.leaveMs = pos
                val index = if (s.placeholder) 0 else lyricActiveIndex(s.lines, pos).coerceIn(0, s.lines.lastIndex)
                val align = if (s.placeholder) 0f else movieLineProgress(s.lines, index, pos, next.durationMs)
                fresh = true
                // 词刚挂上这一首时进度也从上一首切过来，这一下不算跳进度。
                quietUntil = lastNs + MovieSeekQuietNs
                return rig.beginInto(next, index, align, dir, keepNext)
            }

            /**
             * 切歌：先向右转 90° 到正方形封面。封面停到这一首真正开始唱，再向右转 90° 接到正在唱的那一句。
             * 确认没有歌词就一直停在封面上，之后词到了再转进去。
             */
            suspend fun songTrip(trackId: Long, epoch: Int) {
                rig.playFlight(epoch, MovieSongTurnMs)
                while (true) {
                    val s = scriptState.value
                    val first = s.lines.firstOrNull()?.timeMs ?: Long.MAX_VALUE
                    if (s.trackId == trackId && !s.placeholder && !down && !scrubState.value &&
                        posState.value >= first
                    ) {
                        break
                    }
                    withFrameNanos { }
                }
                act = MovieAct.Lyric
                val into = stageInto(scriptState.value, 0, keepNext = true)
                rig.playArmedTurn(into, MovieSongTurnMs)
            }

            /** 同一首的字幕变了：行数没变就原地换字，变了才转过去重新排。 */
            suspend fun restage(s: MovieScript) {
                val world = rig.world
                when {
                    s.placeholder && !world.placeholder -> Unit
                    s.placeholder == world.placeholder && s.lines.size == world.lines.size ->
                        world.swapArts(s.arts, s.lines, rig.toIndex)
                    else -> {
                        val calm = !rig.moving
                        val dir = turnDir()
                        halt()
                        val epoch = stageInto(s, dir, keepNext = calm)
                        begin(MovieAct.Turn) { rig.playArmedTurn(epoch, MovieSeekTurnMs) }
                        stale = false
                    }
                }
            }

            /** 正常播放：滑到下一句。快歌一次落后好几句就直接滑到正在唱的那句，太远或倒退才转。 */
            suspend fun followSong(running: Boolean) {
                val world = rig.world
                if (world.placeholder) return
                val lines = world.lines
                val at = rig.toIndex
                val pic = rig.pictureMs
                val want = lyricFocusIndex(lines, lyricAnimActiveIndex(lines, pic, world.durationMs))
                    .coerceIn(0, lines.lastIndex)
                val sung = lyricActiveIndex(lines, pic).coerceAtLeast(0)
                val behind = sung < at && at in lines.indices && pic < lines[at].timeMs - MovieBehindMs
                val far = want > at + MovieSkipMax || (stale && want > at + 1)
                stale = false
                if (behind || far) {
                    turnToNow()
                } else if (running && want > at) {
                    val dur = movieMoveMs(lines, want, world.durationMs)
                    begin(MovieAct.Glide) { rig.go(want, dur) }
                }
            }

            begin(MovieAct.Intro) { rig.intro() }
            while (true) {
                val ns = withFrameNanos { it }
                val dtMs = if (lastNs == 0L) 16L else (ns - lastNs) / 1_000_000L
                lastNs = ns
                // 后台回来第一帧：期间可能已经唱过好几句，别一句一句追。
                if (dtMs > MovieStaleFrameMs) stale = true
                val trackId = trackIdState.value
                val scrub = scrubState.value
                val running = runningState.value
                val raw = posState.value
                val busy = job?.isActive == true
                val onCover = busy && act == MovieAct.Cover
                when {
                    trackId != songTo -> {
                        songTo = trackId
                        halt()
                        val epoch = rig.beginCover(trackId, captionState.value)
                        begin(MovieAct.Cover) { songTrip(trackId, epoch) }
                        down = scrub
                        fresh = true
                        stale = false
                    }
                    // 按下时不打断当前镜头，画面时间停住。松手才从这一帧的机位原地转过去。
                    scrub -> down = true
                    down -> {
                        down = false
                        // 封面那一段只放开进度，等这一首真正开唱再转进歌词。
                        if (onCover) quietUntil = ns + MovieSeekQuietNs else turnToNow()
                    }
                    onCover -> Unit
                    else -> {
                        val world = rig.world
                        val s = scriptState.value
                        val ahead = if (running) dtMs else 0L
                        val jumped = ns >= quietUntil &&
                            (raw < lastRaw - MovieJumpBackMs || raw > lastRaw + ahead + MovieJumpAheadMs)
                        when {
                            // 没经过拖动的跳进度（点一下进度条、播放器自己跳）一样转 90°，不慢慢追。
                            jumped -> turnToNow()
                            s.trackId == world.trackId && s.arts !== world.arts -> restage(s)
                            !busy -> followSong(running)
                        }
                    }
                }
                if (!down && !scrub) {
                    val smooth = clock.longValue
                    val live = if (running && abs(smooth - raw) <= MovieClockSlackMs) smooth else raw
                    val held = rig.pictureMs
                    // 暂停、缓冲时原始进度比补帧略慢，不许为这一点往回退。
                    rig.pictureMs = if (!fresh && live < held && held - live < MovieHoldBackMs) held else live
                    fresh = false
                }
                rig.scrubHold = down || scrub
                val world = rig.world
                if (rig.frozenMs < 0L && world.trackId == trackId) {
                    world.leaveMs = rig.pictureMs
                    if (durState.value > 0L) world.durationMs = durState.value
                }
                lastRaw = raw
            }
        }

        val turnKick = rig.turnKick()
        val kickBucket = (turnKick * 5f).roundToInt()
        val blurWide = rig.turnBlurWide()
        val backBlurPx = with(density) { MovieBackBlur.toPx() }
        val backEffect = remember(backBlurPx, kickBucket, blurWide) {
            movieBackEffect(backBlurPx, kickBucket / 5f, blurWide)
        }
        val bassFollow = remember { MovieBassFollow() }
        val hasBack = customBg != null && customBgProgress > 0.001f
        val now = time.floatValue
        var motionSlip by remember { mutableFloatStateOf(0f) }
        var motionStamp by remember { mutableFloatStateOf(now) }
        SideEffect {
            val nowT = time.floatValue
            if (scrubbing || rig.scrubHold) motionSlip += nowT - motionStamp
            motionStamp = nowT
        }
        val motionT = time.floatValue - motionSlip
        val bass = bassFollow.at(if (pulse.value) spectrum.value.low else 0f, now)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val t = motionT
                    val zoom = MovieBackZoom + 0.018f * turnKick + 0.02f * bass + 0.012f * sin(t * MovieTau / 29f)
                    scaleX = zoom
                    scaleY = zoom
                    translationX = sin(t * 0.21f) * h * 0.012f
                    translationY = cos(t * 0.17f) * h * 0.008f
                    rotationZ = sin(t * 0.13f) * 0.35f
                    renderEffect = backEffect
                },
        ) {
            if (hasBack) {
                PlayerCustomBackgroundLayer(
                    preset = customBg,
                    progress = customBgProgress,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(
                        Brush.radialGradient(
                            0f to MovieHazeA,
                            1f to Color.Transparent,
                            center = Offset(w * 0.34f, h * 0.38f),
                            radius = h * 0.8f,
                        ),
                    )
                    drawRect(
                        Brush.radialGradient(
                            0f to MovieHazeB,
                            1f to Color.Transparent,
                            center = Offset(w * 0.72f, h * 0.66f),
                            radius = h * 0.7f,
                        ),
                    )
                }
            }
        }

        Canvas(Modifier.fillMaxSize()) {
            if (hasBack) drawRect(Color.Black.copy(alpha = MovieBackDim * customBgProgress.coerceIn(0f, 1f)))
            drawRect(
                Brush.radialGradient(
                    0f to accentState.value.copy(alpha = 0.07f + 0.1f * bass),
                    1f to Color.Transparent,
                    center = Offset(w * 0.56f, h * 0.5f),
                    radius = h * 0.95f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    0.45f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.78f),
                    center = Offset(w * 0.5f, h * 0.5f),
                    radius = max(w, h) * 0.66f,
                ),
            )
        }

        val view = remember(rig) { MovieView() }
        val pose = remember(rig) { MoviePose() }
        val plane = remember { MoviePlane() }
        // 读在组合阶段，运镜进度一变就重画。只在 Canvas 里读的话，淡入淡出会停在上一帧。
        val ghostMove = rig.ease()
        val pictureMs = rig.pictureMs
        val nowTrack = track.id
        Canvas(Modifier.fillMaxSize()) {
            val t = motionT
            val e = rig.visualEase()
            val world = rig.world
            val lines = world.lines
            val dur = world.durationMs
            // 换歌途中旧字幕停在离开那一帧，按它自己那一首的时长算。
            val frozen = rig.frozenMs >= 0L
            val worldMs = if (frozen) rig.frozenMs else pictureMs
            rig.pose(pose, movieLineProgress(lines, rig.toIndex, worldMs, dur))
            movieKeepMoving(pose, time.floatValue, h)
            view.set(pose, f, size.width, size.height)
            val bands = spectrum.value
            val high = if (pulse.value) bands.high else 0f

            swarm.step(view, t)
            swarm.drawDecos(this, view, decoPaths, plane, t)
            if (dotShapes) swarm.drawDots(this, view, dotBuffers, dotPaint, t, bass, high)

            for (shot in rig.leavingCovers) {
                val image = shot.imageFor(nowTrack, coverPlate)
                drawMovieCover(shot, image, shot.captionFor(nowTrack, caption), view, plane, lyricAccent)
            }
            rig.coverShot?.let { shot ->
                val image = shot.imageFor(nowTrack, coverPlate)
                drawMovieCover(shot, image, shot.captionFor(nowTrack, caption), view, plane, lyricAccent)
            }
            // 冻住的旧字幕保持静止时的样子；残影、预告句都不跟着封面那一段运镜淡入淡出。
            val veil = if (frozen) 1f else ghostMove
            val lineE = if (frozen) 1f else e
            val moving = !frozen && rig.moving
            for (parked in rig.parked) {
                if (parked.ghost) {
                    val ghostFade = movieGhostLeave(veil)
                    if (ghostFade > 0.004f) {
                        drawMovieGhost(parked.art, parked.mark, view, plane, MovieGhostAlpha * ghostFade)
                    }
                }
                drawMovieLine(
                    art = parked.art,
                    mark = parked.mark,
                    view = view,
                    plane = plane,
                    alpha = 1f,
                    bright = parked.bright,
                    positionMs = parked.positionMs,
                    shortenMs = 0L,
                    accent = lyricAccent,
                    settle = parked.settle,
                    gather = -1f,
                    swarm = swarm,
                    bass = bass,
                )
            }
            val at = rig.toIndex
            // 只有刚离开的那一句才跟着淡出。转身之后 at-1 是旧排布里的板子，不能画出来。
            val trail = rig.cameFrom.takeIf { it >= 0 && it != at && it != at + 1 } ?: -1
            val departed = if (frozen) null else world.departedPlate(at, trail)
            if (departed == null && trail >= 0) {
                val art = world.art(trail)
                val mark = world.mark(trail)
                val a = movieGhostLeave(veil)
                if (art != null && mark.live && a > 0.004f) {
                    drawMovieGhost(art, mark, view, plane, MovieGhostAlpha * a)
                }
            }
            world.art(at)?.let { art ->
                val mark = world.mark(at)
                val a = movieGhostArrive(veil)
                if (mark.live && a > 0.004f) drawMovieGhost(art, mark, view, plane, MovieGhostAlpha * a)
            }
            if (departed != null) {
                val left = world.art(world.departedIndex)
                if (left != null) {
                    val ghostFade = movieGhostLeave(veil)
                    if (ghostFade > 0.004f) {
                        drawMovieGhost(left, departed, view, plane, MovieGhostAlpha * ghostFade)
                    }
                }
            }
            if (departed != null) {
                val left = world.art(world.departedIndex)
                if (left != null) {
                    val fade = 1f - movieStep(0.55f, 1f, lineE)
                    drawMovieLine(
                        art = left,
                        mark = departed,
                        view = view,
                        plane = plane,
                        alpha = fade,
                        bright = movieLineProgress(lines, world.departedIndex, world.departedMs, dur),
                        positionMs = world.departedMs,
                        shortenMs = 0L,
                        accent = lyricAccent,
                        settle = movieLineSettle(
                            world.departedMs,
                            lyricLineEndMs(lines, world.departedIndex, dur),
                        ),
                        gather = -1f,
                        swarm = swarm,
                        bass = bass,
                    )
                }
            }
            val accentNow = lyricAccent
            val playing = lyricActiveIndex(lines, worldMs).let { if (it < 0) 0 else it }
            val nextIndex = playing + 1
            val nextGather = if (frozen || !particleGather || nextIndex !in lines.indices) {
                -1f
            } else {
                val span = lyricLineSpanMs(lines, playing, dur)
                val lead = lyricSweepLeadMs(lines, playing, dur)
                val window = movieGatherWindowMs(span, lead)
                val songElapsed = worldMs - lines[playing].timeMs
                val elapsed = gatherClock.sample(nextIndex, songElapsed, !clockRunning, System.nanoTime())
                movieNextGather(elapsed, window)
            }
            for (slot in 0..2) {
                val k = when (slot) {
                    0 -> at + 1
                    1 -> at
                    else -> trail
                }
                if (k < 0) continue
                val art = world.art(k) ?: continue
                val role = when (k) {
                    at -> if (rig.skipping && moving) movieStep(0f, 0.5f, lineE) else 1f
                    at + 1 -> if (moving) movieStep(0.25f, 0.95f, lineE) else 1f
                    else -> 1f - movieStep(0.55f, 1f, lineE)
                }
                if (role <= 0.004f) continue
                val mark = world.mark(k)
                if (!mark.live) continue
                val bright = when {
                    k < at -> 1f
                    k == at -> movieLineProgress(lines, at, worldMs, dur)
                    else -> 0f
                }
                val settle = when {
                    frozen && k < at -> 1f
                    frozen && k > at -> 0f
                    else -> movieLineSettle(worldMs, lyricLineEndMs(lines, k, dur))
                }
                val gather = if (!frozen && particleGather && k == nextIndex && k != at) nextGather else -1f
                drawMovieLine(
                    art = art,
                    mark = mark,
                    view = view,
                    plane = plane,
                    alpha = role,
                    bright = bright,
                    positionMs = worldMs,
                    shortenMs = if (frozen) 0L else lyricSweepLeadMs(lines, k, dur),
                    accent = accentNow,
                    settle = settle,
                    gather = gather,
                    swarm = swarm,
                    bass = bass,
                )
            }
        }

        Canvas(Modifier.fillMaxSize()) {
            val reveal = transportRevealT.coerceIn(0f, 1f)
            if (reveal <= 0.01f) return@Canvas
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.38f * reveal),
                    0.22f to Color.Transparent,
                    0.64f to Color.Transparent,
                    1f to MovieNight.copy(alpha = 0.8f * reveal),
                ),
            )
        }

        Column(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = chromeSidePad, top = chromeTopPad)
                .widthIn(max = maxWidth * 0.46f)
                .graphicsLayer { alpha = transportRevealT.coerceIn(0f, 1f) },
        ) {
            Text(
                text = track.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Color.White,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                ),
                modifier = Modifier
                    .playerExpandAnchor(PlayerExpandSlot.FullTitle)
                    .playerExpandHideFull(),
            )
            if (track.artists.isNotBlank()) {
                Text(
                    text = track.artists,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.62f),
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    ),
                )
            }
        }

        val upcomingMaxW = maxWidth * 0.6f
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
                .graphicsLayer { alpha = (1f - transportRevealT * 1.6f).coerceIn(0f, 1f) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val upcomingWorld = rig.world
            if (upcomingLines && !upcomingWorld.placeholder && rig.frozenMs < 0L) {
                val at = rig.toIndex
                Column(
                    Modifier.graphicsLayer { alpha = movieStep(0.2f, 1f, rig.move.value) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MovieUpcomingText(
                        text = upcomingWorld.lines.getOrNull(at + 1)?.text.orEmpty(),
                        alpha = 0.46f,
                        maxWidth = upcomingMaxW,
                    )
                    MovieUpcomingText(
                        text = upcomingWorld.lines.getOrNull(at + 2)?.text.orEmpty(),
                        alpha = 0.3f,
                        maxWidth = upcomingMaxW,
                    )
                }
                Spacer(Modifier.height(9.dp))
            }
            Canvas(Modifier.size(width = 112.dp, height = 3.dp)) {
                val total = durationMs.coerceAtLeast(1L)
                val p = (pictureMs.toFloat() / total).coerceIn(0f, 1f)
                val r = CornerRadius(size.height / 2f)
                drawRoundRect(Color.White.copy(alpha = 0.16f), cornerRadius = r)
                if (p > 0f) {
                    drawRoundRect(
                        Color.White.copy(alpha = 0.82f),
                        size = Size(size.width * p, size.height),
                        cornerRadius = r,
                    )
                }
            }
        }
    }
}

@Composable
private fun MovieClockPump(positionMs: Long, tracking: Boolean, out: MutableLongState) {
    val smooth = rememberSmoothedLyricPositionMs(positionMs, tracking)
    SideEffect { out.longValue = smooth }
}

/** 舞台时钟。暂停时不停，只放慢，镜头和漂浮物仍在呼吸。 */
@Composable
private fun rememberMovieTime(running: Boolean): FloatState {
    val time = remember { mutableFloatStateOf(0f) }
    val speed = rememberUpdatedState(if (running) 1f else MovieIdleSpeed)
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            time.floatValue += dt * speed.value
        }
    }
    return time
}

@Composable
private fun MovieUpcomingText(text: String, alpha: Float, maxWidth: Dp) {
    Text(
        text = text.ifBlank { " " },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = maxWidth),
        style = TextStyle(
            color = Color.White.copy(alpha = alpha),
            fontFamily = FontFamily.SansSerif,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.6.sp,
            textAlign = TextAlign.Center,
        ),
    )
}

internal fun movieLineProgress(
    lines: List<LrcLine>,
    index: Int,
    positionMs: Long,
    durationMs: Long,
): Float {
    if (index !in lines.indices) return 0f
    val span = lyricLineSpanMs(lines, index, durationMs).toFloat().coerceAtLeast(1f)
    return ((positionMs - lines[index].timeMs) / span).coerceIn(0f, 1f)
}

private fun movieMoveMs(lines: List<LrcLine>, index: Int, durationMs: Long): Int {
    if (index !in lines.indices) return 900
    val window = if (index > 0) {
        min(lyricLineSpanMs(lines, index - 1, durationMs), lyricLineSpanMs(lines, index, durationMs))
    } else {
        lyricLineSpanMs(lines, index, durationMs)
    }
    // 快歌一句比最短运镜还短时跟着缩短，否则镜头一句比一句落得远。
    val floor = (window * 0.6f).toInt().coerceIn(MovieMoveFastMs, MovieMoveMinMs)
    return (window * 0.72f).toInt().coerceIn(floor, MovieMoveMaxMs)
}

/**
 * 背景只做轻微去饱和。大转身时沿转动方向加一点模糊，画面本身不跟着甩。
 * 31 以下没有 RenderEffect，只靠压暗。
 */
private fun movieBackEffect(blurPx: Float, kick: Float = 0f, wide: Boolean = true): RenderEffect? {
    if (Build.VERSION.SDK_INT < 31) return null
    val desat = AndroidColorMatrix().apply { setSaturation(MovieBackSaturation) }
    val color = AndroidRenderEffect.createColorFilterEffect(ColorMatrixColorFilter(desat))
    val extra = 34f * kick.coerceIn(0f, 1f)
    val along = if (wide) 1f else 0.3f
    val across = if (wide) 0.3f else 1f
    val rx = (blurPx + extra * along).coerceAtLeast(0.5f)
    val ry = (blurPx + extra * across).coerceAtLeast(0.5f)
    val blur = AndroidRenderEffect.createBlurEffect(rx, ry, Shader.TileMode.CLAMP)
    return AndroidRenderEffect.createChainEffect(color, blur).asComposeRenderEffect()
}

// ---- 摄像机 ----

/** 世界坐标单位是像素；角度是弧度。相机空间 x 向右、y 向下、z 朝画面里。 */
private class MoviePose {
    var x = 0f
    var y = 0f
    var z = 0f
    var yaw = 0f
    var pitch = 0f
    var roll = 0f

    fun set(o: MoviePose) {
        x = o.x
        y = o.y
        z = o.z
        yaw = o.yaw
        pitch = o.pitch
        roll = o.roll
    }

    fun blend(a: MoviePose, b: MoviePose, t: Float) {
        x = lerp(a.x, b.x, t)
        y = lerp(a.y, b.y, t)
        z = lerp(a.z, b.z, t)
        yaw = lerp(a.yaw, b.yaw, t)
        pitch = lerp(a.pitch, b.pitch, t)
        roll = lerp(a.roll, b.roll, t)
    }
}

/** 三次 Hermite。u=0 时位置是 p0、导数是 m0；u=1 时位置是 p1、导数是 m1。 */
private fun movieHermite(p0: Float, p1: Float, m0: Float, m1: Float, u: Float): Float {
    val u2 = u * u
    val u3 = u2 * u
    return (2f * u3 - 3f * u2 + 1f) * p0 +
        (u3 - 2f * u2 + u) * m0 +
        (-2f * u3 + 3f * u2) * p1 +
        (u3 - u2) * m1
}

private fun movieShortest(d: Float): Float {
    var x = d
    val turn = PI.toFloat()
    if (x > turn) x -= turn * 2f
    if (x < -turn) x += turn * 2f
    return x
}

/**
 * 偏航 · 俯仰 · 滚转合成的旋转（行主序）。三列分别是右、下、前在世界里的方向。
 * 偏航为正镜头右转，俯仰为正镜头抬头。
 */
private fun movieBasis(yaw: Float, pitch: Float, roll: Float, out: FloatArray) {
    val ca = cos(yaw)
    val sa = sin(yaw)
    val cb = cos(pitch)
    val sb = sin(pitch)
    val cc = cos(roll)
    val sc = sin(roll)
    out[0] = ca * cc + sa * sb * sc
    out[1] = -ca * sc + sa * sb * cc
    out[2] = sa * cb
    out[3] = cb * sc
    out[4] = cb * cc
    out[5] = -sb
    out[6] = -sa * cc + ca * sb * sc
    out[7] = sa * sc + ca * sb * cc
    out[8] = ca * cb
}

private val movieLiveBasis = FloatArray(9)

/**
 * 机位不许停。偏航、俯仰是一对正交正弦，合角速度到不了 0。
 * 镜头自己的右-上平面里再走一个等速小圆，落幅之后也还在运镜。
 */
private fun movieKeepMoving(p: MoviePose, t: Float, h: Float) {
    val turn = t * 0.86f
    p.yaw += 0.028f * cos(turn)
    p.pitch += 0.013f * sin(turn)
    p.roll += 0.006f * cos(turn * 0.5f + 0.7f)
    val ang = t * 0.73f
    val radius = h * 0.014f
    val right = radius * cos(ang)
    val up = radius * sin(ang)
    movieBasis(p.yaw, p.pitch, p.roll, movieLiveBasis)
    val b = movieLiveBasis
    p.x += b[0] * right - b[1] * up
    p.y += b[3] * right - b[4] * up
    p.z += b[6] * right - b[7] * up
}

private class MovieView {
    val b = FloatArray(9)
    val q = FloatArray(3)
    var x = 0f
    var y = 0f
    var z = 0f
    var f = 1f
    var cx = 0f
    var cy = 0f

    fun set(p: MoviePose, focal: Float, w: Float, h: Float) {
        movieBasis(p.yaw, p.pitch, p.roll, b)
        x = p.x
        y = p.y
        z = p.z
        f = focal
        cx = w / 2f
        cy = h / 2f
    }

    /** 世界点 → 相机空间，写进 [q]。 */
    fun point(wx: Float, wy: Float, wz: Float) = dir(wx - x, wy - y, wz - z)

    fun dir(dx: Float, dy: Float, dz: Float) {
        q[0] = b[0] * dx + b[3] * dy + b[6] * dz
        q[1] = b[1] * dx + b[4] * dy + b[7] * dz
        q[2] = b[2] * dx + b[5] * dy + b[8] * dz
    }

    /** 板子法线在镜头前方的分量。正对是 1，侧过来接近 0，背对是负的。 */
    fun plateFacing(basis: FloatArray): Float {
        dir(basis[2], basis[5], basis[8])
        return q[2]
    }

    fun toWorld(qx: Float, qy: Float, qz: Float, out: FloatArray) {
        out[0] = x + b[0] * qx + b[1] * qy + b[2] * qz
        out[1] = y + b[3] * qx + b[4] * qy + b[5] * qz
        out[2] = z + b[6] * qx + b[7] * qy + b[8] * qz
    }

    /**
     * 把一块平面投成屏幕上的透视矩阵：局部坐标（像素，原点在板中心）直接画进去即可。
     * 板子任何一角贴近镜头或整个甩出画面时返回 -1。
     */
    fun plane(
        px: Float,
        py: Float,
        pz: Float,
        basis: FloatArray,
        scale: Float,
        halfW: Float,
        halfH: Float,
        out: MoviePlane,
        loose: Boolean = false,
    ): Float {
        point(px, py, pz)
        val pcx = q[0]
        val pcy = q[1]
        val pcz = q[2]
        if (pcz <= 0f) return -1f
        dir(basis[0], basis[3], basis[6])
        val ux = q[0] * scale
        val uy = q[1] * scale
        val uz = q[2] * scale
        dir(basis[1], basis[4], basis[7])
        val vx = q[0] * scale
        val vy = q[1] * scale
        val vz = q[2] * scale
        if (loose) {
            // 放大残影的角会先插进近平面，整张被丢掉，淡出就变成突然消失。
            if (pcz < f * MovieNearCut) return -1f
            if (abs(pcx * f / pcz) > cx * 6f || abs(pcy * f / pcz) > cy * 6f) return -1f
        } else {
            val nearest = pcz - abs(uz) * halfW - abs(vz) * halfH
            if (nearest < f * MovieNearCut) return -1f
            if (abs(pcx * f / pcz) > cx * 3f || abs(pcy * f / pcz) > cy * 3f) return -1f
        }
        val v = out.values
        v[0] = (f * ux + cx * uz) / pcz
        v[1] = (f * vx + cx * vz) / pcz
        v[2] = (f * pcx + cx * pcz) / pcz
        v[3] = (f * uy + cy * uz) / pcz
        v[4] = (f * vy + cy * vz) / pcz
        v[5] = (f * pcy + cy * pcz) / pcz
        v[6] = uz / pcz
        v[7] = vz / pcz
        v[8] = 1f
        out.matrix.setValues(v)
        out.hasInverse = out.matrix.invert(out.inverse)
        return pcz
    }
}

private class MoviePlane {
    val matrix = AndroidMatrix()
    val inverse = AndroidMatrix()
    val values = FloatArray(9)
    var hasInverse = false

    fun toLocal(sx: Float, sy: Float, out: FloatArray): Boolean {
        if (!hasInverse) return false
        out[0] = sx
        out[1] = sy
        inverse.mapPoints(out)
        return true
    }
}

/**
 * 每句歌词在世界里的位置和朝向，以及到这一句时镜头的机位。
 * 下一句只放在当前镜头更深的地方，贴着画面外缘，并让开正在看的这句。
 * 先以小字出现，再由镜头平滑推到它自己的落幅。
 * 落到这一句之后，镜头按播放进度绕着画面中心小幅横移，字始终留在中间一带。
 */
private class MovieMark(
    val px: Float,
    val py: Float,
    val pz: Float,
    val basis: FloatArray,
    val yaw: Float,
    val pitch: Float,
    val roll: Float,
    val planeYaw: Float,
    val planePitch: Float,
    val planeRoll: Float,
    val ox: Float,
    val oy: Float,
    val dist: Float,
    val focus0: Float,
    val focus1: Float,
    val longLine: Boolean,
    val endOx: Float,
    val endOy: Float,
    val endDist: Float,
    val lookX0: Float,
    val lookY0: Float,
    val endYaw: Float,
    val endPitch: Float,
    val endRoll: Float,
    val gx: Float,
    val gy: Float,
    val gz: Float,
    val ghostScale: Float,
    val live: Boolean = true,
)

private fun movieBlankMark(): MovieMark = MovieMark(
    px = 0f,
    py = 0f,
    pz = 0f,
    basis = FloatArray(9),
    yaw = 0f,
    pitch = 0f,
    roll = 0f,
    planeYaw = 0f,
    planePitch = 0f,
    planeRoll = 0f,
    ox = 0f,
    oy = 0f,
    dist = 1f,
    focus0 = 0f,
    focus1 = 0f,
    longLine = false,
    endOx = 0f,
    endOy = 0f,
    endDist = 1f,
    lookX0 = 0f,
    lookY0 = 0f,
    endYaw = 0f,
    endPitch = 0f,
    endRoll = 0f,
    gx = 0f,
    gy = 0f,
    gz = 0f,
    ghostScale = 1f,
    live = false,
)

private class MovieWorld(
    arts: MovieArtCache,
    lines: List<LrcLine>,
    val trackId: Long,
    /** 歌词还没到或没有歌词，台上只有歌名。 */
    val placeholder: Boolean,
    val w: Float,
    val h: Float,
    val f: Float,
) {
    var arts: MovieArtCache = arts
        private set

    /** 这套字幕自己的歌词。换歌途中旧字幕仍按它画，不拿新歌的行去套旧板子。 */
    var lines: List<LrcLine> = lines
        private set
    val count: Int get() = lines.size.coerceAtLeast(1)

    /** 这一首的时长，最后一句的长度按它算。 */
    var durationMs = 0L

    /** 这套字幕最后画出的那一帧的进度。换歌时旧字幕就停在这里。 */
    var leaveMs = 0L
    private val seed = trackId
    private val marks = ArrayList<MovieMark>()
    private val camBasis = FloatArray(9)
    private val buildPose = MoviePose()
    private val buildBasis = FloatArray(9)
    private val hidden = movieBlankMark()
    private val hingePose = MoviePose()
    private var hingeIndex = -1
    private var hingeDeltaYaw = 0f
    private var hingeDeltaPitch = 0f
    private var hingeAlign = 0f
    private var hingeArmed = false
    private var turnSerial = 0
    private var faceYaw = Float.NaN
    private var facePitch = Float.NaN
    var departedMark: MovieMark? = null
        private set
    var departedIndex = -1
        private set
    var departedMs = 0L
        private set

    fun art(i: Int): MovieLineArt? = arts.line(i)

    /** 同一首换了译文或排版：已经摆好的这句和下一句不动，后面的按新字幕重排。 */
    fun swapArts(next: MovieArtCache, nextLines: List<LrcLine>, keep: Int) {
        arts = next
        lines = nextLines
        val k = (keep + 2).coerceAtLeast(0)
        if (k < marks.size) marks.subList(k, marks.size).clear()
    }

    /** 正在离开的那一块。它还在原来的格子里时，主循环会画，这里就不再画第二次。 */
    fun departedPlate(at: Int, trail: Int): MovieMark? {
        val gone = departedMark ?: return null
        val i = departedIndex
        if (!gone.live) return null
        if ((i == at || i == at + 1 || i == trail) && i in marks.indices && marks[i] === gone) return null
        return gone
    }

    /** 一次跳过几句时，正在读的这句原地淡出。 */
    fun depart(index: Int, ms: Long) {
        departedMark = if (index in marks.indices && marks[index].live) marks[index] else null
        departedIndex = index
        departedMs = ms
    }

    fun settleDeparted() {
        departedMark = null
        departedIndex = -1
    }

    fun prepareHinge(
        index: Int,
        fromIndex: Int,
        fromMs: Long,
        base: MoviePose,
        dyaw: Float,
        dpitch: Float,
        align: Float,
    ) {
        departedMark = if (fromIndex in marks.indices && marks[fromIndex].live) marks[fromIndex] else null
        departedIndex = fromIndex
        departedMs = fromMs
        if (index < marks.size) marks.subList(index, marks.size).clear()
        while (marks.size < index) marks += hidden
        hingeIndex = index
        hingeArmed = true
        hingePose.set(base)
        hingeDeltaYaw = dyaw
        hingeDeltaPitch = dpitch
        hingeAlign = align.coerceIn(0f, 1f)
        faceYaw = base.yaw + dyaw
        facePitch = base.pitch + dpitch
        turnSerial++
    }

    fun finishTurn(u: Float) {
        if (u.coerceIn(0f, 1f) >= 0.999f) {
            departedMark = null
            departedIndex = -1
        }
    }

    fun mark(i: Int): MovieMark {
        val k = i.coerceIn(0, (count - 1).coerceAtLeast(0))
        if (hingeArmed && k >= hingeIndex) {
            while (marks.size < hingeIndex) marks += hidden
        }
        while (marks.size <= k) marks += build(marks.size)
        return marks[k]
    }

    /**
     * [align] 为 0 是这一句的起始机位，为 1 是这句自己的终点，两端分在画面中心两侧。
     * 长句把句首送到句尾。
     */
    fun camera(i: Int, align: Float, out: MoviePose) {
        val m = mark(i)
        val frame = movieHoldFrame(
            u = align,
            ox0 = m.ox,
            oy0 = m.oy,
            ox1 = m.endOx,
            oy1 = m.endOy,
            distScale1 = m.endDist,
            focus0 = m.focus0,
            focus1 = m.focus1,
            longLine = m.longLine,
            focal = f,
            dist = m.dist,
            lookX0 = m.lookX0,
            lookY0 = m.lookY0,
        )
        val s = frame.align
        out.yaw = lerp(m.yaw, m.endYaw, s)
        out.pitch = lerp(m.pitch, m.endPitch, s)
        out.roll = lerp(m.roll, m.endRoll, s)
        val d = m.dist * frame.distScale
        movieBasis(out.yaw, out.pitch, out.roll, camBasis)
        val qx = frame.ox * d / f
        val qy = frame.oy * d / f
        out.x = m.px - (camBasis[0] * qx + camBasis[1] * qy + camBasis[2] * d)
        out.y = m.py - (camBasis[3] * qx + camBasis[4] * qy + camBasis[5] * d)
        out.z = m.pz - (camBasis[6] * qx + camBasis[7] * qy + camBasis[8] * d)
    }

    private fun build(i: Int): MovieMark {
        val hinged = hingeArmed && i == hingeIndex
        val rnd = Random(seed * 1_000_003L + i * 7_919L + 17L + if (hinged) turnSerial * 1_009L else 0L)
        val art = arts.line(i)
        val halfW = (art?.inkW ?: 0f) / 2f
        val top = art?.top ?: (-h * 0.05f)
        val bottom = art?.bottom ?: (h * 0.05f)

        var planeYaw = rnd.range(-0.12f, 0.12f)
        var planePitch = rnd.range(-0.06f, 0.06f)
        var planeRoll = rnd.range(-0.04f, 0.04f)
        val side = if (rnd.nextBoolean()) 1f else -1f
        var yaw = planeYaw + side * rnd.range(0.12f, 0.24f)
        var pitch = planePitch + rnd.range(-0.11f, 0.11f)
        var roll = rnd.range(-0.045f, 0.045f)
        val dist = f * rnd.range(0.94f, 1.06f)
        val sp0 = f / dist
        // 整块字（含译文行）对准画面中心，只留一点随机偏移；读句时绕着中心从右往左小幅横移。
        val blockY = -(top + bottom) / 2f * sp0
        val roomX = (w * 0.42f - halfW * sp0).coerceAtLeast(0f)
        val oyLo = -h * 0.32f - top * sp0
        val oyHi = h * 0.32f - bottom * sp0
        val restX = movieRestShift(rnd.nextFloat(), w * MovieRestX, -roomX, roomX)
        val restY = blockY + rnd.range(-MovieRestY, MovieRestY) * h
        val travel = w * rnd.range(MovieTravelMin, MovieTravelMax)
        val driftY = h * rnd.range(-MovieDriftY, MovieDriftY)
        val ox = movieClampMid(restX + travel / 2f, -roomX, roomX)
        val oy = movieClampMid(restY + driftY / 2f, oyLo, oyHi)
        val endOx = movieClampMid(restX - travel / 2f, -roomX, roomX)
        val endOy = movieClampMid(restY - driftY / 2f, oyLo, oyHi)
        val basis = FloatArray(9).also { movieBasis(planeYaw, planePitch, planeRoll, it) }
        if (hinged) {
            val destYaw = hingePose.yaw + hingeDeltaYaw
            val destPitch = hingePose.pitch + hingeDeltaPitch
            yaw = destYaw
            pitch = destPitch
            roll = hingePose.roll
            planeYaw = destYaw + rnd.range(-0.08f, 0.08f)
            planePitch = destPitch + rnd.range(-0.05f, 0.05f)
            planeRoll = hingePose.roll + rnd.range(-0.03f, 0.03f)
            movieBasis(planeYaw, planePitch, planeRoll, basis)
        } else if (!faceYaw.isNaN() && i >= hingeIndex) {
            // 转过一次之后，后面的句子都沿着这个朝向排，不再各自扭回原来的角度。
            yaw = faceYaw + rnd.range(-0.045f, 0.045f)
            pitch = facePitch + rnd.range(-0.03f, 0.03f)
            roll = rnd.range(-0.02f, 0.02f)
            planeYaw = yaw + rnd.range(-0.04f, 0.04f)
            planePitch = pitch + rnd.range(-0.025f, 0.025f)
            planeRoll = roll
            movieBasis(planeYaw, planePitch, planeRoll, basis)
        }

        var px = 0f
        var py = 0f
        var pz = 0f
        if (i > 0 && !hinged) {
            val prev = mark(i - 1)
            // 跟离开这一句时的机位衔接，不退回句首机位再拐出去。
            camera(i - 1, 1f, buildPose)
            movieBasis(buildPose.yaw, buildPose.pitch, buildPose.roll, buildBasis)
            val zNext = prev.dist + f * rnd.range(0.82f, 1.12f)
            val sp = f / zNext
            val padX = halfW * sp + w * 0.04f
            val padY = max(-top, bottom) * sp + h * 0.04f
            val prevArt = arts.line(i - 1)
            val prevScale = f / prev.dist
            val clearX = (prevArt?.inkW ?: 0f) * 0.5f * prevScale + padX
            val clearY = (prevArt?.halfH ?: (h * 0.05f)) * prevScale + padY
            val (sx, sy) = movieNextPreview(
                rnd.nextFloat(),
                rnd.nextFloat(),
                w,
                h,
                padX,
                padY,
                anchorX = if (prev.longLine) prev.ox else prev.endOx,
                anchorY = if (prev.longLine) prev.oy else prev.endOy,
                clearX = clearX,
                clearY = clearY,
            )
            val qx = sx * zNext / f
            val qy = sy * zNext / f
            px = buildPose.x + buildBasis[0] * qx + buildBasis[1] * qy + buildBasis[2] * zNext
            py = buildPose.y + buildBasis[3] * qx + buildBasis[4] * qy + buildBasis[5] * zNext
            pz = buildPose.z + buildBasis[6] * qx + buildBasis[7] * qy + buildBasis[8] * zNext
        }

        val longLine = movieLineOverflows(art?.inkW ?: 0f, w)
        val pad = (art?.sizePx ?: 0f) * 0.55f
        val (focus0, focus1) = if (art != null && longLine) {
            val layout = art.layout
            movieFocusSpan(
                layout.size.width.toFloat(),
                layout.getLineLeft(0),
                layout.getLineRight(0),
                pad,
            )
        } else {
            0f to 0f
        }
        var endYaw = yaw + (if (rnd.nextBoolean()) 1f else -1f) * rnd.range(0.05f, 0.12f)
        var endPitch = if (abs(pitch) > 1.15f) pitch else pitch + rnd.range(-0.08f, 0.08f)
        var endRoll = lerp(roll, planeRoll, 0.65f) + rnd.range(-0.02f, 0.02f)
        var endDist = rnd.range(0.86f, 1.16f)
        if (abs(endDist - 1f) < 0.05f) endDist = if (endDist >= 1f) 1.08f else 0.9f
        // 屏幕位置 = 局部位置 + ox。ox 变小，句子往左让，镜头才是顺着往句尾看。
        val lookX0 = if (longLine) -w * rnd.range(0.06f, 0.2f) else 0f
        val lookY0 = if (longLine) blockY + h * rnd.range(-MovieRestY, MovieRestY) else 0f
        val lookX1 = if (longLine) w * rnd.range(0.06f, 0.2f) else endOx
        val lookY1 = if (longLine) blockY + h * rnd.range(-MovieRestY, MovieRestY) else endOy
        if (hinged) {
            // 落点就是当前镜头原地转过去的姿态，板子反推到这个机位上。
            // 不再为 90° 另算一个起点或终点，否则进出歌词机位会各顿一下。
            endYaw = yaw
            endPitch = pitch
            endRoll = roll
            val frame = movieHoldFrame(
                u = hingeAlign,
                ox0 = ox,
                oy0 = oy,
                ox1 = lookX1,
                oy1 = lookY1,
                distScale1 = endDist,
                focus0 = focus0,
                focus1 = focus1,
                longLine = longLine,
                focal = f,
                dist = dist,
                lookX0 = lookX0,
                lookY0 = lookY0,
            )
            val d0 = dist * frame.distScale
            movieBasis(yaw, pitch, roll, buildBasis)
            val qx = frame.ox * d0 / f
            val qy = frame.oy * d0 / f
            px = hingePose.x + buildBasis[0] * qx + buildBasis[1] * qy + buildBasis[2] * d0
            py = hingePose.y + buildBasis[3] * qx + buildBasis[4] * qy + buildBasis[5] * d0
            pz = hingePose.z + buildBasis[6] * qx + buildBasis[7] * qy + buildBasis[8] * d0
        }
        val gd = f * MovieGhostDepth
        val gk = (dist + gd) / f
        val gxs = -side * rnd.range(0.06f, 0.2f) * w * gk
        val gys = rnd.range(-0.2f, -0.08f) * h * gk
        return MovieMark(
            px = px,
            py = py,
            pz = pz,
            basis = basis,
            yaw = yaw,
            pitch = pitch,
            roll = roll,
            planeYaw = planeYaw,
            planePitch = planePitch,
            planeRoll = planeRoll,
            ox = ox,
            oy = oy,
            dist = dist,
            focus0 = focus0,
            focus1 = focus1,
            longLine = longLine,
            endOx = lookX1,
            endOy = lookY1,
            endDist = endDist,
            lookX0 = lookX0,
            lookY0 = lookY0,
            endYaw = endYaw,
            endPitch = endPitch,
            endRoll = endRoll,
            gx = px + basis[0] * gxs + basis[1] * gys + basis[2] * gd,
            gy = py + basis[3] * gxs + basis[4] * gys + basis[5] * gd,
            gz = pz + basis[6] * gxs + basis[7] * gys + basis[8] * gd,
            ghostScale = MovieGhostSize * gk,
        )
    }
}

/**
 * 镜头调度。换句是一段三次 Hermite：起点切线沿用正在读的速度，终点切线接上下一句开读的方向。
 * 切线长度被压住，避免绕圈。时间不刹到 0，也不带着满速去撞折线。
 * 落稳之后按这一句的播放进度把字幕从左看到右。
 */
private class MovieCoverShot(
    val px: Float,
    val py: Float,
    val pz: Float,
    val basis: FloatArray,
    val side: Float,
    val trackId: Long,
    caption: MovieCoverCaption?,
) {
    private var image: ImageBitmap? = null
    private var caption: MovieCoverCaption? = caption

    /** 封面跟着自己那一首。连着切歌时，上一张封面不能换成新歌的图。 */
    fun imageFor(currentTrack: Long, current: ImageBitmap?): ImageBitmap? {
        if (trackId == currentTrack && current != null) image = current
        return image
    }

    /** 歌名、歌手同理：只在还是这一首时跟着更新。 */
    fun captionFor(currentTrack: Long, current: MovieCoverCaption?): MovieCoverCaption? {
        if (trackId == currentTrack && current != null) caption = current
        return caption
    }
}

/** 封面旁边的歌名和歌手。[right] 为真时放在封面右侧、左对齐，否则放在左侧、右对齐。 */
private class MovieCoverCaption(
    val title: TextLayoutResult,
    val artist: TextLayoutResult?,
    val right: Boolean,
    val lineGap: Float,
) {
    val width: Float = max(title.size.width, artist?.size?.width ?: 0).toFloat()
    val height: Float = title.size.height + (artist?.let { lineGap + it.size.height } ?: 0f)
}

private class MovieParked(
    val art: MovieLineArt,
    val mark: MovieMark,
    val positionMs: Long,
    val bright: Float,
    val settle: Float,
    val ghost: Boolean,
)

/** 这一首此刻该上台的字幕：真歌词，或者词还没到时的歌名占位。 */
private class MovieScript(
    val trackId: Long,
    val lines: List<LrcLine>,
    val arts: MovieArtCache,
    val placeholder: Boolean,
)

private enum class MovieAct { Intro, Glide, Turn, Cover, Lyric }

private class MovieRig(world: MovieWorld, start: Int, startMs: Long) {
    var world: MovieWorld = world
    val move = Animatable(1f)
    var toIndex by mutableIntStateOf(start)
        private set

    /** 画面用的进度。只由调度每帧写一次，拖动、转身、换歌时由它决定停还是走。 */
    var pictureMs by mutableLongStateOf(startMs)

    /** 拖动进度条按下到松手转完之前，背景运动也一起停住。 */
    var scrubHold = false
    var frozenMs = -1L
    var parked: List<MovieParked> = emptyList()
        private set
    var coverShot: MovieCoverShot? = null
        private set

    /** 连着切歌时前几张封面。留在原处，等转进歌词再收。 */
    var leavingCovers: List<MovieCoverShot> = emptyList()
        private set

    /** 刚离开、还在淡出的那一句。转身之后没有。 */
    var cameFrom = -1
        private set

    /** 这一段运镜跳过了几句。目标那句原来不在画面里，要淡进来。 */
    var skipping = false
        private set

    val hasLeftovers: Boolean
        get() = coverShot != null || leavingCovers.isNotEmpty() || parked.isNotEmpty()
    private val from = MoviePose()
    private val target = MoviePose()
    private val ahead = MoviePose()
    private val shown = MoviePose()
    private val sample = MoviePose()
    private val scriptPose = MoviePose()
    private val heldPose = MoviePose()
    private val basis = FloatArray(9)
    private var shownReady = false
    private var holding = false
    private var scripted = false
    private var followArmed = false
    private var followFrom = 0f
    private var followPinned = false
    private var followAlign = 0f
    private var leaveIndex = start
    private var leaveU = 0f
    private var glideArmed = false
    private var glideStraight = false
    private var glideAlign = 0f
    private var swingYaw = 0f
    private var swingPitch = 0f
    private var turnYaw = 0f
    private var turnPitch = 0f
    private var mx0 = 0f
    private var my0 = 0f
    private var mz0 = 0f
    private var mx1 = 0f
    private var my1 = 0f
    private var mz1 = 0f
    private var endYaw = 0f
    private var endPitch = 0f
    private var endRoll = 0f
    private var myaw0 = 0f
    private var mpitch0 = 0f
    private var mroll0 = 0f
    private var myaw1 = 0f
    private var mpitch1 = 0f
    private var mroll1 = 0f

    /** 目标已经换成下一句，但进度还没归零时，按起点算，避免残影先跳到淡完。 */
    private var moveAtStart = false

    /** 取消旧运镜之前先占住机位。旧运镜的收尾看见代数变了就退出，不再改这一帧。 */
    private var poseEpoch = 0
    private var poseHeld = false

    init {
        // 开场从后上方推进来。开场还没开始的那几帧就停在退后的机位，不先闪一下落幅。
        pullBack(start)
        moveAtStart = true
    }

    private fun flight(): Float {
        if (moveAtStart) return 0f
        return if (glideStraight && move.value >= 1f && !glideArmed) 0f else move.value
    }

    private suspend fun rewindMove() {
        val epoch = poseEpoch
        moveAtStart = true
        try {
            move.snapTo(0f)
        } finally {
            if (poseEpoch == epoch && !poseHeld) moveAtStart = false
        }
    }

    val moving: Boolean get() = flight() < 1f

    fun ease(): Float = flight().coerceIn(0f, 1f)

    /** 大转身用平滑步进，避免一上来就满速，看起来像闪了一下。 */
    fun visualEase(): Float {
        val u = ease()
        return if (abs(turnYaw) + abs(turnPitch) > 0.8f) movieStep(0f, 1f, u) else u
    }

    fun backdropYaw(yaw: Float, u: Float): Float = yaw - swingYaw - turnYaw * u.coerceIn(0f, 1f)

    fun backdropPitch(pitch: Float, u: Float): Float = pitch - swingPitch - turnPitch * u.coerceIn(0f, 1f)

    /** 只有大角度转身时给背景一层方向模糊，0 到 1。 */
    fun turnKick(): Float {
        if (abs(turnYaw) + abs(turnPitch) < 0.8f) return 0f
        val u = ease()
        if (u <= 0.001f || u >= 0.999f) return 0f
        return sin(u * PI.toFloat())
    }

    fun turnBlurWide(): Boolean = abs(turnYaw) >= abs(turnPitch)

    fun pose(out: MoviePose, lineProgress: Float) {
        val m = flight()
        val turning = glideStraight || scripted
        if (holding && m >= 1f && !turning) {
            out.set(heldPose)
            shown.set(out)
            shownReady = true
            return
        }
        if (m < 1f || turning) {
            followArmed = false
            followPinned = false
            if (scripted) target.set(scriptPose) else world.camera(toIndex, glideAlign, target)
            if (!glideArmed) armGlide()
            val raw = m.coerceIn(0f, 1f)
            val u = if (glideStraight) movieStep(0f, 1f, raw) else raw
            if (glideStraight) {
                // 90° 只转当前这台摄像机，位置不换容器，也不另取起点。
                // 进度走到 1 之后、收尾之前，仍然停在这个终点上，不能改去采样歌词机位。
                out.x = from.x
                out.y = from.y
                out.z = from.z
                out.yaw = lerp(from.yaw, endYaw, u)
                out.pitch = lerp(from.pitch, endPitch, u)
                out.roll = lerp(from.roll, endRoll, u)
            } else {
                out.x = movieHermite(from.x, target.x, mx0, mx1, u)
                out.y = movieHermite(from.y, target.y, my0, my1, u)
                out.z = movieHermite(from.z, target.z, mz0, mz1, u)
                out.yaw = movieHermite(from.yaw, endYaw, myaw0, myaw1, u)
                out.pitch = movieHermite(from.pitch, endPitch, mpitch0, mpitch1, u)
                out.roll = movieHermite(from.roll, endRoll, mroll0, mroll1, u)
            }
        } else {
            val p = lineProgress.coerceIn(0f, 1f)
            if (!followArmed) {
                followArmed = true
                val align = glideAlign.coerceIn(0f, 1f)
                // 转完那一帧必须还停在刚才落到的机位上。进度若在转身期间往前走了，
                // 从那个机位接着读，不能改去采样另一个进度算出来的机位。
                if (p >= 0.999f && align < 0.999f) {
                    followPinned = true
                    followAlign = align
                    followFrom = p
                } else {
                    followPinned = false
                    val span = (1f - align).coerceAtLeast(1e-3f)
                    followFrom = ((p - align) / span).coerceIn(0f, 0.999f)
                }
                glideAlign = 0f
            }
            val room = (1f - followFrom).coerceAtLeast(1e-3f)
            val u = if (followPinned) {
                followAlign
            } else {
                ((p - followFrom) / room).coerceIn(0f, 1f)
            }
            leaveIndex = toIndex
            leaveU = u
            world.camera(toIndex, u, out)
        }
        shown.set(out)
        shownReady = true
    }

    private fun tangentScale(x: Float, y: Float, z: Float, maxLen: Float): Float {
        val len = sqrt(x * x + y * y + z * z)
        if (len <= maxLen || len < 1e-3f) return 1f
        return maxLen / len
    }

    private fun armGlide() {
        glideArmed = true
        endYaw = from.yaw + movieShortest(target.yaw - from.yaw)
        endPitch = from.pitch + movieShortest(target.pitch - from.pitch)
        endRoll = from.roll + movieShortest(target.roll - from.roll)
        val dx = target.x - from.x
        val dy = target.y - from.y
        val dz = target.z - from.z
        val chord = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1f)
        val cap = chord * 0.9f
        val inScale: Float
        val inX: Float
        val inY: Float
        val inZ: Float
        val inYaw: Float
        val inPitch: Float
        val inRoll: Float
        val straight = glideStraight
        val off = if (straight) {
            0f
        } else {
            world.camera(leaveIndex, leaveU.coerceIn(0f, 1f), sample)
            val offX = from.x - sample.x
            val offY = from.y - sample.y
            val offZ = from.z - sample.z
            sqrt(offX * offX + offY * offY + offZ * offZ)
        }
        if (straight || off > chord * 0.35f) {
            val along = if (glideStraight) 0.85f else 0.35f
            inX = dx * along
            inY = dy * along
            inZ = dz * along
            inYaw = movieShortest(endYaw - from.yaw) * along
            inPitch = movieShortest(endPitch - from.pitch) * along
            inRoll = movieShortest(endRoll - from.roll) * along
            inScale = 1f
        } else {
            val back = (leaveU - 0.08f).coerceAtLeast(0f)
            world.camera(leaveIndex, back, sample)
            val denom = (leaveU - back).coerceAtLeast(0.02f)
            inX = (from.x - sample.x) / denom * 0.72f
            inY = (from.y - sample.y) / denom * 0.72f
            inZ = (from.z - sample.z) / denom * 0.72f
            inYaw = movieShortest(from.yaw - sample.yaw) / denom * 0.72f
            inPitch = movieShortest(from.pitch - sample.pitch) / denom * 0.72f
            inRoll = movieShortest(from.roll - sample.roll) / denom * 0.72f
            inScale = tangentScale(inX, inY, inZ, cap)
        }
        mx0 = inX * inScale
        my0 = inY * inScale
        mz0 = inZ * inScale
        val turnCap = if (glideStraight) 1.15f else 0.45f
        val pitchCap = if (glideStraight) 1.15f else 0.35f
        myaw0 = (inYaw * inScale).coerceIn(-turnCap, turnCap)
        mpitch0 = (inPitch * inScale).coerceIn(-pitchCap, pitchCap)
        mroll0 = (inRoll * inScale).coerceIn(-0.25f, 0.25f)
        if (scripted || glideStraight) {
            val along = 0.28f
            mx1 = dx * along
            my1 = dy * along
            mz1 = dz * along
            myaw1 = movieShortest(endYaw - from.yaw) * along
            mpitch1 = movieShortest(endPitch - from.pitch) * along
            mroll1 = movieShortest(endRoll - from.roll) * 0.15f
            return
        }
        world.camera(toIndex, 0.22f, ahead)
        val outScale = 0.72f
        val step = 0.22f
        val raw1x = (ahead.x - target.x) / step * outScale
        val raw1y = (ahead.y - target.y) / step * outScale
        val raw1z = (ahead.z - target.z) / step * outScale
        val outS = tangentScale(raw1x, raw1y, raw1z, cap)
        mx1 = raw1x * outS
        my1 = raw1y * outS
        mz1 = raw1z * outS
        myaw1 = (movieShortest(ahead.yaw - target.yaw) / step * outScale).coerceIn(-0.45f, 0.45f)
        mpitch1 = (movieShortest(ahead.pitch - target.pitch) / step * outScale).coerceIn(-0.35f, 0.35f)
        mroll1 = (movieShortest(ahead.roll - target.roll) / step * outScale).coerceIn(-0.25f, 0.25f)
    }

    suspend fun intro() {
        pullBack(toIndex)
        cameFrom = -1
        skipping = false
        glideArmed = false
        rewindMove()
        glideArmed = false
        move.animateTo(1f, tween(MovieIntroMs, easing = LinearEasing))
    }

    /**
     * 松手或切歌之前调用。把当前机位冻住，旧运镜被取消时不能再改它。
     */
    fun freezeAtShown() {
        val u = if (glideStraight) movieStep(0f, 1f, ease()) else ease()
        commitSwing(u)
        poseEpoch++
        poseHeld = true
        if (shownReady) from.set(shown)
        endYaw = from.yaw
        endPitch = from.pitch
        endRoll = from.roll
        glideStraight = true
        glideArmed = true
        scripted = false
        holding = false
        moveAtStart = true
    }

    /**
     * 松手之后原地水平转 90°。0 向右，1 向左。
     * 起点就是当前摄像机，先锁住再改进度，避免新进度把镜头甩开。
     */
    fun beginTurn(index: Int, dir: Int, fromMs: Long, align: Float): Int {
        val epoch = ++poseEpoch
        poseHeld = false
        val old = toIndex
        val base = MoviePose()
        if (shownReady) base.set(shown) else world.camera(old.coerceAtLeast(0), 0f, base)
        val dyaw = if (dir == 1) -PI.toFloat() / 2f else PI.toFloat() / 2f
        val a = align.coerceIn(0f, 1f)
        holding = false
        frozenMs = -1L
        scripted = false
        from.set(base)
        followArmed = false
        followPinned = false
        glideAlign = a
        glideStraight = true
        glideArmed = false
        moveAtStart = true
        cameFrom = -1
        skipping = false
        world.prepareHinge(index, old, fromMs, base, dyaw, 0f, a)
        beginSwing(dyaw, 0f)
        toIndex = index
        leaveIndex = index
        leaveU = a
        return epoch
    }

    /**
     * 换一整套字幕：当前这句留在原处，镜头原地水平转 90° 接到新字幕里正在唱的那一句。
     * 切歌从封面转进歌词、歌词晚到时从歌名转进歌词，都是这一下，跟拖动松手是同一台摄像机。
     */
    fun beginInto(next: MovieWorld, index: Int, align: Float, dir: Int, keepNext: Boolean): Int {
        val epoch = ++poseEpoch
        poseHeld = false
        val base = MoviePose()
        if (shownReady) base.set(shown) else world.camera(toIndex.coerceAtLeast(0), 0f, base)
        parkLeaving(keepNext)
        val dyaw = if (dir == 1) -PI.toFloat() / 2f else PI.toFloat() / 2f
        val a = align.coerceIn(0f, 1f)
        holding = false
        frozenMs = -1L
        scripted = false
        from.set(base)
        followArmed = false
        followPinned = false
        glideAlign = a
        glideStraight = true
        glideArmed = false
        moveAtStart = true
        cameFrom = -1
        skipping = false
        world = next
        next.prepareHinge(index, -1, 0L, base, dyaw, 0f, a)
        beginSwing(dyaw, 0f)
        toIndex = index
        leaveIndex = index
        leaveU = a
        return epoch
    }

    suspend fun playArmedTurn(epoch: Int, durMs: Int) {
        try {
            move.snapTo(0f)
            if (epoch != poseEpoch) return
            moveAtStart = false
            glideArmed = false
            move.animateTo(1f, tween(durMs, easing = LinearEasing))
        } finally {
            // 被新的一下接管时什么都不改，异常照常往外抛，后面的步骤不会接着跑。
            if (epoch == poseEpoch) {
                moveAtStart = false
                val u = if (glideStraight && !glideArmed && move.value >= 1f) 0f else move.value
                glideStraight = false
                glideArmed = false
                commitSwing(u)
                world.finishTurn(u)
                coverShot = null
                leavingCovers = emptyList()
                parked = emptyList()
                if (u >= 0.999f) {
                    from.yaw = endYaw
                    from.pitch = endPitch
                    from.roll = endRoll
                    shown.set(from)
                    shownReady = true
                }
            }
        }
    }

    /**
     * 滑到后面一句。一次落后好几句时直接滑到正在唱的那句：
     * 正在读的这句和原来的预告句一起淡出，目标句淡进来，不一句一句爬。
     */
    suspend fun go(index: Int, durMs: Int) {
        if (index <= toIndex || !shownReady) return
        dropCover()
        holding = false
        scripted = false
        glideStraight = false
        glideAlign = 0f
        poseEpoch++
        poseHeld = false
        from.set(shown)
        val old = toIndex
        if (index > old + 1) {
            world.depart(old, world.leaveMs)
            cameFrom = old + 1
            skipping = true
        } else {
            world.settleDeparted()
            cameFrom = old
            skipping = false
        }
        toIndex = index
        world.mark(index + 1)
        glideArmed = false
        rewindMove()
        glideArmed = false
        move.animateTo(1f, tween(durMs, easing = LinearEasing))
    }

    /**
     * 切歌第一段：旧字幕停在离开那一帧，镜头原地向右转 90° 到新歌的正方形封面，上一首因此落在左侧。
     * 连着切歌时上一张封面留在原处，转完下一段才收。
     */
    fun beginCover(trackId: Long, caption: MovieCoverCaption?): Int {
        if (frozenMs < 0L) frozenMs = world.leaveMs
        coverShot?.let { leavingCovers = (leavingCovers + it).takeLast(MovieLeavingCovers) }
        val cam = MoviePose()
        if (shownReady) cam.set(shown) else world.camera(toIndex.coerceAtLeast(0), 0f, cam)
        cam.yaw += PI.toFloat() / 2f
        placeCover(cam, trackId, caption)
        return aim(cam)
    }

    private fun dropCover() {
        holding = false
        coverShot = null
        leavingCovers = emptyList()
        parked = emptyList()
        frozenMs = -1L
    }

    /** 当前这句（静止时连同预告句）留在原处，镜头转走时它们自然出画。 */
    private fun parkLeaving(keepNext: Boolean) {
        val ms = if (frozenMs >= 0L) frozenMs else world.leaveMs
        val lines = world.lines
        val dur = world.durationMs
        val i = toIndex
        val out = ArrayList<MovieParked>(2)
        for (k in i..i + 1) {
            if (k > i && !keepNext) break
            val art = world.art(k) ?: continue
            val mark = world.mark(k)
            if (!mark.live) continue
            val now = k == i
            out += MovieParked(
                art = art,
                mark = mark,
                positionMs = ms,
                bright = if (now) movieLineProgress(lines, k, ms, dur) else 0f,
                settle = if (now) movieLineSettle(ms, lyricLineEndMs(lines, k, dur)) else 0f,
                ghost = now,
            )
        }
        parked = out
    }

    /** 封面连同旁边的歌名作为一组摆在画面正中，封面本身往另一侧让出位置。 */
    private fun placeCover(cam: MoviePose, trackId: Long, caption: MovieCoverCaption?) {
        val plate = FloatArray(9)
        movieBasis(cam.yaw, cam.pitch, cam.roll, plate)
        val dist = world.f
        val shift = if (caption == null) {
            0f
        } else {
            val toward = if (caption.right) 1f else -1f
            -toward * (world.h * MovieCaptionGap + caption.width) / 2f
        }
        coverShot = MovieCoverShot(
            px = cam.x + plate[2] * dist + plate[0] * shift,
            py = cam.y + plate[5] * dist + plate[3] * shift,
            pz = cam.z + plate[8] * dist + plate[6] * shift,
            basis = plate,
            side = world.h * MovieCoverSide,
            trackId = trackId,
            caption = caption,
        )
    }

    private fun beginSwing(dyaw: Float, dpitch: Float) {
        turnYaw = dyaw
        turnPitch = dpitch
    }

    private fun commitSwing(u: Float) {
        val k = u.coerceIn(0f, 1f)
        swingYaw += turnYaw * k
        swingPitch += turnPitch * k
        turnYaw = 0f
        turnPitch = 0f
    }

    /** 原地只转镜头到 [dest]。这里只占住机位，真正开转在 [playFlight]。 */
    private fun aim(dest: MoviePose): Int {
        poseHeld = false
        val epoch = ++poseEpoch
        val base = MoviePose()
        if (shownReady) base.set(shown) else base.set(dest)
        holding = false
        scripted = true
        glideStraight = true
        glideArmed = false
        followArmed = false
        moveAtStart = true
        from.set(base)
        scriptPose.set(dest)
        beginSwing(movieShortest(dest.yaw - base.yaw), movieShortest(dest.pitch - base.pitch))
        return epoch
    }

    /** 转到之后停在那里（封面）。 */
    suspend fun playFlight(epoch: Int, durMs: Int) {
        var done = false
        try {
            rewindMove()
            if (epoch != poseEpoch) return
            glideArmed = false
            move.animateTo(1f, tween(durMs, easing = LinearEasing))
            done = true
        } finally {
            if (epoch == poseEpoch) {
                val armed = glideArmed
                val u = when {
                    done -> 1f
                    glideStraight && !armed && move.value >= 1f -> 0f
                    else -> move.value.coerceIn(0f, 1f)
                }
                glideStraight = false
                glideArmed = false
                scripted = false
                commitSwing(u)
                if (u >= 0.999f) {
                    if (armed) {
                        heldPose.x = from.x
                        heldPose.y = from.y
                        heldPose.z = from.z
                        heldPose.yaw = endYaw
                        heldPose.pitch = endPitch
                        heldPose.roll = endRoll
                    } else {
                        heldPose.set(scriptPose)
                    }
                    holding = true
                    shown.set(heldPose)
                    shownReady = true
                }
            }
        }
    }

    /** 第一句或开场：从后上方往前推进来。 */
    private fun pullBack(index: Int) {
        world.camera(index, 0f, from)
        movieBasis(from.yaw, from.pitch, from.roll, basis)
        val back = world.f * 0.9f
        from.x -= basis[2] * back
        from.y -= basis[5] * back + world.h * 0.06f
        from.z -= basis[8] * back
        from.yaw -= 0.1f
    }
}

// ---- 歌词 ----

private fun DrawScope.drawMovieLine(
    art: MovieLineArt,
    mark: MovieMark,
    view: MovieView,
    plane: MoviePlane,
    alpha: Float,
    bright: Float,
    positionMs: Long,
    shortenMs: Long,
    accent: Color,
    settle: Float,
    gather: Float,
    swarm: MovieSwarm,
    bass: Float,
) {
    val guardW = min(art.halfW, size.width * 0.55f)
    val z = view.plane(mark.px, mark.py, mark.pz, mark.basis, 1f, guardW, art.halfH, plane)
    if (z < 0f) return
    val face = movieFaceFade(view.plateFacing(mark.basis))
    if (face <= 0.004f) return
    val zf = z / view.f
    val a = alpha * face * movieStep(0.24f, 0.62f, zf) * (1f - MovieFogFar * movieStep(1.3f, 2.8f, zf))
    if (a <= 0.004f) return
    val topLeft = Offset(-art.layout.size.width / 2f, -art.layout.size.height / 2f)
    val wantGather = gather >= 0f && gather < 1f
    if (!wantGather) art.clearGatherActors()
    val seeds = if (wantGather) art.gatherSeeds() else EmptySeeds
    var actors = EmptyActors
    if (wantGather && seeds.isNotEmpty() && plane.hasInverse) {
        movieMapPoint[0] = 0f
        movieMapPoint[1] = 0f
        plane.matrix.mapPoints(movieMapPoint)
        val found = swarm.nearestCubes(view, movieMapPoint[0], movieMapPoint[1], movieGatherPick)
        if (found > 0) actors = art.gatherActors(movieGatherPick, found)
    }
    val forming = actors.isNotEmpty()
    val shown = if (forming) a * movieGatherGlyph(gather) else a
    val native = drawContext.canvas.nativeCanvas
    native.save()
    native.concat(plane.matrix)
    if (forming) {
        val pad = art.sizePx * 0.2f
        val left = topLeft.x - pad
        val top = topLeft.y - pad
        val right = topLeft.x + art.layout.size.width + pad
        val bottom = topLeft.y + art.layout.size.height + pad
        val layer = native.saveLayer(left, top, right, bottom, null)
        if (layer != 0) {
            drawMovieGather(
                art = art,
                seeds = seeds,
                topLeft = topLeft,
                plane = plane,
                actors = actors,
                swarm = swarm,
                view = view,
                bass = bass,
                gather = gather,
                alpha = a,
            )
            val mask = native.saveLayer(left, top, right, bottom, movieInkMaskPaint)
            if (mask != 0) {
                drawMovieInkMask(art, topLeft)
                native.restore()
            }
            native.restoreToCount(layer)
        }
    }
    if (shown > 0.02f) {
        drawMovieKaraoke(art, topLeft, positionMs, shortenMs, accent, bright, shown, settle)
    }
    val comp = art.companion
    if (comp != null) {
        drawText(
            comp,
            color = Color.White.copy(alpha = MovieCompanionAlpha * if (forming) shown else a),
            topLeft = Offset(-comp.size.width / 2f, art.companionY - comp.size.height / 2f),
        )
    }
    native.restore()
}

/**
 * 背后放大的残影，摆在字幕板后面很远的地方，镜头一动就看得出它在更深处。
 * 透明度只走传入的渐出/渐入，不跟朝向相乘。朝向一乘，转身时残影先被乘成 0，渐变就看不见。
 * 字形画进带透明度的图层：透视把字拉很大时，画笔上的 alpha 不会跟着变，残影会整块弹出或消失。
 */
private fun DrawScope.drawMovieGhost(
    art: MovieLineArt,
    mark: MovieMark,
    view: MovieView,
    plane: MoviePlane,
    alpha: Float,
) {
    if (alpha <= 0.002f) return
    if (view.plateFacing(mark.basis) < 0.02f) return
    val guardW = min(art.halfW, size.width * 0.55f)
    val z = view.plane(
        mark.gx,
        mark.gy,
        mark.gz,
        mark.basis,
        mark.ghostScale,
        guardW,
        art.halfH,
        plane,
        loose = true,
    )
    if (z < 0f) return
    val native = drawContext.canvas.nativeCanvas
    movieGhostVeilPaint.alpha = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    val outer = native.save()
    native.saveLayer(0f, 0f, size.width, size.height, movieGhostVeilPaint)
    native.concat(plane.matrix)
    drawText(
        art.layout,
        color = Color.White,
        topLeft = Offset(-art.layout.size.width / 2f, -art.layout.size.height / 2f),
    )
    native.restoreToCount(outer)
}

/** 切歌时的正方形封面。图片按比例放进方框，不拉成横幅。旁边是这一首的歌名和歌手，跟封面在同一块平面上。 */
private fun DrawScope.drawMovieCover(
    shot: MovieCoverShot,
    bitmap: ImageBitmap?,
    caption: MovieCoverCaption?,
    view: MovieView,
    plane: MoviePlane,
    accent: Color,
) {
    val face = movieFaceFade(view.plateFacing(shot.basis))
    if (face <= 0.004f) return
    val half = shot.side * 0.5f
    if (caption != null) drawMovieCoverCaption(shot, caption, face, view, plane)
    val z = view.plane(shot.px, shot.py, shot.pz, shot.basis, 1f, half, half, plane)
    if (z < 0f) return
    val native = drawContext.canvas.nativeCanvas
    native.save()
    native.concat(plane.matrix)
    drawRect(
        color = Color(0xFF16130F).copy(alpha = face),
        topLeft = Offset(-half, -half),
        size = Size(shot.side, shot.side),
    )
    if (bitmap == null) {
        val inset = shot.side * 0.08f
        drawRect(
            color = accent.copy(alpha = face),
            topLeft = Offset(-half + inset, -half + inset),
            size = Size(shot.side - inset * 2f, shot.side - inset * 2f),
        )
    } else {
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)
        val scale = min(shot.side / bw, shot.side / bh)
        val dw = (bw * scale).roundToInt().coerceAtLeast(1)
        val dh = (bh * scale).roundToInt().coerceAtLeast(1)
        drawImage(
            bitmap,
            dstOffset = IntOffset(-dw / 2, -dh / 2),
            dstSize = IntSize(dw, dh),
            alpha = face,
        )
    }
    native.restore()
}

private fun DrawScope.drawMovieCoverCaption(
    shot: MovieCoverShot,
    caption: MovieCoverCaption,
    face: Float,
    view: MovieView,
    plane: MoviePlane,
) {
    val toward = if (caption.right) 1f else -1f
    val gap = shot.side / MovieCoverSide * MovieCaptionGap
    val cx = toward * (shot.side * 0.5f + gap + caption.width / 2f)
    val b = shot.basis
    val z = view.plane(
        shot.px + b[0] * cx,
        shot.py + b[3] * cx,
        shot.pz + b[6] * cx,
        b,
        1f,
        caption.width / 2f,
        caption.height / 2f,
        plane,
    )
    if (z < 0f) return
    val left = -caption.width / 2f
    val top = -caption.height / 2f
    fun x(layout: TextLayoutResult) = if (caption.right) left else -left - layout.size.width
    val native = drawContext.canvas.nativeCanvas
    native.save()
    native.concat(plane.matrix)
    drawText(caption.title, color = Color.White, topLeft = Offset(x(caption.title), top), alpha = face)
    caption.artist?.let { artist ->
        drawText(
            artist,
            color = Color.White,
            topLeft = Offset(x(artist), top + caption.title.size.height + caption.lineGap),
            alpha = MovieCaptionArtistAlpha * face,
        )
    }
    native.restore()
}

/** 歌名最多两行，歌手一行，过长省略。窄屏放不下时不显示，封面照旧居中。 */
private fun movieCoverCaption(
    measurer: TextMeasurer,
    title: String,
    artists: String,
    right: Boolean,
    w: Float,
    h: Float,
    density: Density,
): MovieCoverCaption? {
    val name = title.trim()
    if (name.isEmpty()) return null
    val maxW = min(h * MovieCaptionMaxW, w * 0.9f - h * (MovieCoverSide + MovieCaptionGap))
    if (maxW < h * 0.2f) return null
    val align = if (right) TextAlign.Left else TextAlign.Right
    val titlePx = h * MovieCaptionTitle
    val titleLayout = measurer.measure(
        text = name,
        style = TextStyle(
            color = Color.White,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = with(density) { titlePx.toSp() },
            lineHeight = with(density) { (titlePx * 1.24f).toSp() },
            textAlign = align,
        ),
        overflow = TextOverflow.Ellipsis,
        softWrap = true,
        maxLines = 2,
        constraints = Constraints(maxWidth = maxW.roundToInt()),
        density = density,
    )
    val artistPx = h * MovieCaptionArtist
    val artistLayout = artists.trim().takeIf { it.isNotEmpty() }?.let {
        measurer.measure(
            text = it,
            style = TextStyle(
                color = Color.White,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = with(density) { artistPx.toSp() },
                lineHeight = with(density) { (artistPx * 1.3f).toSp() },
                textAlign = align,
            ),
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
            maxLines = 1,
            constraints = Constraints(maxWidth = maxW.roundToInt()),
            density = density,
        )
    }
    return MovieCoverCaption(titleLayout, artistLayout, right, h * 0.018f)
}

/**
 * 有逐字时间时，颜色沿着每个字从左扫到右，扫过的部分才是封面色。
 * 扫到哪个字，强调色就停在那个字的前沿。没有逐字时间的歌词仍按整句亮起。
 * 整句结束后才由 [settle] 收到白。
 */
private fun DrawScope.drawMovieKaraoke(
    art: MovieLineArt,
    topLeft: Offset,
    positionMs: Long,
    shortenMs: Long,
    accent: Color,
    bright: Float,
    alpha: Float,
    settle: Float,
) {
    val layout = art.layout
    val glyphs = art.glyphs
    if (glyphs.isEmpty()) return
    val sung = movieSungEdge(art, positionMs, shortenMs, bright)
    if (art.words.isEmpty() || sung.isNaN()) {
        drawMovieGlyphGlow(art, topLeft, accent, alpha, settle)
        for (i in glyphs.indices) {
            val glyph = glyphs[i] ?: continue
            drawText(
                glyph,
                color = movieInk(bright, alpha, accent, settle),
                topLeft = movieGlyphTopLeft(layout, glyph, i, topLeft),
            )
        }
        return
    }
    drawMovieSweepHead(layout, glyphs, topLeft, sung, accent, alpha)
    for (i in glyphs.indices) {
        val glyph = glyphs[i] ?: continue
        drawText(
            glyph,
            color = movieInk(0f, alpha, accent, settle),
            topLeft = movieGlyphTopLeft(layout, glyph, i, topLeft),
        )
    }
    val ink = movieInk(1f, alpha, accent, settle)
    val full = sung.toInt().coerceIn(0, glyphs.size)
    for (i in 0 until full) {
        val glyph = glyphs[i] ?: continue
        drawMovieSweptGlyph(art, glyph, i, topLeft, 1f, ink, alpha, accent, settle)
    }
    val head = full
    val frac = (sung - head).coerceIn(0f, 1f)
    if (head in glyphs.indices && frac > 0.001f) {
        val glyph = glyphs[head] ?: return
        drawMovieSweptGlyph(art, glyph, head, topLeft, frac, ink, alpha, accent, settle)
    }
}

/** 扫过一个字的左侧。裁的是这个字自己，不是整句的方框。光晕用这一个字的位图，不用文字阴影。 */
private fun DrawScope.drawMovieSweptGlyph(
    art: MovieLineArt,
    glyph: TextLayoutResult,
    index: Int,
    topLeft: Offset,
    frac: Float,
    color: Color,
    alpha: Float,
    accent: Color,
    settle: Float,
) {
    val origin = movieGlyphTopLeft(art.layout, glyph, index, topLeft)
    val width = glyph.size.width.toFloat()
    val height = glyph.size.height.toFloat()
    if (width < 0.4f || height < 0.4f || frac <= 0f) return
    val pad = art.glowPad.toFloat()
    clipRect(
        left = origin.x - pad,
        top = origin.y - pad,
        right = origin.x + width * frac.coerceIn(0f, 1f),
        bottom = origin.y + height + pad,
    ) {
        drawMovieGlyphHalo(art, index, origin, accent, alpha * 0.8f, settle)
        drawText(
            glyph,
            color = color,
            topLeft = origin,
        )
    }
}

/** 扫在当前这个字上的前沿，跟着已唱到的位置走。 */
private fun DrawScope.drawMovieSweepHead(
    layout: TextLayoutResult,
    glyphs: Array<TextLayoutResult?>,
    topLeft: Offset,
    sung: Float,
    accent: Color,
    alpha: Float,
) {
    if (sung <= 0.001f) return
    val head = sung.toInt().coerceIn(0, glyphs.lastIndex)
    val glyph = glyphs[head] ?: return
    val frac = (sung - head).coerceIn(0f, 1f)
    if (head < glyphs.lastIndex && frac <= 0.001f) return
    if (frac >= 0.999f && head == glyphs.lastIndex) return
    val origin = movieGlyphTopLeft(layout, glyph, head, topLeft)
    val hx = origin.x + glyph.size.width.toFloat() * frac
    val hy = origin.y + glyph.size.height.toFloat() * 0.5f
    val radius = glyph.size.height.toFloat().coerceAtLeast(1f) * 0.95f
    drawCircle(
        brush = Brush.radialGradient(
            0f to accent.copy(alpha = 0.42f * alpha),
            1f to Color.Transparent,
            center = Offset(hx, hy),
            radius = radius,
        ),
        radius = radius,
        center = Offset(hx, hy),
    )
}

/** 已唱到的字符位置。没有逐字时间时返回 NaN，整句共用 [bright]。 */
private fun movieSungEdge(
    art: MovieLineArt,
    positionMs: Long,
    shortenMs: Long,
    bright: Float,
): Float {
    if (art.words.isEmpty()) return if (bright > 0.001f) Float.NaN else 0f
    var sung = 0f
    val last = art.words.lastIndex
    for (i in art.words.indices) {
        val start = art.wordRanges[i * 2]
        val end = art.wordRanges[i * 2 + 1]
        if (start < 0) continue
        val p = lyricSweepProgress(art.words[i], positionMs, if (i == last) shortenMs else 0L)
        if (p <= 0f) break
        if (p >= 1f) {
            sung = end.toFloat()
            continue
        }
        sung = start + (end - start) * p
        break
    }
    return sung
}

/**
 * 凝聚窗口。基准时长走完就停，不摊满整句。
 * 这句在切走前放不下基准时长时，把整段曲线压进截止点，开头就加速，刚好走完。
 */
internal fun movieGatherWindowMs(
    spanMs: Long,
    leadMs: Long,
    baselineMs: Long = MovieGatherBaselineMs,
): Long {
    val span = spanMs.coerceAtLeast(1L)
    val lead = leadMs.coerceIn(0L, span - 1L)
    val deadline = (span - lead).coerceAtLeast(1L)
    return minOf(baselineMs.coerceAtLeast(1L), deadline)
}

/** 已播放毫秒映射到 0..1。缓入缓出，到窗口末尾为 1，之后保持拼完。 */
internal fun movieNextGather(elapsedMs: Long, windowMs: Long): Float {
    val u = (elapsedMs.coerceAtLeast(0L).toFloat() / windowMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    return u * u * (3f - 2f * u)
}

/** 粒子先走完并在笔画上停住，字再沿着这些点淡出来。 */
internal fun movieGatherTravel(t: Float): Float = movieStep(0f, 0.62f, t.coerceIn(0f, 1f))

/** 粒子已经拼成字之后，正式字形才淡入。 */
internal fun movieGatherGlyph(t: Float): Float = movieStep(0.78f, 1f, t)

/**
 * 凝聚自己走时。播放时跟歌曲进度，拖动进度会跳。
 * 暂停只停歌曲，不冻住这段动画。
 */
private class MovieGatherClock {
    private var line = Int.MIN_VALUE
    private var elapsed = 0L
    private var stamp = 0L
    private var song = 0L
    private var held = false

    fun sample(lineIndex: Int, songElapsed: Long, paused: Boolean, nowNs: Long): Long {
        val songNow = songElapsed.coerceAtLeast(0L)
        if (lineIndex != line || stamp == 0L) {
            line = lineIndex
            elapsed = songNow
            song = songNow
            stamp = nowNs
            held = false
            return elapsed
        }
        val wall = ((nowNs - stamp) / 1_000_000L).coerceIn(0L, 100L)
        stamp = nowNs
        val jumped = songNow > song + wall + 80L || songNow + 80L < song
        song = songNow
        when {
            jumped -> {
                elapsed = songNow
                held = false
            }
            paused -> {
                elapsed += wall
                held = true
            }
            held && songNow < elapsed -> Unit
            else -> {
                held = false
                elapsed = songNow
            }
        }
        return elapsed
    }
}

/** 整句唱完之后才开始把封面色缓动到白。唱的过程中已唱过的字保持封面色。 */
internal fun movieLineSettle(positionMs: Long, endMs: Long, animMs: Long = MovieLineSettleMs): Float {
    if (positionMs <= endMs) return 0f
    val u = ((positionMs - endMs).toFloat() / animMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    return u * u * (3f - 2f * u)
}

private val movieMapPoint = FloatArray(2)
private val movieClonePoint = FloatArray(3)
private val movieLocalPoint = FloatArray(2)
private val movieGatherPick = IntArray(3)
private val EmptySeeds = FloatArray(0)
private val EmptyActors = IntArray(0)
private val gatherRaster = CanvasDrawScope()

private fun DrawScope.drawMovieGather(
    art: MovieLineArt,
    seeds: FloatArray,
    topLeft: Offset,
    plane: MoviePlane,
    actors: IntArray,
    swarm: MovieSwarm,
    view: MovieView,
    bass: Float,
    gather: Float,
    alpha: Float,
) {
    if (actors.isEmpty()) return
    val t = gather.coerceIn(0f, 1f)
    val move = movieGatherTravel(t)
    val show = 1f - movieStep(0.82f, 1f, t)
    if (show < 0.02f) return
    var n = 0
    var i = 0
    while (i + 2 < seeds.size) {
        val destX = topLeft.x + seeds[i]
        val destY = topLeft.y + seeds[i + 1]
        val side = seeds[i + 2]
        val actor = actors[n % actors.size]
        var landed = swarm.clonePoint(view, actor, n * 11 + 5, bass, movieClonePoint)
        if (!landed && actors.size > 1) {
            landed = swarm.clonePoint(view, actors[(n + 1) % actors.size], n * 11 + 5, bass, movieClonePoint)
        }
        if (landed && plane.toLocal(movieClonePoint[0], movieClonePoint[1], movieLocalPoint)) {
            val particle = show * alpha
            if (particle >= 0.02f && side > 0.5f) {
                val x = lerp(movieLocalPoint[0], destX, move)
                val y = lerp(movieLocalPoint[1], destY, move)
                drawRect(
                    color = Color.White.copy(alpha = particle),
                    topLeft = Offset(x - side * 0.5f, y - side * 0.5f),
                    size = Size(side, side),
                )
            }
        }
        n++
        i += 3
    }
}

private fun movieGlyphTopLeft(
    layout: TextLayoutResult,
    glyph: TextLayoutResult,
    index: Int,
    topLeft: Offset,
): Offset {
    val line = layout.getLineForOffset(index)
    return Offset(
        topLeft.x + layout.getHorizontalPosition(index, true),
        topLeft.y + layout.getLineBaseline(line) - glyph.getLineBaseline(0),
    )
}

/** 蒙版就是正在显示的那套字形。粒子只有盖在墨迹上的部分能留下来。 */
private fun DrawScope.drawMovieInkMask(art: MovieLineArt, topLeft: Offset) {
    val layout = art.layout
    for (i in art.glyphs.indices) {
        val glyph = art.glyphs[i] ?: continue
        drawText(glyph, color = Color.White, topLeft = movieGlyphTopLeft(layout, glyph, i, topLeft))
    }
}

private val movieInkMaskPaint = AndroidPaint().apply {
    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
}

private val movieGhostVeilPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
    color = AndroidColor.WHITE
}

/**
 * 落点来自真正画出来的字形，不另起一套字体路径。
 * 每个方块在光栅里整块都落在实心墨迹内，再按格子均匀取，避免堆在字外或边缘抗锯齿上。
 */
private fun movieGatherSeeds(
    layout: TextLayoutResult,
    glyphs: Array<TextLayoutResult?>,
    sizePx: Float,
): MovieGatherField {
    val raw = ArrayList<Float>(MovieGatherDots * 3)
    val radius = (sizePx * 0.032f).roundToInt().coerceIn(2, 5)
    val spacing = movieInkSide(radius)
    for (index in glyphs.indices) {
        val glyph = glyphs[index] ?: continue
        val gw = glyph.size.width
        val gh = glyph.size.height
        if (gw < 1 || gh < 1 || gw > 720 || gh > 720) continue
        val line = layout.getLineForOffset(index)
        val ox = layout.getHorizontalPosition(index, true)
        val oy = layout.getLineBaseline(line) - glyph.getLineBaseline(0)
        val bitmap = ImageBitmap(gw, gh, ImageBitmapConfig.Argb8888)
        val drew = runCatching {
            gatherRaster.draw(
                density = Density(1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = ComposeCanvas(bitmap),
                size = Size(gw.toFloat(), gh.toFloat()),
            ) {
                drawText(glyph, color = Color.White, topLeft = Offset.Zero)
            }
        }.isSuccess
        if (!drew) continue
        val pixels = IntArray(gw * gh)
        if (runCatching { bitmap.readPixels(pixels) }.isFailure) continue
        val before = raw.size
        movieInkSquares(pixels, gw, gh, ox, oy, radius, raw)
        if (raw.size == before) movieInkSquares(pixels, gw, gh, ox, oy, 1, raw)
    }
    if (raw.isEmpty()) return MovieGatherField(FloatArray(0), spacing)
    val count = raw.size / 3
    if (count <= MovieGatherDots) return MovieGatherField(raw.toFloatArray(), spacing)
    val stride = (count / MovieGatherDots).coerceAtLeast(1)
    if (stride == 1) return MovieGatherField(raw.toFloatArray(), spacing)
    val kept = ArrayList<Float>(MovieGatherDots * 3)
    var n = 0
    var i = 0
    while (i + 2 < raw.size) {
        if (n % stride == 0) {
            kept += raw[i]
            kept += raw[i + 1]
            kept += raw[i + 2]
        }
        n++
        i += 3
    }
    return MovieGatherField(kept.toFloatArray(), spacing)
}

private fun movieInkSide(radius: Int): Float = (radius * 2 + 1).toFloat()

/** 方块的每个像素都要落在实心笔画里，中心再按步长铺开。 */
private fun movieInkSquares(
    pixels: IntArray,
    gw: Int,
    gh: Int,
    ox: Float,
    oy: Float,
    radius: Int,
    out: ArrayList<Float>,
) {
    val side = movieInkSide(radius)
    val step = (side * 0.8f).roundToInt().coerceAtLeast(2)
    var y = radius
    while (y < gh - radius) {
        var x = radius
        while (x < gw - radius) {
            if (movieInkCovers(pixels, gw, x, y, radius)) {
                out += ox + x + 0.5f
                out += oy + y + 0.5f
                out += side
            }
            x += step
        }
        y += step
    }
}

private fun movieInkCovers(pixels: IntArray, gw: Int, cx: Int, cy: Int, radius: Int): Boolean {
    val x0 = cx - radius
    val y0 = cy - radius
    val x1 = cx + radius
    val y1 = cy + radius
    if (x0 < 0 || y0 < 0 || x1 >= gw || y1 >= pixels.size / gw) return false
    var y = y0
    while (y <= y1) {
        val row = y * gw
        var x = x0
        while (x <= x1) {
            val a = (pixels[row + x] ushr 24) and 0xFF
            if (a < 168) return false
            x++
        }
        y++
    }
    return true
}

private class MovieGatherField(val points: FloatArray, val spacing: Float)

/**
 * 未唱是默认色。正在唱的字和前面已经唱过的字都是封面色。
 * 整句播放结束后，[settle] 才把这一整句缓动到白。
 */
internal fun movieInk(gain: Float, alpha: Float, accent: Color, settle: Float = 0f): Color {
    val g = gain.coerceIn(0f, 1f)
    val a = alpha.coerceIn(0f, 1f)
    if (g <= 0f) return MovieUnsungInk.copy(alpha = MovieUnsungInk.alpha * a)
    val playing = accent.copy(alpha = a)
    val w = settle.coerceIn(0f, 1f)
    if (w <= 0f) return playing
    val white = MovieSungInk.copy(alpha = a)
    if (w >= 1f) return white
    return lerpColor(playing, white, w)
}

/**
 * 光晕跟这一个字的位图走。文字阴影会进字形缓存，别的歌词里同一个字会提前亮。
 */
private fun DrawScope.drawMovieGlyphGlow(
    art: MovieLineArt,
    topLeft: Offset,
    accent: Color,
    alpha: Float,
    settle: Float,
) {
    val layout = art.layout
    for (i in art.glyphs.indices) {
        val glyph = art.glyphs[i] ?: continue
        drawMovieGlyphHalo(
            art,
            i,
            movieGlyphTopLeft(layout, glyph, i, topLeft),
            accent,
            alpha * 0.45f,
            settle,
        )
    }
}

private fun DrawScope.drawMovieGlyphHalo(
    art: MovieLineArt,
    index: Int,
    origin: Offset,
    accent: Color,
    alpha: Float,
    settle: Float,
) {
    val glow = art.glows.getOrNull(index) ?: return
    if (alpha <= 0.004f) return
    val tint = lerpColor(accent, Color.White, settle.coerceIn(0f, 1f))
    val pad = art.glowPad
    drawImage(
        glow,
        dstOffset = IntOffset(
            (origin.x - pad).roundToInt(),
            (origin.y - pad).roundToInt(),
        ),
        alpha = alpha.coerceIn(0f, 1f),
        colorFilter = ColorFilter.tint(tint.copy(alpha = 1f), BlendMode.SrcIn),
    )
}

private fun movieGlowPad(sizePx: Float): Int {
    val radius = (sizePx * 0.22f).coerceIn(2f, sizePx * 0.36f)
    return ceil(radius * 2.4f).toInt().coerceAtLeast(2)
}

/** 每个字单独模糊成一张光晕，不经过文字阴影。 */
private fun rasterMovieGlyphGlow(glyph: TextLayoutResult, sizePx: Float, pad: Int): ImageBitmap? {
    val gw = glyph.size.width
    val gh = glyph.size.height
    if (gw < 1 || gh < 1 || gw > 720 || gh > 720 || pad < 1) return null
    val sharp = ImageBitmap(gw, gh, ImageBitmapConfig.Argb8888)
    val drew = runCatching {
        gatherRaster.draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = ComposeCanvas(sharp),
            size = Size(gw.toFloat(), gh.toFloat()),
        ) {
            drawText(glyph, color = Color.White, topLeft = Offset.Zero)
        }
    }.isSuccess
    if (!drew) return null
    val pixels = IntArray(gw * gh)
    if (runCatching { sharp.readPixels(pixels) }.isFailure) return null
    val src = Bitmap.createBitmap(pixels, gw, gh, Bitmap.Config.ARGB_8888)
    val radius = (sizePx * 0.22f).coerceIn(2f, sizePx * 0.36f)
    val out = Bitmap.createBitmap(gw + pad * 2, gh + pad * 2, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(out).drawBitmap(
        src,
        pad.toFloat(),
        pad.toFloat(),
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
        },
    )
    src.recycle()
    return out.asImageBitmap()
}

/** 一句排好的字。坐标以主句中心为原点；[top]/[bottom] 含翻译行。 */
private class MovieLineArt(
    val layout: TextLayoutResult,
    val glyphs: Array<TextLayoutResult?>,
    val glows: Array<ImageBitmap?>,
    val glowPad: Int,
    val words: List<LyricWord>,
    val wordRanges: IntArray,
    val inkW: Float,
    val sizePx: Float,
    val companion: TextLayoutResult?,
    val companionBelow: Boolean,
    val companionY: Float,
    val top: Float,
    val bottom: Float,
) {
    val halfH: Float get() = max(-top, bottom)
    val halfW: Float get() = max(inkW, companion?.size?.width?.toFloat() ?: 0f) / 2f

    var gatherSpacingPx: Float = 4f
        private set

    private var gatherField: FloatArray? = null
    private var gatherActors: IntArray? = null

    fun gatherSeeds(): FloatArray {
        val held = gatherField
        if (held != null) return held
        val built = movieGatherSeeds(layout, glyphs, sizePx)
        gatherSpacingPx = built.spacing
        gatherField = built.points
        return built.points
    }

    fun gatherActors(picked: IntArray, count: Int): IntArray {
        val held = gatherActors
        if (held != null && held.isNotEmpty()) return held
        val copy = IntArray(count) { picked[it] }
        gatherActors = copy
        return copy
    }

    fun clearGatherActors() {
        gatherActors = null
    }
}

private class MovieArtCache(
    private val lines: List<LrcLine>,
    private val companions: List<LrcLine?>,
    private val originalOnTop: Boolean,
    private val measurer: TextMeasurer,
    private val density: Density,
    private val w: Float,
    private val h: Float,
) {
    private val built = HashMap<Int, MovieLineArt?>()

    fun line(index: Int): MovieLineArt? {
        if (index !in lines.indices) return null
        if (built.containsKey(index)) return built[index]
        val art = buildMovieLineArt(
            line = lines[index],
            companion = companions.getOrNull(index),
            companionBelow = originalOnTop,
            measurer = measurer,
            density = density,
            w = w,
            h = h,
        )
        built[index] = art
        return art
    }
}

private fun buildMovieLineArt(
    line: LrcLine,
    companion: LrcLine?,
    companionBelow: Boolean,
    measurer: TextMeasurer,
    density: Density,
    w: Float,
    h: Float,
): MovieLineArt? {
    val text = line.text
    if (text.isBlank()) return null
    val sizePx = fitMovieLineSize(measurer, text, w, h, density)
    val layout = measureMovieLine(measurer, text, sizePx, w, density)
    val glyphStyle = movieMainStyle(sizePx, density).copy(textAlign = TextAlign.Left)
    val glyphs = Array(text.length) { i ->
        val ch = text[i]
        if (ch == '\n' || ch == '\r') {
            null
        } else {
            measurer.measure(
                text = ch.toString(),
                style = glyphStyle,
                overflow = TextOverflow.Clip,
                softWrap = false,
                maxLines = 1,
                constraints = Constraints(maxWidth = (sizePx * 4f).roundToInt().coerceAtLeast(1)),
                density = density,
            )
        }
    }
    var inkW = 0f
    for (l in 0 until layout.lineCount) {
        inkW = max(inkW, layout.getLineRight(l) - layout.getLineLeft(l))
    }

    var words = if (line.words.isNotEmpty()) line.karaokeWords() else emptyList()
    var ranges = IntArray(0)
    if (words.isNotEmpty()) {
        ranges = mapMovieWordRanges(text, words)
        var mapped = 0
        for (i in words.indices) if (ranges[i * 2] >= 0) mapped++
        if (mapped * 2 < words.size) {
            words = emptyList()
            ranges = IntArray(0)
        }
    }
    val companionLayout = companion?.text
        ?.takeIf { it.isNotBlank() && it != text }
        ?.let { measureMovieCompanion(measurer, it, sizePx, w, h, density) }
    val halfMain = layout.size.height / 2f
    var top = -halfMain
    var bottom = halfMain
    var companionY = 0f
    if (companionLayout != null) {
        val reach = halfMain + h * 0.016f + companionLayout.size.height / 2f
        companionY = if (companionBelow) reach else -reach
        if (companionBelow) {
            bottom = reach + companionLayout.size.height / 2f
        } else {
            top = -reach - companionLayout.size.height / 2f
        }
    }
    val glowPad = movieGlowPad(sizePx)
    val glows = Array(glyphs.size) { i ->
        val glyph = glyphs[i] ?: return@Array null
        rasterMovieGlyphGlow(glyph, sizePx, glowPad)
    }
    return MovieLineArt(
        layout = layout,
        glyphs = glyphs,
        glows = glows,
        glowPad = glowPad,
        words = words,
        wordRanges = ranges,
        inkW = inkW,
        sizePx = sizePx,
        companion = companionLayout,
        companionBelow = companionBelow,
        companionY = companionY,
        top = top,
        bottom = bottom,
    )
}

/** 短句用大字。长句保持一行，只在宽过大约 2.8 屏时才缩小，剩下的交给镜头横移。 */
private fun fitMovieLineSize(
    measurer: TextMeasurer,
    text: String,
    w: Float,
    h: Float,
    density: Density,
): Float {
    val hero = h * 0.108f
    val ink = movieMeasuredInk(measurer, text, hero, w, density)
    val cap = w * 2.8f
    if (ink <= cap || ink <= 1f) return hero
    return (hero * cap / ink).coerceAtLeast(h * 0.05f)
}

private fun movieMeasuredInk(
    measurer: TextMeasurer,
    text: String,
    sizePx: Float,
    w: Float,
    density: Density,
): Float {
    val layout = measureMovieLine(measurer, text, sizePx, w, density)
    var ink = 0f
    for (i in 0 until layout.lineCount) {
        ink = max(ink, layout.getLineRight(i) - layout.getLineLeft(i))
    }
    return ink
}

private fun movieMainStyle(sizePx: Float, density: Density): TextStyle = TextStyle(
    color = Color.White,
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Black,
    fontSize = with(density) { sizePx.toSp() },
    lineHeight = with(density) { (sizePx * 1.2f).toSp() },
    textAlign = TextAlign.Center,
)

private fun measureMovieLine(
    measurer: TextMeasurer,
    text: String,
    sizePx: Float,
    w: Float,
    density: Density,
): TextLayoutResult = measurer.measure(
    text = text,
    style = movieMainStyle(sizePx, density),
    overflow = TextOverflow.Clip,
    softWrap = false,
    maxLines = 1,
    constraints = Constraints(maxWidth = (w * 8f).roundToInt().coerceAtLeast(1)),
    density = density,
)

private fun measureMovieCompanion(
    measurer: TextMeasurer,
    text: String,
    mainSizePx: Float,
    w: Float,
    h: Float,
    density: Density,
): TextLayoutResult {
    val sizePx = minOf(h * 0.042f, mainSizePx * 0.46f)
    return measurer.measure(
        text = text,
        style = TextStyle(
            color = Color.White,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = with(density) { sizePx.toSp() },
            lineHeight = with(density) { (sizePx * 1.25f).toSp() },
            textAlign = TextAlign.Center,
        ),
        overflow = TextOverflow.Ellipsis,
        softWrap = true,
        maxLines = 2,
        constraints = Constraints(maxWidth = (w * 0.66f).roundToInt().coerceAtLeast(1)),
        density = density,
    )
}

private fun mapMovieWordRanges(text: String, words: List<LyricWord>): IntArray {
    val out = IntArray(words.size * 2) { -1 }
    var cursor = 0
    for (i in words.indices) {
        val token = words[i].text
        if (token.isEmpty()) continue
        var at = text.indexOf(token, cursor)
        var len = token.length
        if (at < 0) {
            val trimmed = token.trim()
            if (trimmed.isEmpty()) continue
            at = text.indexOf(trimmed, cursor)
            len = trimmed.length
        }
        if (at < 0) continue
        out[i * 2] = at
        out[i * 2 + 1] = at + len
        cursor = at + len
    }
    return out
}

// ---- 漂浮物 ----

/** 单位尺寸的十字、三角、菱形、方框，中心在原点。 */
private fun movieDecoPaths(): Array<Path> {
    val plus = Path().apply {
        addRect(Rect(-0.5f, -0.14f, 0.5f, 0.14f))
        addRect(Rect(-0.14f, -0.5f, 0.14f, 0.5f))
    }
    val triangle = Path().apply {
        moveTo(0f, -0.5f)
        lineTo(0.5f, 0.38f)
        lineTo(-0.5f, 0.38f)
        close()
    }
    val diamond = Path().apply {
        moveTo(0f, -0.5f)
        lineTo(0.5f, 0f)
        lineTo(0f, 0.5f)
        lineTo(-0.5f, 0f)
        close()
    }
    val frame = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(-0.5f, -0.5f, 0.5f, 0.5f))
        addRect(Rect(-0.36f, -0.36f, 0.36f, 0.36f))
    }
    return arrayOf(plus, triangle, diamond, frame)
}

private class MovieDotModel(val pts: FloatArray) {
    val count: Int get() = pts.size / 3
}

/**
 * 点阵立体和几何碎片，都放在世界坐标里，由同一台摄像机投影，所以远近视差是真的。
 * 每个各自缓慢漂移、变速自转；飘出画面或被镜头穿过就在前方远处悄悄重生。
 * 没有队形，也没有统一的节拍。
 */
private class MovieSwarm(seed: Long, private val models: Array<MovieDotModel>) {
    private val n = MovieDotActors + MovieDecoKinds.size
    private val kind = IntArray(n)
    private val x = FloatArray(n)
    private val y = FloatArray(n)
    private val z = FloatArray(n)
    private val vx = FloatArray(n)
    private val vy = FloatArray(n)
    private val vz = FloatArray(n)
    private val wander = FloatArray(n)
    private val freq = FloatArray(n)
    private val phase = FloatArray(n)
    private val size = FloatArray(n)
    private val base = FloatArray(n)
    private val rotA = FloatArray(n)
    private val rotB = FloatArray(n)
    private val rotC = FloatArray(n)
    private val spinA = FloatArray(n)
    private val spinB = FloatArray(n)
    private val spinC = FloatArray(n)
    private val born = FloatArray(n)
    private val rnd = Random(seed * 131L + 3L)
    private val spot = FloatArray(3)
    private val m = FloatArray(9)
    private val r = FloatArray(9)
    private var lastT = Float.NaN

    init {
        val dots = IntArray(MovieDotActors) { it % models.size }
        dots.shuffle(rnd)
        for (i in 0 until MovieDotActors) kind[i] = dots[i]
        for (j in MovieDecoKinds.indices) kind[MovieDotActors + j] = MovieDecoBase + MovieDecoKinds[j]
    }

    fun step(view: MovieView, t: Float) {
        if (lastT.isNaN()) {
            for (i in 0 until n) spawn(i, view, t, initial = true)
            lastT = t
            return
        }
        val dt = (t - lastT).coerceIn(0f, 0.1f)
        lastT = t
        val f = view.f
        for (i in 0 until n) {
            val tf = t * freq[i]
            x[i] += dt * (vx[i] + wander[i] * sin(tf + phase[i]))
            y[i] += dt * (vy[i] + wander[i] * cos(tf * 0.83f + phase[i] * 1.7f))
            z[i] += dt * (vz[i] + wander[i] * 0.6f * sin(tf * 1.27f + phase[i] * 2.3f))
            val wob = 0.55f + 0.45f * sin(tf * 0.61f + phase[i] * 0.7f)
            rotA[i] += dt * spinA[i] * wob
            rotB[i] += dt * spinB[i] * (1.4f - wob)
            rotC[i] += dt * spinC[i]
            view.point(x[i], y[i], z[i])
            val zc = view.q[2]
            val reachX = zc * view.cx / f * 1.6f + size[i]
            val reachY = zc * view.cy / f * 1.6f + size[i]
            if (zc < f * 0.28f || zc > f * 6.6f || abs(view.q[0]) > reachX || abs(view.q[1]) > reachY) {
                spawn(i, view, t, initial = false)
            }
        }
    }

    private fun spawn(i: Int, view: MovieView, t: Float, initial: Boolean) {
        val f = view.f
        val zc = f * if (initial) rnd.range(0.9f, 5.2f) else rnd.range(2.4f, 5.4f)
        var u = 0f
        var v = 0f
        for (attempt in 0 until 8) {
            u = rnd.range(-1.2f, 1.2f)
            v = rnd.range(-1.05f, 1.05f)
            if (abs(u) > 0.42f || abs(v) > 0.5f) break
        }
        view.toWorld(u * zc * view.cx / f, v * zc * view.cy / f, zc, spot)
        x[i] = spot[0]
        y[i] = spot[1]
        z[i] = spot[2]
        val dot = kind[i] < MovieDecoBase
        size[i] = f * if (dot) rnd.range(0.08f, 0.15f) else rnd.range(0.06f, 0.2f)
        base[i] = if (dot) rnd.range(0.6f, 1f) else rnd.range(0.07f, 0.16f)
        val speed = f * rnd.range(0.008f, 0.03f)
        val heading = rnd.nextFloat() * MovieTau
        vx[i] = cos(heading) * speed
        vy[i] = sin(heading) * speed * 0.7f
        vz[i] = f * rnd.range(-0.03f, 0.015f)
        wander[i] = f * rnd.range(0.01f, 0.035f)
        freq[i] = rnd.range(0.12f, 0.42f)
        phase[i] = rnd.nextFloat() * MovieTau
        rotA[i] = rnd.nextFloat() * MovieTau
        rotB[i] = rnd.range(-0.6f, 0.6f)
        rotC[i] = rnd.nextFloat() * MovieTau
        val turn = if (rnd.nextBoolean()) 1f else -1f
        spinA[i] = turn * if (dot) rnd.range(0.15f, 0.55f) else rnd.range(0.05f, 0.22f)
        spinB[i] = turn * if (dot) rnd.range(0.08f, 0.3f) else rnd.range(0.03f, 0.14f)
        spinC[i] = rnd.range(-0.2f, 0.2f)
        born[i] = if (initial) t - 10f else t
    }

    private fun fade(i: Int, zc: Float, f: Float, t: Float): Float =
        movieStep(0f, 1.2f, t - born[i]) *
            movieStep(0.3f, 0.8f, zc / f) *
            (1f - movieStep(3.4f, 6.4f, zc / f))

    fun drawDecos(scope: DrawScope, view: MovieView, paths: Array<Path>, plane: MoviePlane, t: Float) {
        val native = scope.drawContext.canvas.nativeCanvas
        for (i in 0 until n) {
            if (kind[i] < MovieDecoBase) continue
            movieBasis(rotA[i], rotB[i], rotC[i], m)
            val zc = view.plane(x[i], y[i], z[i], m, size[i], 0.5f, 0.5f, plane)
            if (zc < 0f) continue
            val a = base[i] * fade(i, zc, view.f, t)
            if (a <= 0.003f) continue
            native.save()
            native.concat(plane.matrix)
            scope.drawPath(paths[kind[i] - MovieDecoBase], color = MovieDecoInk.copy(alpha = a))
            native.restore()
        }
    }

    fun drawDots(
        scope: DrawScope,
        view: MovieView,
        buffers: MovieDotBuffers,
        paint: AndroidPaint,
        t: Float,
        low: Float,
        high: Float,
    ) {
        buffers.reset()
        val f = view.f
        val b = view.b
        val boost = 1f + 0.3f * high
        for (i in 0 until n) {
            val km = kind[i]
            if (km >= MovieDecoBase) continue
            view.point(x[i], y[i], z[i])
            val qx = view.q[0]
            val qy = view.q[1]
            val qz = view.q[2]
            if (qz < f * 0.25f) continue
            val a = base[i] * fade(i, qz, f, t)
            if (a <= 0.02f) continue
            val s = size[i] * (1f + 0.12f * low)
            val cA = cos(rotA[i])
            val sA = sin(rotA[i])
            val cB = cos(rotB[i])
            val sB = sin(rotB[i])
            r[0] = cA
            r[1] = 0f
            r[2] = sA
            r[3] = sB * sA
            r[4] = cB
            r[5] = -sB * cA
            r[6] = -cB * sA
            r[7] = sB
            r[8] = cB * cA
            for (row in 0..2) {
                for (col in 0..2) {
                    m[row * 3 + col] = (b[row] * r[col] + b[3 + row] * r[3 + col] + b[6 + row] * r[6 + col]) * s
                }
            }
            val scale = f / qz
            val cls = if (scale < 0.5f) 0 else if (scale < 0.95f) 1 else 2
            val pts = models[km].pts
            var p = 0
            while (p < pts.size) {
                val lx = pts[p]
                val ly = pts[p + 1]
                val lz = pts[p + 2]
                p += 3
                val ox = m[0] * lx + m[1] * ly + m[2] * lz
                val oy = m[3] * lx + m[4] * ly + m[5] * lz
                val oz = m[6] * lx + m[7] * ly + m[8] * lz
                val zz = qz + oz
                if (zz < f * 0.2f) continue
                val front = (0.5f - oz / s * 0.6f).coerceIn(0f, 1f)
                val shine = a * (0.35f + 0.65f * front) * boost
                if (shine < 0.05f) continue
                val level = (shine * MovieDotAlpha.size).toInt().coerceIn(0, MovieDotAlpha.lastIndex)
                val inv = f / zz
                buffers.add(cls * MovieDotAlpha.size + level, view.cx + (qx + ox) * inv, view.cy + (qy + oy) * inv)
            }
        }
        scope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            for (bucket in 0 until buffers.buckets) {
                val used = buffers.used[bucket]
                if (used == 0) continue
                val level = bucket % MovieDotAlpha.size
                val cls = bucket / MovieDotAlpha.size
                paint.strokeWidth = MovieDotWidthDp[level] * MovieDotDepthWidth[cls] * scope.density
                paint.alpha = (MovieDotAlpha[level] * 255f).roundToInt().coerceIn(0, 255)
                native.drawPoints(buffers.xy[bucket], 0, used, paint)
            }
        }
    }

    /** 离这句屏幕位置最近的几块点阵，作为克隆来源。 */
    fun nearestCubes(view: MovieView, sx: Float, sy: Float, out: IntArray): Int {
        val limit = out.size
        if (limit <= 0) return 0
        val bestD = FloatArray(limit) { Float.MAX_VALUE }
        val bestI = IntArray(limit) { -1 }
        val f = view.f
        for (i in 0 until MovieDotActors) {
            view.point(x[i], y[i], z[i])
            val qz = view.q[2]
            if (qz < f * 0.35f || qz > f * 6.2f) continue
            val px = view.cx + view.q[0] * f / qz
            val py = view.cy + view.q[1] * f / qz
            if (abs(px - view.cx) > view.cx * 1.85f || abs(py - view.cy) > view.cy * 1.85f) continue
            val d = (px - sx) * (px - sx) + (py - sy) * (py - sy)
            var slot = -1
            for (k in 0 until limit) {
                if (d < bestD[k]) {
                    slot = k
                    break
                }
            }
            if (slot < 0) continue
            for (k in limit - 1 downTo slot + 1) {
                bestD[k] = bestD[k - 1]
                bestI[k] = bestI[k - 1]
            }
            bestD[slot] = d
            bestI[slot] = i
        }
        var n = 0
        for (k in 0 until limit) {
            if (bestI[k] < 0) break
            out[k] = bestI[k]
            n++
        }
        return n
    }

    /** 方块上某一个点的屏幕位置。克隆从这里飞出，方块本身留在原地。 */
    fun clonePoint(view: MovieView, actor: Int, sample: Int, low: Float, out: FloatArray): Boolean {
        if (actor !in 0 until MovieDotActors) return false
        val km = kind[actor]
        if (km >= MovieDecoBase || km !in models.indices) return false
        val pts = models[km].pts
        val count = pts.size / 3
        if (count <= 0) return false
        val p = ((sample % count) + count) % count * 3
        return dotPoint(view, actor, pts[p], pts[p + 1], pts[p + 2], low, out)
    }

    private fun dotPoint(
        view: MovieView,
        actor: Int,
        lx: Float,
        ly: Float,
        lz: Float,
        low: Float,
        out: FloatArray,
    ): Boolean {
        view.point(x[actor], y[actor], z[actor])
        val qx = view.q[0]
        val qy = view.q[1]
        val qz = view.q[2]
        val f = view.f
        if (qz < f * 0.25f) return false
        val s = size[actor] * (1f + 0.12f * low)
        val cA = cos(rotA[actor])
        val sA = sin(rotA[actor])
        val cB = cos(rotB[actor])
        val sB = sin(rotB[actor])
        val b = view.b
        r[0] = cA
        r[1] = 0f
        r[2] = sA
        r[3] = sB * sA
        r[4] = cB
        r[5] = -sB * cA
        r[6] = -cB * sA
        r[7] = sB
        r[8] = cB * cA
        for (row in 0..2) {
            for (col in 0..2) {
                m[row * 3 + col] = (b[row] * r[col] + b[3 + row] * r[3 + col] + b[6 + row] * r[6 + col]) * s
            }
        }
        val ox = m[0] * lx + m[1] * ly + m[2] * lz
        val oy = m[3] * lx + m[4] * ly + m[5] * lz
        val oz = m[6] * lx + m[7] * ly + m[8] * lz
        val zz = qz + oz
        if (zz < f * 0.2f) return false
        val inv = f / zz
        out[0] = view.cx + (qx + ox) * inv
        out[1] = view.cy + (qy + oy) * inv
        out[2] = s * inv
        return true
    }
}

/** 按亮度档 × 远近档分桶，一桶一次 drawPoints。 */
private class MovieDotBuffers(capacity: Int) {
    val buckets = MovieDotAlpha.size * MovieDotDepthWidth.size
    val xy = Array(buckets) { FloatArray(capacity * 2) }
    val used = IntArray(buckets)

    fun reset() = used.fill(0)

    fun add(bucket: Int, x: Float, y: Float) {
        val arr = xy[bucket]
        val i = used[bucket]
        if (i + 1 >= arr.size) return
        arr[i] = x
        arr[i + 1] = y
        used[bucket] = i + 2
    }
}

private fun movieDotModels(): Array<MovieDotModel> =
    arrayOf(dotCube(7), dotPrism(5, 13), dotCylinder(9, 18), dotPyramid(8))

private fun dotCube(n: Int): MovieDotModel {
    val pts = ArrayList<Float>(n * n * 18)
    fun put(x: Float, y: Float, z: Float) {
        pts += x
        pts += y
        pts += z
    }
    for (a in 0 until n) {
        for (b in 0 until n) {
            val u = a / (n - 1f) - 0.5f
            val v = b / (n - 1f) - 0.5f
            put(u, v, -0.5f)
            put(u, v, 0.5f)
            put(u, -0.5f, v)
            put(u, 0.5f, v)
            put(-0.5f, u, v)
            put(0.5f, u, v)
        }
    }
    return MovieDotModel(pts.toFloatArray())
}

private fun dotPrism(across: Int, tall: Int): MovieDotModel {
    val half = 0.3f
    val halfY = 0.75f
    val pts = ArrayList<Float>()
    fun put(x: Float, y: Float, z: Float) {
        pts += x
        pts += y
        pts += z
    }
    for (a in 0 until across) {
        val u = -half + 2f * half * a / (across - 1f)
        for (b in 0 until tall) {
            val y = -halfY + 2f * halfY * b / (tall - 1f)
            put(u, y, -half)
            put(u, y, half)
            put(-half, y, u)
            put(half, y, u)
        }
        for (b in 0 until across) {
            val v = -half + 2f * half * b / (across - 1f)
            put(u, -halfY, v)
            put(u, halfY, v)
        }
    }
    return MovieDotModel(pts.toFloatArray())
}

private fun dotCylinder(rings: Int, seg: Int): MovieDotModel {
    val r = 0.42f
    val pts = ArrayList<Float>()
    fun put(x: Float, y: Float, z: Float) {
        pts += x
        pts += y
        pts += z
    }
    for (i in 0 until rings) {
        val y = -0.5f + i / (rings - 1f)
        for (j in 0 until seg) {
            val a = j * MovieTau / seg
            put(r * cos(a), y, r * sin(a))
        }
    }
    for (cap in floatArrayOf(-0.5f, 0.5f)) {
        for (j in 0 until 10) {
            val a = j * MovieTau / 10f
            put(r * 0.5f * cos(a), cap, r * 0.5f * sin(a))
        }
    }
    return MovieDotModel(pts.toFloatArray())
}

private fun dotPyramid(n: Int): MovieDotModel {
    val apexY = -0.55f
    val baseY = 0.45f
    val corners = arrayOf(
        floatArrayOf(-0.5f, -0.5f),
        floatArrayOf(0.5f, -0.5f),
        floatArrayOf(0.5f, 0.5f),
        floatArrayOf(-0.5f, 0.5f),
    )
    val pts = ArrayList<Float>()
    fun put(x: Float, y: Float, z: Float) {
        pts += x
        pts += y
        pts += z
    }
    for (f in 0 until 4) {
        val b0 = corners[f]
        val b1 = corners[(f + 1) % 4]
        for (row in 1..n) {
            val t = row / n.toFloat()
            val y = lerp(apexY, baseY, t)
            for (c in 0..row) {
                val s = c / row.toFloat()
                put(t * lerp(b0[0], b1[0], s), y, t * lerp(b0[1], b1[1], s))
            }
        }
    }
    put(0f, apexY, 0f)
    for (a in 0 until 6) {
        for (b in 0 until 6) {
            put(a / 5f - 0.5f, baseY, b / 5f - 0.5f)
        }
    }
    return MovieDotModel(pts.toFloatArray())
}

/** 句子的墨迹比画面安全宽度更宽，就要横移着读。 */
internal fun movieLineOverflows(inkW: Float, viewW: Float): Boolean = inkW > viewW * MovieVisibleFrac

/** 句首、句尾在字幕板局部坐标里的焦点。板子中心是原点。 */
internal fun movieFocusSpan(
    layoutW: Float,
    lineLeft: Float,
    lineRight: Float,
    pad: Float,
): Pair<Float, Float> {
    val left = lineLeft - layoutW / 2f
    val right = lineRight - layoutW / 2f
    val start = left + pad
    val end = right - pad
    return if (end > start) start to end else 0f to 0f
}

/**
 * 读句机位。0 是起始构图，1 是这句自己的终点。
 * 屏幕偏移 = 局部坐标 × 焦距 / 距离 + ox。要让焦点落在 [lookX]，ox 得是 lookX 减去那一项。
 * 长句按播放进度从句首跟到句尾：开头句首在左侧，结束句尾在右侧。
 * 短句的 [ox1]、[oy1] 就是终点，两端仍留着速度，不会在句首句尾停住。
 * 长句里它们是句尾在屏幕上的位置，[lookX0]、[lookY0] 是句首。
 */
internal fun movieHoldFrame(
    u: Float,
    ox0: Float,
    oy0: Float,
    ox1: Float,
    oy1: Float,
    distScale1: Float,
    focus0: Float,
    focus1: Float,
    longLine: Boolean,
    focal: Float,
    dist: Float,
    lookX0: Float = 0f,
    lookY0: Float = 0f,
): MovieHoldFrame {
    val p = u.coerceIn(0f, 1f)
    val s = if (longLine) p else 0.64f * p + 0.36f * movieStep(0f, 1f, p)
    val distScale = lerp(1f, distScale1, s)
    if (!longLine) {
        return MovieHoldFrame(
            ox = lerp(ox0, ox1, s),
            oy = lerp(oy0, oy1, s),
            distScale = distScale,
            align = s,
        )
    }
    val d = dist * distScale
    val focus = lerp(focus0, focus1, s)
    val lookX = lerp(lookX0, ox1, s)
    val lookY = lerp(lookY0, oy1, s)
    val ox = if (d > 1f) lookX - focus * focal / d else ox0
    return MovieHoldFrame(ox = ox, oy = lookY, distScale = distScale, align = s)
}

internal data class MovieHoldFrame(
    val ox: Float,
    val oy: Float,
    val distScale: Float,
    val align: Float,
)

/**
 * 下一句在当前镜头里的落点。沿 [u] 贴在安全框外缘，躲开以主句为中心的范围。
 * 这条方向还压在主句上时，改到画框真正空出来的一侧。
 */
internal fun movieNextPreview(
    u: Float,
    v: Float,
    w: Float,
    h: Float,
    padX: Float,
    padY: Float,
    anchorX: Float = 0f,
    anchorY: Float = 0f,
    clearX: Float = 0f,
    clearY: Float = 0f,
): Pair<Float, Float> {
    val uu = u.coerceIn(0f, 1f)
    val vv = v.coerceIn(0f, 1f)
    val xLo = -w * 0.42f + padX
    val xHi = w * 0.42f - padX
    val yLo = -h * 0.36f + padY
    val yHi = h * 0.36f - padY
    if (xLo >= xHi || yLo >= yHi) return 0f to 0f
    val ax = anchorX.coerceIn(xLo, xHi)
    val ay = anchorY.coerceIn(yLo, yHi)
    val ang = uu * MovieTau
    var dx = cos(ang)
    var dy = sin(ang)
    var point = movieFrameHit(ax, ay, dx, dy, xLo, xHi, yLo, yHi)
    if (!moviePreviewClears(point.first, point.second, ax, ay, clearX, clearY)) {
        val rooms = floatArrayOf(
            xHi - (ax + clearX),
            yHi - (ay + clearY),
            (ax - clearX) - xLo,
            (ay - clearY) - yLo,
        )
        var best = -1
        var bestRoom = 0f
        for (i in rooms.indices) {
            if (rooms[i] <= 0f) continue
            val rank = rooms[i] + ((uu * 4f + i) % 4f) * 0.01f
            if (best < 0 || rank > bestRoom) {
                bestRoom = rank
                best = i
            }
        }
        if (best >= 0) {
            val a = best * (PI.toFloat() / 2f)
            dx = cos(a)
            dy = sin(a)
            point = movieFrameHit(ax, ay, dx, dy, xLo, xHi, yLo, yHi)
        }
    }
    val inward = 0.08f * (1f - vv)
    val x = ax + (point.first - ax) * (1f - inward)
    val y = ay + (point.second - ay) * (1f - inward)
    if (moviePreviewClears(x, y, ax, ay, clearX, clearY)) {
        return x.coerceIn(xLo, xHi) to y.coerceIn(yLo, yHi)
    }
    return point
}

private fun movieFrameHit(
    ax: Float,
    ay: Float,
    dx: Float,
    dy: Float,
    xLo: Float,
    xHi: Float,
    yLo: Float,
    yHi: Float,
): Pair<Float, Float> {
    val tx = when {
        dx > 1e-4f -> (xHi - ax) / dx
        dx < -1e-4f -> (xLo - ax) / dx
        else -> Float.POSITIVE_INFINITY
    }
    val ty = when {
        dy > 1e-4f -> (yHi - ay) / dy
        dy < -1e-4f -> (yLo - ay) / dy
        else -> Float.POSITIVE_INFINITY
    }
    val t = min(tx, ty).coerceAtLeast(0f)
    if (!t.isFinite()) return ax to ay
    return (ax + dx * t).coerceIn(xLo, xHi) to (ay + dy * t).coerceIn(yLo, yHi)
}

private fun moviePreviewClears(
    x: Float,
    y: Float,
    anchorX: Float,
    anchorY: Float,
    clearX: Float,
    clearY: Float,
): Boolean = abs(x - anchorX) > clearX || abs(y - anchorY) > clearY

/** 夹进 [lo, hi]；范围倒过来（字块比可用范围还大）时取中点。 */
internal fun movieClampMid(v: Float, lo: Float, hi: Float): Float =
    if (lo <= hi) v.coerceIn(lo, hi) else (lo + hi) / 2f

/** 落到这一句时的构图偏移。t 为 0..1，在 [lo, hi] 里左右（或上下）对称。 */
internal fun movieRestShift(t: Float, span: Float, lo: Float, hi: Float): Float {
    val raw = (t.coerceIn(0f, 1f) * 2f - 1f) * span.coerceAtLeast(0f)
    return if (lo < hi) raw.coerceIn(lo, hi) else (lo + hi) / 2f
}

/**
 * 行框收成字形格：高度用字号，宽度最多 1.35 个字号。
 * [getBoundingBox] 的上下是整行行高，异常时左右还会铺满行宽。
 */
internal fun movieGlyphRect(box: Rect, sizePx: Float): Rect {
    if (box.width <= 0.5f || box.height <= 0.5f || sizePx <= 0.5f) return Rect.Zero
    val body = sizePx.coerceAtMost(box.height)
    val width = box.width.coerceAtMost(sizePx * 1.35f)
    val top = box.center.y - body / 2f
    return Rect(box.left, top, box.left + width, top + body)
}

/**
 * 低段用开方抬高，满刻度停在 0.82。
 * 轻低音也能染上颜色，踢满也不会把染色打到白。
 */
internal fun movieBassLevel(raw: Float): Float {
    val x = raw.coerceIn(0f, 1f)
    if (x <= 0f) return 0f
    return sqrt(x) * 0.82f
}

/** 低音再缓一档：起得比频谱包络慢，落得更慢，避免一帧顶满又掉成白底。 */
private class MovieBassFollow {
    var level = 0f
        private set
    private var stamp = Float.NaN

    fun at(raw: Float, t: Float): Float {
        val goal = movieBassLevel(raw)
        if (stamp.isNaN()) {
            stamp = t
            level = goal
            return level
        }
        if (t == stamp) return level
        val dt = (t - stamp).coerceIn(0f, 0.05f)
        stamp = t
        if (dt > 0f) {
            val tau = if (goal > level) 0.09f else 0.28f
            val k = (1f - exp(-dt / tau)).coerceIn(0f, 1f)
            level += (goal - level) * k
        }
        return level
    }
}

private fun movieAccent(image: ImageBitmap): Color {
    val raw = runCatching { image.asAndroidBitmap() }.getOrNull() ?: return MovieAccentFallback
    if (raw.isRecycled || raw.width < 2 || raw.height < 2) return MovieAccentFallback
    val soft = if (raw.config == Bitmap.Config.HARDWARE) {
        runCatching { raw.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return MovieAccentFallback
    } else {
        raw
    }
    val tiny = runCatching { Bitmap.createScaledBitmap(soft, 24, 24, true) }.getOrNull()
    if (tiny == null) {
        if (soft !== raw) soft.recycle()
        return MovieAccentFallback
    }
    val px = IntArray(24 * 24)
    val ok = runCatching { tiny.getPixels(px, 0, 24, 0, 0, 24, 24) }.isSuccess
    if (tiny !== soft && tiny !== raw) tiny.recycle()
    if (soft !== raw) soft.recycle()
    if (!ok) return MovieAccentFallback
    val hsv = FloatArray(3)
    var sx = 0f
    var sy = 0f
    var weight = 0f
    for (c in px) {
        AndroidColor.colorToHSV(c, hsv)
        val wgt = hsv[1] * hsv[1] * hsv[2]
        if (wgt < 0.04f) continue
        val a = (hsv[0] * PI / 180.0).toFloat()
        sx += cos(a) * wgt
        sy += sin(a) * wgt
        weight += wgt
    }
    if (weight < 6f) return MovieAccentFallback
    var hue = (atan2(sy, sx) * 180f / PI.toFloat())
    if (hue < 0f) hue += 360f
    return Color.hsv(hue, 0.5f, 1f)
}

private fun Random.range(lo: Float, hi: Float): Float = lo + nextFloat() * (hi - lo)

private fun movieStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * 运镜一开始旧的背景大词就往下收，收到 0.4 时已经没有了。
 * 新的背景大词要等它收完，从 0.5 才开始出现。
 * 用运镜进度本身，不用大转身的平滑步进，否则开头斜率为 0，渐出还没动残影就已经被转没了。
 */
private fun movieGhostLeave(move: Float): Float {
    val t = (move / 0.4f).coerceIn(0f, 1f)
    val stay = 1f - t
    return stay * stay
}

private fun movieGhostArrive(move: Float): Float = movieStep(0.5f, 1f, move)

/** 只在几乎侧对时收掉，正对和转身过程里保持连续，不把淡入淡出切成突然出现。 */
private fun movieFaceFade(facing: Float): Float = facing.coerceIn(0f, 1f)

private const val MovieTau = 6.2831855f
private const val MovieDeg = 57.29578f
private const val MovieIdleSpeed = 0.35f

/** 焦距（相对画面高）。越大越像长焦，透视越收敛。 */
private const val MovieFocalK = 1.35f
private const val MovieNearCut = 0.12f
private const val MovieFogFar = 0.3f
private const val MovieLineWidthFrac = 0.72f
private const val MovieCompanionAlpha = 0.74f

private const val MovieMoveMinMs = 860
private const val MovieMoveFastMs = 320
private const val MovieMoveMaxMs = 1560
private const val MovieIntroMs = 1700
private const val MovieSeekTurnMs = 1280
private const val MovieSongTurnMs = 1500
private const val MovieCoverPx = 640

/** 封面边长、封面与歌名的间距、歌名最大宽度、字号，都按画面高度算。 */
private const val MovieCoverSide = 0.52f
private const val MovieCaptionGap = 0.075f
private const val MovieCaptionMaxW = 0.7f
private const val MovieCaptionTitle = 0.064f
private const val MovieCaptionArtist = 0.038f
private const val MovieCaptionArtistAlpha = 0.62f
private const val MovieLeavingCovers = 3

/** 落后不超过这么多句就直接滑过去，再多就当作跳进度转 90°。 */
private const val MovieSkipMax = 3

/** 画面时间比当前句开头还早这么多，说明进度往回走了。 */
private const val MovieBehindMs = 1_200L

/** 没经过拖动的进度跳变：往回超过、或比这一帧该走的多出这么多，就当作跳进度。 */
private const val MovieJumpBackMs = 400L
private const val MovieJumpAheadMs = 1_500L

/** 松手后播放器要过一会儿才报准新位置，这段时间里的小跳不再转第二次。 */
private const val MovieSeekQuietNs = 2_600_000_000L

/** 两帧相隔这么久，说明刚从后台回来。 */
private const val MovieStaleFrameMs = 1_000L

/** 补帧和原始进度差太多时补帧已过期（刚松手、刚恢复播放），改用原始进度。 */
private const val MovieClockSlackMs = 600L

/** 暂停、缓冲时原始进度会比补帧慢一点，这个范围内不往回退。 */
private const val MovieHoldBackMs = 450L
private const val MovieGatherDots = 280
private const val MovieVisibleFrac = 0.84f

/** 短句落位：中心随机偏移（× 宽 / × 高）和读句时的横移、竖移幅度。 */
private const val MovieRestX = 0.025f
private const val MovieRestY = 0.03f
private const val MovieTravelMin = 0.05f
private const val MovieTravelMax = 0.09f
private const val MovieDriftY = 0.04f

private const val MovieGhostDepth = 2.4f
private const val MovieGhostSize = 2.1f
private const val MovieGhostAlpha = 0.07f

private val MovieBackBlur = 5.dp
private const val MovieBackZoom = 1.42f
private const val MovieBackPan = 0.4f
private const val MovieBackDim = 0.5f
private const val MovieBackSaturation = 0.55f

private const val MovieDotActors = 9
private const val MovieDecoBase = 4
private val MovieDecoKinds = intArrayOf(0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 3)
private val MovieDotAlpha = floatArrayOf(0.14f, 0.30f, 0.55f, 0.88f)
private val MovieDotWidthDp = floatArrayOf(1.1f, 1.4f, 1.8f, 2.2f)
private val MovieDotDepthWidth = floatArrayOf(0.7f, 1f, 1.4f)

private val MovieNight = Color(0xFF07080C)
private val MovieHazeA = Color(0xFF1B1E28)
private val MovieHazeB = Color(0xFF14171F)
private val MovieDecoInk = Color(0xFFC9CBD3)
internal const val MovieGatherBaselineMs = 2200L
internal const val MovieLineSettleMs = 480L

private val MovieSungInk = Color(0xFFF7F5F2)
private val MovieUnsungInk = Color.White.copy(alpha = 0.42f)
private val MovieAccentFallback = Color(0xFFF2A7C3)
