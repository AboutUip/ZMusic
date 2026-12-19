package com.kite.zmusic.ui.ai

import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.data.ai.AiChatClient
import com.kite.zmusic.data.ai.AiChatMemory
import com.kite.zmusic.data.ai.AiChatRole
import com.kite.zmusic.data.ai.AiChatTurn
import com.kite.zmusic.data.ai.AiEffort
import com.kite.zmusic.data.ai.AiImagePayload
import com.kite.zmusic.data.ai.AiModelProfile
import com.kite.zmusic.data.ai.AiModelStore
import com.kite.zmusic.data.ai.AiOutgoingTurn
import com.kite.zmusic.data.ai.AiRemote
import com.kite.zmusic.data.ai.AiStreamPiece
import com.kite.zmusic.data.ai.AI_MCP_HINT
import com.kite.zmusic.data.ai.AiMcpRegistry
import com.kite.zmusic.data.ai.AiToolCall
import com.kite.zmusic.data.ai.AiToolResult
import com.kite.zmusic.data.ai.AiToolTrace
import com.kite.zmusic.data.ai.resolveAiSystemPrompt
import com.kite.zmusic.i18n.t
import com.kite.zmusic.ui.common.GlassAlertDialog
import com.kite.zmusic.ui.plugin.PluginRowSlots
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.wallpaperItemChrome
import com.kite.zmusic.ui.notice.showIslandNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ChatPaneMax = 520.dp
private val BubbleShape = RoundedCornerShape(16.dp)

private data class PendingImage(
    val payload: AiImagePayload,
    val preview: ImageBitmap,
)

/**
 * 右侧容器里的对话。和音乐、播客一样由模式切换换上来，没有返回键。
 * 会话在 [AiChatMemory] 里，切走再回来还在。
 */
