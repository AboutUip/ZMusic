package com.kite.zmusic.ui.plugin

import android.content.res.Configuration
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import com.kite.zmusic.plugin.PluginHostRuntime
import com.kite.zmusic.plugin.PluginUiTree
import com.kite.zmusic.plugin.SurfaceBody
import java.io.File

/**
 * 行模板和这一条实例叠在一起。模板上的操作作用于这一类行，实例 id 只作用于这一条。
 */
@Composable
fun PluginRowSlots(
    templateId: String,
    instanceId: String,
    modifier: Modifier = Modifier,
    instanceModifier: Modifier = Modifier.fillMaxWidth(),
    content: @Composable () -> Unit,
) {
    PluginSurfaceSlot(id = templateId, modifier = modifier) {
        PluginSurfaceSlot(id = instanceId, modifier = instanceModifier, content = content)
    }
}

/**
 * 没有返回键宿主时返回 null，调用方不得安装 [BackHandler]。
 * 有宿主时，只有拦截为 consume 才真正吃掉返回。
 */
internal fun pluginSurfaceBackHandlerEnabled(
    hasDispatcherOwner: Boolean,
    surfaceEnabled: Boolean,
    intercept: String?,
): Boolean? {
    if (!hasDispatcherOwner) return null
    val eat = !surfaceEnabled || intercept == "consume"
    return eat && intercept == "consume"
}

/** 这块表面当前被插件注入的值。没有注入时是 null。 */
val LocalPluginSurfaceInject = compositionLocalOf<Any?> { null }

/**
 * 一块宿主表面。八个操作都从 [PluginHostRuntime] 读：隐藏、禁用、替换、叠加、拦截。
 * 注入的值挂在这块表面上，子树用 [PluginHostRuntime.getData] 读取同一个 id。
 */
@Composable
fun PluginSurfaceSlot(
    id: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    PluginHostRuntime.mount(id)
    PluginHostRuntime.revision()
    val landscape = LocalConfiguration.current.orientation ==
        Configuration.ORIENTATION_LANDSCAPE
    val resolved = PluginHostRuntime.resolve(id, landscape)
    if (!resolved.visible) return
    val eat = !resolved.enabled || resolved.intercept == "consume"
    val watch = resolved.intercept == "observe" || resolved.intercept == "consume"
    // 悬浮窗没有 Activity。BackHandler 在缺少宿主时会直接抛，打开歌词浮窗即闪退。
    val backEnabled = pluginSurfaceBackHandlerEnabled(
        hasDispatcherOwner = LocalOnBackPressedDispatcherOwner.current != null,
        surfaceEnabled = resolved.enabled,
        intercept = resolved.intercept,
    )
    if (backEnabled != null) {
        BackHandler(enabled = backEnabled) {
            PluginHostRuntime.noteSurfaceEvent(id, "back")
        }
    }
    val parentInject = LocalPluginSurfaceInject.current
    CompositionLocalProvider(LocalPluginSurfaceInject provides (resolved.inject ?: parentInject)) {
    Box(
        modifier.then(
            if (watch || eat) {
                Modifier.pointerInput(id, resolved.intercept, resolved.enabled) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        val origin = down.position
                        val downAt = down.uptimeMillis
                        if (eat) down.consume()
                        var longSent = false
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (eat) change.consume()
                            val dx = change.position.x - origin.x
                            val dy = change.position.y - origin.y
                            if (!moved && (abs(dx) > 24f || abs(dy) > 24f)) {
                                moved = true
                                if (watch) PluginHostRuntime.noteSurfaceEvent(id, "scroll")
                            }
                            if (watch && !longSent && !moved &&
                                change.uptimeMillis - downAt >= 450L
                            ) {
                                longSent = true
                                PluginHostRuntime.noteSurfaceEvent(id, "long")
                            }
                            if (!change.pressed) {
                                if (watch && !longSent && !moved) {
                                    PluginHostRuntime.noteSurfaceEvent(id, "press")
                                }
                                break
                            }
                        }
                    }
                }
            } else {
                Modifier
            },
        ),
    ) {
        if (resolved.replace == null) {
            content()
        } else {
            SurfaceBodyView(resolved.replace, Modifier.fillMaxSize())
        }
        resolved.overlays.forEach { body ->
            SurfaceBodyView(body, Modifier.fillMaxSize())
        }
    }
    }
}

@Composable
private fun SurfaceBodyView(body: SurfaceBody, modifier: Modifier) {
    when (body.kind) {
        "webview" -> {
            val path = body.path ?: return
            val file = remember(body.pluginId, path) {
                val root = PluginHostRuntime.installedDir(body.pluginId) ?: return@remember null
                val target = File(root, path)
                target.takeIf {
                    it.isFile && it.canonicalFile.startsWith(root.canonicalFile)
                }
            } ?: return
            AndroidView(
                modifier = modifier,
                factory = { context ->
                    WebView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        loadUrl(file.toURI().toString())
                    }
                },
            )
        }
        "json" -> {
            val node = body.node?.let { raw ->
                PluginUiTree.parseNode(raw, 0, intArrayOf(0))
            } ?: return
            PluginUiTreeView(
                pluginId = body.pluginId,
                node = node,
                onPress = {},
                onChange = { _, _ -> },
                modifier = modifier,
            )
        }
    }
}
