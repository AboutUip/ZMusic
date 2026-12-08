package com.kite.zmusic.ui.player

import android.graphics.Color as AndroidColor
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kite.zmusic.data.PlayerDisplayPrefs
import com.kite.zmusic.data.TitleColorSlot
import com.kite.zmusic.data.TitleLineStyle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import com.kite.zmusic.i18n.t

private val EditorLabel = Color(0xFFFFFFFF)
private val EditorHint = Color(0xFFE8F0F8)
private val EditorAccent = Color(0xFF9AF0F0)
private val EditorRowBg = Color(0xF0141A24)
private val EditorBorder = Color(0xFF9AA3AD).copy(alpha = 0.55f)
private val EditorGlassStyle = HazeStyle(
    backgroundColor = Color(0xFF03060A),
    tints = listOf(
        HazeTint(Color(0xFF070B12).copy(alpha = 0.22f)),
        HazeTint(Color.Black.copy(alpha = 0.14f)),
    ),
    blurRadius = 72.dp,
    noiseFactor = 0.10f,
    fallbackTint = HazeTint(Color(0x6605080E)),
)
private val PanelShape = RoundedCornerShape(18.dp)
private val PreviewSlotShape = RoundedCornerShape(14.dp)
private val OpsColumnWidth = 286.dp
private val OpsPreviewGap = 12.dp
private val PanelInnerPadStart = 14.dp
private val PanelInnerPadEnd = 14.dp
private val PanelInnerPadTop = 48.dp
private val PanelInnerPadBottom = 14.dp

/**
 * 打开瞬间冻结的标题信息克隆：相对播放页根的视觉矩形。
 * 开场与真标题重叠，再映射进弹窗右侧预览槽。
 */
data class TitleStyleSnapshot(
    val name: String,
    val artists: String,
    val sourceTitle: String?,
    val sourceLeftDp: Dp,
    val sourceTopDp: Dp,
    val sourceWidthDp: Dp,
    val sourceHeightDp: Dp,
    /** 源位是否为居中对齐族（黑胶/居中/歌词）；左对齐则为 false */
    val centerAligned: Boolean,
)

data class TitleStylePreviewSlot(
    val left: Dp,
    val top: Dp,
    val width: Dp,
    val height: Dp,
)

fun titleStylePreviewWidth(sourceWidth: Dp): Dp =
    sourceWidth.coerceIn(160.dp, 320.dp)

fun titleStyleRestPreviewSlot(
    screenWidth: Dp,
    screenHeight: Dp,
    chromeSidePad: Dp,
    previewWidthDp: Dp,
): TitleStylePreviewSlot {
    val previewW = titleStylePreviewWidth(previewWidthDp)
    val rowInnerW = OpsColumnWidth + OpsPreviewGap + previewW
    val panelContentW = rowInnerW + PanelInnerPadStart + PanelInnerPadEnd
    val contentLeft = screenWidth - chromeSidePad - panelContentW
    val contentTop = chromeSidePad
    val contentHeight = (screenHeight - chromeSidePad * 2).coerceAtLeast(120.dp)
    return TitleStylePreviewSlot(
        left = contentLeft + PanelInnerPadStart + OpsColumnWidth + OpsPreviewGap,
        top = contentTop + PanelInnerPadTop,
        width = previewW,
        height = (contentHeight - PanelInnerPadTop - PanelInnerPadBottom).coerceAtLeast(48.dp),
    )
}

internal fun titleStylePanelContentWidth(previewWidthDp: Dp): Dp {
    val previewW = titleStylePreviewWidth(previewWidthDp)
    val rowInnerW = OpsColumnWidth + OpsPreviewGap + previewW
    return rowInnerW + PanelInnerPadStart + PanelInnerPadEnd
}

enum class TitleStyleLine {
    Name,
    Artist,
    Source,
}

fun TitleLineStyle.resolvedColorFor(line: TitleStyleLine): Color {
    val def = when (line) {
        TitleStyleLine.Name -> TitleLineStyle.DEFAULT_NAME_ARGB
        TitleStyleLine.Artist -> TitleLineStyle.DEFAULT_ARTIST_ARGB
        TitleStyleLine.Source -> TitleLineStyle.DEFAULT_SOURCE_ARGB
    }
    return resolvedColor(def)
}

