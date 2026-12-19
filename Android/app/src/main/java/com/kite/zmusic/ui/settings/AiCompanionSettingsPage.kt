package com.kite.zmusic.ui.settings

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.ai.AI_REMOTE_UNREACHABLE
import com.kite.zmusic.data.ai.AiCompanionPersona
import com.kite.zmusic.data.ai.AiChatClient
import com.kite.zmusic.data.ai.AiCompanionBlock
import com.kite.zmusic.data.ai.AiCompanionCheck
import com.kite.zmusic.data.ai.AiModelProfile
import com.kite.zmusic.data.ai.AiRemote
import com.kite.zmusic.data.ai.aiCompanionCandidate
import com.kite.zmusic.data.ai.aiCompanionCheck
import com.kite.zmusic.data.ai.aiCompanionKeepEnabled
import com.kite.zmusic.data.ai.aiCompanionProbeKey
import com.kite.zmusic.data.ai.normalizeAiApiKey
import com.kite.zmusic.data.ai.normalizeAiBaseUrl
import com.kite.zmusic.data.ai.resolveAiSystemPrompt
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.ai.AiWaitingOverlay
import com.kite.zmusic.ui.notice.showIslandNotice
import com.kite.zmusic.ui.main.MainControls
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.wallpaperItemChrome

@Composable
fun AiCompanionSettingsPage(
    models: List<AiModelProfile>,
    enabled: Boolean,
    client: AiChatClient,
    onEnabledChange: (Boolean) -> Unit,
    onRevoke: () -> Unit,
    onNotice: (String) -> Unit,
    contentBottomInset: Dp,
    modifier: Modifier = Modifier,
) {
    val check = aiCompanionCheck(models)
    val probeKey = aiCompanionProbeKey(models)
    var probing by remember(probeKey) { mutableStateOf(check is AiCompanionCheck.NeedProbe) }
    var probe by remember(probeKey) { mutableStateOf<AiRemote<Unit>?>(null) }
    LaunchedEffect(probeKey) {
        if (check !is AiCompanionCheck.NeedProbe) {
            if (enabled != aiCompanionKeepEnabled(enabled, allowed = false)) onRevoke()
            return@LaunchedEffect
        }
        val model = aiCompanionCandidate(models) ?: run {
            probing = false
            if (enabled != aiCompanionKeepEnabled(enabled, allowed = false)) onRevoke()
            return@LaunchedEffect
        }
        probing = true
        probe = null
        val wire = model.copy(
            baseUrl = normalizeAiBaseUrl(model.baseUrl),
            apiKey = normalizeAiApiKey(model.apiKey),
            systemPrompt = resolveAiSystemPrompt(model.systemPrompt),
        )
        val result = client.probe(wire)
        probe = result
        probing = false
        if (enabled != aiCompanionKeepEnabled(enabled, result is AiRemote.Ok)) onRevoke()
    }
    val allowed = check is AiCompanionCheck.NeedProbe && probe is AiRemote.Ok
    val pending = check is AiCompanionCheck.NeedProbe && probe == null
    val failure = (probe as? AiRemote.Err)?.message?.let(::companionDetail).orEmpty()
    val checked = if (allowed || pending) enabled else false
    val status = when {
        check is AiCompanionCheck.Blocked -> aiCompanionBlockMessage(check.block, "")
        probing || probe == null -> t("正在确认密钥是否可用…")
        probe is AiRemote.Ok -> t("密钥可用，可以开启陪伴。")
        else -> aiCompanionBlockMessage(AiCompanionBlock.KeyRejected, failure)
    }
    val switchColors = MainControls.switchColors()
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = contentBottomInset + 24.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = t("这一页用来打开 AI 陪伴。进入时会确认「AI 模型」里当前启用的模型和 API Key 能用。确认通过后，才能打开下面的开关。"),
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = status,
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .wallpaperItemChrome(RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            when {
                                allowed -> onEnabledChange(!enabled)
                                check is AiCompanionCheck.Blocked ->
                                    onNotice(aiCompanionBlockMessage(check.block, ""))
                                probing || probe == null -> onNotice(t("正在确认密钥"))
                                else -> onNotice(
                                    aiCompanionBlockMessage(AiCompanionBlock.KeyRejected, failure),
                                )
                            }
                        },
                    )
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = t("AI 陪伴"),
                        style = TextStyle(
                            color = MainPalette.Ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(
                        text = when {
                            allowed && enabled -> t("已开启")
                            allowed -> t("已关闭 · 密钥可用")
                            probing || (check is AiCompanionCheck.NeedProbe && probe == null) ->
                                t("正在确认")
                            else -> t("不能开启")
                        },
                        style = TextStyle(
                            color = MainPalette.Secondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        ),
                    )
                }
                Switch(
                    checked = checked,
                    onCheckedChange = { next ->
                        if (allowed) onEnabledChange(next)
                    },
                    enabled = allowed,
                    colors = switchColors,
                )
            }
            Spacer(Modifier.height(16.dp))
            CompanionPersonaSection()
        }
        if (check is AiCompanionCheck.NeedProbe && probing) {
            AiWaitingOverlay()
        }
    }
}

