package com.kite.zmusic.ui.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.i18n.t
import com.kite.zmusic.listen.ListenChatMsg
import com.kite.zmusic.listen.ListenChatPackKind
import com.kite.zmusic.listen.ListenChatReplyQuote
import com.kite.zmusic.listen.ListenChatTranslateEntry
import com.kite.zmusic.listen.ListenSticker
import com.kite.zmusic.listen.ListenStickerMaxBytes
import com.kite.zmusic.listen.encodeListenChatPack
import com.kite.zmusic.listen.encodeListenChatSticker
import com.kite.zmusic.listen.encodeListenChatText
import com.kite.zmusic.listen.listenChatStickerMime
import com.kite.zmusic.listen.listenChatClockLabel
import com.kite.zmusic.listen.listenChatPackCaption
import com.kite.zmusic.listen.listenChatActionStickerId
import com.kite.zmusic.listen.listenChatQuoteFromMsg
import com.kite.zmusic.listen.listenChatQuoteStickerId
import com.kite.zmusic.listen.listenChatReadReceipt
import com.kite.zmusic.listen.listenChatTranslateLookup
import com.kite.zmusic.listen.listenChatUidEquals
import com.kite.zmusic.listen.listenChatVisibleBody
import com.kite.zmusic.listen.parseListenChatPack
import com.kite.zmusic.listen.parseListenChatText
import com.kite.zmusic.ui.common.UrlImage
import com.kite.zmusic.ui.user.rememberUserAvatarTap
import com.kite.zmusic.ui.easter.MjEasterEgg
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.main.pageSheetHazeStyle
import com.kite.zmusic.ui.notice.showIslandNotice
import com.kite.zmusic.workshop.WorkshopApiError
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val ChatBubbleShape = RoundedCornerShape(14.dp)
private val ChatComposerShape = RoundedCornerShape(18.dp)
private val ChatActionPillShape = RoundedCornerShape(14.dp)
private val ChatReplyBarShape = RoundedCornerShape(12.dp)
private val ChatActionInSpec = tween<Float>(durationMillis = 200, easing = FastOutSlowInEasing)
private val ChatActionOutSpec = tween<Float>(durationMillis = 140, easing = FastOutSlowInEasing)

