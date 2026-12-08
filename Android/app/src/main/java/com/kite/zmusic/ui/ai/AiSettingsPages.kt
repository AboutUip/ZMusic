package com.kite.zmusic.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kite.zmusic.data.ai.AI_BUILTIN_SYSTEM_PROMPT
import com.kite.zmusic.data.ai.AiCapDraft
import com.kite.zmusic.data.ai.AiEffort
import com.kite.zmusic.data.ai.AiModelProfile
import com.kite.zmusic.data.ai.AiModelStore
import com.kite.zmusic.data.ai.AiProtocol
import com.kite.zmusic.data.ai.aiSystemPromptIsBuiltin
import com.kite.zmusic.data.ai.normalizeAiApiKey
import com.kite.zmusic.data.ai.normalizeAiBaseUrl
import com.kite.zmusic.data.ai.resolveAiSystemPrompt
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.common.GlassPromptField
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.main.MainControls
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.wallpaperItemChrome
import com.kite.zmusic.ui.plugin.PluginRowSlots
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot

private val AiPaneMax = 520.dp
private val CardShape = RoundedCornerShape(16.dp)

@Composable
internal fun AiScrollPane(
    landscape: Boolean,
    contentBottomInset: Dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .fillMaxHeight()
                .then(if (landscape) Modifier.widthIn(max = AiPaneMax) else Modifier)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = contentBottomInset + 24.dp),
            content = content,
        )
    }
}

@Composable
internal fun AiWaitingOverlay() {
    PluginSurfaceSlot(id = "component/ai.settings.waiting", modifier = Modifier.fillMaxSize()) {
    Box(
        Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .wallpaperItemChrome(CardShape)
                .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = MainPalette.Accent,
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = t("正在确认模型"),
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
        }
    }
    }
}

@Composable
internal fun AiModelListPage(
    models: List<AiModelProfile>,
    landscape: Boolean,
    contentBottomInset: Dp,
    onToggle: (AiModelProfile, Boolean) -> Unit,
    onEdit: (AiModelProfile) -> Unit,
    onDelete: (AiModelProfile) -> Unit,
) {
    if (models.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .then(if (landscape) Modifier.widthIn(max = AiPaneMax) else Modifier)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = t("还没有模型"),
                    style = TextStyle(
                        color = MainPalette.Ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = t("新增一个之后，就能在侧边栏里对话。"),
                    style = TextStyle(
                        color = MainPalette.Secondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center,
                    ),
                )
            }
        }
        return
    }
    AiScrollPane(landscape, contentBottomInset) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = t("同一时间只能启用一个。点新增再添加。"),
            style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 18.sp),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(14.dp))
        models.forEach { model ->
            AiModelRow(model, onToggle, onEdit, onDelete)
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun AiModelRow(
    model: AiModelProfile,
    onToggle: (AiModelProfile, Boolean) -> Unit,
    onEdit: (AiModelProfile) -> Unit,
    onDelete: (AiModelProfile) -> Unit,
) {
    PluginRowSlots(
        templateId = "row/ai-settings-model",
        instanceId = "row/ai-settings-model/ai/${model.localId}",
    ) {
    Column(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(CardShape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = model.modelId,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = MainPalette.Ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Spacer(Modifier.height(8.dp))
        PluginSurfaceSlot(id = "component/ai.settings.model.toggle", modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (model.enabled) t("已启用") else t("未启用"),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp),
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = model.enabled,
                onCheckedChange = { onToggle(model, it) },
                colors = MainControls.switchColors(),
            )
        }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AiTextAction("component/ai.settings.model.edit", t("编辑"), MainPalette.Accent) { onEdit(model) }
            AiTextAction("component/ai.settings.model.delete", t("删除"), MainPalette.Accent) { onDelete(model) }
        }
    }
    }
}

@Composable
internal fun AiProtocolPage(
    landscape: Boolean,
    contentBottomInset: Dp,
    onPick: (AiProtocol) -> Unit,
) {
    AiScrollPane(landscape, contentBottomInset) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = t("先选接口，再填写地址。两种不要混在一页里。"),
            style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 18.sp),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(16.dp))
        AiChoiceCard(
            surfaceId = "component/ai.settings.protocol.openai",
            title = t("OpenAI 接口"),
            caption = t("兼容 Chat Completions 的对话接口"),
            onClick = { onPick(AiProtocol.OpenAi) },
        )
        Spacer(Modifier.height(12.dp))
        AiChoiceCard(
            surfaceId = "component/ai.settings.protocol.auth",
            title = t("Auth 接口"),
            caption = t("使用 Auth 消息接口"),
            onClick = { onPick(AiProtocol.Auth) },
        )
    }
}

