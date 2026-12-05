package com.kite.zmusic.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kite.zmusic.data.FoliaBenchRecord
import com.kite.zmusic.data.FoliaSupportStore
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.main.MainControls
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.wallpaperItemChrome

@Composable
fun FoliaSupportSettingsPage(
    enabled: Boolean,
    store: FoliaSupportStore,
    onNotice: (String) -> Unit,
    contentBottomInset: Dp,
    modifier: Modifier = Modifier,
) {
    val switchColors = MainControls.switchColors()
    var verdict by remember { mutableStateOf(store.benchmark()) }
    var ask by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<FoliaBenchRecord?>(null) }

    fun request(next: Boolean) {
        if (!next) {
            store.setEnabled(false)
            onNotice(t("已关闭 · 横屏仍使用 ZMusic 播放页"))
            return
        }
        val saved = store.benchmark()
        verdict = saved
        when {
            saved == null -> ask = true
            saved.allowsEnable -> {
                store.setEnabled(true)
                onNotice(t("已开启 · 横屏使用 Folia 播放页"))
            }
            else -> refused = saved
        }
    }

    Box(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = contentBottomInset + 24.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = t("开启后，播放页转到横屏时换成 Folia 的播放页，使用它的画面、播放控件和样式切换。竖屏以及原来的横屏舞台保持原样。默认关闭。"),
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )
            verdict?.let { saved ->
                Spacer(Modifier.height(12.dp))
                Text(
                    text = saved.summary,
                    style = TextStyle(
                        color = MainPalette.Secondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .wallpaperItemChrome(RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { request(!enabled) },
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = t("Folia 支持"),
                        style = TextStyle(
                            color = MainPalette.Ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(
                        text = if (enabled) t("横屏使用 Folia 播放页") else t("横屏仍使用 ZMusic 播放页"),
                        style = TextStyle(
                            color = MainPalette.Secondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        ),
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { request(it) },
                    colors = switchColors,
                )
            }
        }

        if (ask) {
            NoticeCard(
                title = t("开启前需要测评"),
                body = t("Folia 需要这台机器性能足够，并且支持 GPU 硬件加速。开启前要做约 2 分钟的测评，用来看帧率、稳定性和发热。综合分不达标就不能打开。测评一旦开始，需要等到结束。"),
                confirm = t("开始测评"),
                dismiss = t("取消"),
                onConfirm = {
                    ask = false
                    running = true
                },
                onDismiss = { ask = false },
            )
        }
        if (refused != null) {
            NoticeCard(
                title = t("无法开启"),
                body = refused?.summary.orEmpty(),
                confirm = t("知道了"),
                dismiss = null,
                onConfirm = { refused = null },
                onDismiss = { refused = null },
            )
        }
        if (running) {
            FoliaBenchmarkOverlay { record ->
                store.saveBenchmark(record)
                verdict = record
                running = false
                if (record.allowsEnable) {
                    store.setEnabled(true)
                    onNotice(t("已开启 · 横屏使用 Folia 播放页"))
                } else {
                    onNotice(t("未达到开启条件"))
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(
    title: String,
    body: String,
    confirm: String,
    dismiss: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(8f)
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(horizontal = 28.dp)
                .widthIn(max = 420.dp)
                .wallpaperItemChrome(RoundedCornerShape(28.dp))
                .padding(horizontal = 22.dp, vertical = 22.dp),
        ) {
            Text(
                text = title,
                style = TextStyle(color = MainPalette.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = body,
                style = TextStyle(color = MainPalette.Secondary, fontSize = 14.sp, lineHeight = 20.sp),
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = confirm,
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
                        onClick = onConfirm,
                    )
                    .padding(vertical = 12.dp),
            )
            if (dismiss != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = dismiss,
                    color = MainPalette.Secondary,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss,
                        )
                        .padding(vertical = 10.dp),
                )
            }
        }
    }
}
