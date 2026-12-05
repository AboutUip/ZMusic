package com.kite.zmusic.studio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 把一首歌真的拆开。
 *
 * 先把整首解码成单声道 PCM，再按「频带 × 时间」量出每一段的真实能量，最后按节拍网格切成片段表。
 * 片段的起点、长度、亮度、音名都来自这份音频本身：同一首歌每次拆出来一致，换一首歌就是另一张表。
 * 播放仍然是播放器在放那个文件，这里只负责测量，不碰出声的那条链路。
 */
internal object StudioAnalyzer {

    /** 轨道数：一条轨道一个频带。 */
    const val BAND_COUNT = 16

    private const val FFT_SIZE = 2048
    private const val HALF = FFT_SIZE / 2
    private const val HOP = 1024
    private const val BAND_LOW_HZ = 32f
    private const val BAND_HIGH_HZ = 15_000f
    private const val FLUX_GAIN = 1_000f
    /** 频带能量高于自身动态范围的这个比例才算「在响」。 */
    private const val ACTIVE_GATE = 0.40f
    /** 频带自身的动态范围不足这么多分贝，就当它整首都没在响。 */
    private const val MIN_SPREAD_DB = 6f
    private const val SILENCE_DB = -80f
    private const val MAX_CLIPS_PER_BAND = 1_100
    /** 一小节有多少个时间格（4 拍 × 十六分音符）。 */
    private const val BAR_CELLS = 16
    private const val ENVELOPE_POINTS = 12
    private const val MAX_DECODE_MS = 20 * 60 * 1_000L
    private const val ONSET_MIN_GAP_MS = 60
    /** 拆解用的音频缓存最多留几首。 */
    private const val STUDIO_CACHE_FILES = 4
    private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    /**
     * @param uri 播放器正在放的那条音频地址（本地缓存或在线 URL）
     * @return 拆解结果；地址不可读、解码失败或音频太短时为 null
     */
    suspend fun analyze(
        context: Context,
        http: OkHttpClient,
        uri: String,
        trackId: Long,
        onProgress: (Float) -> Unit = {},
    ): StudioArrangement? {
        val t0 = System.currentTimeMillis()
        val decoded = decode(context, http, uri, trackId, onProgress) ?: return null
        val t1 = System.currentTimeMillis()
        onProgress(0.9f)
        val arrangement = build(trackId, decoded)
        val t2 = System.currentTimeMillis()
        onProgress(1f)
        Log.i(
            TAG,
            "analyzed track=$trackId decode=${t1 - t0}ms build=${t2 - t1}ms " +
                "frames=${decoded.frames} rate=${decoded.sampleRate}",
        )
        return arrangement
    }

    // ------------------------------------------------------------------ 解码