@Composable
internal fun AiConnectPage(
    baseUrl: String,
    apiKey: String,
    busy: Boolean,
    landscape: Boolean,
    contentBottomInset: Dp,
    onBaseUrl: (String) -> Unit,
    onApiKey: (String) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        AiScrollPane(landscape, contentBottomInset) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = t("请求直接发往这个地址。密钥只留在本机，不会送到音乐服务器或社区服务器。"),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 18.sp),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(16.dp))
            AiFieldCard(
                surfaceId = "component/ai.settings.connect.base-url",
                title = t("Base URL"),
                caption = t("API 根地址，无末尾斜杠"),
            ) {
                GlassPromptField(
                    value = baseUrl,
                    onValueChange = { onBaseUrl(it.filter { ch -> !ch.isWhitespace() }) },
                    placeholder = t("粘贴接口地址"),
                    maxLength = 256,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                )
            }
            Spacer(Modifier.height(12.dp))
            AiFieldCard(
                surfaceId = "component/ai.settings.connect.api-key",
                title = t("API Key"),
                caption = t("空白不会写进密钥"),
            ) {
                GlassPromptField(
                    value = apiKey,
                    onValueChange = { onApiKey(it.filter { ch -> !ch.isWhitespace() }) },
                    placeholder = t("粘贴 API Key"),
                    maxLength = 512,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                )
            }
        }
        if (busy) AiWaitingOverlay()
    }
}

@Composable
internal fun AiManualModelPage(
    modelId: String,
    hint: String,
    landscape: Boolean,
    contentBottomInset: Dp,
    onModelId: (String) -> Unit,
) {
    AiScrollPane(landscape, contentBottomInset) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = t("接口没有给出模型列表。填写模型 id 后继续。"),
            style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 18.sp),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (hint.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = hint,
                style = TextStyle(color = MainPalette.Accent, fontSize = 13.sp, lineHeight = 18.sp),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        AiFieldCard(
            surfaceId = "component/ai.settings.manual.model-id",
            title = t("模型 id"),
            caption = t("与接口要求的 id 一致"),
        ) {
            GlassPromptField(
                value = modelId,
                onValueChange = { onModelId(it.filter { ch -> !ch.isWhitespace() }) },
                placeholder = t("填写模型 id"),
                maxLength = 128,
            )
        }
    }
}

@Composable
internal fun AiSelectModelsPage(
    ids: List<String>,
    selected: List<String>,
    landscape: Boolean,
    contentBottomInset: Dp,
    onToggle: (String) -> Unit,
) {
    AiScrollPane(landscape, contentBottomInset) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = t("至少选择一个模型"),
            style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 18.sp),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(14.dp))
        ids.forEach { id ->
            val on = id in selected
            PluginRowSlots(
                templateId = "row/ai-model-pick",
                instanceId = "row/ai-model-pick/ai/$id",
            ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .wallpaperItemChrome(CardShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onToggle(id) },
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = id,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = MainPalette.Ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    modifier = Modifier.weight(1f),
                )
                if (on) {
                    Icon(
                        imageVector = ZIcons.Check,
                        contentDescription = t("已选择"),
                        tint = MainPalette.Accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
internal fun AiCapabilityPage(
    draft: AiCapDraft,
    busy: Boolean,
    landscape: Boolean,
    contentBottomInset: Dp,
    onChange: (AiCapDraft) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        AiScrollPane(landscape, contentBottomInset) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = draft.modelId,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                ),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = t("这一页只设置这个模型的能力。"),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 18.sp),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(16.dp))
            AiSwitchRow(
                surfaceId = "component/ai.settings.capability.multimodal",
                title = t("多模态"),
                caption = t("可以在对话里发送图片"),
                checked = draft.multimodal,
                onChecked = { onChange(draft.copy(multimodal = it)) },
            )
            Spacer(Modifier.height(10.dp))
            AiSwitchRow(
                surfaceId = "component/ai.settings.capability.thinking",
                title = t("思考"),
                caption = t("请求里带上思考强度，并展示思考过程"),
                checked = draft.thinking,
                onChecked = { onChange(draft.copy(thinking = it)) },
            )
            if (draft.thinking) {
                Spacer(Modifier.height(10.dp))
                AiEffortBlock(
                    surfaceId = "component/ai.settings.capability.effort",
                    selected = draft.effort,
                ) { onChange(draft.copy(effort = it)) }
            }
            Spacer(Modifier.height(10.dp))
            AiSwitchRow(
                surfaceId = "component/ai.settings.capability.streaming",
                title = t("流式输出"),
                caption = t("边生成边显示。关闭后一次返回。"),
                checked = draft.streaming,
                onChecked = { onChange(draft.copy(streaming = it)) },
            )
        }
        if (busy) AiWaitingOverlay()
    }
}

