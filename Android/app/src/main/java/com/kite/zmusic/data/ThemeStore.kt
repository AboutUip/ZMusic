package com.kite.zmusic.data

import android.content.Context
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.kite.zmusic.i18n.t

/**
 * 全应用文字缩放。不跟系统字体大小。
 * [STANDARD] 是当前界面的实际大小，设置页把它显示成 100%。
 */
object AppFontScale {
    const val SMALL = 0.72f
    const val STANDARD = 0.8f
    const val LARGER = 0.92f
    const val LARGE = 1.00f
    const val MIN = SMALL
    const val MAX = LARGE

    fun coerce(raw: Float): Float =
        raw.takeIf { it.isFinite() }?.coerceIn(MIN, MAX) ?: STANDARD

    /** 相对 [STANDARD] 的百分比。0.8 显示为 100。 */
    fun percent(scale: Float): Int =
        (coerce(scale) / STANDARD * 100f).roundToInt()

    fun near(scale: Float, step: Float): Boolean =
        abs(coerce(scale) - step) <= 0.006f
}

enum class AppAppearance {
    Light,
    Dark,
    System,
    ;

    val title: String
        get() = when (this) {
            Light -> t("浅色")
            Dark -> t("深色")
            System -> t("跟随系统")
        }

    val subtitle: String
        get() = when (this) {
            Light -> t("始终使用浅色界面")
            Dark -> t("始终使用深色界面")
            System -> t("与系统外观保持一致")
        }

    fun resolveDark(systemDark: Boolean): Boolean = when (this) {
        Light -> false
        Dark -> true
        System -> systemDark
    }

    companion object {
        fun fromStored(raw: String?): AppAppearance =
            entries.find { it.name == raw } ?: Light
    }
}

/**
 * 全局外观（浅色 / 深色 / 跟随系统）。默认浅色。
 */
class ThemeStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _appearance = MutableStateFlow(load())
    val appearance: StateFlow<AppAppearance> = _appearance.asStateFlow()

    private val _fontScale = MutableStateFlow(loadFontScale())
    val fontScale: StateFlow<Float> = _fontScale.asStateFlow()

    fun current(): AppAppearance = _appearance.value

    fun fontScale(): Float = _fontScale.value

    fun set(next: AppAppearance) {
        if (next == _appearance.value) return
        prefs.edit().putString(KEY_APPEARANCE, next.name).apply()
        _appearance.value = next
    }

    fun setFontScale(next: Float) {
        val coerced = AppFontScale.coerce(next)
        if (coerced == _fontScale.value) return
        prefs.edit().putFloat(KEY_FONT_SCALE, coerced).apply()
        _fontScale.value = coerced
    }

    private fun load(): AppAppearance =
        AppAppearance.fromStored(prefs.getString(KEY_APPEARANCE, null))

    private fun loadFontScale(): Float {
        if (!prefs.contains(KEY_FONT_SCALE)) return AppFontScale.STANDARD
        return AppFontScale.coerce(prefs.getFloat(KEY_FONT_SCALE, AppFontScale.STANDARD))
    }

    companion object {
        private const val PREFS = "zmusic_appearance"
        private const val KEY_APPEARANCE = "appearance"
        private const val KEY_FONT_SCALE = "font_scale"
    }
}
