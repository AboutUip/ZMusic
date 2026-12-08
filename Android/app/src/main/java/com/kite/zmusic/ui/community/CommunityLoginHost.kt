package com.kite.zmusic.ui.community

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.AppMode
import com.kite.zmusic.data.CommunityLoginConfig
import com.kite.zmusic.data.CommunityLoginPreview
import com.kite.zmusic.data.NcmPodcastParse
import com.kite.zmusic.data.ZMusicListenLink
import com.kite.zmusic.data.ZMusicProgramLink
import com.kite.zmusic.data.ZMusicSongLink
import com.kite.zmusic.data.toTrackRow
import com.kite.zmusic.ui.common.GlassAlertDialog
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.common.QrScannerOverlay
import com.kite.zmusic.ui.common.UrlImage
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.main.MainPalette
import com.kite.zmusic.ui.notice.showIslandNotice
import com.kite.zmusic.ui.player.PlayerDisplayQr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.kite.zmusic.i18n.t

private sealed class CommunityLoginPhase {
    data object Hidden : CommunityLoginPhase()
    data object Scanner : CommunityLoginPhase()
    data object Loading : CommunityLoginPhase()
    data class Authorize(val preview: CommunityLoginPreview) : CommunityLoginPhase()
}

private data class PendingSongScan(
    val songId: Long,
    val title: String,
    val artists: String,
)

private data class PendingProgramScan(
    val programId: Long,
    val title: String,
    val subtitle: String,
)

private val qrPlayScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

class CommunityQrOpener(
    val openScanner: () -> Unit,
    val openLogin: () -> Unit,
)