fun TitleLineStyle.resolvedFontSizeSp(line: TitleStyleLine): Float {
    val base = when (line) {
        TitleStyleLine.Name -> TitleLineStyle.BASE_NAME_SP
        TitleStyleLine.Artist -> TitleLineStyle.BASE_ARTIST_SP
        TitleStyleLine.Source -> TitleLineStyle.BASE_SOURCE_SP
    }
    return base * sanitizedFontScale()
}

/**
 * 面板展开/收回：慢启动、匀速段、软着陆；避免 settings 曲线（前段冲顶）导致瞬移感。
 */
internal val TitleStylePanelEasing = CubicBezierEasing(0.33f, 0.0f, 0.2f, 1f)

/** 歌曲信息位姿 morph：更长行程、更晚收束，宁可慢一点也要连贯。 */
private val TitleMorphEasing = CubicBezierEasing(0.45f, 0.05f, 0.2f, 1f)

/**
 * 将面板进度映射为 morph 进度：前段钉在源位，中段飞向预览槽，末段停稳。
 * 进出场共用（progress 1→0 时自然反向），与面板透明度解耦。
 */
private fun titleStyleMorphT(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    // 0..0.22 钉源位；0.22..0.96 主行程；0.96..1 落槽微停
    val u = ((p - 0.22f) / 0.74f).coerceIn(0f, 1f)
    return TitleMorphEasing.transform(u)
}