@Composable
internal fun AiChatPage(
    memory: AiChatMemory,
    store: AiModelStore,
    client: AiChatClient,
    registry: AiMcpRegistry,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val scope = rememberCoroutineScope()
    val models by store.models.collectAsStateWithLifecycle()
    val enabled = models.firstOrNull { it.enabled }
    var input by remember { mutableStateOf("") }
    var images by remember { mutableStateOf<List<PendingImage>>(emptyList()) }
    var job by remember { mutableStateOf<Job?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var generating by remember { mutableStateOf(false) }
    var pickModel by remember { mutableStateOf(false) }
    var pickEffort by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val read = withContext(Dispatchers.IO) { readAiImage(context.contentResolver, uri) }
            when (read) {
                is AiImageRead.Ready -> images = images + PendingImage(read.payload, read.preview)
                AiImageRead.TooLarge -> context.showIslandNotice(t("图片太大"))
                AiImageRead.Unreadable -> context.showIslandNotice(t("这张图片无法读取"))
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun newChat() {
        generation += 1
        job?.cancel()
        job = null
        generating = false
        memory.clear()
    }

    fun send() {
        val model = store.enabled() ?: return
        val text = input.trim()
        if (text.isEmpty() && images.isEmpty()) return
        if (!model.multimodal && images.isNotEmpty()) {
            context.showIslandNotice(t("当前模型不能发送图片"))
            return
        }
        val outgoingImages = images.map { it.payload }
        val ticket = generation
        memory.add(
            AiChatTurn(
                id = memory.nextId(),
                role = AiChatRole.User,
                text = text,
                images = outgoingImages,
            ),
        )
        input = ""
        images = emptyList()
        val history = memory.transcript()
        val assistantId = memory.nextId()
        memory.add(
            AiChatTurn(
                id = assistantId,
                role = AiChatRole.Assistant,
                thinkingEnabled = model.thinking,
                thinkingOpen = model.thinking,
                pending = true,
            ),
        )
        val profile = model.copy(
            systemPrompt = resolveAiSystemPrompt(model.systemPrompt) + "\n\n" + t(AI_MCP_HINT),
        )
        generating = true
        job = scope.launch {
            try {
                val working = history.toMutableList()
                var drafted = ""
                var failed: AiRemote.Err? = null
                var stop = false
                repeat(8) {
                    if (stop) return@repeat
                    val found = mutableListOf<AiToolCall>()
                    val result = client.converse(
                        profile = profile,
                        history = working,
                        tools = AiMcpRegistry.baseSpecs(),
                        toolCalls = found,
                    ) { piece ->
                        if (piece is AiStreamPiece.Text) drafted += piece.value
                        if (ticket != generation) return@converse
                        withContext(Dispatchers.Main.immediate) {
                            if (ticket != generation) return@withContext
                            applyPiece(memory, assistantId, piece)
                        }
                    }
                    if (ticket != generation) return@launch
                    if (result is AiRemote.Err) {
                        failed = result
                        stop = true
                        return@repeat
                    }
                    if (found.isEmpty()) {
                        stop = true
                        return@repeat
                    }
                    working += AiOutgoingTurn(
                        role = AiChatRole.Assistant,
                        text = drafted,
                        toolCalls = found,
                    )
                    drafted = ""
                    for (call in found) {
                        withContext(Dispatchers.Main.immediate) { pushTool(memory, assistantId, call) }
                        val output = withContext(Dispatchers.IO) {
                            registry.call(call.name, call.arguments)
                        }
                        if (ticket != generation) return@launch
                        withContext(Dispatchers.Main.immediate) {
                            finishTool(memory, assistantId, call.id, output)
                        }
                        working += AiOutgoingTurn(
                            role = AiChatRole.User,
                            text = "",
                            toolResult = AiToolResult(call.id, call.name, output),
                        )
                    }
                }
                finishTurn(memory, assistantId)
                val error = failed
                if (error != null) {
                    val turn = memory.turns.firstOrNull { it.id == assistantId }
                    if (turn != null && turn.text.isBlank() && turn.thinking.isBlank() && turn.tools.isEmpty()) {
                        memory.remove(assistantId)
                    }
                    context.showIslandNotice(t("对话失败：%s", error.message.replace("%", "％")))
                }
            } catch (cancelled: CancellationException) {
                if (ticket == generation) finishTurn(memory, assistantId)
                throw cancelled
            } finally {
                if (ticket == generation) generating = false
            }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .then(if (landscape) Modifier.widthIn(max = ChatPaneMax) else Modifier)
                    .fillMaxWidth()
                    .padding(horizontal = if (landscape) 16.dp else 12.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = t("新对话"),
                        color = MainPalette.Accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = ::newChat,
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
                if (enabled == null) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = t("还没有启用模型。到设置的连接里打开 AI 模型，启用一个后再来。"),
                            style = TextStyle(
                                color = MainPalette.Secondary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                textAlign = TextAlign.Center,
                            ),
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                } else {
                    AiMessageList(
                        turns = memory.turns,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onToggleThinking = { id ->
                            memory.update(id) { turn ->
                                turn.copy(thinkingOpen = !turn.thinkingOpen, thinkingLocked = true)
                            }
                        },
                        onToggleTool = { turnId, callId ->
                            memory.update(turnId) { turn ->
                                turn.copy(
                                    tools = turn.tools.map { tool ->
                                        if (tool.callId != callId) tool
                                        else tool.copy(open = !tool.open, locked = true)
                                    },
                                )
                            }
                        },
                    )
                }
                if (images.isNotEmpty()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        images.forEach { image ->
                            Box(Modifier.size(64.dp)) {
                                Image(
                                    bitmap = image.preview,
                                    contentDescription = t("已选图片"),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(12.dp)),
                                )
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(2.dp)
                                        .size(22.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .wallpaperItemChrome(RoundedCornerShape(11.dp))
                                        .clickable {
                                            images = images.filterNot { it === image }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = ZIcons.Close,
                                        contentDescription = t("拿掉图片"),
                                        tint = MainPalette.Ink,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AiChip(
                        label = enabled?.modelId ?: t("未启用"),
                        onClick = {
                            if (models.isEmpty()) {
                                context.showIslandNotice(t("没有已保存的模型"))
                            } else {
                                pickModel = true
                            }
                        },
                    )
                    if (enabled?.thinking == true) {
                        AiChip(
                            label = aiEffortLabel(enabled.effort),
                            onClick = { pickEffort = true },
                        )
                    }
                }
                AiComposer(
                    value = input,
                    onValueChange = { input = it },
                    canAttach = enabled?.multimodal == true,
                    generating = generating,
                    canSend = enabled != null && (input.isNotBlank() || images.isNotEmpty()),
                    onAttach = {
                        if (enabled?.multimodal != true) {
                            context.showIslandNotice(t("当前模型不能发送图片"))
                        } else {
                            picker.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly,
                                ),
                            )
                        }
                    },
                    onSend = ::send,
                    onStop = ::stop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
            }
        }
    if (pickModel) {
        GlassAlertDialog(
            title = t("选择模型"),
            confirmLabel = t("关闭"),
            cancelLabel = null,
            onConfirm = { pickModel = false },
            onDismiss = { pickModel = false },
            extraContent = {
                models.forEach { model ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                store.setEnabled(model.localId, true)
                                pickModel = false
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = model.modelId,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(color = MainPalette.Ink, fontSize = 15.sp),
                            modifier = Modifier.weight(1f),
                        )
                        if (model.enabled) {
                            Icon(
                                imageVector = ZIcons.Check,
                                contentDescription = t("已启用"),
                                tint = MainPalette.Accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            },
        )
    }
    if (pickEffort && enabled != null) {
        val current = enabled
        GlassAlertDialog(
            title = t("思考强度"),
            confirmLabel = t("关闭"),
            cancelLabel = null,
            onConfirm = { pickEffort = false },
            onDismiss = { pickEffort = false },
            extraContent = {
                AiEffort.entries.forEach { effort ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                store.update(current.copy(effort = effort))
                                pickEffort = false
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = aiEffortLabel(effort),
                            style = TextStyle(color = MainPalette.Ink, fontSize = 16.sp),
                            modifier = Modifier.weight(1f),
                        )
                        if (current.effort == effort) {
                            Icon(
                                imageVector = ZIcons.Check,
                                contentDescription = t("已选择"),
                                tint = MainPalette.Accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun AiMessageList(
    turns: List<AiChatTurn>,
    onToggleThinking: (Long) -> Unit,
    onToggleTool: (Long, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var stick by remember { mutableStateOf(AiChatStick()) }
    var programmatic by remember { mutableIntStateOf(0) }
    val tail = turns.lastOrNull()
    val tailToken = (tail?.text?.length ?: 0) + (tail?.thinking?.length ?: 0) +
        tail?.tools.orEmpty().sumOf { it.result.length + if (it.running) 1 else 0 } +
        (if (tail?.thinkingOpen == true) 1 else 0)
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (source == NestedScrollSource.UserInput && programmatic == 0) {
                    stick = aiChatStickAfterUserScroll(stick, listState.chatAtBottom())
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.chatAtBottom() }
            .collect { (scrolling, atBottom) ->
                if (programmatic > 0) {
                    stick = aiChatStickAfterProgrammaticScroll(stick, atBottom)
                } else if (!scrolling && stick.userIntervened && atBottom != stick.atBottom) {
                    stick = aiChatStickAfterUserScroll(stick, atBottom)
                }
            }
    }
    LaunchedEffect(turns.size, tailToken) {
        if (!aiChatFollowsTail(stick) || turns.isEmpty()) return@LaunchedEffect
        programmatic += 1
        try {
            listState.scrollToItem(turns.lastIndex, scrollOffset = Int.MAX_VALUE / 4)
            stick = aiChatStickAfterProgrammaticScroll(stick, atBottom = true)
        } finally {
            programmatic -= 1
        }
    }
    if (turns.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                text = t("从下面输入开始对话"),
                style = TextStyle(color = MainPalette.Hint, fontSize = 14.sp),
            )
        }
        return
    }
    LazyColumn(
        state = listState,
        modifier = modifier.nestedScroll(connection),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(turns, key = { it.id }) { turn ->
            AiBubble(turn, onToggleThinking, onToggleTool)
        }
    }
}

@Composable
private fun AiBubble(
    turn: AiChatTurn,
    onToggleThinking: (Long) -> Unit,
    onToggleTool: (Long, String) -> Unit,
) {
    val mine = turn.role == AiChatRole.User
    PluginRowSlots(
        templateId = "row/ai-message",
        instanceId = "row/ai-message/ai/${turn.id}",
        modifier = Modifier.fillMaxWidth(),
    ) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        if (turn.images.isNotEmpty()) {
            val previews = remember(turn.id) { turn.images.map { decodeAiPreview(it.base64) } }
            Row(
                Modifier.padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                previews.forEach { preview ->
                    if (preview != null) {
                        Image(
                            bitmap = preview,
                            contentDescription = t("已选图片"),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    }
                }
            }
        }
        if (!mine) {
            turn.tools.forEach { tool ->
                AiToolCard(tool) { onToggleTool(turn.id, tool.callId) }
            }
        }
        val showThinking = !mine && turn.thinkingEnabled &&
            (turn.thinking.isNotEmpty() || (turn.pending && turn.text.isEmpty()))
        if (showThinking) {
            Column(
                Modifier
                    .fillMaxWidth(0.92f)
                    .wallpaperItemChrome(BubbleShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onToggleThinking(turn.id) },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (turn.pending && turn.text.isEmpty()) t("正在思考") else t("思考过程"),
                        style = TextStyle(
                            color = MainPalette.Secondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (turn.thinkingOpen) ZIcons.ExpandMore else ZIcons.ChevronRight,
                        contentDescription = if (turn.thinkingOpen) t("收起") else t("展开"),
                        tint = MainPalette.Secondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (turn.thinkingOpen && turn.thinking.isNotEmpty()) {
                    AiMarkdown(turn.thinking, Modifier.padding(top = 6.dp))
                }
            }
        }
        if (turn.text.isNotEmpty() || (mine && turn.images.isEmpty())) {
            Column(
                Modifier
                    .padding(top = if (showThinking) 6.dp else 0.dp)
                    .fillMaxWidth(if (mine) 0.86f else 0.92f)
                    .wallpaperItemChrome(BubbleShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (mine) {
                    Text(
                        text = turn.text,
                        style = TextStyle(color = MainPalette.Ink, fontSize = 15.sp, lineHeight = 22.sp),
                    )
                } else if (turn.text.isNotEmpty()) {
                    AiMarkdown(turn.text)
                }
            }
        }
    }
    }
}

@Composable
private fun AiChip(
    label: String,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        color = MainPalette.Ink,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .widthIn(max = 220.dp)
            .wallpaperItemChrome(RoundedCornerShape(999.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun AiToolCard(tool: AiToolTrace, onToggle: () -> Unit) {
    Column(
        Modifier
            .padding(bottom = 6.dp)
            .fillMaxWidth(0.92f)
            .wallpaperItemChrome(BubbleShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggle,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (tool.running) t("正在调用 %s", tool.name) else t("已调用 %s", tool.name),
                style = TextStyle(
                    color = MainPalette.Secondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (tool.open) ZIcons.ExpandMore else ZIcons.ChevronRight,
                contentDescription = if (tool.open) t("收起") else t("展开"),
                tint = MainPalette.Secondary,
                modifier = Modifier.size(18.dp),
            )
        }
        if (tool.open && (tool.arguments.isNotBlank() || tool.result.isNotBlank())) {
            val body = buildString {
                if (tool.arguments.isNotBlank()) {
                    append(tool.arguments)
                }
                if (tool.result.isNotBlank()) {
                    if (isNotEmpty()) append("\n\n")
                    append(tool.result)
                }
            }
            AiMarkdown(body, Modifier.padding(top = 6.dp))
        }
    }
}

private fun pushTool(memory: AiChatMemory, turnId: Long, call: AiToolCall) {
    memory.update(turnId) { turn ->
        turn.copy(
            tools = turn.tools + AiToolTrace(
                callId = call.id,
                name = call.name,
                arguments = call.arguments,
            ),
        )
    }
}

private fun finishTool(memory: AiChatMemory, turnId: Long, callId: String, output: String) {
    memory.update(turnId) { turn ->
        turn.copy(
            tools = turn.tools.map { tool ->
                if (tool.callId != callId) tool
                else if (tool.locked) tool.copy(running = false, result = output)
                else tool.copy(running = false, result = output, open = false)
            },
        )
    }
}

private val ComposerShape = RoundedCornerShape(22.dp)

@Composable
private fun AiComposer(
    value: String,
    onValueChange: (String) -> Unit,
    canAttach: Boolean,
    generating: Boolean,
    canSend: Boolean,
    onAttach: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = generating || canSend
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(ComposerShape)
                .background(MainPalette.Card)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fieldStyle = TextStyle(
                color = MainPalette.Ink,
                fontSize = 16.sp,
                lineHeight = 16.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.None,
                ),
            )
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = { onValueChange(it.take(4000)) },
                    textStyle = fieldStyle,
                    cursorBrush = SolidColor(MainPalette.Accent),
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight(Alignment.CenterVertically),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            if (value.isEmpty()) {
                                Text(
                                    text = t("输入消息"),
                                    style = fieldStyle.copy(color = MainPalette.Hint),
                                )
                            }
                            inner()
                        }
                    },
                )
            }
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onAttach,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ZIcons.Attach,
                    contentDescription = t("选择图片"),
                    tint = if (canAttach) MainPalette.Secondary else MainPalette.Hint,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Box(
            Modifier
                .padding(start = 8.dp)
                .size(48.dp)
                .clip(CircleShape)
                .background(if (active) MainPalette.Accent else MainPalette.TrackOff)
                .clickable(
                    enabled = active,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (generating) onStop() else onSend() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (generating) ZIcons.Stop else ZIcons.Send,
                contentDescription = if (generating) t("终止") else t("发送"),
                tint = if (active) Color.White else MainPalette.Hint,
                modifier = Modifier.size(if (generating) 16.dp else 22.dp),
            )
        }
    }
}

private fun applyPiece(memory: AiChatMemory, id: Long, piece: AiStreamPiece) {
    when (piece) {
        is AiStreamPiece.Text -> memory.update(id) { turn ->
            val text = turn.text + piece.value
            turn.copy(
                text = text,
                thinkingOpen = aiThinkingOpen(
                    userLocked = turn.thinkingLocked,
                    lockedOpen = turn.thinkingOpen,
                    thinkingEnabled = turn.thinkingEnabled,
                    bodyStarted = text.isNotEmpty(),
                    finished = false,
                ),
            )
        }
        is AiStreamPiece.Thinking -> memory.update(id) { turn ->
            turn.copy(
                thinking = turn.thinking + piece.value,
                thinkingOpen = aiThinkingOpen(
                    userLocked = turn.thinkingLocked,
                    lockedOpen = turn.thinkingOpen,
                    thinkingEnabled = turn.thinkingEnabled,
                    bodyStarted = turn.text.isNotEmpty(),
                    finished = false,
                ),
            )
        }
        AiStreamPiece.Done, AiStreamPiece.Stop, is AiStreamPiece.Failure, is AiStreamPiece.Signature -> Unit
    }
}

private fun finishTurn(memory: AiChatMemory, id: Long) {
    memory.update(id) { turn ->
        turn.copy(
            pending = false,
            thinkingOpen = aiThinkingOpen(
                userLocked = turn.thinkingLocked,
                lockedOpen = turn.thinkingOpen,
                thinkingEnabled = turn.thinkingEnabled,
                bodyStarted = turn.text.isNotEmpty(),
                finished = true,
            ),
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListState.chatAtBottom(): Boolean {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull()
    return aiChatListAtBottom(
        lastVisibleIndex = last?.index ?: -1,
        totalItems = info.totalItemsCount,
        lastItemEnd = if (last == null) 0 else last.offset + last.size,
        viewportEnd = info.viewportEndOffset,
    )
}