@Composable
fun rememberCommunityLoginOpener(
    onPlaySong: ((Long) -> Unit)? = null,
): CommunityQrOpener {
    val context = LocalContext.current
    val app = context.applicationContext as ZMusicApplication
    val scope = rememberCoroutineScope()
    val playSong = rememberUpdatedState(onPlaySong)
    var phase by remember { mutableStateOf<CommunityLoginPhase>(CommunityLoginPhase.Hidden) }
    var busy by remember { mutableStateOf(false) }
    var previewJob by remember { mutableStateOf<Job?>(null) }
    var pendingSong by remember { mutableStateOf<PendingSongScan?>(null) }
    var pendingProgram by remember { mutableStateOf<PendingProgramScan?>(null) }
    var pendingListenId by remember { mutableStateOf<String?>(null) }
    var pendingListenNeedLogin by remember { mutableStateOf(false) }
    var queuedQr by remember { mutableStateOf<String?>(null) }

    fun toast(msg: String) = context.showIslandNotice(msg)

    fun looksLikeKnownQr(raw: String): Boolean =
        ZMusicListenLink.parse(raw) != null ||
            ZMusicProgramLink.parse(raw) != null ||
            ZMusicSongLink.parse(raw) != null ||
            CommunityLoginConfig.parseQr(raw) != null

    fun hideScannerWindow() {
        if (phase is CommunityLoginPhase.Scanner) {
            phase = CommunityLoginPhase.Hidden
        }
    }

    fun closeScanner() {
        queuedQr = null
        hideScannerWindow()
    }

    fun handleQr(raw: String): Boolean {
        val listenId = ZMusicListenLink.parse(raw)
        if (listenId != null) {
            previewJob?.cancel()
            phase = CommunityLoginPhase.Hidden
            val current = app.listenTogether.ui.value
            if (current.inRoom && current.room?.id == listenId) {
                toast(t("你已经在这间一起听"))
                return true
            }
            if (!app.workshopAuthStore.hasToken()) {
                app.listenTogether.rememberPendingJoin(listenId)
                pendingListenId = listenId
                pendingListenNeedLogin = true
            } else {
                pendingListenId = listenId
                pendingListenNeedLogin = false
            }
            return true
        }
        val programId = ZMusicProgramLink.parse(raw)
        if (programId != null) {
            previewJob?.cancel()
            phase = CommunityLoginPhase.Hidden
            pendingProgram = PendingProgramScan(programId, t("这期播客"), "")
            previewJob = scope.launch {
                val episode = loadScannedProgram(app, programId)
                if (!isActive) return@launch
                if (pendingProgram?.programId != programId) return@launch
                val showName = episode?.podcastName?.trim().orEmpty().ifBlank {
                    episode?.djName?.trim().orEmpty()
                }
                pendingProgram = PendingProgramScan(
                    programId = programId,
                    title = episode?.name?.trim()?.ifBlank { null } ?: t("这期播客"),
                    subtitle = showName,
                )
            }
            return true
        }
        val songId = ZMusicSongLink.parse(raw)
        if (songId != null) {
            previewJob?.cancel()
            phase = CommunityLoginPhase.Hidden
            pendingSong = PendingSongScan(songId, t("这首歌"), "")
            previewJob = scope.launch {
                val cookie = app.sessionRepository.session.value?.cookie.orEmpty()
                val track = withContext(Dispatchers.IO) {
                    runCatching { app.songRepository.trackById(songId, cookie) }.getOrNull()
                }
                if (!isActive) return@launch
                if (pendingSong?.songId != songId) return@launch
                pendingSong = PendingSongScan(
                    songId = songId,
                    title = track?.name?.trim()?.ifBlank { null } ?: t("这首歌"),
                    artists = track?.artists?.trim().orEmpty(),
                )
            }
            return true
        }
        val sid = CommunityLoginConfig.parseQr(raw)
        if (sid == null) {
            return false
        }
        previewJob?.cancel()
        phase = CommunityLoginPhase.Loading
        previewJob = scope.launch {
            val result = runCatching { app.communityLoginRepository.preview(sid) }
            if (!isActive) return@launch
            result.fold(
                onSuccess = { phase = CommunityLoginPhase.Authorize(it) },
                onFailure = { e ->
                    toast(e.message?.takeIf { it.isNotBlank() } ?: t("无法读取当前账号"))
                    phase = CommunityLoginPhase.Hidden
                },
            )
        }
        return true
    }

    LaunchedEffect(queuedQr) {
        val raw = queuedQr ?: return@LaunchedEffect
        if (phase is CommunityLoginPhase.Scanner) {
            phase = CommunityLoginPhase.Hidden
        }
        withFrameNanos { }
        withFrameNanos { }
        delay(160)
        if (!isActive || queuedQr != raw) return@LaunchedEffect
        queuedQr = null
        handleQr(raw)
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                PlayerDisplayQr.decodeUri(context, uri)
            }
            if (text.isNullOrBlank()) {
                toast(t("未识别到二维码，请换一张更清晰的图片"))
                return@launch
            }
            if (!looksLikeKnownQr(text)) {
                toast(t("无法识别该二维码"))
                return@launch
            }
            if (phase is CommunityLoginPhase.Scanner) {
                queuedQr = text
            } else {
                handleQr(text)
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            phase = CommunityLoginPhase.Scanner
        } else {
            toast(t("没有相机权限，已改为从相册选取"))
            galleryLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }
    }

    fun openScanner() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            phase = CommunityLoginPhase.Scanner
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun openLogin() {
        previewJob?.cancel()
        phase = CommunityLoginPhase.Loading
        previewJob = scope.launch {
            val result = runCatching { app.communityLoginRepository.previewSelf() }
            if (!isActive) return@launch
            result.fold(
                onSuccess = { phase = CommunityLoginPhase.Authorize(it) },
                onFailure = { e ->
                    toast(e.message?.takeIf { it.isNotBlank() } ?: t("无法读取当前账号"))
                    phase = CommunityLoginPhase.Hidden
                },
            )
        }
    }

    if (phase is CommunityLoginPhase.Scanner) {
        PluginSurfaceSlot(id = "component/community.scanner", modifier = Modifier.fillMaxSize()) {
        Dialog(
            onDismissRequest = { hideScannerWindow() },
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            QrScannerOverlay(
                title = t("扫描二维码"),
                subtitle = t("对准分享海报或一起听邀请，也可从相册选取"),
                onDetected = { raw ->
                    if (!looksLikeKnownQr(raw)) return@QrScannerOverlay false
                    queuedQr = raw
                    true
                },
                onOpenGallery = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onClose = { closeScanner() },
            )
        }
        }
    }

    val overlayPhase = phase
    if (overlayPhase is CommunityLoginPhase.Loading || overlayPhase is CommunityLoginPhase.Authorize) {
        Dialog(
            onDismissRequest = {
                if (!busy) {
                    previewJob?.cancel()
                    phase = CommunityLoginPhase.Hidden
                }
            },
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            CommunityAuthorizeLayer(
                phase = overlayPhase,
                busy = busy,
                onDismiss = {
                    if (!busy) {
                        previewJob?.cancel()
                        phase = CommunityLoginPhase.Hidden
                    }
                },
                onAllow = {
                    val preview = (phase as? CommunityLoginPhase.Authorize)?.preview
                        ?: return@CommunityAuthorizeLayer
                    if (busy) return@CommunityAuthorizeLayer
                    busy = true
                    scope.launch {
                        val result = runCatching {
                            if (preview.direct) {
                                app.communityLoginRepository.grant(preview)
                            } else {
                                app.communityLoginRepository.allow(preview)
                            }
                        }
                        busy = false
                        result.fold(
                            onSuccess = { ack ->
                                when {
                                    ack.ok -> {
                                        toast(
                                            if (!ack.appToken.isNullOrBlank()) {
                                                if (app.listenTogether.ui.value.pendingJoinId != null) {
                                                    t("已登录，正在加入一起听")
                                                } else if (preview.direct) {
                                                    t("已登录社区")
                                                } else {
                                                    t("已确认，创意工坊可用")
                                                }
                                            } else t("已授权"),
                                        )
                                        phase = CommunityLoginPhase.Hidden
                                    }
                                    ack.status == "forbidden" && preview.direct ->
                                        toast(t("授权未通过，请稍后再试"))
                                    ack.status == "forbidden" ->
                                        toast(t("授权未通过，请刷新社区页二维码后再扫"))
                                    ack.status == "expired" ->
                                        toast(t("二维码已过期，请刷新后再扫"))
                                    ack.status == "denied" -> toast(t("该次授权已结束"))
                                    ack.status == "consumed" -> toast(t("该二维码已经用过"))
                                    ack.status == "missing" ->
                                        toast(t("二维码已失效，请刷新后再扫"))
                                    else -> toast(
                                        if (ack.status.isBlank()) t("授权未完成")
                                        else t("授权未完成（%s）", ack.status),
                                    )
                                }
                                if (!ack.ok && ack.status != "forbidden") {
                                    phase = CommunityLoginPhase.Hidden
                                }
                            },
                            onFailure = {
                                toast(t("网络出错，请稍后重试"))
                            },
                        )
                    }
                },
                onDeny = {
                    val preview = (phase as? CommunityLoginPhase.Authorize)?.preview
                        ?: return@CommunityAuthorizeLayer
                    if (busy) return@CommunityAuthorizeLayer
                    if (preview.direct) {
                        phase = CommunityLoginPhase.Hidden
                        return@CommunityAuthorizeLayer
                    }
                    busy = true
                    scope.launch {
                        val result = runCatching { app.communityLoginRepository.deny(preview.sid) }
                        busy = false
                        result.fold(
                            onSuccess = {
                                toast(t("已拒绝授权"))
                                phase = CommunityLoginPhase.Hidden
                            },
                            onFailure = {
                                toast(t("网络出错，请稍后重试"))
                            },
                        )
                    }
                },
            )
        }
    }

    pendingSong?.let { pending ->
        val message = buildString {
            append("「${pending.title}」")
            if (pending.artists.isNotBlank()) {
                append("\n")
                append(pending.artists)
            }
        }
        GlassAlertDialog(
            title = t("播放这首歌？"),
            message = message,
            confirmLabel = t("播放"),
            onConfirm = {
                val id = pending.songId
                pendingSong = null
                val play = playSong.value
                if (app.appModeStore.current() == AppMode.Music && play != null) {
                    play(id)
                } else {
                    qrPlayScope.launch { playScannedSong(app, id) }
                }
            },
            onDismiss = { pendingSong = null },
        )
    }

    pendingProgram?.let { pending ->
        val message = buildString {
            append("「${pending.title}」")
            if (pending.subtitle.isNotBlank()) {
                append("\n")
                append(pending.subtitle)
            }
        }
        GlassAlertDialog(
            title = t("播放这期播客？"),
            message = message,
            confirmLabel = t("播放"),
            onConfirm = {
                val id = pending.programId
                pendingProgram = null
                qrPlayScope.launch { playScannedProgram(app, id) }
            },
            onDismiss = { pendingProgram = null },
        )
    }

    pendingListenId?.let { roomId ->
        if (pendingListenNeedLogin) {
            GlassAlertDialog(
                title = t("请先授权登录社区"),
                message = t("加入一起听需要先授权登录社区。点一次即可，之后会一直记住。"),
                confirmLabel = t("授权登录"),
                onConfirm = {
                    pendingListenNeedLogin = false
                    pendingListenId = null
                    openLogin()
                },
                onDismiss = {
                    pendingListenNeedLogin = false
                    pendingListenId = null
                    app.listenTogether.clearPendingJoin()
                },
            )
        } else {
            GlassAlertDialog(
                title = t("加入一起听？"),
                message = t("加入后会同步播放、暂停和切歌，进度按各自时钟对齐。"),
                confirmLabel = t("加入"),
                onConfirm = {
                    pendingListenId = null
                    scope.launch {
                        val ok = app.listenTogether.join(roomId)
                        if (!ok && !app.workshopAuthStore.hasToken()) {
                            toast(t("请先授权登录社区"))
                            openLogin()
                        }
                    }
                },
                onDismiss = { pendingListenId = null },
            )
        }
    }

    return CommunityQrOpener(
        openScanner = { openScanner() },
        openLogin = { openLogin() },
    )
}

