package com.kite.zmusic.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.kite.zmusic.data.LandscapePlayerPageType
import com.kite.zmusic.data.PlayerDisplayPrefs
import com.kite.zmusic.data.PortraitPlayerMode
import com.kite.zmusic.data.TitleLineStyle
import com.kite.zmusic.ui.theme.MainPalette
import com.kite.zmusic.ui.theme.TextTheme
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class PlayerExpandSlot {
    MiniBar,
    MiniCover,
    MiniTitle,
    MiniArtist,
    MiniPlay,
    MiniProgress,
    FullCover,
    FullVinyl,
    FullTitle,
    FullArtist,
    FullPlay,
    FullProgress,
    FullElapsedTime,
    FullDurationTime,
}

/** 展开飞层跟播放页同一套实时偏好，避免飞默认黑胶再在终点跳到用户配置。 */
@Stable
internal data class PlayerExpandLook(
    val plateColors: VinylPlateColors,
    val vinylOuterScale: Float,
    val vinylOuterEnabled: Boolean,
    val vinylFullCover: Boolean,
    val vinylCenterRadiusFrac: Float,
    val titleFontMul: Float,
    val titleDestColor: Color,
    val landscape: Boolean,
    val squareCover: Boolean = false,
    val stageDest: Color = TextTheme.PlayerStage,
    /** 动态页白框不透明度。1 为实心，0 为透出虚化封面。 */
    val coverFrameAlpha: Float = 1f,
    /** 专注页关掉黑胶时，飞层不再画盘面。 */
    val showVinyl: Boolean = true,
    /**
     * 电影页没有封面落点。小组件封面留在原位渐隐，不跟黑胶或方封位移。
     */
    val dissolveCover: Boolean = false,
    /** 竖屏梦境：播放键没有圆底，图标跟着落点一起放大；进度条没有手柄。 */
    val dream: Boolean = false,
    /** 舞台是浅色，系统栏要用深色图标。 */
    val lightChrome: Boolean = false,
) {
    companion object {
        fun from(prefs: PlayerDisplayPrefs, landscape: Boolean): PlayerExpandLook {
            val ui = prefs.uiScale.coerceIn(PlayerDisplayPrefs.UI_MIN, PlayerDisplayPrefs.UI_MAX)
            val landscapePage = prefs.landscapePageType.displayed()
            val squareCover = landscape &&
                landscapePage == LandscapePlayerPageType.Dynamic
            val dream = !landscape && prefs.portraitPlayerMode == PortraitPlayerMode.Dream
            val dissolveCover = dream ||
                (landscape && (landscapePage == LandscapePlayerPageType.Movie ||
                    landscapePage == LandscapePlayerPageType.Studio))
            val cinema = landscape &&
                (landscapePage == LandscapePlayerPageType.Cinema ||
                    landscapePage == LandscapePlayerPageType.Movie ||
                    landscapePage == LandscapePlayerPageType.Studio)
            val titleMul = when {
                dream -> DreamTitleSp / 13f
                squareCover -> 25f / 13f
                // 电影歌名固定 16.sp，不跟专注页字号，避免交接时跳一档。
                dissolveCover -> 16f / 13f
                landscape -> {
                    val nameSp = TitleLineStyle.BASE_NAME_SP *
                        prefs.titleNameStyle.sanitizedFontScale()
                    nameSp / 13f * ui
                }
                else -> PlayerExpandTitleFontMul * ui
            }
            return PlayerExpandLook(
                plateColors = prefs.vinylPlateColors(),
                vinylOuterScale = prefs.vinylOuterScale.coerceIn(
                    PlayerDisplayPrefs.VINYL_OUTER_SCALE_MIN,
                    PlayerDisplayPrefs.VINYL_OUTER_SCALE_MAX,
                ),
                vinylOuterEnabled = prefs.vinylOuterEnabled,
                vinylFullCover = prefs.vinylFullCover,
                vinylCenterRadiusFrac = prefs.vinylCenterRadiusFrac.coerceIn(
                    PlayerDisplayPrefs.VINYL_CENTER_RADIUS_MIN,
                    PlayerDisplayPrefs.VINYL_CENTER_RADIUS_MAX,
                ),
                titleFontMul = titleMul,
                titleDestColor = when {
                    dream -> DreamPalette.Fallback.title
                    squareCover -> Color(0xFF1C1C1E)
                    dissolveCover -> Color.White
                    landscape -> prefs.titleNameColor()
                    else -> LyricCurrent
                },
                landscape = landscape,
                squareCover = squareCover,
                stageDest = when {
                    dream -> DreamPalette.Fallback.base
                    squareCover -> Color.White
                    cinema -> Color(0xFF06080D)
                    else -> TextTheme.PlayerStage
                },
                coverFrameAlpha = if (squareCover) {
                    prefs.dynamicCoverGlass.coerceIn(0f, 1f)
                } else {
                    1f
                },
                showVinyl = !landscape ||
                    landscapePage != LandscapePlayerPageType.Focus ||
                    prefs.landscapeVinylVisible,
                dissolveCover = dissolveCover,
                dream = dream,
                lightChrome = dream && DreamPalette.Fallback.light,
            )
        }
    }
}