@Composable
internal fun AiModelEditPage(
    profile: AiModelProfile,
    saveToken: Int,
    busy: Boolean,
    landscape: Boolean,
    contentBottomInset: Dp,
    onSubmit: (AiModelProfile) -> Unit,
    onInvalid: (String) -> Unit,
) {
    var protocol by remember { mutableStateOf(profile.protocol) }
    var baseUrl by remember { mutableStateOf(profile.baseUrl) }
    var committedKey by remember { mutableStateOf(profile.apiKey) }
    var keyIsMask by remember { mutableStateOf(profile.apiKey.isNotEmpty()) }
    var apiKeyField by remember {
        mutableStateOf(
            if (profile.apiKey.isNotEmpty()) AiModelStore.maskApiKey(profile.apiKey) else "",
        )
    }
    var multimodal by remember { mutableStateOf(profile.multimodal) }
    var thinking by remember { mutableStateOf(profile.thinking) }
    var effort by remember { mutableStateOf(profile.effort) }
    var streaming by remember { mutableStateOf(profile.streaming) }
    var prompt by remember {
        mutableStateOf(
            if (profile.systemPrompt.isBlank()) resolveAiSystemPrompt("") else profile.systemPrompt,
        )
    }

    fun onApiKeyChange(value: String) {
        val cleaned = value.filter { !it.isWhitespace() }
        if (keyIsMask) {
            val mask = AiModelStore.maskApiKey(committedKey)
            if (cleaned == mask) {
                apiKeyField = mask
                return
            }
            keyIsMask = false
            apiKeyField = when {
                cleaned.isEmpty() -> ""
                AiModelStore.looksMasked(cleaned) -> ""
                mask.startsWith(cleaned) -> ""
                else -> cleaned
            }
            return
        }
        apiKeyField = cleaned
    }

    LaunchedEffect(saveToken) {
        if (saveToken <= 0) return@LaunchedEffect
        val url = normalizeAiBaseUrl(baseUrl)
        if (url.isEmpty()) {
            onInvalid(t("请填写 Base URL"))
            return@LaunchedEffect
        }
        val typed = apiKeyField.trim()
        val key = when {
            keyIsMask -> committedKey
            typed.isEmpty() -> ""
            AiModelStore.looksMasked(typed) -> {
                onInvalid(t("请输入完整 API Key"))
                return@LaunchedEffect
            }
            else -> normalizeAiApiKey(typed)
        }
        if (key.isEmpty()) {
            onInvalid(t("请填写 API Key"))
            return@LaunchedEffect
        }
        onSubmit(
            profile.copy(
                protocol = protocol,
                baseUrl = url,
                apiKey = key,
                multimodal = multimodal,
                thinking = thinking,
                effort = effort,
                streaming = streaming,
                systemPrompt = if (aiSystemPromptIsBuiltin(prompt)) "" else prompt.trim(),
            ),
        )
    }

    Box(Modifier.fillMaxSize()) {
        AiScrollPane(landscape, contentBottomInset) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = t("模型 id"),
                style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Text(
                text = profile.modelId,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = t("协议"),
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
            AiProtocolPickRow(protocol) { protocol = it }
            Spacer(Modifier.height(12.dp))
            AiFieldCard(
                surfaceId = "component/ai.settings.edit.base-url",
                title = t("Base URL"),
                caption = t("API 根地址，无末尾斜杠"),
            ) {
                GlassPromptField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it.filter { ch -> !ch.isWhitespace() } },
                    placeholder = t("粘贴接口地址"),
                    maxLength = 256,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
            Spacer(Modifier.height(12.dp))
            AiFieldCard(
                surfaceId = "component/ai.settings.edit.api-key",
                title = t("API Key"),
                caption = t("显示时仅保留前 10 位与后 3 位"),
            ) {
                GlassPromptField(
                    value = apiKeyField,
                    onValueChange = ::onApiKeyChange,
                    placeholder = t("粘贴 API Key"),
                    maxLength = 512,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
            Spacer(Modifier.height(12.dp))
            AiSwitchRow(
                surfaceId = "component/ai.settings.edit.multimodal",
                title = t("多模态"),
                caption = t("可以在对话里发送图片"),
                checked = multimodal,
                onChecked = { multimodal = it },
            )
            Spacer(Modifier.height(10.dp))
            AiSwitchRow(
                surfaceId = "component/ai.settings.edit.thinking",
                title = t("思考"),
                caption = t("请求里带上思考强度，并展示思考过程"),
                checked = thinking,
                onChecked = { thinking = it },
            )
            if (thinking) {
                Spacer(Modifier.height(10.dp))
                AiEffortBlock(
                    surfaceId = "component/ai.settings.edit.effort",
                    selected = effort,
                ) { effort = it }
            }
            Spacer(Modifier.height(10.dp))
            AiSwitchRow(
                surfaceId = "component/ai.settings.edit.streaming",
                title = t("流式输出"),
                caption = t("边生成边显示。关闭后一次返回。"),
                checked = streaming,
                onChecked = { streaming = it },
            )
            Spacer(Modifier.height(12.dp))
            AiFieldCard(
                surfaceId = "component/ai.settings.edit.prompt",
                title = t("系统提示词"),
                caption = t("没改这段就用内置提示。改过之后按你写的发送。"),
            ) {
                GlassPromptField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    placeholder = t(AI_BUILTIN_SYSTEM_PROMPT),
                    maxLength = 2000,
                    singleLine = false,
                    minLines = 4,
                )
            }
        }
        if (busy) AiWaitingOverlay()
    }
}

@Composable
private fun AiProtocolPickRow(
    selected: AiProtocol,
    onPick: (AiProtocol) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AiSelectableLine(
            surfaceId = "component/ai.settings.edit.protocol.openai",
            title = t("OpenAI 接口"),
            selected = selected == AiProtocol.OpenAi,
        ) { onPick(AiProtocol.OpenAi) }
        AiSelectableLine(
            surfaceId = "component/ai.settings.edit.protocol.auth",
            title = t("Auth 接口"),
            selected = selected == AiProtocol.Auth,
        ) { onPick(AiProtocol.Auth) }
    }
}

