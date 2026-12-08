package com.kite.zmusic.ui.player

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.ui.common.PlayingEqualizer
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.common.SongTitleLine
import com.kite.zmusic.ui.common.UrlImage
import com.kite.zmusic.ui.common.UrlImageCache
import com.kite.zmusic.ui.common.hideSoftwareIme
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.plugin.withPluginQueue
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.pageSheetHazeStyle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import com.kite.zmusic.i18n.t
import com.kite.zmusic.playback.queueDragRowShift
import com.kite.zmusic.playback.queueIndexAfterMove
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal val QueueReorderSlide = tween<Float>(durationMillis = 180, easing = FastOutSlowInEasing)
internal val QueueReorderDrop = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
internal val QueueReorderFade = tween<Float>(durationMillis = 200, easing = FastOutSlowInEasing)

private val QueueLabel get() = MainPalette.Ink
private val QueueAccent get() = MainPalette.Accent
private val QueueHint get() = MainPalette.Secondary
private val QueueIconTint get() = MainPalette.Ink
private val QueueCoverBg get() = MainPalette.Placeholder
private val QueuePanelShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)

private const val QueuePrefetchBehind = 8
private const val QueuePrefetchAhead = 24

private data class QueueVisibleRow(
    val originalIndex: Int,
    val track: TrackRow,
)

/**
 * 竖屏底栏「曲谱」图标：与设置 / 海报钮同尺寸的细线谱面。
 */
@Composable
fun NowPlayingScoreIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(width = 32.dp, height = 28.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        TransportScoreIcon(
            size = 15.dp,
            tint = QueueIconTint,
        )
    }
}

/**
 * 竖屏曲谱 / 播放列表面板：浅色磨砂，与评论 / 竖屏显示同一套语言。
 * 行样式对齐歌单内部（无描边、播放中底色 + 均衡器），不含更多按钮。
 */