internal val LocalPlayerExpand = staticCompositionLocalOf<PlayerExpandState?> { null }

/** 快收尾的减速，避免 680ms 发黏。 */
private val PlayerExpandMotionEase = CubicBezierEasing(0.2f, 0.0f, 0.15f, 1f)
private val PlayerExpandCloseEase = CubicBezierEasing(0.3f, 0.0f, 0.15f, 1f)

private val PlayerExpandOpenSpec = tween<Float>(
    durationMillis = 340,
    easing = PlayerExpandMotionEase,
)
private val PlayerExpandCloseSpec = tween<Float>(
    durationMillis = 300,
    easing = PlayerExpandCloseEase,
)
/** 迷你条落到纯色位后再淡入液态 / 磨砂；可被再次展开打断。 */
private val MiniChromeRevealSpec = tween<Float>(
    durationMillis = 240,
    easing = FastOutSlowInEasing,
)

internal const val PlayerExpandMiniHide = 0.001f
internal const val PlayerExpandFlightStart = 0.001f
/** 飞层走到终点再交接，避免 97% 处瞬移、双按钮。 */
internal const val PlayerExpandHandoff = 0.995f
/** 模式 / 切歌 / 喜欢：离场在此进度已经 invisible，避免缩到迷你条时残留。 */
private const val PlayerExpandExtraCloseGone = 0.88f
/** 进场过半后再显现，跟裁切长大对齐。 */
private const val PlayerExpandExtraOpenAppear = 0.48f
/** 冷播放首帧布局常偏一拍。最多等这么多帧，避免锚点永远不来时卡住。 */
private const val PlayerExpandColdLayoutFrames = 18
private const val PlayerExpandExtraOpenFull = 0.88f
/** 横屏播放键从迷你条右侧飞到左侧，上一首/下一首要等它过完再亮。 */
private const val PlayerExpandLandscapeExtraOpenAppear = 0.80f
private const val PlayerExpandLandscapeExtraOpenFull = 0.98f
/** 横屏离场先收掉切歌键，底栏容器仍跟进度淡出，避免播放键穿模。 */
private const val PlayerExpandLandscapeExtraCloseGone = 0.90f

/** 竖屏顶栏 19.sp / 迷你条 13.sp，按字号放大，不跟目标框拉宽高比。 */
internal const val PlayerExpandTitleFontMul = 19f / 13f

