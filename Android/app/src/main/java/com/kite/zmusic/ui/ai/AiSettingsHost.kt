package com.kite.zmusic.ui.ai

import android.content.res.Configuration
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.data.ai.AI_REMOTE_UNREACHABLE
import com.kite.zmusic.data.ai.AiCapDraft
import com.kite.zmusic.data.ai.AiChatClient
import com.kite.zmusic.data.ai.AiListNext
import com.kite.zmusic.data.ai.AiModelProfile
import com.kite.zmusic.data.ai.AiModelStore
import com.kite.zmusic.data.ai.AiProtocol
import com.kite.zmusic.data.ai.AiRemote
import com.kite.zmusic.data.ai.aiNextAfterModelList
import com.kite.zmusic.data.ai.normalizeAiApiKey
import com.kite.zmusic.data.ai.normalizeAiBaseUrl
import com.kite.zmusic.data.ai.resolveAiSystemPrompt
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.common.GlassAlertDialog
import com.kite.zmusic.ui.notice.showIslandNotice
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.settings.SettingsDrillHost
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private data class AiWizard(
    val protocol: AiProtocol = AiProtocol.OpenAi,
    val baseUrl: String = "",
    val apiKey: String = "",
    val modelIds: List<String> = emptyList(),
    val selected: List<String> = emptyList(),
    val caps: List<AiCapDraft> = emptyList(),
    val manualId: String = "",
    val manualHint: String = "",
)

private data class AiNotice(
    val title: String,
    val message: String,
)

/**
 * 新增拆成多页钻入，不把协议、密钥、多选和能力开关放在同一屏。
 * 进出场用设置里的 [SettingsDrillHost]。
 */
