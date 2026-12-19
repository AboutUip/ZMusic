package com.kite.zmusic.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.AppUpdateUiState
import com.kite.zmusic.debug.CrashFiles
import com.kite.zmusic.debug.CrashWatch
import com.kite.zmusic.debug.HomeNotice
import com.kite.zmusic.debug.LogFiles
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.common.GlassAlertDialog

/** 更新弹窗让出槽位之后，说明补录、手动记录或已经导出的日志。 */
@Composable
fun CrashWatchHost() {
    val context = LocalContext.current
    val app = context.applicationContext as ZMusicApplication
    if (!app.containerReady) return
    val update by app.appUpdateCoordinator.ui.collectAsStateWithLifecycle()
    if (update !is AppUpdateUiState.Idle) return
    val files = remember { CrashFiles(LogFiles(app).root) }
    val notice = remember { CrashWatch.homeNotice(files) } ?: return
    var open by remember { mutableStateOf(true) }
    if (!open) return
    val title = when (notice) {
        HomeNotice.ARMED -> t("崩溃自检")
        HomeNotice.MANUAL -> t("日志记录中")
        HomeNotice.EXPORTED -> t("日志在本地")
    }
    val message = when (notice) {
        HomeNotice.ARMED -> t("请再触发一次崩溃，才能完成自检。")
        HomeNotice.MANUAL -> t("可以到调试页自己关掉。")
        HomeNotice.EXPORTED -> t("可以转发，软件可以继续用。")
    }
    GlassAlertDialog(
        title = title,
        message = message,
        confirmLabel = t("知道了"),
        cancelLabel = null,
        onConfirm = {
            if (notice == HomeNotice.EXPORTED) CrashWatch.dismissExportNotice(files)
            open = false
        },
        onDismiss = {
            if (notice == HomeNotice.EXPORTED) CrashWatch.dismissExportNotice(files)
            open = false
        },
    )
}