@Stable
internal class PlayerExpandState(
    private val scope: CoroutineScope,
    initiallyOpen: Boolean = false,
) {
    private val anim = Animatable(if (initiallyOpen) 1f else 0f)
    /** 0 = 离场纯色盖住迷你条；1 = 用户选的液态 / 磨砂 / 纯色。 */
    private val chromeRevealAnim = Animatable(if (initiallyOpen) 0f else 1f)
    private var override by mutableStateOf<Float?>(null)
    private var job: Job? = null
    private var gen = 0
    internal val clipPath = Path()

    var mounted by mutableStateOf(initiallyOpen)
        private set
    var targetOpen by mutableStateOf(initiallyOpen)
        private set
    var immersiveChrome by mutableStateOf(initiallyOpen)
        private set

    /**
     * 横屏且播放页是 Folia。WebView 接不上迷你条的共享元素，
     * 底栏改为自己下沉离场，播放页按沉浸式底栏的入场滑上来。
     */
    var foliaHandoff by mutableStateOf(false)

    var shellRect by mutableStateOf(Rect.Zero)
        private set
    var shellOrigin by mutableStateOf(Offset.Zero)
        private set
    var fallbackMiniBar by mutableStateOf(Rect.Zero)

    var miniBar by mutableStateOf(Rect.Zero)
        private set
    var miniCover by mutableStateOf(Rect.Zero)
        private set
    var miniTitle by mutableStateOf(Rect.Zero)
        private set
    var miniArtist by mutableStateOf(Rect.Zero)
        private set
    var miniPlay by mutableStateOf(Rect.Zero)
        private set
    var fullCover by mutableStateOf(Rect.Zero)
        private set
    var fullVinyl by mutableStateOf(Rect.Zero)
        private set
    var fullTitle by mutableStateOf(Rect.Zero)
        private set
    var look by mutableStateOf<PlayerExpandLook?>(null)
        private set
    var fullArtist by mutableStateOf(Rect.Zero)
        private set
    var fullPlay by mutableStateOf(Rect.Zero)
        private set
    var miniProgress by mutableStateOf(Rect.Zero)
        private set
    var fullProgress by mutableStateOf(Rect.Zero)
        private set
    var fullElapsedTime by mutableStateOf(Rect.Zero)
        private set
    var fullDurationTime by mutableStateOf(Rect.Zero)
        private set

    /**
     * 播放页黑胶当前连转角。飞层每帧只读数组，不进 Compose 快照。
     */
    internal val vinylSpinHolder = floatArrayOf(0f)

    /**
     * 离场开始时冻结的最短归正角：飞层 [flightVinylRotationDeg] 从它收到 0°。
     */
    var flightSpinFromDeg = 0f
        private set

    val visualProgress: Float
        get() = override ?: anim.value

    val miniChromeReveal: Float
        get() = chromeRevealAnim.value

    val hideMiniShared: Boolean
        get() = visualProgress > PlayerExpandMiniHide

    val pastHandoff: Boolean
        get() = !mounted || visualProgress >= PlayerExpandHandoff

    val fullSharedAlpha: Float
        get() = if (pastHandoff) 1f else 0f

    val flightAlpha: Float
        get() {
            val p = visualProgress
            if (!mounted || p < PlayerExpandFlightStart || p >= PlayerExpandHandoff) return 0f
            return 1f
        }

    /**
     * 不进飞层的控件（模式 / 上一首 / 下一首 / 喜欢 / 竖屏底栏）。
     * 离场立刻收掉；进场等容器过半再淡入。横屏更晚，避免挡住飞层播放键。
     */
    val extraChromeAlpha: Float
        get() {
            if (!mounted) return 0f
            val p = visualProgress
            val landscape = look?.landscape == true
            return if (targetOpen) {
                val appear = if (landscape) {
                    PlayerExpandLandscapeExtraOpenAppear
                } else {
                    PlayerExpandExtraOpenAppear
                }
                val full = if (landscape) {
                    PlayerExpandLandscapeExtraOpenFull
                } else {
                    PlayerExpandExtraOpenFull
                }
                val span = (full - appear).coerceAtLeast(0.001f)
                ((p - appear) / span).coerceIn(0f, 1f)
            } else {
                val gone = if (landscape) {
                    PlayerExpandLandscapeExtraCloseGone
                } else {
                    PlayerExpandExtraCloseGone
                }
                val span = (PlayerExpandHandoff - gone).coerceAtLeast(0.001f)
                ((p - gone) / span).coerceIn(0f, 1f)
            }
        }

    fun setShell(rect: Rect, originInWindow: Offset) {
        if (!rectNear(shellRect, rect)) shellRect = rect
        if ((shellOrigin - originInWindow).getDistance() > 0.5f) {
            shellOrigin = originInWindow
        }
    }

    fun report(slot: PlayerExpandSlot, rect: Rect) {
        if (shouldIgnoreMiniReport(slot)) return
        if (shouldHoldFullAnchor(slot)) return
        if (!rect.isAnchorValid() &&
            slot != PlayerExpandSlot.MiniBar &&
            slot != PlayerExpandSlot.MiniProgress &&
            slot != PlayerExpandSlot.FullElapsedTime &&
            slot != PlayerExpandSlot.FullDurationTime
        ) {
            return
        }
        when (slot) {
            PlayerExpandSlot.MiniBar -> if (!rectNear(miniBar, rect)) miniBar = rect
            PlayerExpandSlot.MiniCover -> if (!rectNear(miniCover, rect)) miniCover = rect
            PlayerExpandSlot.MiniTitle -> if (!rectNear(miniTitle, rect)) miniTitle = rect
            PlayerExpandSlot.MiniArtist -> if (!rectNear(miniArtist, rect)) miniArtist = rect
            PlayerExpandSlot.MiniPlay -> if (!rectNear(miniPlay, rect)) miniPlay = rect
            PlayerExpandSlot.MiniProgress ->
                if (rect.isProgressAnchorValid() && !rectNear(miniProgress, rect)) {
                    miniProgress = rect
                }
            PlayerExpandSlot.FullCover -> if (!rectNear(fullCover, rect)) fullCover = rect
            PlayerExpandSlot.FullVinyl -> if (!rectNear(fullVinyl, rect)) fullVinyl = rect
            PlayerExpandSlot.FullTitle -> if (!rectNear(fullTitle, rect)) fullTitle = rect
            PlayerExpandSlot.FullArtist -> if (!rectNear(fullArtist, rect)) fullArtist = rect
            PlayerExpandSlot.FullPlay -> if (!rectNear(fullPlay, rect)) fullPlay = rect
            PlayerExpandSlot.FullProgress -> if (!rectNear(fullProgress, rect)) fullProgress = rect
            PlayerExpandSlot.FullElapsedTime ->
                if (rect.isTimeAnchorValid() && !rectNear(fullElapsedTime, rect)) {
                    fullElapsedTime = rect
                }
            PlayerExpandSlot.FullDurationTime ->
                if (rect.isTimeAnchorValid() && !rectNear(fullDurationTime, rect)) {
                    fullDurationTime = rect
                }
        }
    }

    fun reportLook(next: PlayerExpandLook) {
        if (look != next) look = next
    }

    fun clearFullDestinations() {
        fullCover = Rect.Zero
        fullVinyl = Rect.Zero
        fullTitle = Rect.Zero
        fullArtist = Rect.Zero
        fullPlay = Rect.Zero
        fullProgress = Rect.Zero
        fullElapsedTime = Rect.Zero
        fullDurationTime = Rect.Zero
        look = null
    }

    internal fun writeVinylSpin(deg: Float) {
        vinylSpinHolder[0] = deg
        if (pastHandoff) {
            flightSpinFromDeg = vinylShortestUprightDeg(deg)
        }
    }

    private fun captureFlightSpinFromVinyl() {
        flightSpinFromDeg = vinylShortestUprightDeg(vinylSpinHolder[0])
    }

    fun toShell(rect: Rect): Rect {
        val o = shellOrigin
        return Rect(rect.left - o.x, rect.top - o.y, rect.right - o.x, rect.bottom - o.y)
    }

    fun miniBarInShell(): Rect =
        resolveMiniBarInShell(targetOpen, toShell(miniBar), fallbackMiniBar)

    /**
     * 离场后 window AABB 会闪一帧，起飞和收回时冻结迷你锚点。
     * 全开着必须继续收：冷启动 insets、横竖屏切换都会挪迷你条，
     * 否则退出仍飞回打开那一刻的旧窗口坐标。
     */
    private fun shouldIgnoreMiniReport(slot: PlayerExpandSlot): Boolean {
        if (!slot.isMiniAnchor() || !mounted) return false
        if (targetOpen && visualProgress >= PlayerExpandHandoff) return false
        return visualProgress > PlayerExpandMiniHide || !targetOpen
    }

    /**
     * 冷播放第一次布局会先报一帧偏的终点，接着才落到真位置。
     * 飞层已经在动时再改封面 / 标题，会和裁切错位。
     * 横屏底栏、动态页封面和歌名会跟着展开进度挪。锁住开飞那一帧，
     * 交接时才会从旧位置弹回个性化落点。
     * 还没量到时仍接受，避免超时后永远停在迷你条。
     */
    private fun shouldHoldFullAnchor(slot: PlayerExpandSlot): Boolean {
        if (slot.isMiniAnchor()) return false
        if (targetOpen && slot.followsExpandPlacement()) return false
        return playerExpandHoldFullAnchor(
            mounted = mounted,
            targetOpen = targetOpen,
            visualProgress = visualProgress,
            anchorValid = storedAnchorValid(slot),
        )
    }

    private fun storedAnchorValid(slot: PlayerExpandSlot): Boolean {
        val rect = when (slot) {
            PlayerExpandSlot.MiniBar -> miniBar
            PlayerExpandSlot.MiniCover -> miniCover
            PlayerExpandSlot.MiniTitle -> miniTitle
            PlayerExpandSlot.MiniArtist -> miniArtist
            PlayerExpandSlot.MiniPlay -> miniPlay
            PlayerExpandSlot.MiniProgress -> miniProgress
            PlayerExpandSlot.FullCover -> fullCover
            PlayerExpandSlot.FullVinyl -> fullVinyl
            PlayerExpandSlot.FullTitle -> fullTitle
            PlayerExpandSlot.FullArtist -> fullArtist
            PlayerExpandSlot.FullPlay -> fullPlay
            PlayerExpandSlot.FullProgress -> fullProgress
            PlayerExpandSlot.FullElapsedTime -> fullElapsedTime
            PlayerExpandSlot.FullDurationTime -> fullDurationTime
        }
        return when (slot) {
            PlayerExpandSlot.MiniProgress,
            PlayerExpandSlot.FullProgress,
            -> rect.isProgressAnchorValid()
            PlayerExpandSlot.FullElapsedTime,
            PlayerExpandSlot.FullDurationTime,
            -> rect.isTimeAnchorValid()
            else -> rect.isAnchorValid()
        }
    }

    private fun flightAnchorsReady(): Boolean = playerExpandFlightAnchorsReady(
        shell = shellRect,
        lookReady = look != null,
        squareCover = look?.squareCover == true,
        dissolveCover = look?.dissolveCover == true,
        fullVinyl = fullVinyl,
        fullCover = fullCover,
        fullPlay = fullPlay,
        fullTitle = fullTitle,
        fullProgress = fullProgress,
        miniCover = miniCover,
        miniTitle = miniTitle,
        miniPlay = miniPlay,
        miniBar = miniBar,
    )

    private fun anchorStamp(): PlayerExpandAnchorStamp = PlayerExpandAnchorStamp(
        shell = shellRect,
        fullVinyl = fullVinyl,
        fullCover = fullCover,
        fullPlay = fullPlay,
        fullTitle = fullTitle,
        fullProgress = fullProgress,
        miniCover = miniCover,
        miniTitle = miniTitle,
        miniPlay = miniPlay,
        miniBar = miniBar,
        squareCover = look?.squareCover == true,
        dissolveCover = look?.dissolveCover == true,
    )

    fun open() {
        targetOpen = true
        mounted = true
        flightSpinFromDeg = 0f
        clearFullDestinations()
        val my = ++gen
        job?.cancel()
        job = scope.launch {
            chromeRevealAnim.stop()
            if (visualProgress < 0.02f && !foliaHandoff) {
                // 冷播放要等播放页第一次布局稳住。竖屏不能在方向一到就飞，
                // 否则终点还是 0，飞到一半才被改掉。
                var stable = 0
                var previous = anchorStamp()
                var frames = 0
                while (frames < PlayerExpandColdLayoutFrames && stable < 2) {
                    withFrameNanos { }
                    frames++
                    val now = anchorStamp()
                    stable = playerExpandOpenStableCount(
                        ready = flightAnchorsReady(),
                        sameAsPrevious = now == previous,
                        previousStable = stable,
                    )
                    previous = now
                }
            }
            if (my != gen) return@launch
            val from = visualProgress
            override = null
            anim.stop()
            anim.snapTo(from)
            anim.animateTo(1f, PlayerExpandOpenSpec)
            if (my == gen && !foliaHandoff) {
                chromeRevealAnim.snapTo(0f)
            }
        }
    }

    fun close() {
        targetOpen = false
        captureFlightSpinFromVinyl()
        val my = ++gen
        job?.cancel()
        job = scope.launch {
            if (!foliaHandoff) {
                chromeRevealAnim.stop()
                chromeRevealAnim.snapTo(0f)
            }
            val from = visualProgress
            override = null
            anim.stop()
            anim.snapTo(from)
            anim.animateTo(0f, PlayerExpandCloseSpec)
            if (my == gen && !targetOpen && anim.value < 0.001f) {
                mounted = false
                if (foliaHandoff) chromeRevealAnim.snapTo(1f)
                else chromeRevealAnim.animateTo(1f, MiniChromeRevealSpec)
            }
        }
    }

    fun snapClosed() {
        targetOpen = false
        flightSpinFromDeg = 0f
        val my = ++gen
        job?.cancel()
        override = null
        job = scope.launch {
            anim.stop()
            anim.snapTo(0f)
            chromeRevealAnim.stop()
            chromeRevealAnim.snapTo(1f)
            if (my == gen) mounted = false
        }
    }

    fun beginScrub() {
        if (visualProgress >= PlayerExpandHandoff) captureFlightSpinFromVinyl()
        job?.cancel()
        override = visualProgress
        val freeze = override ?: 0f
        job = scope.launch {
            anim.stop()
            anim.snapTo(freeze)
        }
    }

    fun scrub(progress: Float) {
        override = progress.coerceIn(0f, 1f)
    }

    init {
        scope.launch {
            snapshotFlow { visualProgress }.collect { p ->
                val dark = p > 0.36f
                if (immersiveChrome != dark) immersiveChrome = dark
            }
        }
    }
}