/**
 * 标题样式弹窗：左操作 / 右预览槽。
 * 克隆由 [TitleStyleCloneLayer] 映射进 [titleStyleRestPreviewSlot]。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TitleStyleEditorOverlay(
    draftName: TitleLineStyle,
    draftSource: TitleLineStyle,
    onDraftNameChange: (TitleLineStyle) -> Unit,
    onDraftSourceChange: (TitleLineStyle) -> Unit,
    hazeState: HazeState,
    progress: Float,
    chromeSidePad: Dp,
    previewWidthDp: Dp,
    onDismiss: () -> Unit,
    onBackToSettings: () -> Unit,
    modifier: Modifier = Modifier,
    hazeNonce: Int = 0,
) {
    val t = progress.coerceIn(0f, 1f)
    if (t <= 0.001f) return

    val previewW = titleStylePreviewWidth(previewWidthDp)
    val panelContentW = titleStylePanelContentWidth(previewWidthDp)

    PluginSurfaceSlot(id = "sheet/player.title-style", modifier = modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )

        BoxWithConstraints(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(panelContentW + chromeSidePad)
                .padding(
                    top = chromeSidePad,
                    bottom = chromeSidePad,
                    end = chromeSidePad,
                ),
        ) {
            val panelW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(1f, 0.5f)
                        translationX = (1f - t) * panelW
                        scaleX = 0.88f + 0.12f * t
                        alpha = t
                    }
                    .clip(PanelShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                key(hazeNonce) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .hazeEffect(state = hazeState, style = EditorGlassStyle) {
                                blurRadius = 72.dp
                                noiseFactor = 0.10f
                            },
                    )
                }
                Box(
                    Modifier
                        .matchParentSize()
                        .background(Color(0x9905080E)),
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .border(width = 1.dp, color = EditorBorder, shape = PanelShape),
                )

                PluginSurfaceSlot(
                    id = "component/player.title.back",
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 10.dp),
                ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onBackToSettings,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(18.dp)) {
                        val stroke = Stroke(width = 2.2f, cap = StrokeCap.Round)
                        val cx = size.width * 0.58f
                        val cy = size.height / 2f
                        val arm = size.minDimension * 0.28f
                        drawLine(
                            color = Color.White.copy(alpha = 0.92f),
                            start = Offset(cx, cy - arm),
                            end = Offset(cx - arm * 1.15f, cy),
                            strokeWidth = stroke.width,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.92f),
                            start = Offset(cx - arm * 1.15f, cy),
                            end = Offset(cx, cy + arm),
                            strokeWidth = stroke.width,
                            cap = StrokeCap.Round,
                        )
                    }
                }
                }

                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(
                            start = PanelInnerPadStart,
                            end = PanelInnerPadEnd,
                            top = PanelInnerPadTop,
                            bottom = PanelInnerPadBottom,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(OpsPreviewGap),
                ) {
                    Column(
                        Modifier
                            .width(OpsColumnWidth)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "TITLE STYLE",
                            style = TextStyle(
                                color = EditorAccent.copy(alpha = 0.75f),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                letterSpacing = 2.sp,
                            ),
                        )
                        Text(
                            text = t("标题样式"),
                            style = TextStyle(
                                color = EditorLabel,
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                            ),
                        )
                        Text(
                            text = t("颜色与字号 · 关闭后应用"),
                            style = TextStyle(
                                color = EditorHint.copy(alpha = 0.72f),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                letterSpacing = 0.3.sp,
                            ),
                        )

                        TitleLineStyleSection(
                            title = t("歌名"),
                            line = TitleStyleLine.Name,
                            style = draftName,
                            onChange = onDraftNameChange,
                        )
                        TitleLineStyleSection(
                            title = t("歌手"),
                            line = TitleStyleLine.Source,
                            style = draftSource,
                            onChange = onDraftSourceChange,
                        )
                    }

                    PluginSurfaceSlot(
                        id = "component/player.title.preview",
                        modifier = Modifier.width(previewW).fillMaxHeight(),
                    ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(PreviewSlotShape)
                            .background(Color(0x66070B12))
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.10f),
                                shape = PreviewSlotShape,
                            ),
                    )
                    }
                }
            }
        }
    }
    }
}

@Composable
fun TitleStyleCloneLayer(
    snapshot: TitleStyleSnapshot,
    draftName: TitleLineStyle,
    draftSource: TitleLineStyle,
    progress: Float,
    targetSlot: TitleStylePreviewSlot?,
    modifier: Modifier = Modifier,
    uiScale: Float = 1f,
    contentAlpha: Float = 1f,
) {
    val alpha = contentAlpha.coerceIn(0f, 1f)
    if (alpha <= 0.001f) return
    val t = progress.coerceIn(0f, 1f)
    val morphT = if (targetSlot != null) titleStyleMorphT(t) else 0f
    val scale = uiScale.coerceIn(PlayerDisplayPrefs.UI_MIN, PlayerDisplayPrefs.UI_MAX)
    val nameSp = draftName.resolvedFontSizeSp(TitleStyleLine.Name) * scale
    val sourceSp = draftSource.resolvedFontSizeSp(TitleStyleLine.Source) * scale

    // 轻弧线：中段上抬，避免直线平移的机械感
    val arcLift = if (targetSlot != null && morphT > 0f && morphT < 1f) {
        (kotlin.math.sin(morphT * Math.PI).toFloat() * 14f).dp
    } else {
        0.dp
    }
    val left = if (targetSlot != null) {
        lerpDp(snapshot.sourceLeftDp, targetSlot.left, morphT)
    } else {
        snapshot.sourceLeftDp
    }
    val top = if (targetSlot != null) {
        lerpDp(snapshot.sourceTopDp, targetSlot.top, morphT) - arcLift
    } else {
        snapshot.sourceTopDp
    }
    val width = if (targetSlot != null) {
        lerpDp(snapshot.sourceWidthDp, targetSlot.width, morphT)
    } else {
        snapshot.sourceWidthDp
    }
    val height = if (targetSlot != null) {
        lerpDp(snapshot.sourceHeightDp, targetSlot.height, morphT)
    } else {
        snapshot.sourceHeightDp
    }
    // 圆角 / 内边距偏后半段浮现，避免开场就被框住
    val slotChrome = ((morphT - 0.42f) / 0.58f).coerceIn(0f, 1f)
    val corner = lerp(0f, 14f, slotChrome).dp
    val pad = lerpDp(0.dp, 12.dp, slotChrome)
    // 源位：居中族水平居中、左对齐靠左；终点：槽内居中。全程平滑 bias，不中途切换 TextAlign
    val hBias = if (snapshot.centerAligned) 0f else -1f + morphT
    val vBias = -1f + morphT
    val textAlign = if (snapshot.centerAligned) TextAlign.Center else TextAlign.Start
    val colHAlign = if (snapshot.centerAligned) {
        Alignment.CenterHorizontally
    } else {
        Alignment.Start
    }

    Box(
        modifier
            .offset(x = left, y = top)
            .size(width, height)
            .clip(RoundedCornerShape(corner))
            .graphicsLayer { this.alpha = alpha }
            .padding(pad),
        contentAlignment = BiasAlignment(hBias, vBias),
    ) {
        Column(
            Modifier.wrapContentWidth(),
            horizontalAlignment = colHAlign,
            verticalArrangement = Arrangement.spacedBy(5.dp * scale),
        ) {
            Text(
                text = snapshot.name,
                style = TextStyle(
                    color = draftName.resolvedColorFor(TitleStyleLine.Name),
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = nameSp.sp,
                    letterSpacing = 0.35.sp,
                    textAlign = textAlign,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = textAlign,
            )
            Text(
                text = snapshot.artists,
                style = TextStyle(
                    color = draftSource.resolvedColorFor(TitleStyleLine.Source),
                    fontFamily = FontFamily.Monospace,
                    fontSize = sourceSp.sp,
                    letterSpacing = 0.55.sp,
                    textAlign = textAlign,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = textAlign,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TitleLineStyleSection(
    title: String,
    line: TitleStyleLine,
    style: TitleLineStyle,
    onChange: (TitleLineStyle) -> Unit,
) {
    val fontScale = style.sanitizedFontScale()
    val sliderColors = SliderDefaults.colors(
        thumbColor = Color(0xFFF8FAFC),
        activeTrackColor = EditorAccent.copy(alpha = 0.62f),
        inactiveTrackColor = Color.White.copy(alpha = 0.16f),
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
    )
    val stem = "component/player.title.${line.name.lowercase()}"
    PluginSurfaceSlot(id = stem, modifier = Modifier.fillMaxWidth()) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(EditorRowBg)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = TextStyle(
                color = EditorLabel,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            ),
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = t("字体大小"),
                style = TextStyle(
                    color = EditorHint.copy(alpha = 0.85f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    letterSpacing = 0.4.sp,
                ),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = String.format("%.0f%%", fontScale * 100f),
                style = TextStyle(
                    color = EditorAccent.copy(alpha = 0.95f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
        }
        PluginSurfaceSlot(id = "$stem.size", modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = fontScale,
            onValueChange = { next ->
                val clamped = next
                    .takeIf { it.isFinite() }
                    ?.coerceIn(PlayerDisplayPrefs.FONT_MIN, PlayerDisplayPrefs.FONT_MAX)
                    ?: return@Slider
                onChange(style.withFontScale(clamped))
            },
            valueRange = PlayerDisplayPrefs.FONT_MIN..PlayerDisplayPrefs.FONT_MAX,
            colors = sliderColors,
            modifier = Modifier.fillMaxWidth(),
        )
        }
        Text(
            text = t("字体颜色"),
            style = TextStyle(
                color = EditorHint.copy(alpha = 0.85f),
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                letterSpacing = 0.4.sp,
            ),
        )
        TitleColorSlotRow(
            line = line,
            style = style,
            onChange = onChange,
        )

        val showPicker = style.colorSlot != TitleColorSlot.DEFAULT
        var retainedPresetIndex by remember { mutableIntStateOf(0) }
        val presetIndex = when (style.colorSlot) {
            TitleColorSlot.PRESET_0 -> 0
            TitleColorSlot.PRESET_1 -> 1
            TitleColorSlot.DEFAULT -> retainedPresetIndex
        }
        SideEffect {
            if (showPicker) retainedPresetIndex = presetIndex
        }
        AnimatedVisibility(
            visible = showPicker,
            enter = fadeIn(
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
            ) + expandVertically(
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top,
                clip = true,
            ),
            exit = fadeOut(
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
            ) + shrinkVertically(
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                shrinkTowards = Alignment.Top,
                clip = true,
            ),
        ) {
            TitleSingleColorEditor(
                surfacePrefix = stem,
                argb = style.presetArgb(presetIndex),
                onColorChange = { onChange(style.withPresetArgb(presetIndex, it)) },
            )
        }
    }
    }
}

@Composable
private fun TitleColorSlotRow(
    line: TitleStyleLine,
    style: TitleLineStyle,
    onChange: (TitleLineStyle) -> Unit,
) {
    val defaultColor = when (line) {
        TitleStyleLine.Name -> Color(TitleLineStyle.DEFAULT_NAME_ARGB)
        TitleStyleLine.Artist -> Color(TitleLineStyle.DEFAULT_ARTIST_ARGB)
        TitleStyleLine.Source -> Color(TitleLineStyle.DEFAULT_SOURCE_ARGB)
    }
    val slots = listOf(
        TitleColorSlot.DEFAULT to defaultColor,
        TitleColorSlot.PRESET_0 to Color(style.preset0Argb),
        TitleColorSlot.PRESET_1 to Color(style.preset1Argb),
    )
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        slots.forEach { (slot, color) ->
            val selected = style.colorSlot == slot
            val locked = slot == TitleColorSlot.DEFAULT
            val which = when (slot) {
                TitleColorSlot.DEFAULT -> "default"
                TitleColorSlot.PRESET_0 -> "preset0"
                TitleColorSlot.PRESET_1 -> "preset1"
            }
            PluginSurfaceSlot(
                id = "component/player.title.${line.name.lowercase()}.color.$which",
                modifier = Modifier.weight(1f).height(40.dp),
            ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (selected) EditorAccent.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.28f),
                    )
                    .border(
                        width = 1.dp,
                        color = if (selected) {
                            EditorAccent.copy(alpha = 0.55f)
                        } else {
                            Color.White.copy(alpha = 0.08f)
                        },
                        shape = RoundedCornerShape(12.dp),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onChange(style.withColorSlot(slot)) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                )
                if (locked) {
                    Text(
                        text = t("默"),
                        style = TextStyle(
                            color = Color.Black.copy(alpha = 0.72f),
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
            }
            }
        }
    }
}

@Composable
private fun TitleSingleColorEditor(
    surfacePrefix: String,
    argb: Int,
    onColorChange: (Int) -> Unit,
) {
    var local by remember { mutableIntStateOf(argb) }
    LaunchedEffect(argb) {
        if (argb != local) local = argb
    }
    var hue by remember { mutableFloatStateOf(0f) }
    var sat by remember { mutableFloatStateOf(0f) }
    var value by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(local) {
        val h = FloatArray(3)
        AndroidColor.colorToHSV(local, h)
        hue = h[0]
        sat = h[1]
        value = h[2]
    }
    val onColorChangeState = rememberUpdatedState(onColorChange)

    fun publish(h: Float, s: Float, v: Float) {
        val rgb = AndroidColor.HSVToColor(floatArrayOf(h, s, v)) and 0x00FFFFFF
        val next = (local and 0xFF000000.toInt()) or rgb
        if (next == local) return
        local = next
        onColorChangeState.value(next)
    }

    val hueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    val hueSpectrum = remember {
        List(7) { i ->
            Color(AndroidColor.HSVToColor(floatArrayOf(i * 60f, 1f, 1f)))
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PluginSurfaceSlot(id = "$surfacePrefix.plane", modifier = Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(110.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(hueColor)
                .background(Brush.horizontalGradient(listOf(Color.White, Color.Transparent)))
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val s = (offset.x / size.width).coerceIn(0f, 1f)
                        val v = (1f - offset.y / size.height).coerceIn(0f, 1f)
                        sat = s
                        value = v
                        publish(hue, s, v)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val s = (change.position.x / size.width).coerceIn(0f, 1f)
                        val v = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                        sat = s
                        value = v
                        publish(hue, s, v)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val cx = sat * size.width
                val cy = (1f - value) * size.height
                drawCircle(
                    color = Color.White,
                    radius = 8f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.5f),
                )
                drawCircle(
                    color = Color.Black.copy(alpha = 0.5f),
                    radius = 9.5f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.2f),
                )
            }
        }
        }
        Text(
            text = t("色相"),
            style = TextStyle(
                color = EditorHint.copy(alpha = 0.75f),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
            ),
        )
        PluginSurfaceSlot(id = "$surfacePrefix.hue", modifier = Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.horizontalGradient(colors = hueSpectrum))
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val h = (offset.x / size.width * 360f).coerceIn(0f, 360f)
                        hue = h
                        publish(h, sat, value)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val h = (change.position.x / size.width * 360f).coerceIn(0f, 360f)
                        hue = h
                        publish(h, sat, value)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val x = (hue / 360f) * size.width
                drawCircle(
                    color = Color.White,
                    radius = size.height * 0.42f,
                    center = Offset(x, size.height / 2f),
                    style = Stroke(width = 2.5f),
                )
            }
        }
        }
    }
}
