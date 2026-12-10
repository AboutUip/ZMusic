package com.kite.zmusic.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal val LocalPredictiveBackEnabled = compositionLocalOf { false }
@Stable
internal class PredictiveBackUi(private val scope: CoroutineScope) {
    var progress by mutableFloatStateOf(0f)
        internal set
    var swipeEdge by mutableIntStateOf(BACK_EDGE_LEFT)
        internal set

    // 提交后标记置位，期间禁用取消回弹与 instant 清零，避免把已推出屏幕的页拉回原位
    private var committing = false
    private var settleJob: Job? = null
    private val animatable = Animatable(0f)

    private fun stopSettle() {
        settleJob?.cancel()
        settleJob = null
    }

    private fun animateSettle(from: Float, to: Float, duration: Int, easing: Easing, onEnd: suspend () -> Unit = {}) {
        stopSettle()
        settleJob = scope.launch {
            animatable.snapTo(from)
            val collector = launch {
                snapshotFlow { animatable.value }.collect { progress = it }
            }
            animatable.animateTo(to, tween(duration, easing = easing))
            collector.cancel()
            onEnd()
        }
    }

    /** 手势开始：终止遗留 settle，接管 progress。 */
    fun beginGesture() {
        stopSettle()
        committing = false
        swipeEdge = BACK_EDGE_LEFT
    }

    /** 提交：补完位移出屏后保持离屏；宿主退场卸载内容，重进时 onReset 归零，不与退场时长耦合。 */
    fun settleCommit() {
        committing = true
        animateSettle(progress.coerceIn(0f, 1f), 1f, 140, FastOutLinearInEasing)
    }

    /** 取消：沿原边弹回原位（动画替代瞬跳）。 */
    fun settleCancel() {
        if (committing) return
        animateSettle(progress.coerceIn(0f, 1f), 0f, 240, FastOutSlowInEasing) {
            swipeEdge = BACK_EDGE_LEFT
        }
    }

    /** handler 被禁用（页面弹出/开关切换）：提交 settle 进行中则不动，否则弹回。 */
    fun onDisabled() {
        if (committing) return
        if (progress > 0f) settleCancel()
    }

    /** handler 重新可用（页面重新进入）：立即复位，避免新页面带着旧 transform 入场。 */
    fun onReset() {
        stopSettle()
        committing = false
        progress = 0f
        swipeEdge = BACK_EDGE_LEFT
    }
}

@Stable
internal class PredictiveBackClaimsState {
    val stack = PredictiveBackClaimStack()
    var revision by mutableIntStateOf(0)
        private set

    fun claim(id: Any) {
        val before = stack.size
        stack.claim(id)
        if (stack.size != before) revision++
    }

    fun release(id: Any) {
        val before = stack.size
        stack.release(id)
        if (stack.size != before) revision++
    }

    fun isTop(id: Any): Boolean = stack.isTop(id)
}

internal val LocalPredictiveBackClaimsState = staticCompositionLocalOf {
    PredictiveBackClaimsState()
}

@Composable
internal fun rememberPredictiveBackUi(
    enabled: Boolean,
    onPeekCommit: (Boolean) -> Unit = {},
    onGestureStart: () -> Unit = {},
    onGestureProgress: (Float) -> Unit = {},
    onGestureCancel: () -> Unit = {},
    onBack: () -> Unit,
): PredictiveBackUi {
    val scope = rememberCoroutineScope()
    val ui = remember { PredictiveBackUi(scope) }
    val settingOn = LocalPredictiveBackEnabled.current
    val claims = LocalPredictiveBackClaimsState.current
    val id = remember { Any() }
    val onBackUpdated = rememberUpdatedState(onBack)
    val onPeekUpdated = rememberUpdatedState(onPeekCommit)
    val onGestureStartUpdated = rememberUpdatedState(onGestureStart)
    val onGestureProgressUpdated = rememberUpdatedState(onGestureProgress)
    val onGestureCancelUpdated = rememberUpdatedState(onGestureCancel)
    DisposableEffect(enabled) {
        if (enabled) claims.claim(id) else claims.release(id)
        onDispose { claims.release(id) }
    }
    val isTop = claims.revision.let { claims.isTop(id) }
    val predictiveOn = predictiveHandlerEnabled(settingOn, enabled, isTop)
    val instantOn = instantHandlerEnabled(settingOn, enabled, isTop)
    LaunchedEffect(predictiveOn) {
        if (!predictiveOn) {
            ui.onDisabled()
        }
    }
    LaunchedEffect(predictiveOn) {
        if (predictiveOn) {
            ui.onReset()
        }
    }
    PredictiveBackHandler(enabled = predictiveOn) { events ->
        var maxP = 0f
        var lockedEdge: Int? = null
        var started = false
        try {
            events.collect { event ->
                val edge = lockSwipeEdge(lockedEdge, event.swipeEdge)
                lockedEdge = edge
                if (!started) {
                    started = true
                    ui.beginGesture()
                    onGestureStartUpdated.value()
                }
                ui.swipeEdge = edge
                val p = event.progress.coerceIn(0f, 1f)
                if (p > maxP) maxP = p
                ui.progress = p
                onGestureProgressUpdated.value(p)
            }
            val peeked = maxP >= 0.08f
            onPeekUpdated.value(peeked)
            ui.settleCommit()
            onBackUpdated.value()
        } catch (e: CancellationException) {
            onGestureCancelUpdated.value()
            ui.settleCancel()
            throw e
        }
    }
    BackHandler(enabled = instantOn) {
        onBackUpdated.value()
    }
    return ui
}

internal fun Modifier.predictiveBackLayer(
    ui: PredictiveBackUi,
    axis: PredictiveBackAxis = PredictiveBackAxis.Horizontal,
): Modifier = composed {
    val p = ui.progress.coerceIn(0f, 1f)
    val swipeEdge = ui.swipeEdge
    graphicsLayer {
        val params = predictiveBackLayerParams(p, swipeEdge, axis, size.width, size.height)
        if (p <= 0.001f) return@graphicsLayer
        alpha = params.alpha
        translationX = params.translationX
        translationY = params.translationY
        scaleX = params.scaleX
        scaleY = params.scaleY
        transformOrigin = TransformOrigin(params.originX, params.originY)
    }
}