@Composable
internal fun AiModelSettingsHost(
    listVisible: MutableTransitionState<Boolean>,
    store: AiModelStore,
    client: AiChatClient,
    contentBottomInset: Dp,
) {
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val scope = rememberCoroutineScope()
    val models by store.models.collectAsStateWithLifecycle()
    var wizard by remember { mutableStateOf(AiWizard()) }
    val protocolVisible = remember { MutableTransitionState(false) }
    val connectVisible = remember { MutableTransitionState(false) }
    val pickVisible = remember { MutableTransitionState(false) }
    val manualVisible = remember { MutableTransitionState(false) }
    val editVisible = remember { MutableTransitionState(false) }
    var capPages by remember { mutableStateOf<List<MutableTransitionState<Boolean>>>(emptyList()) }
    var connectBusy by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    var editProbing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<AiNotice?>(null) }
    var pendingDelete by remember { mutableStateOf<AiModelProfile?>(null) }
    var editing by remember { mutableStateOf<AiModelProfile?>(null) }
    var editEpoch by remember { mutableIntStateOf(0) }
    var editSaveToken by remember { mutableIntStateOf(0) }
    var listJob by remember { mutableStateOf<Job?>(null) }
    var probeJob by remember { mutableStateOf<Job?>(null) }
    var editJob by remember { mutableStateOf<Job?>(null) }

    fun closeWizard() {
        capPages.forEach { it.targetState = false }
        manualVisible.targetState = false
        pickVisible.targetState = false
        connectVisible.targetState = false
        protocolVisible.targetState = false
    }

    LaunchedEffect(listVisible.targetState) {
        if (!listVisible.targetState) {
            listJob?.cancel()
            probeJob?.cancel()
            editJob?.cancel()
            connectBusy = false
            probing = false
            editProbing = false
            closeWizard()
            editVisible.targetState = false
        }
    }

    fun cancelProbe() {
        probeJob?.cancel()
        probeJob = null
        probing = false
    }

    fun openCaps(ids: List<String>) {
        if (ids.isEmpty()) return
        val caps = ids.map { id -> wizard.caps.firstOrNull { it.modelId == id } ?: AiCapDraft(id) }
        wizard = wizard.copy(caps = caps, selected = ids)
        val pages = List(caps.size) { MutableTransitionState(false) }
        pages.first().targetState = true
        capPages = pages
    }

    fun loadModels() {
        val protocol = wizard.protocol
        val base = normalizeAiBaseUrl(wizard.baseUrl)
        val key = normalizeAiApiKey(wizard.apiKey)
        if (base.isEmpty()) {
            notice = AiNotice(t("还不能继续"), t("请填写 Base URL"))
            return
        }
        if (key.isEmpty()) {
            notice = AiNotice(t("还不能继续"), t("请填写 API Key"))
            return
        }
        wizard = wizard.copy(baseUrl = base, apiKey = key)
        listJob?.cancel()
        listJob = scope.launch {
            connectBusy = true
            try {
                val result = client.listModels(protocol, base, key)
                when (result) {
                    is AiRemote.Ok -> when (aiNextAfterModelList(protocol, result.value, failed = false)) {
                        AiListNext.Pick -> {
                            wizard = wizard.copy(modelIds = result.value, selected = emptyList())
                            pickVisible.targetState = true
                        }
                        AiListNext.Manual -> {
                            wizard = wizard.copy(
                                manualHint = t("接口没有返回模型，请填写模型 id"),
                                manualId = "",
                            )
                            manualVisible.targetState = true
                        }
                        AiListNext.Stay -> {
                            notice = AiNotice(t("模型列表获取失败"), t("没有返回可用模型"))
                        }
                    }
                    is AiRemote.Err -> when (aiNextAfterModelList(protocol, emptyList(), failed = true)) {
                        AiListNext.Manual -> {
                            wizard = wizard.copy(manualHint = aiDetail(result.message), manualId = "")
                            manualVisible.targetState = true
                        }
                        else -> notice = AiNotice(t("模型列表获取失败"), aiDetail(result.message))
                    }
                }
            } finally {
                connectBusy = false
            }
        }
    }

    fun finishNew() {
        if (probing) return
        val profiles = wizard.caps.map { cap ->
            AiModelProfile(
                localId = UUID.randomUUID().toString(),
                protocol = wizard.protocol,
                baseUrl = wizard.baseUrl,
                apiKey = wizard.apiKey,
                modelId = cap.modelId,
                multimodal = cap.multimodal,
                thinking = cap.thinking,
                effort = cap.effort,
                streaming = cap.streaming,
                systemPrompt = "",
                enabled = false,
            )
        }
        probeJob = scope.launch {
            probing = true
            try {
                val failure = probeAll(client, profiles)
                if (!isActive) return@launch
                if (failure != null) {
                    notice = AiNotice(t("没有保存"), failure)
                } else {
                    store.addAll(profiles)
                    closeWizard()
                    context.showIslandNotice(t("已保存模型"))
                }
            } finally {
                probing = false
            }
        }
    }

    SettingsDrillHost(
        visibleState = listVisible,
        landscape = landscape,
        title = t("AI 模型"),
        onBack = { listVisible.targetState = false },
        actionLabel = t("新增"),
        onAction = {
            wizard = AiWizard()
            capPages = emptyList()
            protocolVisible.targetState = true
        },
    ) {
        PluginSurfaceSlot(id = "settings/page/ai-models", modifier = Modifier.fillMaxSize()) {
        AiModelListPage(
            models = models,
            landscape = landscape,
            contentBottomInset = contentBottomInset,
            onToggle = { model, enabled -> store.setEnabled(model.localId, enabled) },
            onEdit = { model ->
                editSaveToken = 0
                editing = model
                editEpoch += 1
                editVisible.targetState = true
            },
            onDelete = { pendingDelete = it },
        )
        }
    }
    SettingsDrillHost(
        visibleState = protocolVisible,
        landscape = landscape,
        title = t("选择接口"),
        onBack = { protocolVisible.targetState = false },
    ) {
        PluginSurfaceSlot(id = "settings/page/ai-protocol", modifier = Modifier.fillMaxSize()) {
        AiProtocolPage(
            landscape = landscape,
            contentBottomInset = contentBottomInset,
            onPick = { protocol ->
                wizard = wizard.copy(protocol = protocol)
                connectVisible.targetState = true
            },
        )
        }
    }
    SettingsDrillHost(
        visibleState = connectVisible,
        landscape = landscape,
        title = t("连接"),
        onBack = {
            listJob?.cancel()
            connectBusy = false
            connectVisible.targetState = false
        },
        actionLabel = t("下一步"),
        actionEnabled = !connectBusy,
        onAction = ::loadModels,
    ) {
        PluginSurfaceSlot(id = "settings/page/ai-connect", modifier = Modifier.fillMaxSize()) {
        AiConnectPage(
            baseUrl = wizard.baseUrl,
            apiKey = wizard.apiKey,
            busy = connectBusy,
            landscape = landscape,
            contentBottomInset = contentBottomInset,
            onBaseUrl = { wizard = wizard.copy(baseUrl = it) },
            onApiKey = { wizard = wizard.copy(apiKey = it) },
        )
        }
    }
    SettingsDrillHost(
        visibleState = pickVisible,
        landscape = landscape,
        title = t("选择模型"),
        onBack = { pickVisible.targetState = false },
        actionLabel = t("下一步"),
        actionEnabled = wizard.selected.isNotEmpty(),
        onAction = {
            val ordered = wizard.modelIds.filter { it in wizard.selected }
            openCaps(ordered)
        },
    ) {
        PluginSurfaceSlot(id = "settings/page/ai-pick", modifier = Modifier.fillMaxSize()) {
        AiSelectModelsPage(
            ids = wizard.modelIds,
            selected = wizard.selected,
            landscape = landscape,
            contentBottomInset = contentBottomInset,
            onToggle = { id ->
                val now = wizard.selected
                wizard = wizard.copy(
                    selected = if (id in now) now.filterNot { it == id } else now + id,
                )
            },
        )
        }
    }
    SettingsDrillHost(
        visibleState = manualVisible,
        landscape = landscape,
        title = t("填写模型"),
        onBack = { manualVisible.targetState = false },
        actionLabel = t("下一步"),
        actionEnabled = wizard.manualId.isNotBlank(),
        onAction = { openCaps(listOf(wizard.manualId.trim())) },
    ) {
        PluginSurfaceSlot(id = "settings/page/ai-manual", modifier = Modifier.fillMaxSize()) {
        AiManualModelPage(
            modelId = wizard.manualId,
            hint = wizard.manualHint,
            landscape = landscape,
            contentBottomInset = contentBottomInset,
            onModelId = { wizard = wizard.copy(manualId = it) },
        )
        }
    }
    for (index in wizard.caps.indices) {
        val visible = capPages.getOrNull(index) ?: continue
        val draft = wizard.caps[index]
        val last = index == wizard.caps.lastIndex
        key(index) {
        SettingsDrillHost(
            visibleState = visible,
            landscape = landscape,
            title = t("模型能力"),
            onBack = {
                if (probing && last) cancelProbe()
                visible.targetState = false
            },
            actionLabel = if (last) t("完成") else t("下一步"),
            actionEnabled = !probing,
            onAction = {
                if (last) finishNew()
                else capPages.getOrNull(index + 1)?.targetState = true
            },
        ) {
            PluginSurfaceSlot(id = "settings/page/ai-capability", modifier = Modifier.fillMaxSize()) {
            AiCapabilityPage(
                draft = draft,
                busy = probing && last,
                landscape = landscape,
                contentBottomInset = contentBottomInset,
                onChange = { next ->
                    val caps = wizard.caps.toMutableList()
                    if (index in caps.indices) {
                        caps[index] = next
                        wizard = wizard.copy(caps = caps)
                    }
                },
            )
            }
        }
        }
    }
    SettingsDrillHost(
        visibleState = editVisible,
        landscape = landscape,
        title = t("编辑模型"),
        onBack = {
            editJob?.cancel()
            editProbing = false
            editVisible.targetState = false
        },
        actionLabel = t("保存"),
        actionEnabled = !editProbing && editing != null,
        onAction = { editSaveToken += 1 },
    ) {
        PluginSurfaceSlot(id = "settings/page/ai-edit", modifier = Modifier.fillMaxSize()) {
        val profile = editing
        if (profile != null) {
            androidx.compose.runtime.key(editEpoch) {
                AiModelEditPage(
                    profile = profile,
                    saveToken = editSaveToken,
                    busy = editProbing,
                    landscape = landscape,
                    contentBottomInset = contentBottomInset,
                    onInvalid = { message ->
                        notice = AiNotice(t("还不能继续"), message)
                    },
                    onSubmit = submit@{ draft ->
                        if (editProbing) return@submit
                        editProbing = true
                        editJob = scope.launch {
                            try {
                                val wire = draft.copy(systemPrompt = resolveAiSystemPrompt(draft.systemPrompt))
                                when (val result = client.probe(wire)) {
                                    is AiRemote.Ok -> {
                                        store.update(draft)
                                        editVisible.targetState = false
                                        context.showIslandNotice(t("已保存模型"))
                                    }
                                    is AiRemote.Err -> {
                                        notice = AiNotice(
                                            t("没有保存"),
                                            t(
                                                "模型 %s 确认失败：%s",
                                                draft.modelId.replace("%", "％"),
                                                aiDetail(result.message),
                                            ),
                                        )
                                    }
                                }
                            } finally {
                                editProbing = false
                            }
                        }
                    },
                )
            }
        }
        }
    }
    val alert = notice
    if (alert != null) {
        GlassAlertDialog(
            title = alert.title,
            message = alert.message,
            confirmLabel = t("知道了"),
            cancelLabel = null,
            onConfirm = { notice = null },
            onDismiss = { notice = null },
        )
    }
    val deleting = pendingDelete
    if (deleting != null && notice == null) {
        GlassAlertDialog(
            title = t("删除这个模型？"),
            message = t("删除后，这个模型的地址和密钥会从本机清掉。"),
            confirmLabel = t("删除"),
            confirmDestructive = true,
            onConfirm = {
                store.delete(deleting.localId)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

private suspend fun probeAll(client: AiChatClient, profiles: List<AiModelProfile>): String? {
    for (profile in profiles) {
        coroutineContext.ensureActive()
        val wire = profile.copy(systemPrompt = resolveAiSystemPrompt(profile.systemPrompt))
        when (val result = client.probe(wire)) {
            is AiRemote.Ok -> Unit
            is AiRemote.Err -> {
                return t(
                    "模型 %s 确认失败：%s",
                    profile.modelId.replace("%", "％"),
                    aiDetail(result.message),
                )
            }
        }
    }
    return null
}

private fun aiDetail(message: String): String =
    message.replace("%", "％").lineSequence().first().take(160).ifBlank { t(AI_REMOTE_UNREACHABLE) }