@Composable
private fun CompanionPersonaSection() {
    val context = LocalContext.current
    val store = (context.applicationContext as ZMusicApplication).aiCompanionPersona
    val persona by store.persona.collectAsStateWithLifecycle()
    val saved by store.custom.collectAsStateWithLifecycle()
    var draft by remember(saved) { mutableStateOf(saved) }
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = t("人设从下一条消息开始用，不改已经说过的话。自定义的提示词会留着，只有选中自定义才生效。"),
            style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 20.sp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        AiCompanionPersona.entries.forEach { item ->
            val title = when (item) {
                AiCompanionPersona.Cool -> t("高冷")
                AiCompanionPersona.Warm -> t("热情")
                AiCompanionPersona.Gentle -> t("温柔")
                AiCompanionPersona.Custom -> t("自定义")
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .wallpaperItemChrome(RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { store.setPersona(item) },
                    )
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = TextStyle(
                        color = MainPalette.Ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                if (persona == item) {
                    Text(
                        text = t("当前"),
                        style = TextStyle(color = MainPalette.Accent, fontSize = 12.sp),
                    )
                }
            }
        }
        if (persona == AiCompanionPersona.Custom) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .wallpaperItemChrome(RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it.take(4_000) },
                    textStyle = TextStyle(color = MainPalette.Ink, fontSize = 14.sp, lineHeight = 20.sp),
                    cursorBrush = SolidColor(MainPalette.Accent),
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    decorationBox = { inner ->
                        if (draft.isEmpty()) {
                            Text(
                                text = t("写给陪伴的系统提示词"),
                                style = TextStyle(color = MainPalette.Hint, fontSize = 14.sp),
                            )
                        }
                        inner()
                    },
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = t("保存"),
                    style = TextStyle(
                        color = MainPalette.Accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        store.setCustom(draft)
                        context.showIslandNotice(t("已保存人设"))
                    },
                )
            }
        }
    }
}

internal fun aiCompanionIndexSubtitle(enabled: Boolean, models: List<AiModelProfile>): String {
    if (enabled) return t("已开启")
    return when (val check = aiCompanionCheck(models)) {
        AiCompanionCheck.NeedProbe -> t("已关闭")
        is AiCompanionCheck.Blocked -> when (check.block) {
            AiCompanionBlock.NoneConfigured -> t("未配置模型")
            AiCompanionBlock.NoneEnabled -> t("未启用模型")
            AiCompanionBlock.Incomplete -> t("模型信息不完整")
            AiCompanionBlock.KeyRejected -> t("已关闭")
        }
        else -> t("已关闭")
    }
}

internal fun aiCompanionBlockMessage(block: AiCompanionBlock, detail: String): String = when (block) {
    AiCompanionBlock.NoneConfigured ->
        t("还没有配置大模型。请先到「AI 模型」添加模型并填写 API Key。")
    AiCompanionBlock.NoneEnabled ->
        t("还没有启用模型。请先到「AI 模型」启用一个。")
    AiCompanionBlock.Incomplete ->
        t("当前启用的模型还没有完整的地址或密钥。")
    AiCompanionBlock.KeyRejected ->
        t("密钥不可用：%s", detail.ifBlank { t(AI_REMOTE_UNREACHABLE) })
}

private fun companionDetail(message: String): String =
    message.replace("%", "％").lineSequence().first().take(160)
