package com.kite.zmusic.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.common.GlassAlertDialog

@Composable
fun AiCompanionDialogHost() {
    val context = LocalContext.current
    val app = context.applicationContext as? ZMusicApplication ?: return
    if (!app.containerReady) return
    val dialog by app.aiCompanion.dialog.collectAsStateWithLifecycle()
    val current = dialog ?: return
    GlassAlertDialog(
        title = current.title,
        message = current.message,
        confirmLabel = t("知道了"),
        cancelLabel = null,
        onConfirm = { app.aiCompanion.dismissDialog() },
        onDismiss = { app.aiCompanion.dismissDialog() },
    )
}