internal fun Rect.isAnchorValid(): Boolean =
    width > 8f && height > 8f && left.isFinite() && top.isFinite()

/**
 * 离场裁切必须钉在公式底栏上。横屏退出时 window 坐标会闪一帧高度/位置/宽度，
 * 随后才回到 64.dp 和侧栏右侧的真实宽度。
 */
internal fun resolveMiniBarInShell(targetOpen: Boolean, live: Rect, fallback: Rect): Rect {
    if (fallback.isAnchorValid()) {
        if (!targetOpen) return fallback
        if (!live.isAnchorValid()) return fallback
        if (abs(live.height - fallback.height) > 4f) return fallback
        if (abs(live.width - fallback.width) > 4f) return fallback
        if (abs(live.left - fallback.left) > 4f) return fallback
        if (abs(live.top - fallback.top) > 4f) return fallback
    }
    return live
}

internal data class PlayerExpandAnchorStamp(
    val shell: Rect,
    val fullVinyl: Rect,
    val fullCover: Rect,
    val fullPlay: Rect,
    val fullTitle: Rect,
    val fullProgress: Rect,
    val miniCover: Rect,
    val miniTitle: Rect,
    val miniPlay: Rect,
    val miniBar: Rect,
    val squareCover: Boolean,
    val dissolveCover: Boolean = false,
)