@Composable
private fun CommunityAuthorizeLayer(
    phase: CommunityLoginPhase,
    busy: Boolean,
    onDismiss: () -> Unit,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        t.snapTo(0f)
        t.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
    }
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = t.value }
            .background(MainPalette.Page.copy(alpha = 0.94f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
                .graphicsLayer {
                    val p = t.value
                    translationY = 28.dp.toPx() * (1f - p)
                    scaleX = 0.96f + 0.04f * p
                    scaleY = scaleX
                }
                .clip(RoundedCornerShape(22.dp))
                .background(MainPalette.Surface)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (phase) {
                is CommunityLoginPhase.Loading -> {
                    PluginSurfaceSlot(id = "component/community.loading", modifier = Modifier.fillMaxWidth()) {
                    CircularProgressIndicator(
                        color = MainPalette.Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(28.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = t("正在读取账号…"),
                        style = TextStyle(color = MainPalette.Secondary, fontSize = 14.sp),
                    )
                    }
                }
                is CommunityLoginPhase.Authorize -> {
                    PluginSurfaceSlot(id = "component/community.authorize", modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = CommunityLoginConfig.DISPLAY_NAME,
                        style = TextStyle(
                            color = MainPalette.Ink,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.2).sp,
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (phase.preview.direct) {
                            t("授权后，社区会记住这个网易云账号。创意工坊、一起听和二楼都会用这份登录，更新应用也不会掉。")
                        } else {
                            t("将允许该社区识别你的网易云账号，并读取昵称、头像")
                        },
                        style = TextStyle(
                            color = MainPalette.Secondary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center,
                        ),
                    )
                    Spacer(Modifier.height(22.dp))
                    Box(
                        Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(MainPalette.Card),
                    ) {
                        UrlImage(
                            url = phase.preview.avatarUrl,
                            contentDescription = phase.preview.nickname,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = phase.preview.nickname.ifBlank { t("未命名") },
                        style = TextStyle(
                            color = MainPalette.Ink,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(22.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AuthTextButton(
                            text = if (phase.preview.direct) t("取消") else t("拒绝"),
                            filled = false,
                            enabled = !busy,
                            onClick = onDeny,
                            modifier = Modifier.weight(1f),
                        )
                        AuthTextButton(
                            text = if (busy) t("提交中") else if (phase.preview.direct) t("授权") else t("允许"),
                            filled = true,
                            enabled = !busy,
                            onClick = onAllow,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun AuthTextButton(
    text: String,
    filled: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(if (filled) MainPalette.Accent else MainPalette.Card)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = if (filled) androidx.compose.ui.graphics.Color.White else MainPalette.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

@Composable
fun HomeCommunityScanButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = ZIcons.QrScan,
            contentDescription = t("扫描"),
            tint = MainPalette.Ink,
            modifier = Modifier.size(22.dp),
        )
    }
}

private fun alignPlaybackMode(app: ZMusicApplication, mode: AppMode) {
    if (app.appModeStore.current() == mode) return
    app.modePlayback.switchTo(mode)
    app.appModeStore.set(mode)
}

private suspend fun loadScannedProgram(app: ZMusicApplication, programId: Long) =
    withContext(Dispatchers.IO) {
        val cookie = app.sessionRepository.session.value?.cookie.orEmpty()
        if (cookie.isBlank() || programId <= 0L) return@withContext null
        runCatching {
            NcmPodcastParse.episodes(app.podcastClient.djProgramDetail(cookie, programId)).firstOrNull()
        }.getOrNull()
    }

private suspend fun playScannedSong(app: ZMusicApplication, songId: Long) {
    val cookie = app.sessionRepository.session.value?.cookie.orEmpty()
    val track = withContext(Dispatchers.IO) {
        runCatching { app.songRepository.trackById(songId, cookie) }.getOrNull()
    }
    if (track == null || track.id <= 0L) {
        app.showIslandNotice(t("暂时无法播放"))
        return
    }
    alignPlaybackMode(app, AppMode.Music)
    app.playbackBridge.playInsertAfterCurrent(track)
    app.playbackBridge.requestOpenPlayer()
}

private suspend fun playScannedProgram(app: ZMusicApplication, programId: Long) {
    val episode = loadScannedProgram(app, programId)
    if (episode == null || episode.trackId <= 0L) {
        app.showIslandNotice(t("暂时无法播放"))
        return
    }
    app.podcastPlayMemory.remember(listOf(episode))
    alignPlaybackMode(app, AppMode.Podcast)
    app.playbackBridge.playQueue(
        listOf(episode.toTrackRow()),
        0,
        episode.podcastId.takeIf { it > 0L },
        episode.podcastName.takeIf { it.isNotBlank() },
    )
    app.playbackBridge.requestOpenPlayer()
}
