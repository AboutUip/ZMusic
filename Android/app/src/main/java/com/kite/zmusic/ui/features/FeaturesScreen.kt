package com.kite.zmusic.ui.features

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.platform.MusicPlatform
import com.kite.zmusic.plugin.PluginUiTree
import com.kite.zmusic.ui.common.GlassAlertDialog
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.main.MainContentPadTop
import com.kite.zmusic.ui.main.MainOverlay
import com.kite.zmusic.ui.main.MainPageHeader
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.mainContentPadH
import com.kite.zmusic.ui.main.wallpaperItemChrome
import com.kite.zmusic.ui.notice.showIslandNotice
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.plugin.pluginUiIcon
import com.kite.zmusic.ui.theme.parseThemeColor
import com.kite.zmusic.i18n.t

@Composable
fun FeaturesScreen(
    contentBottomInset: Dp,
    onOpenOverlay: (MainOverlay) -> Unit,
    onStartFm: () -> Unit,
    onStartIntelligence: () -> Unit,
    modifier: Modifier = Modifier,
    offline: Boolean = false,
) {
    val context = LocalContext.current
    val app = context.applicationContext as ZMusicApplication
    val pluginSlots by app.pluginEngine.ui.slots.collectAsStateWithLifecycle()
    val pluginCards = remember(pluginSlots) {
        pluginSlots.filter { it.slot == PluginUiTree.SLOT_FEATURES }
    }
    val platform by app.musicPlatformStore.currentFlow.collectAsStateWithLifecycle()
    val netease = platform == MusicPlatform.NETEASE
    val landscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val padH = mainContentPadH(landscape)
    val modes = remember(netease) { if (netease) builtInListenModes() else emptyList() }
    val enterListenMode: (ListenMode) -> Unit = { mode ->
        when (mode.id) {
            ListenModeId.Fm -> onStartFm()
            ListenModeId.Heart -> onStartIntelligence()
        }
    }
    val pendingMic = remember { mutableStateOf<(() -> Unit)?>(null) }
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingMic.value
        pendingMic.value = null
        if (granted) action?.invoke() else context.showIslandNotice(t("需要麦克风才能识曲"))
    }
    fun withMic(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingMic.value = action
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val overlaySettings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (Settings.canDrawOverlays(context)) app.songRecognize.beginAmbient()
    }
    var askMode by remember { mutableStateOf(false) }
    fun openRecognize() {
        withMic { askMode = true }
    }
    val tools = buildList {
        add(FeatureItem(
            title = t("最近播放"),
            subtitle = t("本机听过的歌曲和 MV"),
            color = Color(0xFF64D2FF),
            icon = ZIcons.History,
            availableOffline = true,
            surfaceId = "component/features.recent",
        ) {
            onOpenOverlay(MainOverlay.RecentPlay)
        })
        if (netease) {
            add(FeatureItem(
                t("每日推荐"),
                t("今天的三十首"),
                MainPalette.Accent,
                ZIcons.Daily,
                surfaceId = "component/features.daily",
            ) {
                onOpenOverlay(MainOverlay.Daily)
            })
            add(FeatureItem(
                t("年度报告"),
                t("把听歌这一年压成一张片子"),
                Color(0xFFC45C7A),
                ZIcons.AnnualReport,
                surfaceId = "component/features.annual",
            ) {
                val session = app.sessionRepository.session.value
                if (session == null || session.isGuest) {
                    context.showIslandNotice(t("登录后查看年度报告"))
                } else {
                    onOpenOverlay(MainOverlay.AnnualReport)
                }
            })
            add(FeatureItem(
                t("排行榜"),
                t("官方与热歌榜"),
                Color(0xFFFF9500),
                ZIcons.Charts,
                surfaceId = "component/features.charts",
            ) {
                onOpenOverlay(MainOverlay.Charts)
            })
            add(FeatureItem(
                t("识曲"),
                t("哼一段，或挂到其他应用上听"),
                Color(0xFFFF375F),
                ZIcons.Artist,
                surfaceId = "component/features.recognize",
            ) {
                openRecognize()
            })
        }
        add(FeatureItem(
            title = t("缓存的歌曲"),
            subtitle = t("本机已下载"),
            color = Color(0xFF30D158),
            icon = ZIcons.CachedSongs,
            availableOffline = true,
            surfaceId = "component/features.cached",
        ) {
            onOpenOverlay(MainOverlay.CachedSongs)
        })
        if (netease) {
            add(FeatureItem(
                t("音乐云盘"),
                t("上传的歌曲"),
                Color(0xFF0A84FF),
                ZIcons.Cloud,
                surfaceId = "component/features.cloud",
            ) {
                onOpenOverlay(MainOverlay.CloudDisk)
            })
        }
        add(FeatureItem(
            title = t("创意工坊"),
            subtitle = t("社区插件与本机模块"),
            color = Color(0xFF5E5CE6),
            icon = ZIcons.Workshop,
            availableOffline = true,
            surfaceId = "component/features.workshop",
        ) {
            onOpenOverlay(MainOverlay.CreativeWorkshop)
        })
    }

    PluginSurfaceSlot(
        id = "route/features",
        modifier = modifier.fillMaxSize(),
    ) {
    if (askMode) {
        PluginSurfaceSlot(id = "dialog/features.recognize-mode") {
        GlassAlertDialog(
            title = t("怎么识"),
            message = t("听歌会挂成系统悬浮窗。先去别的应用把进度拖到片段，再自己点开始。"),
            confirmLabel = t("哼歌识别"),
            onConfirm = {
                askMode = false
                onOpenOverlay(MainOverlay.HumRecognize)
            },
            onDismiss = { askMode = false },
            cancelLabel = null,
            tertiaryLabel = t("听歌识别"),
            onTertiary = {
                askMode = false
                if (Settings.canDrawOverlays(context)) {
                    app.songRecognize.beginAmbient()
                } else {
                    context.showIslandNotice(t("需要悬浮窗才能挂到其他应用上听"))
                    overlaySettings.launch(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                }
            },
        )
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = padH)
            .padding(top = MainContentPadTop),
    ) {
        if (!landscape) {
            MainPageHeader(
                title = t("功能"),
                landscape = false,
            )
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = contentBottomInset + 12.dp),
        ) {
            Spacer(Modifier.height(if (landscape) 8.dp else 14.dp))
            if (modes.isNotEmpty()) {
                PluginSurfaceSlot(
                    id = "component/features.listen",
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        FeatureSectionTitle(t("听歌模式"))
                        Spacer(Modifier.height(10.dp))
                        FeatureCardGrid(
                            offline = offline,
                            onOfflineBlocked = { context.showIslandNotice(t("当前无网络")) },
                            items = modes.map { mode ->
                                FeatureItem(mode.title, mode.caption, mode.accent, mode.icon) {
                                    enterListenMode(mode)
                                }
                            },
                        )
                        Spacer(Modifier.height(if (landscape) 22.dp else 26.dp))
                    }
                }
            }
            FeatureSectionTitle(t("功能"))
            Spacer(Modifier.height(10.dp))
            FeatureCardGrid(
                items = tools,
                offline = offline,
                onOfflineBlocked = { context.showIslandNotice(t("当前无网络")) },
            )
            if (pluginCards.isNotEmpty()) {
                Spacer(Modifier.height(if (landscape) 22.dp else 26.dp))
                FeatureSectionTitle(t("插件"))
                Spacer(Modifier.height(10.dp))
                FeatureCardGrid(
                    items = pluginCards.map { entry ->
                        FeatureItem(
                            title = entry.title,
                            subtitle = entry.subtitle?.takeIf { it.isNotBlank() } ?: entry.pluginName,
                            surfaceId = "component/features.plugin/${entry.pluginId}/${entry.id}",
                            color = entry.accent?.let { parseThemeColor(it) } ?: Color(0xFF5E5CE6),
                            icon = pluginUiIcon(entry.icon),
                            availableOffline = true,
                        ) {
                            app.pluginEngine.ui.activateSlot(entry.pluginId, entry.slot, entry.id)
                        }
                    },
                    offline = offline,
                    onOfflineBlocked = { context.showIslandNotice(t("当前无网络")) },
                )
            }
        }
    }
    }
}