@Composable
fun PortraitQueueSheet(
    hostTracks: List<TrackRow>,
    currentIndex: Int,
    onPlayIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onMoveQueue: (from: Int, to: Int) -> Unit = { _, _ -> },
    isPlaying: Boolean = false,
    /** 每次打开递增：滚到当前播放行 */
    revealToken: Int = 0,
    onDragHandleVertical: ((dragAmountPx: Float) -> Unit)? = null,
    onDragHandleEnd: (() -> Unit)? = null,
    onApproachEnd: (lastVisibleIndex: Int) -> Unit = {},
    panelShape: RoundedCornerShape = QueuePanelShape,
    hazeState: HazeState? = null,
) {
    val tracks = hostTracks.withPluginQueue()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    var imeEpoch by remember { mutableIntStateOf(0) }
    val searchFocus = remember(imeEpoch) { FocusRequester() }
    var query by remember { mutableStateOf("") }
    val safeIndex = if (tracks.isEmpty()) {
        0
    } else {
        currentIndex.coerceIn(0, tracks.lastIndex)
    }
    val visibleRows = remember(tracks, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            tracks.mapIndexed { index, track -> QueueVisibleRow(index, track) }
        } else {
            tracks.mapIndexedNotNull { index, track ->
                if (track.matchesQueueQuery(needle)) {
                    QueueVisibleRow(index, track)
                } else {
                    null
                }
            }
        }
    }
    val searching = query.trim().isNotEmpty()
    val dragScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragTo by remember { mutableIntStateOf(-1) }
    var dragFingerY by remember { mutableFloatStateOf(0f) }
    var dragGrabY by remember { mutableFloatStateOf(0f) }
    var dragEdge by remember { mutableIntStateOf(0) }
    var swallowClick by remember { mutableStateOf(false) }
    var dragSettling by remember { mutableStateOf(false) }
    var settle by remember { mutableStateOf<QueueDragSettle?>(null) }
    // 抬手进度:0=静止外观,1=拖起外观。底色按它插值,按下/松手都有颜色过渡
    val liftAnim = remember { Animatable(0f) }
    val dragging = dragFrom >= 0
    val held = settle?.takeUnless { tracks.getOrNull(it.to)?.id == it.id }
    val previewFrom = if (dragging) dragFrom else held?.from ?: -1
    val previewTo = if (dragging) dragTo else held?.to ?: -1
    val onMoveUpdated = rememberUpdatedState(onMoveQueue)

    fun hitQueueIndex(viewportY: Float): Int {
        val items = listState.layoutInfo.visibleItemsInfo
        val last = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
        if (items.isEmpty()) return dragTo.coerceIn(0, last)
        val hit = items.firstOrNull { viewportY < it.offset + it.size } ?: items.last()
        return hit.index.coerceIn(0, last)
    }

    fun retarget(next: Int) {
        if (next == dragTo) return
        dragTo = next
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun beginDrag(index: Int) {
        if (dragFrom >= 0 || searching || tracks.size < 2) return
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
        dragGrabY = info.size / 2f
        dragFingerY = info.offset + dragGrabY
        dragFrom = index
        dragTo = index
        dragEdge = 0
        settle = null
        swallowClick = true
        // 按下:拖起底色渐入
        dragScope.launch {
            liftAnim.animateTo(1f, QueueReorderFade)
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun moveDrag(delta: Offset) {
        if (dragFrom < 0 || dragSettling) return
        dragFingerY += delta.y
        val height = listState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(1f)
        dragEdge = when {
            dragFingerY < height * 0.12f -> -1
            dragFingerY > height * 0.88f -> 1
            else -> 0
        }
        retarget(hitQueueIndex(dragFingerY))
    }

    suspend fun glideFingerTo(index: Int) {
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
        val target = info.offset + info.size / 2f
        Animatable(dragFingerY).animateTo(target, QueueReorderDrop) {
            dragFingerY = value
        }
    }

    fun finishDrag() {
        val from = dragFrom
        val to = dragTo
        if (from < 0 || dragSettling) return
        dragSettling = true
        dragEdge = 0
        // 松手:拖起底色立即开始渐回,和落位滑动同时进行
        dragScope.launch { liftAnim.animateTo(0f, QueueReorderFade) }
        val movingId = tracks.getOrNull(from)?.id?.takeIf { from != to && to in tracks.indices }
        val dest = if (movingId != null) to else from
        dragScope.launch {
            try {
                glideFingerTo(dest)
                if (movingId != null) {
                    settle = QueueDragSettle(from, to, movingId)
                    onMoveUpdated.value(from, to)
                }
            } finally {
                dragFrom = -1
                dragEdge = 0
                dragSettling = false
                delay(48)
                swallowClick = false
            }
        }
    }

    fun cancelDrag() {
        val from = dragFrom
        if (from < 0 || dragSettling) return
        dragSettling = true
        dragEdge = 0
        // 松手:拖起底色立即开始渐回
        dragScope.launch { liftAnim.animateTo(0f, QueueReorderFade) }
        dragScope.launch {
            try {
                glideFingerTo(from)
            } finally {
                dragFrom = -1
                dragEdge = 0
                dragSettling = false
                delay(48)
                swallowClick = false
            }
        }
    }

    LaunchedEffect(searching) {
        if (searching && dragFrom >= 0) {
            dragFrom = -1
            dragEdge = 0
            swallowClick = false
        }
    }
    LaunchedEffect(dragFrom) {
        if (dragFrom < 0) return@LaunchedEffect
        while (isActive && dragFrom >= 0) {
            if (!dragSettling) {
                if (dragEdge != 0) listState.scrollBy(dragEdge * 24f)
                retarget(hitQueueIndex(dragFingerY))
            }
            delay(16)
        }
    }
    LaunchedEffect(settle, tracks) {
        val held = settle ?: return@LaunchedEffect
        if (tracks.getOrNull(held.to)?.id == held.id) {
            settle = null
            return@LaunchedEffect
        }
        delay(400)
        if (settle == held) settle = null
    }

    fun dismissSearchIme() {
        val token = (view.findFocus() ?: activity?.currentFocus)?.windowToken ?: view.windowToken
        runCatching { searchFocus.freeFocus() }
        focus.clearFocus(force = true)
        keyboard?.hide()
        hideSoftwareIme(view, activity, token)
        imeEpoch += 1
        view.post {
            focus.clearFocus(force = true)
            keyboard?.hide()
            hideSoftwareIme(view, activity, token)
        }
        view.postDelayed({
            focus.clearFocus(force = true)
            keyboard?.hide()
            hideSoftwareIme(view, activity, token)
        }, 80)
    }
    val dismissImeLatest = rememberUpdatedState { dismissSearchIme() }

    DisposableEffect(view, activity) {
        onDispose { hideSoftwareIme(view, activity) }
    }

    val onApproachUpdated = rememberUpdatedState(onApproachEnd)
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = tracks.size
            total > 1 && last >= total - 8
        }
    }
    LaunchedEffect(nearEnd, tracks.size, searching) {
        if (tracks.isEmpty()) return@LaunchedEffect
        if (searching) {
            onApproachUpdated.value(tracks.lastIndex)
            return@LaunchedEffect
        }
        if (nearEnd) {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                ?: tracks.lastIndex
            onApproachUpdated.value(last)
        }
    }

    LaunchedEffect(revealToken) {
        query = ""
        runCatching { searchFocus.freeFocus() }
        focus.clearFocus(force = true)
        keyboard?.hide()
        hideSoftwareIme(view, activity)
        if (tracks.isEmpty()) return@LaunchedEffect
        listState.scrollToItem(safeIndex)
    }

    LaunchedEffect(tracks.size, safeIndex) {
        if (tracks.isEmpty()) return@LaunchedEffect
        val from = (safeIndex - QueuePrefetchBehind).coerceAtLeast(0)
        val to = (safeIndex + QueuePrefetchAhead).coerceAtMost(tracks.lastIndex)
        UrlImageCache.prefetchAll(
            context = context,
            urls = tracks.subList(from, to + 1).map { it.coverUrl },
        )
    }

    PluginSurfaceSlot(id = "sheet/player.queue", modifier = modifier) {
    Box(
        Modifier
            .fillMaxHeight()
            .fillMaxWidth()
            .clip(panelShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        if (hazeState != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .hazeEffect(state = hazeState, style = pageSheetHazeStyle()),
            )
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .background(MainPalette.Page.copy(alpha = 0.96f)),
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(MainPalette.SheetWash),
        )

        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { _, dragAmount ->
                                onDragHandleVertical?.invoke(dragAmount)
                            },
                            onDragEnd = { onDragHandleEnd?.invoke() },
                            onDragCancel = { onDragHandleEnd?.invoke() },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MainPalette.Hint),
                )
            }
            Text(
                text = t("曲谱"),
                style = TextStyle(
                    color = QueueLabel,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.2).sp,
                ),
            )
            Spacer(Modifier.height(10.dp))
            PortraitQueueSearchField(
                value = query,
                onValueChange = { query = it },
                onSearch = { dismissSearchIme() },
                onClear = {
                    query = ""
                    dismissSearchIme()
                },
                focusRequester = searchFocus,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = when {
                    tracks.isEmpty() -> t("暂无播放列表")
                    searching && visibleRows.isEmpty() -> t("没有找到相关歌曲")
                    searching -> t("找到 %s 首", visibleRows.size)
                    else -> t("共 %s 首", tracks.size)
                },
                style = TextStyle(
                    color = QueueHint,
                    fontSize = 13.sp,
                ),
            )
            Spacer(Modifier.height(8.dp))

            if (tracks.isEmpty()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .dismissImeOnPress { dismissImeLatest.value() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = t("队列为空"),
                        style = TextStyle(
                            color = QueueHint,
                            fontSize = 14.sp,
                        ),
                    )
                }
            } else if (searching && visibleRows.isEmpty()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .dismissImeOnPress { dismissImeLatest.value() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = t("换个关键词试试"),
                        style = TextStyle(
                            color = QueueHint,
                            fontSize = 14.sp,
                        ),
                    )
                }
            } else {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds(),
                ) {
                    val canReorder = !searching && tracks.size > 1 && tracks === hostTracks
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .dismissImeOnPress { dismissImeLatest.value() },
                        contentPadding = PaddingValues(bottom = 12.dp),
                    ) {
                        itemsIndexed(
                            items = visibleRows,
                            key = { _, row -> "${row.track.id}_${row.originalIndex}" },
                        ) { _, row ->
                            val queueIndex = row.originalIndex
                            val shownIndex = if (previewFrom >= 0) {
                                queueIndexAfterMove(queueIndex, previewFrom, previewTo) + 1
                            } else {
                                queueIndex + 1
                            }
                            val shift = if (previewFrom >= 0) {
                                queueDragRowShift(queueIndex, previewFrom, previewTo)
                            } else {
                                0
                            }
                            val rowPx = listState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.index == previewFrom }?.size
                                ?: listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size
                                ?: 0
                            val draggingThis = previewFrom == queueIndex
                            val shiftTarget = if (previewFrom >= 0 && !draggingThis) {
                                shift * rowPx.toFloat()
                            } else {
                                0f
                            }
                            val shiftAnim = remember { Animatable(0f) }
                            LaunchedEffect(shiftTarget) {
                                if (previewFrom < 0) shiftAnim.snapTo(0f)
                                else shiftAnim.animateTo(shiftTarget, QueueReorderSlide)
                            }
                            val shiftY = if (previewFrom < 0 || draggingThis) 0f else shiftAnim.value
                            PortraitQueueTrackRow(
                                index = shownIndex,
                                track = row.track,
                                current = queueIndex == safeIndex,
                                playing = isPlaying,
                                showDragHandle = canReorder,
                                onDragStart = { beginDrag(queueIndex) },
                                onDrag = { delta ->
                                    if (dragFrom == queueIndex) moveDrag(delta)
                                },
                                onDragEnd = { if (dragFrom == queueIndex) finishDrag() },
                                onDragCancel = { if (dragFrom == queueIndex) cancelDrag() },
                                modifier = Modifier
                                    .zIndex(if (draggingThis) 1f else 0f)
                                    .offset { IntOffset(0, shiftY.roundToInt()) }
                                    .graphicsLayer {
                                        if (draggingThis) alpha = 0f
                                    },
                                onClick = {
                                    if (swallowClick) return@PortraitQueueTrackRow
                                    dismissSearchIme()
                                    val hostAt = hostTracks.indexOfFirst { it.id == row.track.id }
                                    onPlayIndex(if (hostAt >= 0) hostAt else queueIndex)
                                },
                            )
                        }
                    }
                    val floatIndex = if (dragging) dragFrom else held?.from ?: -1
                    val dragged = tracks.getOrNull(floatIndex)
                    // 拖起行底色随抬手进度渐变:按下渐入、松手渐回,与列表行同一套色,无硬切
                    var floatTrack by remember { mutableStateOf<TrackRow?>(null) }
                    LaunchedEffect(dragged) {
                        if (dragged != null) {
                            floatTrack = dragged
                        } else if (floatTrack != null) {
                            // 落位后等底色渐回静止色再撤浮层,避免色块断崖
                            liftAnim.animateTo(0f, QueueReorderFade)
                            floatTrack = null
                        }
                    }
                    val floated = dragged ?: floatTrack
                    if (floated != null) {
                        PortraitQueueTrackRow(
                            index = (if (dragging) dragTo else held?.to ?: dragTo) + 1,
                            track = floated,
                            current = tracks.getOrNull(safeIndex)?.id == floated.id,
                            playing = isPlaying,
                            showDragHandle = true,
                            dragEnabled = false,
                            clicksEnabled = false,
                            lift = liftAnim.value,
                            modifier = Modifier
                                .offset {
                                    IntOffset(0, (dragFingerY - dragGrabY).roundToInt())
                                }
                                .zIndex(2f),
                            onClick = {},
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun PortraitQueueSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(21.dp))
            .background(MainPalette.Placeholder)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = ZIcons.Search,
            contentDescription = null,
            tint = MainPalette.Secondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.size(8.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            cursorBrush = SolidColor(MainPalette.Accent),
            textStyle = TextStyle(color = MainPalette.Ink, fontSize = 15.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        t("搜索歌名、歌手或专辑"),
                        style = TextStyle(color = MainPalette.Hint, fontSize = 15.sp),
                    )
                }
                inner()
            },
        )
        if (value.isNotEmpty()) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClear,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ZIcons.Close,
                    contentDescription = t("清空"),
                    tint = MainPalette.Secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun PortraitQueueTrackRow(
    index: Int,
    track: TrackRow,
    current: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDragHandle: Boolean = false,
    dragEnabled: Boolean = true,
    clicksEnabled: Boolean = true,
    lifted: Boolean = false,
    lift: Float = if (lifted) 1f else 0f,
    onDragStart: () -> Unit = {},
    onDrag: (Offset) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onDragCancel: () -> Unit = {},
) {
    val rowClick = remember { MutableInteractionSource() }
    // 抬手进度插值底色:静止=透明(当前曲为淡强调,仅内容区),拖起=轻高亮(整行),全程渐变无硬切
    val liftNow = lift.coerceIn(0f, 1f)
    val restBg = if (current) MainPalette.Accent.copy(alpha = 0.08f) else Color.Transparent
    val liftBg = lerp(Color.Transparent, MainPalette.Card, liftNow)
    val innerBg = lerp(restBg, Color.Transparent, liftNow)
    PluginSurfaceSlot(id = "row/queue-track", modifier = modifier) {
    PluginSurfaceSlot(id = "row/queue-track/player/${track.id}", modifier = Modifier.fillMaxWidth()) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(liftBg)
            .padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(innerBg)
                .then(
                    if (clicksEnabled) {
                        Modifier.clickable(
                            interactionSource = rowClick,
                            indication = null,
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
        Box(
            modifier = Modifier.width(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (current) {
                PlayingEqualizer(
                    playing = playing,
                    color = MainPalette.Accent,
                    modifier = Modifier.size(16.dp, 14.dp),
                )
            } else {
                Text(
                    text = index.toString(),
                    color = MainPalette.Hint,
                    fontSize = 13.sp,
                )
            }
        }
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(QueueCoverBg),
        ) {
            UrlImage(
                url = track.coverUrl,
                contentDescription = track.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            SongTitleLine(
                name = track.name,
                vip = track.isVipSong,
                color = if (current) QueueAccent else QueueLabel,
                fontSize = 15.sp,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
            )
            Text(
                text = track.artists.ifBlank { "—" },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = if (current) QueueAccent.copy(alpha = 0.72f) else QueueHint,
                    fontSize = 12.sp,
                ),
            )
        }
        }
        if (showDragHandle) {
            QueueReorderHandle(
                enabled = dragEnabled,
                onDragStart = onDragStart,
                onDrag = onDrag,
                onDragEnd = onDragEnd,
                onDragCancel = onDragCancel,
                tint = if (current) QueueAccent else QueueHint,
            )
        }
    }
    }
    }
}

