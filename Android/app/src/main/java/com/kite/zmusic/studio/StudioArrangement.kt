package com.kite.zmusic.studio

/**
 * 一个真实存在的音频片段：某个频带在这段时间里确实在响。
 *
 * @param startMs 片段起点（毫秒，按解码出来的音频时间轴）
 * @param endMs 片段终点
 * @param level 片段内该频带的平均能量，0..1，决定画多亮
 * @param note 片段内能量最强的那个音（音名 + 八度），由实测峰值频率换算
 * @param envelope 片段内的真实包络，0..1，画在片段里
 */
class StudioClip(
    val startMs: Int,
    val endMs: Int,
    val level: Float,
    val note: String,
    val envelope: FloatArray,
)

/** 一条轨道 = 一个频带。轨道上的片段就是「这个频带在这首歌里哪些时间段在响」。 */
class StudioBand(
    val index: Int,
    val lowHz: Float,
    val highHz: Float,
    val label: String,
    val clips: List<StudioClip>,
)

/**
 * 一首歌拆出来的编排表。全部字段都来自对音频文件本身的测量：
 * 同一首歌每次拆出来一致，换一首歌就是完全另一张表。
 *
 * @param frameStepMs [mix] / [low] / [mid] / [high] 相邻两个采样点间隔多少毫秒
 * @param bpm 估计出的速度；不可信时退回 120
 * @param beatOriginMs 第一拍落在哪一毫秒
 * @param tempoConfidence 速度估计的可信度 0..1
 * @param cellMs 切片段用的最小时间格（十六分音符）
 */
class StudioArrangement(
    val trackId: Long,
    val durationMs: Int,
    val frameStepMs: Float,
    val mix: FloatArray,
    val low: FloatArray,
    val mid: FloatArray,
    val high: FloatArray,
    val bands: List<StudioBand>,
    val onsets: IntArray,
    val bpm: Float,
    val beatOriginMs: Int,
    val beatPeriodMs: Float,
    val tempoConfidence: Float,
    val cellMs: Float,
) {
    /** 片段总数：这首被拆成了多少块。 */
    val clipCount: Int get() = bands.sumOf { it.clips.size }

    fun frameIndexAt(ms: Float): Int {
        if (frameStepMs <= 0f) return 0
        return (ms / frameStepMs).toInt()
    }

    /**
     * 能量最高的一段，给陪伴用来认高潮。没有明显起伏时返回 null。
     * 返回值是音频时间轴上的起止毫秒。
     */
    fun climaxWindow(spanMs: Int = 15_000): Pair<Int, Int>? {
        if (mix.isEmpty() || frameStepMs <= 0f || durationMs <= 0) return null
        val span = spanMs.coerceIn(8_000, 30_000)
        val frames = (span / frameStepMs).toInt().coerceAtLeast(1)
        if (mix.size <= frames) {
            val peak = mix.maxOrNull() ?: return null
            if (peak <= 1e-4f) return null
            return 0 to durationMs
        }
        var sum = 0.0
        var bestSum = Double.NEGATIVE_INFINITY
        var best = 0
        for (index in mix.indices) {
            sum += mix[index]
            if (index >= frames) sum -= mix[index - frames]
            if (index >= frames - 1 && sum > bestSum) {
                bestSum = sum
                best = index - frames + 1
            }
        }
        if (bestSum <= 1e-3) return null
        val start = (best * frameStepMs).toInt().coerceIn(0, durationMs)
        val end = (start + span).coerceAtMost(durationMs)
        if (end <= start) return null
        return start to end
    }

    /** 粗算这份表还占着多少字节，用来在缓存撑大时丢掉最旧的。 */
    fun retainedBytes(): Int {
        var bytes = 96
        bytes += mix.size * 4
        bytes += low.size * 4
        bytes += mid.size * 4
        bytes += high.size * 4
        bytes += onsets.size * 4
        for (band in bands) {
            bytes += 48
            for (clip in band.clips) bytes += 64 + clip.envelope.size * 4
        }
        return bytes
    }
}
