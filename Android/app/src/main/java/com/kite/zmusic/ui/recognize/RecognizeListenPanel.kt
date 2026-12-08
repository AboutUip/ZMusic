package com.kite.zmusic.ui.recognize

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kite.zmusic.i18n.t
import com.kite.zmusic.recognize.RecognizePhase
import com.kite.zmusic.recognize.SongRecognizeCenter
import com.kite.zmusic.ui.theme.MainPalette
import kotlin.math.roundToInt

private val ListenMarks = intArrayOf(3, 4, 6, 9, 12, 15)

@Composable
internal fun RecognizeListenPanel(
    center: SongRecognizeCenter,
    onDrag: (Float, Float) -> Unit,
    onClose: () -> Unit,
) {
    val listening = center.phase == RecognizePhase.Listening
    val matching = center.phase == RecognizePhase.Matching
    val busy = listening || matching
    val planned = center.listenSeconds.coerceIn(3, 15) * 1000
    val progress = if (planned <= 0) 0f else (center.elapsedMs / planned.toFloat()).coerceIn(0f, 1f)
    PluginSurfaceSlot(id = "window/recognize-overlay") {
    Column(
        Modifier
            .width(300.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(MainPalette.Card)
            .padding(16.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        onDrag(drag.x, drag.y)
                    }
                }
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = t("听歌识别"),
                modifier = Modifier.weight(1f),
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Text(
                text = t("关闭"),
                modifier = Modifier.clickable(onClick = onClose),
                style = TextStyle(color = MainPalette.Hint, fontSize = 13.sp),
            )
        }
        Text(
            text = t("先切到抖音或其他应用，把进度拖到要听的片段。这里不会提前开麦。"),
            style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 18.sp),
        )
        if (!busy && center.tracks.isEmpty()) {
            Text(
                text = t("这段听 %d 秒", center.listenSeconds),
                modifier = Modifier.padding(top = 14.dp),
                style = TextStyle(color = MainPalette.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            )
            Slider(
                value = markIndex(center.listenSeconds).toFloat(),
                onValueChange = { center.listenSeconds = ListenMarks[it.roundToInt().coerceIn(0, ListenMarks.lastIndex)] },
                valueRange = 0f..ListenMarks.lastIndex.toFloat(),
                steps = ListenMarks.size - 2,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ListenMarks.forEach { seconds ->
                    Text(
                        text = seconds.toString(),
                        style = TextStyle(
                            color = if (seconds == center.listenSeconds) MainPalette.Accent else MainPalette.Hint,
                            fontSize = 11.sp,
                        ),
                    )
                }
            }
            PanelButton(
                text = t("开始识别"),
                filled = true,
                modifier = Modifier.padding(top = 12.dp),
                onClick = { center.startAmbient() },
            )
        }
        if (listening || matching) {
            Text(
                text = if (matching) t("正在对照曲库") else t("正在听这一段"),
                modifier = Modifier.padding(top = 14.dp),
                style = TextStyle(color = MainPalette.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium),
            )
            Box(
                Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MainPalette.TrackOff),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(if (matching) 1f else progress)
                        .height(6.dp)
                        .background(MainPalette.Accent),
                )
            }
            if (listening) {
                PanelButton(
                    text = t("停止"),
                    filled = false,
                    modifier = Modifier.padding(top = 12.dp),
                    onClick = { center.cancel() },
                )
            }
        }
        if (!busy && center.hint == "empty") {
            Text(
                text = t("这一段没认出。拖到别的位置再听一次。"),
                modifier = Modifier.padding(top = 12.dp),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp),
            )
        }
        if (!busy && center.hint == "fail") {
            Text(
                text = t("这次没听成"),
                modifier = Modifier.padding(top = 12.dp),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp),
            )
        }
        if (!busy && center.tracks.isNotEmpty()) {
            Text(
                text = t("可能是这些"),
                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
                style = TextStyle(color = MainPalette.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            )
            center.tracks.take(4).forEachIndexed { index, track ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MainPalette.Page)
                        .clickable { center.playAmbient(index) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = track.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = MainPalette.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    )
                    Text(
                        text = track.artists,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
                    )
                }
            }
        }
        if (!busy && (center.tracks.isNotEmpty() || center.hint == "empty" || center.hint == "fail")) {
            PanelButton(
                text = t("再听一次"),
                filled = false,
                modifier = Modifier.padding(top = 8.dp),
                onClick = { center.clearHeard() },
            )
        }
    }
    }
}

private fun markIndex(seconds: Int): Int {
    val found = ListenMarks.indexOf(seconds)
    return if (found >= 0) found else 2
}

@Composable
private fun PanelButton(
    text: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (filled) MainPalette.Accent else MainPalette.Page)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = if (filled) Color.White else MainPalette.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}
