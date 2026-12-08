package com.kite.zmusic.ui.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kite.zmusic.data.AppFontScale
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.wallpaperItemChrome
import com.kite.zmusic.ui.theme.MainSlider

internal fun fontScaleSettingsSubtitle(scale: Float): String {
    val pct = AppFontScale.percent(scale)
    val name = fontScaleStepName(scale)
    return if (name != null) t("%s · %d%%", name, pct) else t("%d%%", pct)
}

private fun fontScaleStepName(scale: Float): String? = when {
    AppFontScale.near(scale, AppFontScale.SMALL) -> t("较小")
    AppFontScale.near(scale, AppFontScale.STANDARD) -> t("标准")
    AppFontScale.near(scale, AppFontScale.LARGER) -> t("较大")
    AppFontScale.near(scale, AppFontScale.LARGE) -> t("大")
    else -> null
}

private data class FontScaleStep(val scale: Float, val title: String)

@Composable
private fun fontScaleSteps(): List<FontScaleStep> = listOf(
    FontScaleStep(AppFontScale.SMALL, t("较小")),
    FontScaleStep(AppFontScale.STANDARD, t("标准")),
    FontScaleStep(AppFontScale.LARGER, t("较大")),
    FontScaleStep(AppFontScale.LARGE, t("大")),
)

@Composable
fun FontScaleSettingsPage(
    applied: Float,
    draft: Float,
    onDraft: (Float) -> Unit,
    contentBottomInset: Dp,
    modifier: Modifier = Modifier,
) {
    val current = AppFontScale.coerce(applied)
    val pending = AppFontScale.coerce(draft)
    val steps = fontScaleSteps()
    val sliderIx = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = contentBottomInset + 24.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = t("「当前」是已经生效的大小。「调整后」跟着滑杆变，点右上角「应用」后才会用到首页、歌单、设置和播放页。100% 是标准大小。"),
            style = TextStyle(
                color = MainPalette.Secondary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(16.dp))
        FontScalePreview(applied = current, draft = pending)
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = t("%d%%", AppFontScale.percent(pending)),
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = fontScaleStepName(pending) ?: t("自定义"),
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                ),
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        MainSlider(
            value = pending,
            onValueChange = { onDraft(AppFontScale.coerce(it)) },
            valueRange = AppFontScale.MIN..AppFontScale.MAX,
            interactionSource = sliderIx,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            steps.forEach { step ->
                FontScaleChip(
                    title = step.title,
                    selected = AppFontScale.near(pending, step.scale),
                    onClick = { onDraft(step.scale) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (!AppFontScale.near(pending, AppFontScale.STANDARD)) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = t("恢复标准"),
                style = TextStyle(
                    color = MainPalette.Accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onDraft(AppFontScale.STANDARD) },
                    )
                    .padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = t("图标、间距和封面不会变。梦境、电影、影院和工作室里按画面高度排的大字，分享海报，桌面歌词，听歌识别浮窗，Folia 横屏页和系统通知不会跟着变。播放页歌词和歌名还有各自的倍率，会叠在这个大小上。"),
            style = TextStyle(
                color = MainPalette.Hint,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun FontScalePreview(
    applied: Float,
    draft: Float,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FontScalePreviewCard(
            label = t("当前"),
            scale = applied,
            emphasized = false,
        )
        FontScalePreviewCard(
            label = t("调整后"),
            scale = draft,
            emphasized = !AppFontScale.near(draft, applied),
        )
    }
}

@Composable
private fun FontScalePreviewCard(
    label: String,
    scale: Float,
    emphasized: Boolean,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(shape)
            .border(
                width = if (emphasized) 2.dp else 1.dp,
                color = if (emphasized) MainPalette.Accent else MainPalette.Hairline,
                shape = shape,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = if (emphasized) MainPalette.Accent else MainPalette.Secondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
        Spacer(Modifier.height(10.dp))
        AtFontScale(scale) {
            FontScaleSpecimen()
        }
    }
}

/** 用指定字号缩放画样本。缩放是绝对值，不会叠在当前界面的字号上。 */
@Composable
private fun AtFontScale(
    scale: Float,
    content: @Composable () -> Unit,
) {
    val base = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(
            density = base.density,
            fontScale = AppFontScale.coerce(scale),
        ),
        content = content,
    )
}

@Composable
private fun FontScaleSpecimen() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = ZIcons.Album,
            contentDescription = null,
            tint = MainPalette.Secondary,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, MainPalette.Hairline, RoundedCornerShape(10.dp))
                .padding(10.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = t("歌曲名称"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = t("歌手 · 专辑"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 12.sp,
                ),
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        text = t("这是列表和设置里常见的说明。字变大时，这一行会换行，封面大小不变。"),
        style = TextStyle(
            color = MainPalette.Ink,
            fontSize = 13.sp,
            lineHeight = 18.sp,
        ),
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = t("辅助信息"),
        style = TextStyle(
            color = MainPalette.Hint,
            fontSize = 11.sp,
        ),
    )
}

@Composable
private fun FontScaleChip(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Text(
        text = title,
        textAlign = TextAlign.Center,
        maxLines = 1,
        style = TextStyle(
            color = if (selected) MainPalette.Accent else MainPalette.Ink,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .wallpaperItemChrome(shape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MainPalette.Accent else MainPalette.Hairline,
                shape = shape,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 10.dp),
    )
}
