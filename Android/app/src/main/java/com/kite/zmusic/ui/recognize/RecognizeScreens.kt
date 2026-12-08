package com.kite.zmusic.ui.recognize

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.i18n.t
import com.kite.zmusic.recognize.RecognizeOrigin
import com.kite.zmusic.recognize.RecognizePhase
import com.kite.zmusic.recognize.SongRecognizeCenter
import com.kite.zmusic.ui.common.rememberUrlImageBitmap
import com.kite.zmusic.ui.icons.ZIcons
import com.kite.zmusic.ui.plugin.PluginRowSlots
import com.kite.zmusic.ui.plugin.PluginSurfaceSlot
import com.kite.zmusic.ui.theme.MainPalette

@Composable
internal fun HumRecognizeScreen(
    contentBottomInset: Dp,
    onBack: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val center = app.songRecognize
    DisposableEffect(center) {
        onDispose {
            if (center.origin == RecognizeOrigin.Hum && center.busy) center.cancel()
        }
    }
    PluginSurfaceSlot(id = "route/hum-recognize", modifier = Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MainPalette.Page)
            .statusBarsPadding()
            .padding(bottom = contentBottomInset),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            center.cancel()
                            onBack()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ZIcons.ChevronLeft, contentDescription = t("返回"), tint = MainPalette.Ink)
            }
            Text(
                text = t("哼歌识曲"),
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val holding = center.phase == RecognizePhase.Humming
            val guessing = center.phase == RecognizePhase.Matching &&
                center.origin == RecognizeOrigin.Hum
            Box(
                Modifier
                    .size(168.dp)
                    .clip(CircleShape)
                    .background(if (holding) MainPalette.Accent else MainPalette.Card)
                    .pointerInput(center) {
                        awaitEachGesture {
                            awaitFirstDown()
                            center.beginHum()
                            try {
                                waitForUpOrCancellation()
                            } finally {
                                center.endHum()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ZIcons.Artist,
                    contentDescription = t("按住哼唱"),
                    tint = if (holding) Color.White else MainPalette.Ink,
                    modifier = Modifier.size(64.dp),
                )
            }
            Spacer(Modifier.height(28.dp))
            Text(
                text = when {
                    guessing -> t("正在猜")
                    holding -> t("松手结束")
                    center.hint == "short" -> t("再哼长一点")
                    center.hint == "empty" -> t("没认出，再试一次")
                    center.hint == "fail" -> t("这次没听成")
                    else -> t("按住哼唱")
                },
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = t("哼旋律就好，不用对着伴奏"),
                style = TextStyle(color = MainPalette.Hint, fontSize = 14.sp),
            )
        }
    }
    }
}

@Composable
internal fun RecognizeResultsScreen(
    contentBottomInset: Dp,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackRow>, Int, Long?, String?) -> Unit,
) {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val tracks = app.songRecognize.tracks
    PluginSurfaceSlot(id = "route/recognize-results", modifier = Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MainPalette.Page)
            .statusBarsPadding()
            .padding(bottom = contentBottomInset),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onBack,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ZIcons.ChevronLeft, contentDescription = t("返回"), tint = MainPalette.Ink)
            }
            Text(
                text = t("可能是这些"),
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tracks.forEachIndexed { index, track ->
                RecognizeHitRow(track) {
                    onPlayTracks(tracks, index, null, null)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    }
}

@Composable
private fun RecognizeHitRow(track: TrackRow, onClick: () -> Unit) {
    val cover = rememberUrlImageBitmap(track.coverUrl, maxPx = 128)
    PluginRowSlots(
        templateId = "row/recognize-hit",
        instanceId = "row/recognize-hit/recognize/${track.id}",
        modifier = Modifier.fillMaxWidth(),
    ) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MainPalette.Card)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MainPalette.Placeholder),
            contentAlignment = Alignment.Center,
        ) {
            if (cover != null) {
                Image(
                    bitmap = cover,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Icon(ZIcons.MusicNote, contentDescription = null, tint = MainPalette.Hint)
            }
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                text = track.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = MainPalette.Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
            Text(
                text = track.artists,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = MainPalette.Secondary, fontSize = 13.sp),
            )
        }
    }
    }
}
