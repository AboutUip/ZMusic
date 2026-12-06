package com.kite.zmusic.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 横屏播放页改用 Folia。默认关闭。开启前的测评结果记在这里，关掉再打开不再重测。 */
class FoliaSupportStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** 横屏 Folia 开着时，用 FL Studio 那套拆解在后台出节拍。默认关闭。 */
    private val _beats = MutableStateFlow(prefs.getBoolean(KEY_BEATS, false))
    val beats: StateFlow<Boolean> = _beats.asStateFlow()

    /** 模组的 Node 主进程。默认关闭。关掉不删已经下载的 Node。 */
    private val _mods = MutableStateFlow(prefs.getBoolean(KEY_MODS, false))
    val mods: StateFlow<Boolean> = _mods.asStateFlow()

    fun current(): Boolean = _enabled.value

    fun beatsCurrent(): Boolean = _beats.value

    fun modsCurrent(): Boolean = _mods.value

    fun setEnabled(enabled: Boolean) {
        if (enabled == _enabled.value) return
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _enabled.value = enabled
    }

    fun setBeats(enabled: Boolean) {
        if (enabled == _beats.value) return
        prefs.edit().putBoolean(KEY_BEATS, enabled).apply()
        _beats.value = enabled
    }

    fun setMods(enabled: Boolean) {
        if (enabled == _mods.value) return
        prefs.edit().putBoolean(KEY_MODS, enabled).apply()
        _mods.value = enabled
    }

    fun benchmark(): FoliaBenchRecord? {
        val band = prefs.getString(KEY_BAND, null) ?: return null
        return FoliaBenchRecord(
            band = runCatching { FoliaBenchBand.valueOf(band) }.getOrDefault(FoliaBenchBand.REFUSED),
            score = prefs.getInt(KEY_SCORE, 0),
            summary = prefs.getString(KEY_SUMMARY, "").orEmpty(),
            medianFps = prefs.getInt(KEY_FPS, 0),
        )
    }

    fun saveBenchmark(record: FoliaBenchRecord) {
        prefs.edit()
            .putString(KEY_BAND, record.band.name)
            .putInt(KEY_SCORE, record.score)
            .putString(KEY_SUMMARY, record.summary)
            .putInt(KEY_FPS, record.medianFps)
            .apply()
    }

    companion object {
        private const val PREFS = "zmusic_folia_support"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_BEATS = "beats"
        private const val KEY_MODS = "mods"
        private const val KEY_BAND = "bench_band"
        private const val KEY_SCORE = "bench_score"
        private const val KEY_SUMMARY = "bench_summary"
        private const val KEY_FPS = "bench_fps"
    }
}

enum class FoliaBenchBand {
    /** 可以流畅开。 */
    SMOOTH,
    /** 大体在 30 帧，可以开，但要说清楚。 */
    MARGINAL,
    /** 帧率够，发热偏高，可以开，不建议久开。 */
    WARM,
    /** 不能开。 */
    REFUSED,
}

data class FoliaBenchRecord(
    val band: FoliaBenchBand,
    val score: Int,
    val summary: String,
    val medianFps: Int,
) {
    val allowsEnable: Boolean get() = band != FoliaBenchBand.REFUSED
}
