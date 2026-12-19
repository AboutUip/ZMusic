package com.kite.zmusic.ui.settings

import android.app.Activity
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.debug.LogCollectController
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.wallpaperItemChrome
import com.kite.zmusic.ui.notice.showIslandNotice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun DebugLogPage(
    contentBottomInset: Dp,
    viewing: Boolean,
    onViewingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val recording by LogCollectController.recording.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var last by remember { mutableStateOf(LogCollectController.settledFile(context)) }
    if (viewing && last != null) {
        PluginSurfaceSlot(id = "route/debug-log", modifier = modifier.fillMaxSize()) {
        LogViewer(
            file = last!!,
            contentBottomInset = contentBottomInset,
            onBack = { onViewingChange(false) },
            modifier = Modifier.fillMaxSize(),
        )
        }
        return
    }
    PluginSurfaceSlot(id = "route/debug-log", modifier = modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = contentBottomInset + 24.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = t("记录 logcat 与应用日志，边写边落盘。崩溃后仍可在这里查看上一次。"),
            style = TextStyle(
                color = MainPalette.Secondary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            ),
        )
        Spacer(Modifier.height(20.dp))
        ActionRow(
            title = if (recording) t("关闭日志搜集") else t("开启日志搜集"),
            subtitle = if (recording) t("日志记录中") else t("未在记录"),
            onClick = {
                if (recording) {
                    scope.launch {
                        LogCollectController.stop(context)
                        last = withContext(Dispatchers.IO) {
                            LogCollectController.awaitSettled(context)
                            LogCollectController.settledFile(context)
                        }
                    }
                } else {
                    LogCollectController.start(context)
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        ActionRow(
            title = t("查看上一次日志"),
            subtitle = if (last == null) t("还没有记录") else t("只读"),
            enabled = last != null,
            onClick = { onViewingChange(true) },
        )
        Spacer(Modifier.height(12.dp))
        ActionRow(
            title = t("下载"),
            subtitle = t("保存到下载目录"),
            enabled = last != null,
            onClick = {
                val file = last ?: return@ActionRow
                val ok = LogCollectController.saveToDownloads(context, file)
                context.showIslandNotice(if (ok) t("已保存到下载目录") else t("保存失败"))
            },
        )
        Spacer(Modifier.height(12.dp))
        ActionRow(
            title = t("提交到社区"),
            subtitle = t("把已收尾的日志交给社区"),
            enabled = last != null,
            onClick = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        com.kite.zmusic.debug.CrashWatchGate.submitSettled(context.applicationContext)
                    }
                    context.showIslandNotice(if (ok) t("已提交") else t("提交失败，日志还在这里"))
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionRow(
                title = t("微信"),
                subtitle = t("分享日志"),
                enabled = last != null,
                modifier = Modifier.weight(1f),
                onClick = {
                    val file = last ?: return@ActionRow
                    if (!shareLog(context, file, WECHAT)) {
                        context.showIslandNotice(t("未安装微信"))
                    }
                },
            )
            ActionRow(
                title = t("QQ"),
                subtitle = t("分享日志"),
                enabled = last != null,
                modifier = Modifier.weight(1f),
                onClick = {
                    val file = last ?: return@ActionRow
                    if (!shareLog(context, file, QQ)) {
                        context.showIslandNotice(t("未安装 QQ"))
                    }
                },
            )
        }
    }
    }
}

@Composable
private fun LogViewer(
    file: File,
    contentBottomInset: Dp,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var lines by remember(file) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(file) {
        lines = withContext(Dispatchers.IO) { LogCollectController.readTail(file) }
    }
    Column(modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            text = t("返回"),
            style = TextStyle(
                color = MainPalette.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            modifier = Modifier
                .clickable(onClick = onBack)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    LazyColumn(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = contentBottomInset),
    ) {
        itemsIndexed(lines) { _, line ->
            Text(
                text = line.ifEmpty { " " },
                style = TextStyle(
                    color = logLineColor(line),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                ),
            )
        }
    }
    }
}

@Composable
private fun ActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Column(
        modifier
            .fillMaxWidth()
            .wallpaperItemChrome(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Text(
            text = title,
            style = TextStyle(
                color = if (enabled) MainPalette.Ink else MainPalette.Hint,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = TextStyle(
                color = MainPalette.Secondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            ),
        )
    }
}

private fun logLineColor(line: String): Color {
    if (line.contains("FATAL EXCEPTION") || line.contains("Fatal signal") || line.contains("AndroidRuntime")) {
        return Color(0xFFE24B4B)
    }
    val level = LOG_LEVEL.find(line)?.groupValues?.getOrNull(1)?.firstOrNull()
    return when (level) {
        'F', 'E' -> Color(0xFFE24B4B)
        'W' -> Color(0xFFE0A100)
        'I' -> Color(0xFF2F9E6B)
        'D' -> Color(0xFF6E8CA8)
        else -> MainPalette.Hint
    }
}

private val LOG_LEVEL = Regex("""^\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d+\s+\d+\s+\d+\s+([VDIWEF])\s""")

private const val WECHAT = "com.tencent.mm"
private const val QQ = "com.tencent.mobileqq"

private fun shareLog(context: android.content.Context, file: File, packageName: String): Boolean {
    val uri = LogCollectController.shareUri(context, file)
    context.grantUriPermission(packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "ZMusic log")
        putExtra(Intent.EXTRA_TEXT, "ZMusic 日志")
        clipData = ClipData.newRawUri("log", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        setPackage(packageName)
    }
    val activity = context as? Activity
    return try {
        if (activity != null) {
            activity.startActivity(intent)
        } else {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