/**
 * 电影封面没有落点，在这段进度内于小组件原位收完。
 * 收回时进度降到这里才开始显现，避免半屏上飘着一张封面。
 */
internal const val MovieCoverFadeEnd = 0.46f

/** 打开：1 → 0；收回：同一条曲线反过来。 */
internal fun movieCoverPresence(progress: Float): Float {
    val u = (progress / PlayerExpandHandoff).coerceIn(0f, 1f)
    val t = (u / MovieCoverFadeEnd).coerceIn(0f, 1f)
    val s = t * t * (3f - 2f * t)
    return 1f - s
}

/** 飞层要用的起终点都已量到。方封面认封面，圆盘认黑胶。电影没有封面，不挡开飞。 */
internal fun playerExpandFlightAnchorsReady(
    shell: Rect,
    lookReady: Boolean,
    squareCover: Boolean,
    fullVinyl: Rect,
    fullCover: Rect,
    fullPlay: Rect,
    fullTitle: Rect,
    fullProgress: Rect,
    miniCover: Rect,
    miniTitle: Rect,
    miniPlay: Rect,
    miniBar: Rect,
    dissolveCover: Boolean = false,
): Boolean {
    if (!lookReady || shell.width <= 8f || shell.height <= 8f) return false
    val stageReady = when {
        dissolveCover -> true
        squareCover -> fullCover.isAnchorValid()
        else -> fullVinyl.isAnchorValid() || fullCover.isAnchorValid()
    }
    return stageReady &&
        fullPlay.isAnchorValid() &&
        fullTitle.isAnchorValid() &&
        fullProgress.isAnchorValid() &&
        miniCover.isAnchorValid() &&
        miniTitle.isAnchorValid() &&
        miniPlay.isAnchorValid() &&
        miniBar.isAnchorValid()
}