@Composable
private fun FeatureSectionTitle(text: String) {
    Text(
        text = text,
        style = TextStyle(
            color = MainPalette.Ink,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        ),
        modifier = Modifier.padding(horizontal = 2.dp),
    )
}

private data class FeatureItem(
    val title: String,
    val subtitle: String,
    val color: Color,
    val icon: ImageVector,
    val availableOffline: Boolean = false,
    val surfaceId: String? = null,
    val onClick: () -> Unit,
)

@Composable
private fun FeatureCardGrid(
    items: List<FeatureItem>,
    offline: Boolean,
    onOfflineBlocked: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(2).forEach { row ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { item ->
                    val surfaceId = item.surfaceId
                    if (surfaceId == null) {
                        FeatureCard(
                            item = item,
                            enabled = !offline || item.availableOffline,
                            onOfflineBlocked = onOfflineBlocked,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        PluginSurfaceSlot(
                            id = surfaceId,
                            modifier = Modifier.weight(1f),
                        ) {
                            FeatureCard(
                                item = item,
                                enabled = !offline || item.availableOffline,
                                onOfflineBlocked = onOfflineBlocked,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FeatureCard(
    item: FeatureItem,
    enabled: Boolean,
    onOfflineBlocked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .wallpaperItemChrome(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    if (enabled) item.onClick() else onOfflineBlocked()
                },
            )
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(item.color.copy(alpha = if (MainPalette.isDark) 0.22f else 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = item.title,
                tint = item.color,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.subtitle,
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