@Composable
private fun AiSelectableLine(
    surfaceId: String,
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    PluginSurfaceSlot(id = surfaceId, modifier = Modifier.fillMaxWidth()) {
    Row(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(CardShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = TextStyle(
                color = MainPalette.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            ),
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = ZIcons.Check,
                contentDescription = t("已选择"),
                tint = MainPalette.Accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    }
}

@Composable
internal fun AiEffortBlock(
    surfaceId: String,
    selected: AiEffort,
    onSelect: (AiEffort) -> Unit,
) {
    PluginSurfaceSlot(id = surfaceId, modifier = Modifier.fillMaxWidth()) {
    Column(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(CardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = t("思考强度"),
            style = TextStyle(
                color = MainPalette.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiEffort.entries.forEach { effort ->
                val on = effort == selected
                PluginSurfaceSlot(id = "$surfaceId.${effort.name.lowercase()}") {
                Text(
                    text = aiEffortLabel(effort),
                    color = if (on) Color.White else MainPalette.Ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (on) MainPalette.Accent else MainPalette.TrackOff)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(effort) },
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
                }
            }
        }
    }
    }
}

@Composable
private fun AiSwitchRow(
    surfaceId: String,
    title: String,
    caption: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    PluginSurfaceSlot(id = surfaceId, modifier = Modifier.fillMaxWidth()) {
    Row(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(CardShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onChecked(!checked) },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Text(
                text = caption,
                style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp, lineHeight = 16.sp),
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            colors = MainControls.switchColors(),
        )
    }
    }
}

@Composable
private fun AiChoiceCard(
    surfaceId: String,
    title: String,
    caption: String,
    onClick: () -> Unit,
) {
    PluginSurfaceSlot(id = surfaceId, modifier = Modifier.fillMaxWidth()) {
    Column(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(CardShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Text(
            text = title,
            style = TextStyle(
                color = MainPalette.Ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = caption,
            style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp, lineHeight = 18.sp),
        )
    }
    }
}

@Composable
private fun AiFieldCard(
    surfaceId: String,
    title: String,
    caption: String,
    field: @Composable () -> Unit,
) {
    PluginSurfaceSlot(id = surfaceId, modifier = Modifier.fillMaxWidth()) {
    Column(
        Modifier
            .fillMaxWidth()
            .wallpaperItemChrome(CardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = title,
            style = TextStyle(
                color = MainPalette.Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Text(
            text = caption,
            style = TextStyle(color = MainPalette.Secondary, fontSize = 12.sp, lineHeight = 16.sp),
            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )
        field()
    }
    }
}

@Composable
private fun AiTextAction(
    surfaceId: String,
    label: String,
    color: Color,
    onClick: () -> Unit,
) {
    PluginSurfaceSlot(id = surfaceId) {
    Text(
        text = label,
        color = color,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
    )
    }
}

internal fun aiEffortLabel(effort: AiEffort): String = when (effort) {
    AiEffort.Low -> t("低")
    AiEffort.Medium -> t("中")
    AiEffort.High -> t("高")
}