    /**
     * 在线地址先整首下到缓存再本地解码。
     *
     * MediaExtractor 直接吃 http 时会反复 Range 请求、缓冲又小，同一首歌实测要二十多秒；
     * 一次顺序下载只要几秒，缓存里留着下次直接用。下载失败就退回在线直读。
     */
    private suspend fun downloadToCache(
        context: Context,
        http: OkHttpClient,
        uri: String,
        trackId: Long,
        onProgress: (Float) -> Unit,
    ): String? {
        val dir = File(context.cacheDir, "studio")
        val target = File(dir, "$trackId.audio")
        if (target.isFile && target.length() > 4_096L) return target.absolutePath
        val part = File(dir, "$trackId.part")
        val started = System.currentTimeMillis()
        val call = http.newCall(Request.Builder().url(uri).build())
        val cancelDownload = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        return try {
            dir.mkdirs()
            var copied = 0L
            call.execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) return null
                val total = body.contentLength()
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            copied += n
                            if (total > 0L) onProgress(copied.toFloat() / total.toFloat() * 0.5f)
                        }
                    }
                }
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            trimCache(dir, keep = target.name)
            Log.i(TAG, "downloaded ${target.length()} bytes in ${System.currentTimeMillis() - started}ms")
            target.absolutePath
        } catch (ce: CancellationException) {
            part.delete()
            throw ce
        } catch (t: Exception) {
            part.delete()
            if (!coroutineContext.isActive) throw CancellationException("studio download cancelled")
            Log.w(TAG, "download failed: ${t.javaClass.simpleName}")
            null
        } finally {
            cancelDownload?.dispose()
        }
    }

    /** 编排表已经留在内存里时，把整首音频文件丢掉，避免缓存目录越积越大。 */
    internal fun discardAudio(context: Context, trackId: Long) {
        if (trackId <= 0L) return
        val dir = File(context.cacheDir, "studio")
        runCatching { File(dir, "$trackId.audio").delete() }
        runCatching { File(dir, "$trackId.part").delete() }
    }

    /** 缓存目录只留最近几首，别把缓存盘撑大。 */
    private fun trimCache(dir: File, keep: String) {
        val files = dir.listFiles()?.filter { it.isFile && it.name != keep }.orEmpty()
        if (files.size < STUDIO_CACHE_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - STUDIO_CACHE_FILES + 1)
            .forEach { runCatching { it.delete() } }
    }

    private class Decoded(
        val sampleRate: Int,
        val frames: Int,
        val bandDb: FloatArray,
        val peakBins: ShortArray,
        val flux: FloatArray,
        val rms: FloatArray,
        val durationMs: Int,
    ) {
        val frameStepMs: Float get() = HOP * 1000f / sampleRate
        val hzPerBin: Float get() = sampleRate.toFloat() / FFT_SIZE
    }

    private suspend fun decode(
        context: Context,
        http: OkHttpClient,
        uri: String,
        trackId: Long,
        onProgress: (Float) -> Unit,
    ): Decoded? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val parsed = Uri.parse(uri)
            // 只记 scheme + host：地址里可能带签名参数，不进日志。
            Log.i(TAG, "decode ${parsed.scheme}://${parsed.host}")
            val remote = parsed.scheme.equals("http", true) || parsed.scheme.equals("https", true)
            val local = if (remote) downloadToCache(context, http, uri, trackId, onProgress) else null
            if (local != null) {
                extractor.setDataSource(local)
            } else {
                extractor.setDataSource(context, parsed, null)
            }
            var audioTrack = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    break
                }
            }
            if (audioTrack < 0) return null
            extractor.selectTrack(audioTrack)
            val inputFormat = extractor.getTrackFormat(audioTrack)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
            val declaredUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val declaredMs = (declaredUs / 1_000L).toInt().coerceAtLeast(0)

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            val config = MediaFormat(inputFormat)
            config.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            decoder.configure(config, null, null, 0)
            decoder.start()

            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var pump: FramePump? = null
            var scratch = ByteArray(0)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var decodedSamples = 0L
            var lastReport = 0L
            val capSamples = MAX_DECODE_MS * sampleRate / 1_000L

            while (!outputDone) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(8_000L)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)
                        if (buffer == null) {
                            inputDone = true
                        } else {
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(
                                    inIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                when (val outIndex = decoder.dequeueOutputBuffer(info, 8_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = decoder.outputFormat
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            encoding = of.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    else -> if (outIndex >= 0) {
                        if (info.size > 0) {
                            val out = decoder.getOutputBuffer(outIndex)
                            if (out != null) {
                                if (pump == null) pump = FramePump(sampleRate)
                                if (scratch.size < info.size) scratch = ByteArray(info.size)
                                out.position(info.offset)
                                out.limit(info.offset + info.size)
                                out.get(scratch, 0, info.size)
                                decodedSamples += feed(scratch, info.size, encoding, channels, pump!!)
                                if (decodedSamples - lastReport > sampleRate * 2L) {
                                    lastReport = decodedSamples
                                    val expected = declaredUs * sampleRate / 1_000_000L
                                    val p = if (expected > 0L) {
                                        decodedSamples.toFloat() / expected.toFloat()
                                    } else {
                                        0.4f
                                    }
                                    onProgress((p * 0.88f).coerceIn(0f, 0.88f))
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
                if (decodedSamples > capSamples) outputDone = true
            }

            val frames = pump?.rms?.size ?: return null
            if (frames < 16) return null
            val stepMs = HOP * 1000f / sampleRate
            val decodedMs = (frames * stepMs).roundToInt()
            return Decoded(
                sampleRate = sampleRate,
                frames = frames,
                bandDb = pump!!.bandDb.data.copyOf(pump!!.bandDb.size),
                peakBins = pump!!.peakBins.data.copyOf(pump!!.peakBins.size),
                flux = pump!!.flux.data.copyOf(pump!!.flux.size),
                rms = pump!!.rms.data.copyOf(pump!!.rms.size),
                durationMs = max(declaredMs, decodedMs),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Exception) {
            Log.w(TAG, "decode failed: ${t.javaClass.simpleName}: ${t.message}")
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** 把一块 PCM 混成单声道喂给分析器，返回这一块有多少个采样帧。 */    private fun feed(
        bytes: ByteArray,
        size: Int,
        encoding: Int,
        channels: Int,
        pump: FramePump,
    ): Long {
        val bb = ByteBuffer.wrap(bytes, 0, size).order(ByteOrder.nativeOrder())
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val fb = bb.asFloatBuffer()
            val n = fb.remaining() / channels
            for (i in 0 until n) {
                var acc = 0f
                for (c in 0 until channels) acc += fb.get()
                pump.push(acc / channels)
            }
            return n.toLong()
        }
        val sb = bb.asShortBuffer()
        val n = sb.remaining() / channels
        val scale = 1f / (channels * 32768f)
        for (i in 0 until n) {
            var acc = 0
            for (c in 0 until channels) acc += sb.get().toInt()
            pump.push(acc * scale)
        }
        return n.toLong()
    }

    // ------------------------------------------------------------------ 逐帧特征

    /** 环形缓冲 + 每 HOP 个采样出一帧频谱，量出每个频带的能量、峰值 bin、谱通量与响度。 */
    private class FramePump(sampleRate: Int) {
        private val hzPerBin = sampleRate.toFloat() / FFT_SIZE
        private val bandFrom = IntArray(BAND_COUNT)
        private val bandTo = IntArray(BAND_COUNT)
        private val ring = FloatArray(FFT_SIZE)
        private val re = FloatArray(FFT_SIZE)
        private val im = FloatArray(FFT_SIZE)
        private val prevLog = FloatArray(HALF)
        private val window = FloatArray(FFT_SIZE)
        private val cosT = FloatArray(HALF)
        private val sinT = FloatArray(HALF)
        private val rev = IntArray(FFT_SIZE)
        private var write = 0
        private var queued = 0
        private var sinceHop = 0

        val bandDb = FloatBuf(BAND_COUNT * 512)
        val peakBins = ShortBuf(BAND_COUNT * 512)
        val flux = FloatBuf(512)
        val rms = FloatBuf(512)

        init {
            for (i in 0 until FFT_SIZE) {
                window[i] = (0.5 - 0.5 * cos(2.0 * Math.PI * i / (FFT_SIZE - 1))).toFloat()
            }
            for (i in 0 until HALF) {
                val a = 2.0 * Math.PI * i / FFT_SIZE
                cosT[i] = cos(a).toFloat()
                sinT[i] = (-sin(a)).toFloat()
            }
            var j = 0
            for (i in 0 until FFT_SIZE) {
                rev[i] = j
                var bit = FFT_SIZE shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
            }
            val ratio = BAND_HIGH_HZ / BAND_LOW_HZ
            for (b in 0 until BAND_COUNT) {
                val lo = BAND_LOW_HZ * ratio.pow(b / BAND_COUNT.toFloat())
                val hi = BAND_LOW_HZ * ratio.pow((b + 1) / BAND_COUNT.toFloat())
                val from = floor(lo / hzPerBin).toInt().coerceAtLeast(1)
                val to = ceil(hi / hzPerBin).toInt().coerceAtMost(HALF - 1)
                bandFrom[b] = from
                bandTo[b] = max(to, from + 1)
            }
        }

        fun push(sample: Float) {
            ring[write] = sample
            write = (write + 1) and (FFT_SIZE - 1)
            if (queued < FFT_SIZE) queued++
            if (++sinceHop >= HOP && queued >= FFT_SIZE) {
                sinceHop = 0
                emit()
            }
        }

        private fun emit() {
            var energy = 0f
            for (i in 0 until FFT_SIZE) {
                val s = ring[(write + i) and (FFT_SIZE - 1)]
                energy += s * s
                re[i] = s * window[i]
                im[i] = 0f
            }
            fft()
            for (b in 0 until BAND_COUNT) {
                val from = bandFrom[b]
                val to = bandTo[b]
                var power = 0f
                var best = 0f
                var bestBin = from
                for (k in from until to) {
                    val m = re[k] * re[k] + im[k] * im[k]
                    power += m
                    if (m > best) {
                        best = m
                        bestBin = k
                    }
                }
                bandDb.add(10f * log10(power / (to - from) + 1e-12f))
                peakBins.add(bestBin.toShort())
            }
            var f = 0f
            for (k in 1 until HALF) {
                val mag = sqrt(re[k] * re[k] + im[k] * im[k])
                val lg = ln(1f + FLUX_GAIN * mag)
                val d = lg - prevLog[k]
                if (d > 0f) f += d
                prevLog[k] = lg
            }
            flux.add(f)
            rms.add(sqrt(energy / FFT_SIZE))
        }

        private fun fft() {
            val n = FFT_SIZE
            for (i in 0 until n) {
                val j = rev[i]
                if (i < j) {
                    val tr = re[i]
                    re[i] = re[j]
                    re[j] = tr
                    val ti = im[i]
                    im[i] = im[j]
                    im[j] = ti
                }
            }
            var len = 2
            while (len <= n) {
                val halfLen = len shr 1
                val twStep = n / len
                var i = 0
                while (i < n) {
                    for (k in 0 until halfLen) {
                        val tw = k * twStep
                        val wr = cosT[tw]
                        val wi = sinT[tw]
                        val a = i + k
                        val b = a + halfLen
                        val xr = re[b] * wr - im[b] * wi
                        val xi = re[b] * wi + im[b] * wr
                        re[b] = re[a] - xr
                        im[b] = im[a] - xi
                        re[a] += xr
                        im[a] += xi
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }

    private class FloatBuf(capacity: Int) {
        var data = FloatArray(capacity.coerceAtLeast(16))
            private set
        var size = 0
            private set

        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }
    }

    private class ShortBuf(capacity: Int) {
        var data = ShortArray(capacity.coerceAtLeast(16))
            private set
        var size = 0
            private set

        fun add(v: Short) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }
    }

    private class IntBuf(capacity: Int) {
        var data = IntArray(capacity.coerceAtLeast(16))
            private set
        var size = 0
            private set

        fun add(v: Int) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }
    }

    // ------------------------------------------------------------------ 编排表

    private suspend fun build(trackId: Long, d: Decoded): StudioArrangement {
        val frames = d.frames
        val stepMs = d.frameStepMs
        val durationMs = max(d.durationMs, (frames * stepMs).roundToInt())

        // 每条频带按自己的动态范围归一：不同频带的绝对电平差得很远，不能一把尺子量到底。
        val norm = Array(BAND_COUNT) { FloatArray(frames) }
        val bandLive = BooleanArray(BAND_COUNT)
        for (b in 0 until BAND_COUNT) {
            val (p20, p98) = percentiles(d.bandDb, b, frames)
            val spread = p98 - p20
            bandLive[b] = spread >= MIN_SPREAD_DB && p98 > SILENCE_DB
            if (!bandLive[b]) continue
            val inv = 1f / spread
            for (f in 0 until frames) {
                norm[b][f] = ((d.bandDb[f * BAND_COUNT + b] - p20) * inv).coerceIn(0f, 1f)
            }
        }

        val mix = FloatArray(frames)
        val rmsTop = percentileOf(d.rms, 0.98f).coerceAtLeast(1e-6f)
        for (f in 0 until frames) mix[f] = (d.rms[f] / rmsTop).coerceIn(0f, 1f)
        val low = groupEnvelope(norm, bandLive, 0, 4, frames)
        val mid = groupEnvelope(norm, bandLive, 4, 10, frames)
        val high = groupEnvelope(norm, bandLive, 10, BAND_COUNT, frames)

        val onsets = pickOnsets(d.flux, stepMs)
        val tempo = estimateTempo(d.flux, stepMs)
        val trusted = tempo.confidence >= 0.2f
        val bpm = if (trusted) tempo.bpm else 120f
        val beatPeriodMs = 60_000f / bpm
        val originMs = if (trusted) tempo.originMs else (onsets.firstOrNull() ?: 0)
        val cellMs = beatPeriodMs / 4f
        val cellCount = (ceil((durationMs - originMs) / cellMs).toInt() + 1).coerceAtLeast(1)

        val ratio = BAND_HIGH_HZ / BAND_LOW_HZ
        val bands = ArrayList<StudioBand>(BAND_COUNT)
        for (b in 0 until BAND_COUNT) {
            coroutineContext.ensureActive()
            val lowHz = BAND_LOW_HZ * ratio.pow(b / BAND_COUNT.toFloat())
            val highHz = BAND_LOW_HZ * ratio.pow((b + 1) / BAND_COUNT.toFloat())
            val label = formatHz((lowHz + highHz) / 2f)
            val clips = if (bandLive[b]) {
                buildClips(b, norm[b], d, originMs, cellMs, cellCount, durationMs)
            } else {
                emptyList()
            }
            bands += StudioBand(b, lowHz, highHz, label, clips)
        }

        return StudioArrangement(
            trackId = trackId,
            durationMs = durationMs,
            frameStepMs = stepMs,
            mix = mix,
            low = low,
            mid = mid,
            high = high,
            bands = bands,
            onsets = onsets,
            bpm = bpm,
            beatOriginMs = originMs,
            beatPeriodMs = beatPeriodMs,
            tempoConfidence = tempo.confidence,
            cellMs = cellMs,
        )
    }

    /**
     * 某一频带能量分布的两个分位点（dB）。用直方图，避免对每条频带整列排序。
     *
     * 量程要留足：满幅正弦在单个 bin 上能到 +54 dB 上下，低频带整首都可能远高于 0 dB，
     * 直方图一旦封顶，这些频带就会被误判成「没有动态范围」。
     */
    private fun percentiles(data: FloatArray, band: Int, frames: Int): Pair<Float, Float> {
        val lo = -120f
        val bins = 480
        val hist = IntArray(bins + 1)
        for (f in 0 until frames) {
            val db = data[f * BAND_COUNT + band]
            hist[((db - lo) * 2f).toInt().coerceIn(0, bins)]++
        }

        fun at(frac: Float): Float {
            val target = (frames * frac).roundToInt().coerceAtLeast(1)
            var acc = 0
            for (i in 0..bins) {
                acc += hist[i]
                if (acc >= target) return lo + i * 0.5f
            }
            return lo + bins * 0.5f
        }
        return at(0.20f) to at(0.98f)
    }

    private fun percentileOf(data: FloatArray, frac: Float): Float {
        if (data.isEmpty()) return 0f
        val copy = data.copyOf()
        copy.sort()
        return copy[(copy.size * frac).toInt().coerceIn(0, copy.lastIndex)]
    }

    /** 几段频带合成一条包络（低 / 中 / 高），给底部的自动化曲线用。 */
    private fun groupEnvelope(
        norm: Array<FloatArray>,
        live: BooleanArray,
        from: Int,
        to: Int,
        frames: Int,
    ): FloatArray {
        val out = FloatArray(frames)
        var n = 0
        for (b in from until to) if (live[b]) n++
        if (n == 0) return out
        for (f in 0 until frames) {
            var acc = 0f
            for (b in from until to) if (live[b]) acc += norm[b][f]
            out[f] = acc / n
        }
        val top = percentileOf(out, 0.98f).coerceAtLeast(1e-6f)
        for (f in 0 until frames) out[f] = (out[f] / top).coerceIn(0f, 1f)
        return out
    }

    /** 谱通量峰值：真正的起音点。 */
    private fun pickOnsets(flux: FloatArray, stepMs: Float): IntArray {
        val n = flux.size
        if (n < 8) return IntArray(0)
        val top = percentileOf(flux, 0.95f).coerceAtLeast(1e-6f)
        val norm = FloatArray(n) { (flux[it] / top).coerceAtMost(2f) }
        val win = max(3, (500f / stepMs).roundToInt())
        val out = IntBuf(256)
        var last = -ONSET_MIN_GAP_MS
        for (i in 1 until n - 1) {
            val v = norm[i]
            if (v < 0.12f) continue
            if (v < norm[i - 1] || v < norm[i + 1]) continue
            var sum = 0f
            var c = 0
            for (k in max(0, i - win)..min(n - 1, i + win)) {
                sum += norm[k]
                c++
            }
            if (v < sum / c + 0.10f) continue
            val ms = (i * stepMs).roundToInt()
            if (ms - last < ONSET_MIN_GAP_MS) continue
            out.add(ms)
            last = ms
        }
        return out.data.copyOf(out.size)
    }

    private class Tempo(val bpm: Float, val originMs: Int, val confidence: Float)

    /** 起音包络自相关估速度，再用梳状求第一拍相位。 */
    private fun estimateTempo(flux: FloatArray, stepMs: Float): Tempo {
        val n = flux.size
        val fps = 1000f / stepMs
        if (n < fps * 6f) return Tempo(120f, 0, 0f)
        var mean = 0f
        for (v in flux) mean += v
        mean /= n
        val env = FloatArray(n) { (flux[it] - mean).coerceAtLeast(0f) }

        fun at(l: Int): Float {
            if (l <= 0 || l >= n) return 0f
            var s = 0f
            val limit = n - l
            var i = 0
            while (i < limit) {
                s += env[i] * env[i + l]
                i++
            }
            return s / limit
        }

        fun acf(lag: Float): Float {
            if (lag <= 1f || lag >= n - 2) return 0f
            val l0 = lag.toInt()
            val frac = lag - l0
            return at(l0) * (1f - frac) + at(l0 + 1) * frac
        }

        val candidates = 241
        val scores = FloatArray(candidates)
        var best = -1f
        var bestBpm = 120f
        for (i in 0 until candidates) {
            val bpm = 60f + i * 0.5f
            val lag = 60f / bpm * fps
            val prior = exp(-0.5f * (ln(bpm / 118f) / (ln(2f) * 0.6f)).pow(2))
            val s = (acf(lag) + 0.5f * acf(lag * 2f) + 0.25f * acf(lag * 4f)) * prior
            scores[i] = s
            if (s > best) {
                best = s
                bestBpm = bpm
            }
        }
        var avg = 0f
        for (s in scores) avg += s
        avg /= candidates
        val confidence = if (best > 0f) (best / (avg + 1e-9f) / 4f).coerceIn(0f, 1f) else 0f

        val period = 60f / bestBpm * fps
        val steps = max(8, (period * 4f).roundToInt())
        var bestOff = 0f
        var bestPhase = -1f
        for (s in 0 until steps) {
            val off = s * period / steps
            var acc = 0f
            var c = 0
            var pos = off
            while (pos < n - 1) {
                acc += env[pos.toInt()]
                c++
                pos += period
            }
            val v = if (c > 0) acc / c else 0f
            if (v > bestPhase) {
                bestPhase = v
                bestOff = off
            }
        }
        return Tempo(bestBpm, (bestOff * stepMs).roundToInt(), confidence)
    }

    /** 一条频带按时间格切成片段：格内平均能量过门限的连续区间就是一段。 */
    private fun buildClips(
        band: Int,
        norm: FloatArray,
        d: Decoded,
        originMs: Int,
        cellMs: Float,
        cellCount: Int,
        durationMs: Int,
    ): List<StudioClip> {
        val sum = FloatArray(cellCount)
        val cnt = IntArray(cellCount)
        val stepMs = d.frameStepMs
        for (f in 0 until d.frames) {
            val c = floor((f * stepMs - originMs) / cellMs).toInt().coerceAtLeast(0)
            if (c >= cellCount) continue
            sum[c] += norm[f]
            cnt[c]++
        }
        val cell = FloatArray(cellCount) { if (cnt[it] > 0) sum[it] / cnt[it] else 0f }
        var gate = ACTIVE_GATE
        var clips = emptyList<StudioClip>()
        var guard = 0
        while (guard < 5) {
            clips = segment(cell, cellCount, gate, originMs, cellMs, band, d, durationMs)
            if (clips.size <= MAX_CLIPS_PER_BAND) break
            // 碎得太离谱就抬门限重切，而不是随机丢片段。
            gate += 0.07f
            guard++
        }
        return clips
    }

    private fun segment(
        cell: FloatArray,
        cellCount: Int,
        gate: Float,
        originMs: Int,
        cellMs: Float,
        band: Int,
        d: Decoded,
        durationMs: Int,
    ): List<StudioClip> {
        val active = BooleanArray(cellCount) { cell[it] >= gate }
        // 只补「凹陷」不补真空：中间那一格能量还剩一半以上才算同一段。
        for (c in 1 until cellCount - 1) {
            if (!active[c] && active[c - 1] && active[c + 1] && cell[c] >= gate * 0.55f) active[c] = true
        }
        val out = ArrayList<StudioClip>()
        var start = -1
        for (c in 0..cellCount) {
            val on = c < cellCount && active[c]
            if (on && start < 0) start = c
            if (!on && start >= 0) {
                // 超过一小节的连续段按小节线切开：工程里就是这么摆片段的，也把一首拆得更碎。
                var from = start
                val end = c - 1
                while (from <= end) {
                    val to = if (end - from + 1 <= BAR_CELLS) {
                        end
                    } else {
                        min((from / BAR_CELLS + 1) * BAR_CELLS - 1, end)
                    }
                    val sMs = (originMs + from * cellMs).roundToInt().coerceAtLeast(0)
                    val eMs = (originMs + (to + 1) * cellMs).roundToInt().coerceAtMost(durationMs)
                    if (eMs - sMs >= 8) {
                        out += makeClip(sMs, eMs, cell, from, to, band, d)
                    }
                    from = to + 1
                }
                start = -1
            }
        }
        return out
    }

    private fun makeClip(
        startMs: Int,
        endMs: Int,
        cell: FloatArray,
        c0: Int,
        c1: Int,
        band: Int,
        d: Decoded,
    ): StudioClip {
        val n = c1 - c0 + 1
        var level = 0f
        for (c in c0..c1) level += cell[c]
        level = (level / n).coerceIn(0f, 1f)

        // 这段里出现最多的峰值 bin 就是它的音高。
        val f0 = (startMs / d.frameStepMs).toInt().coerceIn(0, d.frames - 1)
        val f1 = (endMs / d.frameStepMs).toInt().coerceIn(f0, d.frames - 1)
        val bins = IntArray(f1 - f0 + 1)
        for (f in f0..f1) bins[f - f0] = d.peakBins[f * BAND_COUNT + band].toInt()
        bins.sort()
        val note = noteName(bins[bins.size / 2] * d.hzPerBin)

        val points = min(ENVELOPE_POINTS, n)
        val env = FloatArray(points)
        for (i in 0 until points) {
            val idx = c0 + ((i + 0.5f) * n / points).toInt().coerceIn(0, n - 1)
            env[i] = cell[idx]
        }
        return StudioClip(startMs, endMs, level, note, env)
    }

    private fun noteName(hz: Float): String {
        if (hz <= 0f) return "—"
        val midi = (69f + 12f * log2(hz / 440f)).roundToInt()
        val name = NOTE_NAMES[((midi % 12) + 12) % 12]
        return "$name${midi / 12 - 1}"
    }

    private fun formatHz(hz: Float): String = when {
        hz < 200f -> "${hz.roundToInt()}"
        hz < 1_000f -> "${(hz / 10f).roundToInt() * 10}"
        else -> "${(hz / 100f).roundToInt() / 10f}k"
    }

    private const val TAG = "ZMusicStudio"
}