@Composable
internal fun PortraitListenChatSheet(
    openProgress: Float,
    sheetFrac: Float,
    onExpandFullscreen: () -> Unit,
    onCollapseToTwoThirds: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    onOpenUser: (Long, String, String?) -> Unit = { _, _, _ -> },
) {
    val t = openProgress.coerceIn(0f, 1f)
    val expandT = ((sheetFrac - 2f / 3f) / (1f / 3f)).coerceIn(0f, 1f)
    val fullscreen = expandT >= 0.97f
    val corner = lerp(22.dp, 0.dp, expandT)
    val context = LocalContext.current
    val app = context.applicationContext as ZMusicApplication
    val listen = app.listenTogether
    val ui by listen.ui.collectAsStateWithLifecycle()
    val translations by listen.chatTranslations.collectAsStateWithLifecycle()
    val chat = ui.room?.chat.orEmpty()
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    var draft by remember { mutableStateOf(TextFieldValue("")) }
    var composerFocused by remember { mutableStateOf(false) }
    var emojiOpen by remember { mutableStateOf(false) }
    var keyboardHandoff by remember { mutableStateOf(false) }
    var recentEmoji by remember { mutableStateOf(emptyList<String>()) }
    var actionMsgId by remember { mutableStateOf<Long?>(null) }
    var replyTo by remember { mutableStateOf<ListenChatReplyQuote?>(null) }
    var spunPacks by remember { mutableStateOf(emptySet<String>()) }
    var stickers by remember { mutableStateOf<List<ListenSticker>>(emptyList()) }
    var stickerUploading by remember { mutableStateOf(false) }
    var deletingStickerId by remember { mutableStateOf<String?>(null) }
    var hiddenStickerIds by remember { mutableStateOf(emptySet<String>()) }
    val scope = rememberCoroutineScope()
    val pickSticker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        stickerUploading = true
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { readListenStickerBytes(context, uri) }
                if (listenChatStickerMime(bytes) == null) {
                    context.showIslandNotice(t("不支持的图片"))
                    return@launch
                }
                val saved = listen.uploadSticker(bytes)
                stickers = listOf(saved) + stickers.filter { it.id != saved.id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ListenStickerTooLarge) {
                context.showIslandNotice(t("图片不能超过 4MB"))
            } catch (e: Exception) {
                context.showIslandNotice(listenStickerFailureNotice(e))
            } finally {
                stickerUploading = false
            }
        }
    }
    val stickersRef = rememberUpdatedState(stickers)
    val hiddenStickerRef = rememberUpdatedState(hiddenStickerIds)
    LaunchedEffect(emojiOpen) {
        if (!emojiOpen) return@LaunchedEffect
        val loaded = runCatching { listen.listStickers() }.getOrNull() ?: return@LaunchedEffect
        stickers = mergeListenStickers(stickersRef.value, loaded)
            .filter { it.id !in hiddenStickerRef.value }
    }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val imeBottom = WindowInsets.ime.getBottom(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    var emojiPanelH by remember { mutableStateOf(248.dp) }
    var panelPx by remember { mutableFloatStateOf(0f) }
    var lastImeSlot by remember { mutableFloatStateOf(0f) }
    val imeSlot = (imeBottom - navBottom).coerceAtLeast(0).toFloat()
    val imeSlotRef = rememberUpdatedState(imeSlot)
    val emojiTargetRef = rememberUpdatedState(with(density) { emojiPanelH.toPx() })
    val handoffRef = rememberUpdatedState(keyboardHandoff)
    SideEffect {
        if (!emojiOpen && !keyboardHandoff && imeSlot > 1f) lastImeSlot = imeSlot
        val slotDp = with(density) { imeSlot.toDp() }
        if (!emojiOpen && !keyboardHandoff && slotDp > emojiPanelH) emojiPanelH = slotDp
    }
    LaunchedEffect(emojiOpen) {
        val anim = Animatable(panelPx)
        if (emojiOpen) {
            val from = max(panelPx, imeSlotRef.value)
            anim.snapTo(from)
            panelPx = from
            val target = max(emojiTargetRef.value, from)
            anim.animateTo(target, tween(260, easing = FastOutSlowInEasing)) {
                panelPx = value
            }
            panelPx = target
        } else if (handoffRef.value) {
            val dest = lastImeSlot
            if (dest > 1f && abs(panelPx - dest) > 1f) {
                anim.animateTo(dest, tween(260, easing = FastOutSlowInEasing)) {
                    panelPx = value
                }
            }
            val started = System.currentTimeMillis()
            while (handoffRef.value && System.currentTimeMillis() - started < 520L) {
                val ime = imeSlotRef.value
                val caughtUp = if (dest > 1f) {
                    ime >= dest - 6f
                } else {
                    ime > 1f && ime >= panelPx - 6f
                }
                if (caughtUp) break
                delay(16)
            }
            anim.snapTo(0f)
            panelPx = 0f
            keyboardHandoff = false
        } else if (panelPx > 1f) {
            anim.animateTo(0f, tween(220, easing = FastOutSlowInEasing)) {
                panelPx = value
            }
            panelPx = 0f
        }
    }
    val slotPx = max(imeSlot, panelPx)
    BackHandler(enabled = emojiOpen) {
        keyboardHandoff = false
        emojiOpen = false
    }
    val newestId = chat.lastOrNull()?.id
    val expandFullscreenUpdated by rememberUpdatedState(onExpandFullscreen)
    val fullscreenUpdated by rememberUpdatedState(fullscreen)
    LaunchedEffect(ui.inRoom, ui.room?.id) {
        spunPacks = emptySet()
        if (ui.inRoom) listen.markChatRead()
        if (!ui.inRoom) replyTo = null
    }
    // 输入/表情只升全屏，避免 2/3 被 IME 压扁；点面板收键盘不打回半屏（箭头/返回才收）
    LaunchedEffect(composerFocused, emojiOpen) {
        if ((composerFocused || emojiOpen) && !fullscreenUpdated) {
            expandFullscreenUpdated()
            delay(320)
        }
    }
    val oldestChatId = chat.asSequence().map { it.id }.filter { it > 0L }.minOrNull() ?: 0L
    LaunchedEffect(listState, ui.room?.id, oldestChatId, chat.size) {
        snapshotFlow {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            visible.isNotEmpty() && visible.last().index >= info.totalItemsCount - 2
        }
            .distinctUntilChanged()
            .collect { nearOldest ->
                if (nearOldest) listen.loadOlderChat()
            }
    }
    LaunchedEffect(newestId, imeBottom) {
        if (chat.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.yield()
        listState.scrollToItem(0)
    }

    fun send() {
        val text = draft.text.trim()
        if (text.isEmpty()) return
        MjEasterEgg.consider(text)
        val payload = encodeListenChatText(replyTo, text)
        draft = TextFieldValue("")
        replyTo = null
        listen.sendChat(payload)
    }

    fun sendPack(kind: ListenChatPackKind) {
        val payload = encodeListenChatText(replyTo, encodeListenChatPack(kind))
        replyTo = null
        listen.sendChat(payload)
    }

    fun sendSticker(id: String) {
        val payload = encodeListenChatText(replyTo, encodeListenChatSticker(id))
        replyTo = null
        listen.sendChat(payload)
    }

    fun saveSticker(id: String) {
        actionMsgId = null
        if (id in stickers.map { it.id } && id !in hiddenStickerIds) {
            context.showIslandNotice(t("已在表情包里"))
            return
        }
        scope.launch {
            try {
                val saved = listen.saveSticker(id)
                val current = stickers
                val had = saved.id in current.map { it.id } && saved.id !in hiddenStickerIds
                hiddenStickerIds = hiddenStickerIds - saved.id
                stickers = listOf(saved) + current.filter { it.id != saved.id }
                context.showIslandNotice(if (had) t("已在表情包里") else t("已添加到表情包"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.showIslandNotice(listenStickerSaveNotice(e))
            }
        }
    }

    fun deleteSticker(id: String) {
        if (deletingStickerId != null) return
        deletingStickerId = id
        scope.launch {
            try {
                listen.deleteSticker(id)
                hiddenStickerIds = hiddenStickerIds + id
                stickers = stickers.filter { it.id != id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: WorkshopApiError.Missing) {
                hiddenStickerIds = hiddenStickerIds + id
                stickers = stickers.filter { it.id != id }
            } catch (e: Exception) {
                context.showIslandNotice(listenStickerDeleteNotice(e))
            } finally {
                if (deletingStickerId == id) deletingStickerId = null
            }
        }
    }

    fun insertEmoji(emoji: String) {
        val text = draft.text
        val start = draft.selection.start.coerceIn(0, text.length)
        val end = draft.selection.end.coerceIn(0, text.length)
        val a = minOf(start, end)
        val b = maxOf(start, end)
        val next = text.replaceRange(a, b, emoji)
        draft = TextFieldValue(next, TextRange(a + emoji.length))
        recentEmoji = (listOf(emoji) + recentEmoji.filter { it != emoji }).take(16)
    }

    fun beginReply(msg: ListenChatMsg) {
        actionMsgId = null
        replyTo = listenChatQuoteFromMsg(msg)
        if (emojiOpen) keyboardHandoff = true
        emojiOpen = false
        if (!fullscreen) onExpandFullscreen()
        focusRequester.requestFocus()
        keyboard?.show()
    }

    fun copyMsg(msg: ListenChatMsg) {
        actionMsgId = null
        val body = listenChatVisibleBody(msg.text)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(t("聊天消息"), body))
        context.showIslandNotice(t("已复制"))
    }

    Box(
        modifier
            .fillMaxHeight()
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = corner, topEnd = corner))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    actionMsgId = null
                    keyboardHandoff = false
                    if (emojiOpen) emojiOpen = false
                    keyboard?.hide()
                    focusManager.clearFocus(force = true)
                },
            ),
    ) {
        if (hazeState != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .hazeEffect(state = hazeState, style = pageSheetHazeStyle()),
            )
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .background(MainPalette.Page.copy(alpha = 0.96f)),
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(MainPalette.SheetWash),
        )
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(top = statusTop * expandT)
                .padding(horizontal = 16.dp)
                .padding(top = 14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = t("聊天室"),
                        style = TextStyle(
                            color = MainPalette.Ink,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            letterSpacing = (-0.2).sp,
                        ),
                    )
                    Text(
                        text = if (chat.isEmpty()) t("结束一起听后记录会清空") else t("共 %s 条", chat.size),
                        style = TextStyle(
                            color = MainPalette.Secondary,
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 13.sp,
                        ),
                    )
                }
                ChatHeaderArrowButton(
                    expandT = expandT,
                    onClick = {
                        if (expandT >= 0.97f) onCollapseToTwoThirds() else onExpandFullscreen()
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
            if (chat.isEmpty()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = t("还没有人发言"),
                        color = MainPalette.Secondary.copy(alpha = 0.7f),
                        fontSize = 14.sp,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    reverseLayout = true,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(chat.asReversed(), key = { it.id }) { msg ->
                        val receipt = listenChatReadReceipt(
                            msgId = msg.id,
                            senderUid = msg.uid,
                            peers = msg.peers,
                            members = ui.room?.members.orEmpty(),
                            reads = ui.room?.chatReads.orEmpty(),
                        )
                        ChatRow(
                            msg = msg,
                            self = msg.id < 0L || listenChatUidEquals(msg.uid, ui.selfUid),
                            pendingSend = msg.id < 0L && !ui.companionLocal,
                            read = receipt.complete,
                            readCount = receipt.count,
                            readTotal = receipt.total,
                            spunPacks = spunPacks,
                            onPackSpun = { key -> spunPacks = spunPacks + key },
                            translation = listenChatTranslateLookup(translations, msg),
                            menuOpen = actionMsgId == msg.id,
                            onOpenUser = onOpenUser,
                            onLongPress = {
                                keyboard?.hide()
                                focusManager.clearFocus(force = true)
                                actionMsgId = msg.id
                            },
                            onDismissMenu = { actionMsgId = null },
                            onCopy = { copyMsg(msg) },
                            onReply = { beginReply(msg) },
                            onTranslate = {
                                actionMsgId = null
                                listen.translateChat(msg)
                            },
                            onSaveSticker = { saveSticker(it) },
                            onHideTranslation = { listen.hideChatTranslation(msg) },
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = replyTo != null,
                enter = fadeIn(tween(140)) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(100)) + shrinkVertically(shrinkTowards = Alignment.Bottom),
                label = "listenChatReplyBar",
            ) {
                val quote = replyTo
                if (quote != null) {
                    ChatComposerReplyBar(
                        quote = quote,
                        onClear = { replyTo = null },
                    )
                }
            }
            ChatComposerBar(
                draft = draft,
                emojiOpen = emojiOpen,
                focusRequester = focusRequester,
                onDraftChange = { draft = it },
                onToggleEmoji = {
                    if (emojiOpen) {
                        keyboardHandoff = true
                        emojiOpen = false
                        focusRequester.requestFocus()
                        keyboard?.show()
                    } else {
                        if (!fullscreen) onExpandFullscreen()
                        keyboardHandoff = false
                        keyboard?.hide()
                        focusManager.clearFocus(force = true)
                        emojiOpen = true
                    }
                },
                onSend = { send() },
                onFocusChange = { focused ->
                    composerFocused = focused
                    if (focused && emojiOpen) {
                        keyboardHandoff = true
                        emojiOpen = false
                    }
                },
            )
            if (slotPx > 1f) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(with(density) { slotPx.toDp() })
                        .clipToBounds(),
                ) {
                    if (emojiOpen || panelPx > 1f) {
                        ChatEmojiPanel(
                            recent = recentEmoji,
                            stickers = stickers,
                            stickerUploading = stickerUploading,
                            onPick = { insertEmoji(it) },
                            onSendPack = { sendPack(it) },
                            onAddSticker = {
                                if (!stickerUploading) {
                                    pickSticker.launch(
                                        arrayOf("image/*", "image/gif", "image/png", "image/webp", "image/jpeg"),
                                    )
                                }
                            },
                            onSendSticker = { sendSticker(it) },
                            onDeleteSticker = { deleteSticker(it) },
                            deletingStickerId = deletingStickerId,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        if (t < 0.02f) {
            Box(Modifier.matchParentSize())
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatRow(
    msg: ListenChatMsg,
    self: Boolean,
    pendingSend: Boolean = false,
    read: Boolean,
    readCount: Int = 0,
    readTotal: Int = 0,
    showRead: Boolean = true,
    spunPacks: Set<String>,
    onPackSpun: (String) -> Unit,
    translation: ListenChatTranslateEntry?,
    menuOpen: Boolean,
    onOpenUser: (Long, String, String?) -> Unit,
    onLongPress: () -> Unit,
    onDismissMenu: () -> Unit,
    onCopy: () -> Unit,
    onReply: () -> Unit,
    onTranslate: () -> Unit,
    onSaveSticker: ((String) -> Unit)? = null,
    onHideTranslation: () -> Unit,
) {
    val saveStickerId = remember(msg.text) { listenChatActionStickerId(msg.text) }
    val parsed = remember(msg.text) { parseListenChatText(msg.text) }
    val body = parsed.body.ifBlank { msg.text }
    val pack = remember(body) { parseListenChatPack(body) }
    val stickerId = pack?.takeIf { it.kind == ListenChatPackKind.Sticker }?.value
    val clock = remember(msg.at) { listenChatClockLabel(msg.at) }
    val name = if (self) t("我") else msg.nickname.ifBlank { msg.uid }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (self) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!self) {
            ChatAvatar(msg, onOpenUser)
            Spacer(Modifier.width(8.dp))
        }
        Column(
            horizontalAlignment = if (self) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 280.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (self) Arrangement.End else Arrangement.Start,
            ) {
                Text(
                    text = name,
                    color = MainPalette.Secondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 180.dp),
                )
                if (clock.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    ChatTimeLabel(clock)
                }
                if (self && showRead) {
                    Spacer(Modifier.width(3.dp))
                    TelegramReadMark(sending = pendingSend, read = read)
                    if (readTotal > 1) {
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = "$readCount/$readTotal",
                            color = if (read) MainPalette.Accent else MainPalette.Secondary.copy(alpha = 0.7f),
                            fontSize = 10.sp,
                            modifier = Modifier.semantics {
                                contentDescription = t("已读 %s/%s", readCount, readTotal)
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Box {
                if (stickerId != null) {
                    Column(horizontalAlignment = if (self) Alignment.End else Alignment.Start) {
                        parsed.reply?.let { quote ->
                            Box(
                                Modifier
                                    .clip(ChatBubbleShape)
                                    .background(if (self) MainPalette.Accent.copy(alpha = 0.18f) else MainPalette.Card)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                ChatBubbleReplyQuote(
                                    quote = quote,
                                    self = self,
                                    onClick = { onDismissMenu() },
                                    onLongPress = onLongPress,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        Box(Modifier.size(132.dp)) {
                            ListenChatStickerImage(
                                stickerId = stickerId,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .combinedClickable(
                                        interactionSource = remember(msg.id) { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { onDismissMenu() },
                                        onLongClick = onLongPress,
                                    ),
                            )
                        }
                    }
                } else {
                    Box(
                        Modifier
                            .clip(ChatBubbleShape)
                            .background(if (self) MainPalette.Accent.copy(alpha = 0.18f) else MainPalette.Card)
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onDismissMenu() },
                                onLongClick = onLongPress,
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Column {
                            parsed.reply?.let { quote ->
                                ChatBubbleReplyQuote(
                                    quote = quote,
                                    self = self,
                                    onClick = { onDismissMenu() },
                                    onLongPress = onLongPress,
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                            val graphic = msg.svg
                            if (pack != null) {
                                ChatPackFace(
                                    pack = pack,
                                    spin = msg.id > 0L &&
                                        listenChatPackFresh(msg.at) &&
                                        !spunPacks.contains(listenChatPackClaim(msg, body)),
                                    onSpinStart = { onPackSpun(listenChatPackClaim(msg, body)) },
                                )
                            } else if (!self && !graphic.isNullOrBlank()) {
                                AndroidView(
                                    modifier = Modifier
                                        .width(220.dp)
                                        .aspectRatio(com.kite.zmusic.data.ai.companionSvgAspect(graphic)),
                                    factory = { context ->
                                        android.webkit.WebView(context).apply {
                                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                            settings.javaScriptEnabled = false
                                            settings.allowFileAccess = false
                                            settings.allowContentAccess = false
                                            isVerticalScrollBarEnabled = false
                                            isHorizontalScrollBarEnabled = false
                                            loadDataWithBaseURL(
                                                "https://zmusic.local/",
                                                com.kite.zmusic.data.ai.companionSvgPage(graphic),
                                                "text/html",
                                                "utf-8",
                                                null,
                                            )
                                        }
                                    },
                                    onRelease = { it.destroy() },
                                )
                            }
                            if (body.isNotBlank()) {
                                if (self) {
                                    Text(
                                        text = body,
                                        color = MainPalette.Ink,
                                        fontSize = 14.sp,
                                    )
                                } else {
                                    com.kite.zmusic.ui.ai.AiMarkdown(body)
                                }
                            }
                        }
                    }
                }
                ChatMessageActionPopup(
                    visible = menuOpen,
                    self = self,
                    onDismissRequest = onDismissMenu,
                    onCopy = if (stickerId == null) onCopy else null,
                    onReply = onReply,
                    onTranslate = if (stickerId == null) onTranslate else null,
                    onSaveSticker = saveStickerId?.let { id ->
                        onSaveSticker?.let { save -> { save(id) } }
                    },
                )
            }
            val showTranslation = translation != null &&
                translation.visible &&
                (translation.loading || translation.text.isNotBlank())
            AnimatedVisibility(
                visible = showTranslation,
                enter = fadeIn(tween(160)) + expandVertically(expandFrom = Alignment.Top),
                exit = fadeOut(tween(120)) + shrinkVertically(shrinkTowards = Alignment.Top),
                label = "listenChatTranslation",
            ) {
                ChatTranslationBlock(
                    translation = translation,
                    onHide = onHideTranslation,
                )
            }
        }
        if (self) {
            Spacer(Modifier.width(8.dp))
            ChatAvatar(msg, onOpenUser)
        }
    }
}

@Composable
private fun ChatMessageActionPopup(
    visible: Boolean,
    self: Boolean,
    onDismissRequest: () -> Unit,
    onCopy: (() -> Unit)?,
    onReply: () -> Unit,
    onTranslate: (() -> Unit)?,
    onSaveSticker: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val reveal = remember { Animatable(0f) }
    var hosted by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            hosted = true
            reveal.animateTo(1f, ChatActionInSpec)
        } else if (hosted) {
            reveal.animateTo(0f, ChatActionOutSpec)
            hosted = false
        }
    }
    if (!visible && !hosted) return
    val t = reveal.value.coerceIn(0f, 1f)
    val risePx = with(density) { 8.dp.toPx() }
    Popup(
        alignment = if (self) Alignment.TopEnd else Alignment.TopStart,
        offset = IntOffset(0, with(density) { (-52).dp.roundToPx() }),
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        Box(
            Modifier.graphicsLayer {
                alpha = t
                val s = 0.88f + 0.12f * t
                scaleX = s
                scaleY = s
                translationY = (1f - t) * risePx
                transformOrigin = TransformOrigin(if (self) 1f else 0f, 1f)
            },
        ) {
            ChatMessageActionBar(
                onCopy = onCopy,
                onReply = onReply,
                onTranslate = onTranslate,
                onSaveSticker = onSaveSticker,
            )
        }
    }
}

@Composable
private fun ChatMessageActionBar(
    onCopy: (() -> Unit)?,
    onReply: () -> Unit,
    onTranslate: (() -> Unit)?,
    onSaveSticker: (() -> Unit)? = null,
) {
    val bg = if (MainPalette.isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
    val fg = if (MainPalette.isDark) Color(0xFFF2F2F7) else Color(0xFF2C2C2E)
    val divider = fg.copy(alpha = 0.18f)
    val actions = buildList {
        if (onSaveSticker != null) {
            add(ChatAction(ZIcons.Add, t("添加"), onSaveSticker))
        }
        if (onCopy != null) add(ChatAction(ZIcons.Copy, t("复制"), onCopy))
        add(ChatAction(ZIcons.Reply, t("回复"), onReply))
        if (onTranslate != null) add(ChatAction(ZIcons.Translate, t("翻译"), onTranslate))
    }
    Row(
        Modifier
            .clip(ChatActionPillShape)
            .background(bg)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEachIndexed { index, action ->
            if (index > 0) {
                Box(
                    Modifier
                        .padding(vertical = 8.dp)
                        .width(1.dp)
                        .height(22.dp)
                        .background(divider),
                )
            }
            ChatActionItem(
                icon = action.icon,
                label = action.label,
                fg = fg,
                onClick = action.onClick,
            )
        }
    }
}

private class ChatAction(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
)

@Composable
private fun ChatActionItem(
    icon: ImageVector,
    label: String,
    fg: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(17.dp),
        )
        Text(
            text = label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatQuoteSnippet(
    snippet: String,
    color: Color,
    maxLines: Int,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val stickerId = listenChatQuoteStickerId(snippet)
    if (stickerId != null) {
        Box(
            Modifier
                .padding(top = 3.dp)
                .size(48.dp),
        ) {
            ListenChatStickerImage(
                stickerId = stickerId,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp)),
            )
            if (onClick != null || onLongPress != null) {
                Box(
                    Modifier
                        .matchParentSize()
                        .combinedClickable(
                            interactionSource = remember(stickerId) { MutableInteractionSource() },
                            indication = null,
                            onClick = { onClick?.invoke() },
                            onLongClick = { onLongPress?.invoke() },
                        ),
                )
            }
        }
    } else {
        Text(
            text = snippet.ifBlank { "…" },
            color = color,
            fontSize = 12.sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChatBubbleReplyQuote(
    quote: ListenChatReplyQuote,
    self: Boolean,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val bar = if (self) MainPalette.Accent else MainPalette.Ink.copy(alpha = 0.45f)
    val wash = if (self) {
        MainPalette.Accent.copy(alpha = 0.12f)
    } else {
        MainPalette.Ink.copy(alpha = if (MainPalette.isDark) 0.10f else 0.06f)
    }
    Row(
        Modifier
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(8.dp))
            .background(wash),
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(bar),
        )
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 5.dp),
        ) {
            Text(
                text = quote.nickname.ifBlank { quote.uid },
                color = bar,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ChatQuoteSnippet(
                snippet = quote.snippet,
                color = MainPalette.Secondary,
                maxLines = 2,
                onClick = onClick,
                onLongPress = onLongPress,
            )
        }
    }
}

@Composable
internal fun ChatComposerReplyBar(
    quote: ListenChatReplyQuote,
    onClear: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .height(IntrinsicSize.Min)
            .clip(ChatReplyBarShape)
            .background(
                if (MainPalette.isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7),
            )
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(MainPalette.Accent),
        )
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text(
                text = t("回复 %s", quote.nickname.ifBlank { quote.uid }),
                color = MainPalette.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ChatQuoteSnippet(
                snippet = quote.snippet,
                color = MainPalette.Secondary,
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClear,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = ZIcons.Close,
                contentDescription = t("取消回复"),
                tint = MainPalette.Secondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun ChatTranslationBlock(
    translation: ListenChatTranslateEntry?,
    onHide: () -> Unit,
) {
    if (translation == null) return
    Row(
        Modifier
            .padding(top = 4.dp)
            .widthIn(max = 280.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (translation.loading) {
            ChatTranslatingDots(
                Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        } else {
            Text(
                text = translation.text,
                color = MainPalette.Secondary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onHide,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ZIcons.Close,
                    contentDescription = t("取消翻译"),
                    tint = MainPalette.Secondary.copy(alpha = 0.75f),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ChatTranslatingDots(modifier: Modifier = Modifier) {
    val infinite = rememberInfiniteTransition(label = "chatTranslateDots")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "chatTranslateDotsPhase",
    )
    val dots = ".".repeat((phase.toInt() % 3) + 1)
    Text(
        text = dots,
        color = MainPalette.Secondary.copy(alpha = 0.85f),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier,
    )
}

@Composable
private fun ChatAvatar(
    msg: ListenChatMsg,
    onOpenUser: (Long, String, String?) -> Unit,
) {
    val uid = msg.ncmUserId() ?: 0L
    val avatarTap = rememberUserAvatarTap(
        userId = uid,
        name = msg.nickname,
        avatarUrl = msg.avatarUrl.ifBlank { null },
        onOpenUser = onOpenUser,
    )
    Box(
        Modifier
            .size(32.dp)
            .then(avatarTap.modifier)
            .clip(CircleShape)
            .background(MainPalette.Placeholder)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = avatarTap.open,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (msg.avatarUrl.isNotBlank()) {
            ListenAvatarImage(
                url = msg.avatarUrl,
                name = msg.nickname,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = msg.nickname.trim().take(1).ifBlank { "?" },
                color = MainPalette.Ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun ListenChatMsg.ncmUserId(): Long? =
    uid.trim().toLongOrNull()?.takeIf { it > 0L }

@Composable
internal fun ChatComposerBar(
    draft: TextFieldValue,
    emojiOpen: Boolean,
    focusRequester: FocusRequester,
    onDraftChange: (TextFieldValue) -> Unit,
    onToggleEmoji: () -> Unit,
    onSend: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 40.dp)
                .clip(ChatComposerShape)
                .background(MainPalette.Placeholder)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val composerStyle = TextStyle(
                color = MainPalette.Ink,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.None,
                ),
            )
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocusChange(it.isFocused) },
                textStyle = composerStyle,
                cursorBrush = SolidColor(MainPalette.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                maxLines = 4,
                decorationBox = { inner ->
                    Box(
                        Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (draft.text.isEmpty()) {
                            Text(
                                text = t("发条消息…"),
                                style = composerStyle.copy(color = MainPalette.Hint),
                            )
                        }
                        inner()
                    }
                },
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (emojiOpen) MainPalette.Accent.copy(alpha = 0.16f) else MainPalette.Placeholder)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggleEmoji,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = ZIcons.Emoji,
                contentDescription = t("表情"),
                tint = if (emojiOpen) MainPalette.Accent else MainPalette.Secondary,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(MainPalette.Accent)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onSend,
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = t("发送"),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun TelegramReadMark(sending: Boolean, read: Boolean) {
    if (sending) {
        TelegramSendingClock()
        return
    }
    val readT by animateFloatAsState(
        targetValue = if (read) 1f else 0f,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "tgRead",
    )
    val unread = MainPalette.Secondary.copy(alpha = 0.55f)
    val readColor = MainPalette.Accent
    Canvas(
        Modifier
            .size(width = 15.dp, height = 10.dp)
            .semantics { contentDescription = if (read) t("已读") else t("发送中") },
    ) {
        val color = lerp(unread, readColor, readT)
        val gap = 4.4.dp.toPx()
        drawTgTick(color, dx = 0f)
        if (readT > 0.01f) {
            drawTgTick(
                color.copy(alpha = color.alpha * readT),
                dx = gap * readT,
            )
        }
    }
}

@Composable
private fun TelegramSendingClock() {
    val spin by rememberInfiniteTransition(label = "tgSend").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "tgSendSpin",
    )
    val color = MainPalette.Secondary.copy(alpha = 0.55f)
    Canvas(
        Modifier
            .size(10.dp)
            .semantics { contentDescription = t("发送中") },
    ) {
        rotate(spin, center) {
            drawArc(
                color = color,
                startAngle = -40f,
                sweepAngle = 270f,
                useCenter = false,
                style = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTgTick(color: Color, dx: Float) {
    val stroke = Stroke(
        width = 1.15.dp.toPx(),
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val path = Path().apply {
        moveTo(dx + 0.4.dp.toPx(), size.height * 0.58f)
        lineTo(dx + 3.1.dp.toPx(), size.height * 0.84f)
        lineTo(dx + 8.4.dp.toPx(), size.height * 0.22f)
    }
    drawPath(path, color, style = stroke)
}

@Composable
private fun ChatTimeLabel(text: String) {
    Text(
        text = text,
        color = MainPalette.Secondary.copy(alpha = 0.72f),
        fontSize = 10.sp,
        maxLines = 1,
    )
}

private fun listenChatPackClaim(msg: ListenChatMsg, body: String): String =
    "${msg.uid.trim()}|${msg.at}|$body"

private fun listenChatPackFresh(atMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
    if (atMs <= 0L) return false
    val age = nowMs - atMs
    return age in -3_000L..2_000L
}

@Composable
private fun ChatPackFace(
    pack: com.kite.zmusic.listen.ListenChatPack,
    spin: Boolean,
    onSpinStart: () -> Unit,
) {
    var spinning by remember(pack) { mutableStateOf(spin) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        ListenChatPackArt(
            pack = pack,
            play = spinning,
            onPlayStart = onSpinStart,
            onFinished = { spinning = false },
        )
        if (spinning) {
            Spacer(Modifier.height(2.dp))
        } else {
            Text(
                text = listenChatPackCaption(pack),
                color = MainPalette.Secondary,
                fontSize = 11.sp,
            )
        }
    }
}

private val ChatQuickEmojis = listOf(
    "😀", "😁", "😂", "🤣", "😊", "😍", "🥰", "😘", "😜", "🤪",
    "🤗", "🤔", "🙄", "😴", "🥺", "😢", "😭", "😤", "😡", "🤯",
    "😳", "😇", "😎", "🤩", "🥳", "🤤", "😷", "🤒", "🤡", "👻",
    "👍", "👎", "👌", "✌️", "🤞", "🤟", "🤘", "👏", "🙌", "🤝",
    "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "💔", "💕", "💯",
    "🔥", "⭐", "✨", "🎉", "🎵", "🎶", "🎧", "🎤", "🎸", "💃",
    "🫶", "👀", "💪", "🙏", "🌸", "🍀", "🌙", "☀️", "🌈", "☕",
)

@Composable
internal fun ChatEmojiPanel(
    recent: List<String>,
    stickers: List<ListenSticker>,
    stickerUploading: Boolean,
    onPick: (String) -> Unit,
    onSendPack: (ListenChatPackKind) -> Unit,
    onAddSticker: () -> Unit,
    onSendSticker: (String) -> Unit,
    onDeleteSticker: (String) -> Unit,
    modifier: Modifier = Modifier,
    deletingStickerId: String? = null,
) {
    val glyphs = remember(recent) {
        (recent + ChatQuickEmojis).distinct()
    }
    val pagerState = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    var armedStickerId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pagerState.currentPage) { armedStickerId = null }
    LaunchedEffect(stickers) {
        val armed = armedStickerId
        if (armed != null && stickers.none { it.id == armed }) armedStickerId = null
    }
    BackHandler(enabled = armedStickerId != null) { armedStickerId = null }
    Column(
        modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { armedStickerId = null },
            ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChatEmojiTabChip(
                label = t("表情"),
                selected = pagerState.currentPage == 0,
                onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
            )
            ChatEmojiTabChip(
                label = t("表情包"),
                selected = pagerState.currentPage == 1,
                onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
            )
        }
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(pagerState) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        var total = 0f
                        var horizontal = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val dx = change.position.x - change.previousPosition.x
                            if (!horizontal) {
                                val moved = abs(change.position.x - down.position.x)
                                val movedY = abs(change.position.y - down.position.y)
                                if (moved > slop && moved > movedY) {
                                    horizontal = true
                                } else if (movedY > slop) {
                                    break
                                }
                            }
                            if (horizontal) {
                                change.consume()
                                total += dx
                                pagerState.dispatchRawDelta(-dx)
                            }
                            if (!change.pressed) {
                                if (horizontal) {
                                    val target = when {
                                        pagerState.currentPageOffsetFraction > 0.18f ->
                                            pagerState.currentPage + 1
                                        pagerState.currentPageOffsetFraction < -0.18f ->
                                            pagerState.currentPage - 1
                                        abs(total) > 72f && pagerState.currentPageOffsetFraction == 0f ->
                                            pagerState.currentPage + if (total < 0f) 1 else -1
                                        else -> pagerState.currentPage
                                    }.coerceIn(0, 1)
                                    scope.launch { pagerState.animateScrollToPage(target) }
                                }
                                break
                            }
                        }
                    }
                },
        ) { page ->
            when (page) {
                0 -> LazyVerticalGrid(
                    columns = GridCells.Fixed(8),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(glyphs, key = { it }) { emoji ->
                        Box(
                            Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(
                                    interactionSource = remember(emoji) { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onPick(emoji) },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = emoji, fontSize = 22.sp)
                        }
                    }
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 88.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "add") {
                        ChatStickerAddTile(
                            uploading = stickerUploading,
                            onClick = {
                                armedStickerId = null
                                onAddSticker()
                            },
                            modifier = stickerGridMotion(),
                        )
                    }
                    items(stickers, key = { it.id }) { sticker ->
                        ChatStickerCell(
                            sticker = sticker,
                            deleteArmed = armedStickerId == sticker.id,
                            deleting = deletingStickerId == sticker.id,
                            onClick = {
                                armedStickerId = null
                                onSendSticker(sticker.id)
                            },
                            onLongPress = { armedStickerId = sticker.id },
                            onDismissDelete = { if (armedStickerId == sticker.id) armedStickerId = null },
                            onConfirmDelete = { onDeleteSticker(sticker.id) },
                            modifier = stickerGridMotion(),
                        )
                    }
                    item(key = "dice") {
                        ChatPackTile(
                            kind = ListenChatPackKind.Dice,
                            title = t("骰子"),
                            onClick = {
                                armedStickerId = null
                                onSendPack(ListenChatPackKind.Dice)
                            },
                            modifier = stickerGridMotion(),
                        )
                    }
                    item(key = "rps") {
                        ChatPackTile(
                            kind = ListenChatPackKind.Rps,
                            title = t("猜拳"),
                            onClick = {
                                armedStickerId = null
                                onSendPack(ListenChatPackKind.Rps)
                            },
                            modifier = stickerGridMotion(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatEmojiTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) MainPalette.Accent.copy(alpha = 0.16f) else MainPalette.Card)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) MainPalette.Accent else MainPalette.Secondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun ChatPackTile(
    kind: ListenChatPackKind,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MainPalette.Card)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ListenChatPackArt(
            pack = com.kite.zmusic.listen.ListenChatPack(kind, if (kind == ListenChatPackKind.Dice) "6" else "rock"),
            play = false,
            preview = true,
            size = 56.dp,
        )
        Text(
            text = title,
            color = MainPalette.Secondary,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun ChatStickerAddTile(
    uploading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MainPalette.Card)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !uploading,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            if (uploading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = MainPalette.Accent,
                )
            } else {
                Icon(
                    imageVector = ZIcons.Add,
                    contentDescription = t("添加表情包"),
                    tint = MainPalette.Accent,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Text(
            text = t("添加表情包"),
            color = MainPalette.Secondary,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun LazyGridItemScope.stickerGridMotion(): Modifier = Modifier.animateItem(
    fadeInSpec = tween(200, easing = FastOutSlowInEasing),
    placementSpec = tween<IntOffset>(240, easing = FastOutSlowInEasing),
    fadeOutSpec = tween(180, easing = FastOutSlowInEasing),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatStickerCell(
    sticker: ListenSticker,
    deleteArmed: Boolean,
    deleting: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val reveal = remember { Animatable(0f) }
    var hosted by remember { mutableStateOf(false) }
    LaunchedEffect(deleteArmed) {
        if (deleteArmed) {
            hosted = true
            reveal.animateTo(1f, ChatActionInSpec)
        } else if (hosted) {
            reveal.animateTo(0f, ChatActionOutSpec)
            hosted = false
        }
    }
    val t = reveal.value.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(76.dp),
        contentAlignment = Alignment.Center,
    ) {
        ListenChatStickerImage(
            stickerId = sticker.id,
            modifier = Modifier
                .size(64.dp)
                .graphicsLayer {
                    val s = 1f - 0.04f * t
                    scaleX = s
                    scaleY = s
                },
        )
        Box(
            Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(14.dp))
                .combinedClickable(
                    interactionSource = remember(sticker.id) { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPress()
                    },
                ),
        )
        if (hosted) {
            val rise = with(LocalDensity.current) { 6.dp.toPx() }
            val bg = if (MainPalette.isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
            val fg = if (MainPalette.isDark) Color(0xFFF2F2F7) else Color(0xFF2C2C2E)
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = t
                        val s = 0.9f + 0.1f * t
                        scaleX = s
                        scaleY = s
                        translationY = (1f - t) * rise
                        transformOrigin = TransformOrigin.Center
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.34f))
                        .clickable(
                            interactionSource = remember(sticker.id, "dismiss") { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismissDelete,
                        ),
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(bg)
                        .clickable(
                            interactionSource = remember(sticker.id, "delete") { MutableInteractionSource() },
                            indication = null,
                            enabled = !deleting,
                            onClick = onConfirmDelete,
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (deleting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = fg,
                        )
                    } else {
                        Text(
                            text = t("删除"),
                            color = fg,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

private class ListenStickerTooLarge : RuntimeException()

private fun readListenStickerBytes(context: Context, uri: Uri): ByteArray {
    val input = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("sticker")
    input.use { stream ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            total += n
            if (total > ListenStickerMaxBytes) throw ListenStickerTooLarge()
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

private fun mergeListenStickers(local: List<ListenSticker>, remote: List<ListenSticker>): List<ListenSticker> {
    val remoteIds = remote.map { it.id }.toSet()
    return local.filter { it.id !in remoteIds } + remote
}

internal fun listenStickerSaveNotice(err: Throwable): String {
    val code = (err as? WorkshopApiError.Message)?.message.orEmpty()
    return when {
        err is WorkshopApiError.RateLimited || code == "rate_limited" -> t("请求太频繁，稍后再试")
        code == "quota" -> t("表情包已满")
        err is WorkshopApiError.Missing || code == "missing" -> t("这个表情包已经找不到了")
        else -> t("添加失败")
    }
}

internal fun listenStickerDeleteNotice(err: Throwable): String {
    val code = (err as? WorkshopApiError.Message)?.message.orEmpty()
    return when {
        err is WorkshopApiError.RateLimited || code == "rate_limited" -> t("请求太频繁，稍后再试")
        code == "forbidden" -> t("不能删除这个表情包")
        else -> t("删除失败")
    }
}

private fun listenStickerFailureNotice(err: Throwable): String {
    val code = (err as? WorkshopApiError.Message)?.message.orEmpty()
    return when {
        err is WorkshopApiError.RateLimited || code == "rate_limited" -> t("请求太频繁，稍后再试")
        code == "too_large" -> t("图片不能超过 4MB")
        code == "bad_image" -> t("不支持的图片")
        code == "quota" -> t("表情包已满")
        else -> t("表情包上传失败")
    }
}

@Composable
private fun ChatHeaderArrowButton(
    expandT: Float,
    onClick: () -> Unit,
) {
    NowPlayingDismissIconButton(
        onClick = onClick,
        modifier = Modifier.graphicsLayer { rotationZ = expandT * 180f },
        chromeBackground = false,
        tint = MainPalette.Ink,
        pointingUp = true,
    )
}