/** 连续两帧锚点相同才开飞，吃掉冷布局的第一帧错位。 */
internal fun playerExpandOpenStableCount(
    ready: Boolean,
    sameAsPrevious: Boolean,
    previousStable: Int,
): Int = if (ready && sameAsPrevious) previousStable + 1 else 0

/**
 * 飞行中和收起过程锁住已经量到的播放页终点。
 * 全开着时仍接受新布局，下次退出才从当时的位置收回。
 */
internal fun playerExpandHoldFullAnchor(
    mounted: Boolean,
    targetOpen: Boolean,
    visualProgress: Float,
    anchorValid: Boolean,
): Boolean {
    if (!mounted || !anchorValid) return false
    val flying = visualProgress > PlayerExpandFlightStart && visualProgress < PlayerExpandHandoff
    return flying || !targetOpen
}

/**
 * 关闭瞬间不要用“少了导航条”的重算结果覆盖进场时钉住的底栏。
 * 宽/左变了才是旋转或侧栏变化，只挪 top 几乎都是 insets 闪断。
 */
internal fun preferCloseMiniBar(held: Rect, recomputed: Rect): Rect {
    if (!held.isAnchorValid()) return recomputed
    if (!recomputed.isAnchorValid()) return held
    if (abs(recomputed.height - held.height) > 4f) return recomputed
    if (abs(recomputed.width - held.width) > 24f) return recomputed
    if (abs(recomputed.left - held.left) > 24f) return recomputed
    return held
}

/** 底栏在 shell 坐标系里的公式矩形。横屏要让出左侧导航轨；竖屏跟 520.dp 居中对齐。 */
internal fun formulaMiniBarRect(
    shell: Rect,
    sidePx: Float,
    railPx: Float,
    barH: Float,
    homeFromBottom: Float,
    maxBarWidthPx: Float = Float.POSITIVE_INFINITY,
): Rect {
    if (shell.width <= 8f || shell.height <= 8f || barH <= 0f) return Rect.Zero
    val home = maxOf(homeFromBottom, barH)
    val top = (shell.height - home).coerceAtLeast(0f)
    val contentLeft = (railPx + sidePx).coerceAtLeast(0f)
    val contentRight = (shell.width - sidePx).coerceAtLeast(contentLeft + 1f)
    val contentW = contentRight - contentLeft
    val barW = if (maxBarWidthPx.isFinite() && maxBarWidthPx > 0f) {
        contentW.coerceAtMost(maxBarWidthPx)
    } else {
        contentW
    }
    val left = contentLeft + (contentW - barW) / 2f
    return Rect(left, top, left + barW, top + barH)
}

private fun PlayerExpandSlot.isMiniAnchor(): Boolean = when (this) {
    PlayerExpandSlot.MiniBar,
    PlayerExpandSlot.MiniCover,
    PlayerExpandSlot.MiniTitle,
    PlayerExpandSlot.MiniArtist,
    PlayerExpandSlot.MiniPlay,
    PlayerExpandSlot.MiniProgress,
    -> true
    else -> false
}

/** 这些终点在进场时会随布局移动，飞层必须跟着，不能钉在第一帧。 */
private fun PlayerExpandSlot.followsExpandPlacement(): Boolean = when (this) {
    PlayerExpandSlot.FullPlay,
    PlayerExpandSlot.FullProgress,
    PlayerExpandSlot.FullElapsedTime,
    PlayerExpandSlot.FullDurationTime,
    PlayerExpandSlot.FullCover,
    PlayerExpandSlot.FullTitle,
    PlayerExpandSlot.FullArtist,
    -> true
    else -> false
}

/** 空闲或已经全开时，裁切落点跟真实迷你条。起飞和收回不动它。 */
internal fun PlayerExpandState.acceptsRestingMiniBar(): Boolean =
    !mounted || (targetOpen && visualProgress >= PlayerExpandHandoff)

internal fun Rect.isProgressAnchorValid(): Boolean =
    width > 8f && height > 1.5f && left.isFinite() && top.isFinite()

/**
 * 进度条起点必须贴在当前迷你条上。
 * 灵动岛在顶部、底栏在底部；沿用另一侧留下的进度锚点，飞层会往反方向走。
 * 岛上没有进度条时，在当前条的下沿补一条细种子，再插到播放页进度条。
 */
internal fun flightProgressSource(miniBar: Rect, miniProgress: Rect): Rect {
    if (miniProgress.isProgressAnchorValid() && progressSitsOnBar(miniProgress, miniBar)) {
        return miniProgress
    }
    if (!miniBar.isAnchorValid()) return miniProgress
    return progressSeedOnBar(miniBar)
}

