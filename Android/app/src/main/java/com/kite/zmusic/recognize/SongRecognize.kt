package com.kite.zmusic.recognize

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.data.parseAudioMatch
import com.kite.zmusic.i18n.t
import com.kite.zmusic.overlay.RecognizeOverlayWindow
import com.kite.zmusic.ui.notice.showIslandNotice
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class RecognizeOrigin {
    None,
    Hum,
    Ambient,
}

enum class RecognizePhase {
    Idle,
    Humming,
    Listening,
    Matching,
}

/**
 * 哼歌和听环境音共用一次录音。指纹在本机算出，曲目仍问 /audio/match。
 * 同时只跑一条；开始前先停掉本机正在放的声音。
 */
class SongRecognizeCenter(
    private val app: ZMusicApplication,
) {
    var phase by mutableStateOf(RecognizePhase.Idle)
        private set
    var origin by mutableStateOf(RecognizeOrigin.None)
        private set
    var hint by mutableStateOf("")
        private set
    var tracks by mutableStateOf<List<TrackRow>>(emptyList())
        private set
    var resultsToken by mutableIntStateOf(0)
        private set
    var listenSeconds by mutableIntStateOf(6)
    var elapsedMs by mutableIntStateOf(0)
        private set
    var windowOpen by mutableStateOf(false)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val release = AtomicBoolean(false)
    private val abort = AtomicBoolean(false)
    private var job: Job? = null
    private var resumeMusic = false

    val busy: Boolean get() = phase != RecognizePhase.Idle

    fun beginHum() {
        if (rejectIfBusy()) return
        start(RecognizeOrigin.Hum, maxMs = 15_000L)
    }

    fun endHum() {
        if (origin != RecognizeOrigin.Hum) return
        release.set(true)
    }

    fun beginAmbient() {
        if (!android.provider.Settings.canDrawOverlays(app)) return
        if (origin == RecognizeOrigin.Hum && busy) {
            rejectIfBusy()
            return
        }
        windowOpen = true
        origin = RecognizeOrigin.Ambient
        if (!busy) {
            hint = ""
            tracks = emptyList()
            elapsedMs = 0
        }
        RecognizeOverlayWindow.show(app)
    }

    /** 悬浮窗里点了开始才录音。在这之前可以去别的应用把进度拖到片段。 */
    fun startAmbient() {
        if (origin != RecognizeOrigin.Ambient || phase != RecognizePhase.Idle) return
        val seconds = listenSeconds.coerceIn(3, 15)
        listenSeconds = seconds
        start(RecognizeOrigin.Ambient, maxMs = seconds * 1_000L)
    }

    fun closeAmbient() {
        if (origin == RecognizeOrigin.Ambient && busy) cancel()
        windowOpen = false
        if (origin == RecognizeOrigin.Ambient) {
            origin = RecognizeOrigin.None
            hint = ""
            tracks = emptyList()
            elapsedMs = 0
        }
        RecognizeOverlayWindow.hide()
    }

    fun clearHeard() {
        if (busy) return
        tracks = emptyList()
        hint = ""
        elapsedMs = 0
    }

    fun playAmbient(index: Int) {
        val list = tracks
        if (index !in list.indices) return
        app.playbackBridge.playQueue(list, index, sourcePlaylistTitle = "识曲")
        val intent = android.content.Intent(app, com.kite.zmusic.MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        app.startActivity(intent)
    }

    fun cancel() {
        if (phase == RecognizePhase.Idle) return
        abort.set(true)
        release.set(true)
        job?.cancel()
        job = null
        phase = RecognizePhase.Idle
        if (!windowOpen || origin != RecognizeOrigin.Ambient) {
            origin = RecognizeOrigin.None
        }
        resumeMusicIfNeeded()
    }

    private fun rejectIfBusy(): Boolean {
        if (phase == RecognizePhase.Idle) return false
        app.showIslandNotice(t("先等这一次听完"))
        return true
    }

    private fun start(next: RecognizeOrigin, maxMs: Long) {
        abort.set(false)
        release.set(false)
        hint = ""
        origin = next
        phase = if (next == RecognizeOrigin.Hum) RecognizePhase.Humming else RecognizePhase.Listening
        elapsedMs = 0
        pauseOwnPlayback()
        val foreground = next == RecognizeOrigin.Ambient
        job = scope.launch {
            if (foreground) RecognizeListenService.start(app)
            try {
                val clip = withContext(Dispatchers.IO) {
                    PcmCapture.record(maxMs, {
                        abort.get() || (next == RecognizeOrigin.Hum && release.get())
                    }) { elapsed ->
                        scope.launch { elapsedMs = elapsed.toInt() }
                    }
                }
                if (abort.get()) {
                    finishQuiet()
                    return@launch
                }
                val seconds = clip.pcm.size / 2.0 / clip.sampleRate
                if (seconds < 1.0) {
                    hint = if (next == RecognizeOrigin.Hum) "short" else ""
                    finishQuiet()
                    return@launch
                }
                phase = RecognizePhase.Matching
                val hits = match(clip, seconds)
                if (abort.get()) {
                    finishQuiet()
                    return@launch
                }
                if (hits.isEmpty()) {
                    hint = "empty"
                    finishQuiet()
                    return@launch
                }
                tracks = hits
                resumeMusic = false
                phase = RecognizePhase.Idle
                if (next == RecognizeOrigin.Hum) resultsToken += 1
            } catch (_: CancellationException) {
                finishQuiet()
            } catch (_: Exception) {
                hint = "fail"
                finishQuiet()
            } finally {
                if (foreground) RecognizeListenService.stop(app)
            }
        }
    }

    private fun finishQuiet() {
        phase = RecognizePhase.Idle
        resumeMusicIfNeeded()
    }

    private fun pauseOwnPlayback() {
        val music = app.playbackBridge.ui.value
        resumeMusic = music.playWhenReady
        if (resumeMusic) app.playbackBridge.setPlayWhenReady(false)
        val mv = app.mvPlayback.ui.value
        if (mv.active && (mv.playWhenReady || mv.buffering)) app.mvPlayback.stop()
    }

    private fun resumeMusicIfNeeded() {
        if (!resumeMusic) return
        resumeMusic = false
        app.playbackBridge.setPlayWhenReady(true)
    }

    private suspend fun match(clip: PcmClip, seconds: Double): List<TrackRow> {
        val fp = withContext(Dispatchers.Default) {
            NcmFingerprint.fromPcm16(clip.pcm, clip.sampleRate, seconds)
        }
        val cookie = app.sessionRepository.session.value?.cookie.orEmpty()
        return parseAudioMatch(app.ncmUserClient.audioMatch(fp.duration, fp.audioFp, cookie))
    }
}

internal data class PcmClip(
    val pcm: ByteArray,
    val sampleRate: Int,
)

private object PcmCapture {
    fun record(maxMs: Long, stop: () -> Boolean, onElapsed: (Long) -> Unit): PcmClip {
        val opened = open() ?: error("mic")
        val rec = opened.record
        val rate = opened.sampleRate
        val started = System.nanoTime()
        val out = ByteArrayOutputStream()
        val buf = ShortArray(2048)
        try {
            rec.startRecording()
            while (!stop()) {
                val elapsed = (System.nanoTime() - started) / 1_000_000L
                if (elapsed >= maxMs) break
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                for (i in 0 until n) {
                    val s = buf[i].toInt()
                    out.write(s and 0xff)
                    out.write((s shr 8) and 0xff)
                }
                onElapsed(elapsed)
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        return PcmClip(out.toByteArray(), rate)
    }

    private data class Opened(val record: AudioRecord, val sampleRate: Int)

    private fun open(): Opened? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.MIC,
        )
        val rates = intArrayOf(48_000, 44_100, 16_000)
        for (source in sources) {
            for (rate in rates) {
                val rec = tryOpen(source, rate) ?: continue
                return Opened(rec, rate)
            }
        }
        return null
    }

    private fun tryOpen(source: Int, rate: Int): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(
            rate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (min <= 0) return null
        val rec = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(min.coerceAtLeast(rate / 5) * 2)
            .build()
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return null
        }
        return rec
    }
}