private data class QueueDragSettle(val from: Int, val to: Int, val id: Long)

private fun TrackRow.matchesQueueQuery(needle: String): Boolean {
    if (name.contains(needle, ignoreCase = true)) return true
    if (artists.contains(needle, ignoreCase = true)) return true
    val albumName = album
    return !albumName.isNullOrBlank() && albumName.contains(needle, ignoreCase = true)
}

@Composable
internal fun QueueReorderHandle(
    enabled: Boolean,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    modifier: Modifier = Modifier.size(40.dp),
    tint: Color = MainPalette.Secondary,
    scrim: Color = Color.Transparent,
) {
    val startState = rememberUpdatedState(onDragStart)
    val dragState = rememberUpdatedState(onDrag)
    val endState = rememberUpdatedState(onDragEnd)
    val cancelState = rememberUpdatedState(onDragCancel)
    Box(
        modifier
            .then(
                if (scrim == Color.Transparent) {
                    Modifier
                } else {
                    Modifier
                        .clip(CircleShape)
                        .background(scrim)
                },
            )
            .then(
                if (!enabled) {
                    Modifier
                } else {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial,
                            )
                            down.consume()
                            val pointer = down.id
                            val slop = viewConfiguration.touchSlop
                            var dragging = false
                            var ended = false
                            var total = Offset.Zero
                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == pointer }
                                    if (change == null || !change.pressed) {
                                        change?.consume()
                                        if (dragging) {
                                            ended = true
                                            endState.value()
                                        }
                                        break
                                    }
                                    val delta = change.position - change.previousPosition
                                    change.consume()
                                    if (!dragging) {
                                        total += delta
                                        if (total.getDistance() > slop) {
                                            dragging = true
                                            startState.value()
                                            dragState.value(total)
                                        }
                                    } else if (delta != Offset.Zero) {
                                        dragState.value(delta)
                                    }
                                }
                            } finally {
                                if (dragging && !ended) cancelState.value()
                            }
                        }
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = ZIcons.DragHandle,
            contentDescription = t("拖动排序"),
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}

private fun Modifier.dismissImeOnPress(onDismiss: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press) {
                    onDismiss()
                }
            }
        }
    }