private fun progressSitsOnBar(progress: Rect, bar: Rect): Boolean {
    if (!bar.isAnchorValid()) return true
    val verticallyNear = progress.top >= bar.top - 12f && progress.bottom <= bar.bottom + 28f
    val horizontallyNear = abs(progress.center.x - bar.center.x) <= bar.width * 0.6f + 24f
    return verticallyNear && horizontallyNear
}

private fun progressSeedOnBar(bar: Rect): Rect {
    val inset = (bar.width * 0.18f).coerceIn(4f, 28f)
    val height = 2.5f
    val top = (bar.bottom - 3f - height).coerceAtLeast(bar.top)
    val left = bar.left + inset
    val right = (bar.right - inset).coerceAtLeast(left + 8f)
    return Rect(left, top, right, top + height)
}

internal fun Rect.isTimeAnchorValid(): Boolean =
    width > 8f && height > 4f && left.isFinite() && top.isFinite()

internal fun rectNear(a: Rect, b: Rect, eps: Float = 0.6f): Boolean =
    abs(a.left - b.left) < eps &&
        abs(a.top - b.top) < eps &&
        abs(a.right - b.right) < eps &&
        abs(a.bottom - b.bottom) < eps

internal fun lerpRect(a: Rect, b: Rect, t: Float): Rect {
    val u = t.coerceIn(0f, 1f)
    return Rect(
        a.left + (b.left - a.left) * u,
        a.top + (b.top - a.top) * u,
        a.right + (b.right - a.right) * u,
        a.bottom + (b.bottom - a.bottom) * u,
    )
}

internal fun flightCenterTranslation(src: Rect, dest: Rect, t: Float): Offset {
    val end = if (dest.isAnchorValid()) dest else src
    val cx = lerp(src.center.x, end.center.x, t)
    val cy = lerp(src.center.y, end.center.y, t)
    return Offset(cx - src.width / 2f, cy - src.height / 2f)
}


internal fun vinylRectFromCover(cover: Rect): Rect {
    val side = minOf(cover.width, cover.height) / VinylCoverFrac.coerceAtLeast(0.01f)
    val cx = cover.center.x
    val cy = cover.center.y
    val h = side / 2f
    return Rect(cx - h, cy - h, cx + h, cy + h)
}

/** 飞层容器落到播放页黑胶盘（layout 尺寸），不要用旋转封面 AABB。 */
internal fun flightVinylDest(expand: PlayerExpandState, miniCover: Rect): Rect {
    val vinyl = expand.toShell(expand.fullVinyl)
    if (vinyl.isAnchorValid()) return vinyl
    val cover = expand.toShell(expand.fullCover)
    if (cover.isAnchorValid()) return vinylRectFromCover(cover)
    return miniCover
}

/** 四角映射，保证父级 graphicsLayer（竖屏 uiScale）计入展开锚点。 */
internal fun LayoutCoordinates.windowAabb(): Rect {
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val p0 = localToWindow(Offset.Zero)
    val p1 = localToWindow(Offset(w, 0f))
    val p2 = localToWindow(Offset(w, h))
    val p3 = localToWindow(Offset(0f, h))
    return Rect(
        minOf(p0.x, p1.x, p2.x, p3.x),
        minOf(p0.y, p1.y, p2.y, p3.y),
        maxOf(p0.x, p1.x, p2.x, p3.x),
        maxOf(p0.y, p1.y, p2.y, p3.y),
    )
}

internal fun flightUniformScale(src: Rect, dest: Rect, t: Float): Float {
    val end = if (dest.isAnchorValid()) dest else src
    val a = minOf(src.width, src.height).coerceAtLeast(1f)
    val b = minOf(end.width, end.height).coerceAtLeast(1f)
    return lerp(a, b, t) / a
}

/** 歌名按字号等比放大，不跟目标框宽高比去拉扁。 */
internal fun flightTitleScale(t: Float, destMul: Float = PlayerExpandTitleFontMul): Float =
    lerp(1f, destMul, t.coerceIn(0f, 1f))

internal fun expandCardFromColor(): Color =
    if (MainPalette.isDark) {
        Color(0xFF3A3A3C)
    } else {
        Color(0xFFF4F4F6)
    }

/** 迷你条实色 → 播放页底，不借用光球色相。 */
internal fun expandCardColor(progress: Float, dest: Color): Color =
    lerp(expandCardFromColor(), dest, progress.coerceIn(0f, 1f))

internal fun Modifier.playerExpandAnchor(slot: PlayerExpandSlot): Modifier = composed {
    val expand = LocalPlayerExpand.current ?: return@composed this
    onGloballyPositioned { coords ->
        expand.report(slot, coords.windowAabb())
    }
}

internal fun Modifier.playerExpandHideMini(): Modifier = composed {
    val expand = LocalPlayerExpand.current ?: return@composed this
    graphicsLayer {
        alpha = if (expand.foliaHandoff || !expand.hideMiniShared) 1f else 0f
    }
}

/**
 * 横屏 Folia 的迷你条离场，和沉浸式底栏同一组：下移 24dp、缩到 0.97、淡出。
 * 进度跟展开动画走，回来时按同一条曲线出现。
 */
