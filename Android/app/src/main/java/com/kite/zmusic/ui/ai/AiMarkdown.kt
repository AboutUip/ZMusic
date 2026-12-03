package com.kite.zmusic.ui.ai

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.notice.showIslandNotice
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.model.rememberMarkdownState

/**
 * 正文和思考区共用这一套。解析交给维护中的 Markdown 库，不自写半套语法。
 * 链接用系统 ACTION_VIEW 打开。
 */
@Composable
internal fun AiMarkdown(text: String, modifier: Modifier = Modifier) {
    if (text.isBlank()) return
    val context = LocalContext.current
    val opener = remember(context) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val opened = runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.isSuccess
                if (!opened) context.showIslandNotice(t("无法打开链接"))
            }
        }
    }
    val state = rememberMarkdownState(text, retainState = true)
    CompositionLocalProvider(LocalUriHandler provides opener) {
        Markdown(
            markdownState = state,
            modifier = modifier
                .fillMaxWidth()
                .wrapContentHeight(),
        )
    }
}