internal fun Modifier.playerExpandFoliaMiniExit(): Modifier = composed {
    val expand = LocalPlayerExpand.current ?: return@composed this
    if (!expand.foliaHandoff || !expand.mounted) return@composed this
    graphicsLayer {
        val p = expand.visualProgress.coerceIn(0f, 1f)
        alpha = 1f - p
        translationY = p * 24.dp.toPx()
        val scale = 1f - 0.03f * p
        scaleX = scale
        scaleY = scale
    }
}

internal fun Modifier.playerExpandHideFull(): Modifier = composed {
    val expand = LocalPlayerExpand.current ?: return@composed this
    graphicsLayer {
        alpha = expand.fullSharedAlpha
    }
}

/** 非飞层控件：离场早收，避免迷你条交接时图标还停着。 */
internal fun Modifier.playerExpandHideExtra(): Modifier = composed {
    val expand = LocalPlayerExpand.current ?: return@composed this
    graphicsLayer {
        alpha = expand.extraChromeAlpha
    }
}

/** 一起听头像簇：跟底栏附加铬层同一段进度淡入，并略从上方滑入。 */
internal fun Modifier.playerExpandListenCluster(): Modifier = composed {
    val expand = LocalPlayerExpand.current ?: return@composed this
    graphicsLayer {
        val a = expand.extraChromeAlpha
        alpha = a
        translationY = (1f - a) * -20f
    }
}

/** 展开未交接时关掉播放键呼吸缩放，避免和飞层对不齐。 */
internal fun Modifier.playerExpandPlayPulse(pulse: Float): Modifier = composed {
    val expand = LocalPlayerExpand.current
    graphicsLayer {
        val s = if (expand != null && expand.mounted && !expand.pastHandoff) 1f else pulse
        scaleX = s
        scaleY = s
    }
}

/** 舞台实底跟展开进度走，不再整层藏到结束。 */
internal fun Modifier.playerExpandStageFill(): Modifier = composed {
    val expand = LocalPlayerExpand.current
    val dest = expand?.look?.stageDest ?: TextTheme.PlayerStage
    val color = if (expand != null && expand.mounted && !expand.pastHandoff) {
        expandCardColor(expand.visualProgress, dest)
    } else {
        dest
    }
    background(color)
}

/** 光球 / 自定义背景随裁切出现，透明度不再整层关掉。 */
internal fun Modifier.playerExpandAtmosphereReveal(): Modifier = this

internal fun Modifier.playerExpandContentClip(
    expand: PlayerExpandState,
    cardColor: Color,
): Modifier =
    drawWithContent {
        val p = expand.visualProgress
        if (p <= 0.001f) return@drawWithContent
        val rect = lerpRect(expand.miniBarInShell(), expand.shellRect, p)
        if (
            !rect.left.isFinite() ||
            !rect.top.isFinite() ||
            !rect.right.isFinite() ||
            !rect.bottom.isFinite() ||
            rect.width <= 0.5f ||
            rect.height <= 0.5f
        ) {
            drawContent()
            return@drawWithContent
        }
        val radius = lerp(24.dp.toPx(), 0f, p.coerceIn(0f, 1f))
        val full = kotlin.math.abs(rect.left) < 1f &&
            kotlin.math.abs(rect.top) < 1f &&
            kotlin.math.abs(rect.right - size.width) < 1f &&
            kotlin.math.abs(rect.bottom - size.height) < 1f
        // 完全展开后裁切就是整页直角。clipPath 仍会每帧把 WebView 画进离屏缓冲，画面却和直接绘制相同。
        if (p >= 0.999f && radius < 0.5f && full) {
            drawRect(cardColor)
            drawContent()
            return@drawWithContent
        }
        val path = expand.clipPath
        path.reset()
        path.addRoundRect(
            RoundRect(
                left = rect.left,
                top = rect.top,
                right = rect.right,
                bottom = rect.bottom,
                cornerRadius = CornerRadius(radius.coerceAtLeast(0f)),
            ),
        )
        clipPath(path) {
            drawRect(cardColor)
            this@drawWithContent.drawContent()
        }
    }

@Composable
internal fun PlayerExpandHost(
    expand: PlayerExpandState,
    stageColor: Color,
    content: @Composable () -> Unit,
) {
    val p = expand.visualProgress
    if (expand.foliaHandoff) {
        // 不从迷你条裁出来。整页按沉浸式底栏入场：自下方 24dp、0.97 倍淡入。
        val enter = p.coerceIn(0f, 1f)
        // 停稳后拿掉这层，避免 WebView 一直画在缩放层里。
        val entrance = if (enter >= 0.999f) {
            Modifier
        } else {
            Modifier.graphicsLayer {
                alpha = enter
                translationY = (1f - enter) * 24.dp.toPx()
                val scale = 0.97f + 0.03f * enter
                scaleX = scale
                scaleY = scale
            }
        }
        Box(Modifier.fillMaxSize().then(entrance)) {
            content()
        }
        return
    }
    val cardColor = expandCardColor(p, stageColor)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (p <= 0.001f) 0f else 1f
                }
                .playerExpandContentClip(expand, cardColor),
        ) {
            content()
        }
    }
}
