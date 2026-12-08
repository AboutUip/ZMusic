package com.kite.zmusic.data

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 横屏全屏播放页构图。 */
enum class LandscapePlayerPageType {
    /** 黑胶 + 投影歌词（当前默认） */
    Focus,
    /** 方封 + 景深歌词 */
    Dynamic,
    /**
     * 临时丢弃。设置入口已隐藏，已保存的选择经 [displayed] 按专注使用。
     * 舞台实现仍留在 LandscapeCinemaStage，恢复时把本项加回 [selectable]。
     */
    Cinema,
    /** 电影字幕：虚化封面运镜 + 每句换机位的大字歌词。按序号存盘，只能追加在末尾。 */
    Movie,
    /** FL Studio：把正在播的音频真拆成「频带 × 时间」的片段表，按时间轴滚动。 */
    Studio,
    ;

    /** 当前展示用的模式。影院临时丢弃，不改已写入的偏好。 */
    fun displayed(): LandscapePlayerPageType = if (this == Cinema) Focus else this

    companion object {
        /** 设置里可切换的横屏模式。影院临时丢弃，不在此列。 */
        val selectable: List<LandscapePlayerPageType> = listOf(Focus, Dynamic, Movie, Studio)

        fun fromOrdinal(v: Int): LandscapePlayerPageType =
            entries.getOrElse(v) { Focus }
    }
}

/** 竖屏播放页样式。按序号存盘，只能追加在末尾。 */
enum class PortraitPlayerMode {
    /** 黑胶 + 沉浸歌词（默认） */
    Classic,
    /** 梦境：封面融进取色背景，逐字歌词 */
    Dream,
    ;

    companion object {
        fun fromOrdinal(v: Int): PortraitPlayerMode =
            entries.getOrElse(v) { Classic }
    }
}

/** 横屏歌名信息块水平对齐方式。 */
enum class TitleAlignMode {
    /** 对齐底部播放条左缘 */
    LEFT,
    /** 对齐动态黑胶中心 */
    VINYL,
    /** 屏幕水平居中 */
    CENTER,
    /** 对齐动态歌词中心 */
    LYRICS,
    ;

    companion object {
        fun fromOrdinal(v: Int): TitleAlignMode =
            entries.getOrElse(v) { VINYL }
    }
}

/** 竖屏歌手相对歌名的位置。仅在「显示歌手」打开后生效。 */
enum class PortraitArtistPlacement {
    /** 歌名正下方 */
    Below,
    /** 追加到歌名末尾，中间用 · 隔开 */
    Append,
    ;

    companion object {
        fun fromOrdinal(v: Int): PortraitArtistPlacement =
            entries.getOrElse(v) { Below }
    }
}

/** 竖屏进度条上方预览歌词的水平对齐。 */
enum class PreviewLyricAlign {
    LEFT,
    CENTER,
    RIGHT,
    ;

    companion object {
        fun fromOrdinal(v: Int): PreviewLyricAlign =
            entries.getOrElse(v) { CENTER }
    }
}

/** 横屏弹幕陪伴出现区域（单选）。 */
enum class DanmakuRegion {
    /** 顶部一带 */
    TOP,
    /** 上半屏 */
    UPPER,
    /** 下半屏 */
    LOWER,
    /** 底部一带 */
    BOTTOM,
    /** 整屏 */
    FULL,
    ;

    companion object {
        fun fromOrdinal(v: Int): DanmakuRegion =
            entries.getOrElse(v) { UPPER }
    }
}

/** 黑胶盘面配色预设。 */
enum class VinylColorStyle {
    /** 黑底浅纹（默认） */
    BLACK,
    /** 金底白纹 */
    GOLD,
    /** 白底黑纹 */
    WHITE,
    /** 自定义：盘面色 + 纹理色 */
    CUSTOM,
    ;

    companion object {
        fun fromOrdinal(v: Int): VinylColorStyle =
            entries.getOrElse(v) { BLACK }
    }
}

/** 自选配色的单个预设位（盘面 + 纹理）。 */
data class VinylCustomPreset(
    val baseArgb: Int,
    val grooveArgb: Int,
)

/**
 * 播放页自定义背景预设位（横/竖屏各一套文件与偏好）。
 * - [locked]=true 且有图：可启用
 * - 未锁定：可编辑，不可作为真实背景启用
 */
data class PlayerBackgroundPreset(
    val imagePath: String = "",
    /** 水平锚点 0..1（0.5=居中） */
    val offsetX: Float = 0.5f,
    /** 垂直锚点 0..1（0.5=居中） */
    val offsetY: Float = 0.5f,
    /** 相对铺满缩放 */
    val scale: Float = 1f,
    val locked: Boolean = false,
    /**
     * 插件 overlay：`scale` 1 先铺满再缩放；offset 与主壳壁纸相同（裁切对齐，不露出底色）。
     * 用户预设：Fit 后缩放。不写入偏好。
     */
    val coverFill: Boolean = false,
) {
    val hasImage: Boolean get() = imagePath.isNotBlank()
    val isUsable: Boolean get() = locked && hasImage
}

fun defaultBackgroundPresets(): List<PlayerBackgroundPreset> =
    List(PlayerDisplayPrefs.BACKGROUND_PRESET_COUNT) { PlayerBackgroundPreset() }

/** 默认 5 档自选预设；[slot0] 可被旧版单组自定义色覆盖。 */
fun defaultVinylCustomPresets(
    slot0BaseArgb: Int = 0xFF2A2A32.toInt(),
    slot0GrooveArgb: Int = 0xFFE8E8F0.toInt(),
): List<VinylCustomPreset> = listOf(
    VinylCustomPreset(slot0BaseArgb, slot0GrooveArgb),
    VinylCustomPreset(0xFF1A2744.toInt(), 0xFF7EB8FF.toInt()),
    VinylCustomPreset(0xFF3D1F24.toInt(), 0xFFE8C4A0.toInt()),
    VinylCustomPreset(0xFF1E3328.toInt(), 0xFFC8E6C9.toInt()),
    VinylCustomPreset(0xFF2A1F3D.toInt(), 0xFFD4C4F0.toInt()),
)

fun encodeVinylCustomPresets(presets: List<VinylCustomPreset>): String =
    presets.take(PlayerDisplayPrefs.VINYL_CUSTOM_PRESET_COUNT).joinToString(";") {
        "${it.baseArgb},${it.grooveArgb}"
    }

fun decodeVinylCustomPresets(
    raw: String?,
    fallbackBase: Int,
    fallbackGroove: Int,
): List<VinylCustomPreset> {
    val defaults = defaultVinylCustomPresets(fallbackBase, fallbackGroove)
    if (raw.isNullOrBlank()) return defaults
    val parsed = raw.split(';').mapNotNull { part ->
        val bits = part.split(',')
        if (bits.size != 2) return@mapNotNull null
        val base = bits[0].toIntOrNull() ?: return@mapNotNull null
        val groove = bits[1].toIntOrNull() ?: return@mapNotNull null
        VinylCustomPreset(base, groove)
    }
    if (parsed.isEmpty()) return defaults
    return List(PlayerDisplayPrefs.VINYL_CUSTOM_PRESET_COUNT) { i ->
        parsed.getOrElse(i) { defaults[i] }
    }
}

/** 歌词颜色槽：不可改默认 + 3 个可写预设。 */
enum class LyricColorSlot {
    DEFAULT,
    PRESET_0,
    PRESET_1,
    PRESET_2,
    ;

    companion object {
        fun fromOrdinal(v: Int): LyricColorSlot =
            entries.getOrElse(v) { DEFAULT }
    }
}

/** 横屏歌词某一角色（播放中 / 已播放 / 未播放）的样式。 */
data class LyricRoleStyle(
    val italic: Boolean = false,
    val bold: Boolean = false,
    val colorSlot: LyricColorSlot = LyricColorSlot.DEFAULT,
    val preset0Argb: Int = 0xFFF8FAFC.toInt(),
    val preset1Argb: Int = 0xFF9AF0F0.toInt(),
    val preset2Argb: Int = 0xFFE8C4A0.toInt(),
    /** 相对基准字号倍率：0.75 .. 1.50 */
    val fontScale: Float = 1f,
) {
    fun resolvedArgb(defaultArgb: Int): Int = when (colorSlot) {
        LyricColorSlot.DEFAULT -> defaultArgb
        LyricColorSlot.PRESET_0 -> preset0Argb
        LyricColorSlot.PRESET_1 -> preset1Argb
        LyricColorSlot.PRESET_2 -> preset2Argb
    }

    fun presetArgb(index: Int): Int = when (index) {
        0 -> preset0Argb
        1 -> preset1Argb
        else -> preset2Argb
    }

    fun withPresetArgb(index: Int, argb: Int): LyricRoleStyle = when (index) {
        0 -> copy(preset0Argb = argb, colorSlot = LyricColorSlot.PRESET_0)
        1 -> copy(preset1Argb = argb, colorSlot = LyricColorSlot.PRESET_1)
        else -> copy(preset2Argb = argb, colorSlot = LyricColorSlot.PRESET_2)
    }

    fun withColorSlot(slot: LyricColorSlot): LyricRoleStyle = copy(colorSlot = slot)

    fun withFontScale(scale: Float): LyricRoleStyle = copy(fontScale = scale)

    fun sanitizedFontScale(
        min: Float = PlayerDisplayPrefs.FONT_MIN,
        max: Float = PlayerDisplayPrefs.FONT_MAX,
    ): Float = fontScale.let { if (it.isFinite()) it.coerceIn(min, max) else 1f }

    fun sanitized(): LyricRoleStyle = copy(fontScale = sanitizedFontScale())

    companion object {
        val PlayingDefault = LyricRoleStyle(
            italic = false,
            bold = true,
            colorSlot = LyricColorSlot.DEFAULT,
            preset0Argb = 0xFFF8FAFC.toInt(),
            preset1Argb = 0xFF9AF0F0.toInt(),
            preset2Argb = 0xFFE8C4A0.toInt(),
        )
        val PlayedDefault = LyricRoleStyle(
            italic = true,
            bold = false,
            colorSlot = LyricColorSlot.DEFAULT,
            preset0Argb = 0xFFB8C0CC.toInt(),
            preset1Argb = 0xFF7EB8FF.toInt(),
            preset2Argb = 0xFFC8E6C9.toInt(),
        )
        val UnplayedDefault = LyricRoleStyle(
            italic = false,
            bold = false,
            colorSlot = LyricColorSlot.DEFAULT,
            preset0Argb = 0xFFDCE6F0.toInt(),
            preset1Argb = 0xFFD4C4F0.toInt(),
            preset2Argb = 0xFFE8C4A0.toInt(),
        )

        /** 内置不可改默认色（与历史硬编码一致）。 */
        val DEFAULT_PLAYING_ARGB: Int = 0xFFF8FAFC.toInt()
        val DEFAULT_PLAYED_ARGB: Int = 0xFFB8C0CC.toInt()
        val DEFAULT_UNPLAYED_ARGB: Int = 0xFFDCE6F0.toInt()

        /** 动态页内置色：深色字，和专注页的浅色默认分开。 */
        val DynamicPlayingDefault = LyricRoleStyle(
            italic = false,
            bold = true,
            colorSlot = LyricColorSlot.PRESET_0,
            preset0Argb = 0xFF1B2428.toInt(),
            preset1Argb = 0xFF3D4C58.toInt(),
            preset2Argb = 0xFF1C1C1E.toInt(),
        )
        val DynamicPlayedDefault = LyricRoleStyle(
            italic = false,
            bold = false,
            colorSlot = LyricColorSlot.PRESET_0,
            preset0Argb = 0xFF1C1C1E.toInt(),
            preset1Argb = 0xFF5A6570.toInt(),
            preset2Argb = 0xFF8A8A8A.toInt(),
        )
        val DynamicUnplayedDefault = LyricRoleStyle(
            italic = false,
            bold = false,
            colorSlot = LyricColorSlot.PRESET_0,
            preset0Argb = 0xFF1C1C1E.toInt(),
            preset1Argb = 0xFF6E6E6E.toInt(),
            preset2Argb = 0xFF5A6570.toInt(),
        )
    }
}

/** 编码：italic,bold,slot,p0,p1,p2[,fontScale] */
fun encodeLyricRoleStyle(style: LyricRoleStyle): String =
    listOf(
        if (style.italic) 1 else 0,
        if (style.bold) 1 else 0,
        style.colorSlot.ordinal,
        style.preset0Argb,
        style.preset1Argb,
        style.preset2Argb,
        style.sanitizedFontScale(),
    ).joinToString(",")

fun decodeLyricRoleStyle(raw: String?, fallback: LyricRoleStyle): LyricRoleStyle {
    if (raw.isNullOrBlank()) return fallback
    val bits = raw.split(',')
    if (bits.size < 6) return fallback
    val italic = bits[0].toIntOrNull() == 1
    val bold = bits[1].toIntOrNull() == 1
    val slot = LyricColorSlot.fromOrdinal(bits[2].toIntOrNull() ?: 0)
    val p0 = bits[3].toIntOrNull() ?: fallback.preset0Argb
    val p1 = bits[4].toIntOrNull() ?: fallback.preset1Argb
    val p2 = bits[5].toIntOrNull() ?: fallback.preset2Argb
    val fontScale = bits.getOrNull(6)?.toFloatOrNull()?.takeIf { it.isFinite() }
        ?: fallback.fontScale
    return LyricRoleStyle(
        italic = italic,
        bold = bold,
        colorSlot = slot,
        preset0Argb = p0,
        preset1Argb = p1,
        preset2Argb = p2,
        fontScale = fontScale,
    ).sanitized()
}

/** 横屏标题信息行颜色槽：不可改默认 + 2 个可写预设。 */
enum class TitleColorSlot {
    DEFAULT,
    PRESET_0,
    PRESET_1,
    ;

    companion object {
        fun fromOrdinal(v: Int): TitleColorSlot =
            entries.getOrElse(v) { DEFAULT }
    }
}

/** 歌名 / 歌手 / 历史歌单一行的颜色与字号样式。 */
data class TitleLineStyle(
    val colorSlot: TitleColorSlot = TitleColorSlot.DEFAULT,
    val preset0Argb: Int = 0xFFF8FAFC.toInt(),
    val preset1Argb: Int = 0xFF9AF0F0.toInt(),
    /** 相对基准字号倍率：0.75 .. 1.50 */
    val fontScale: Float = 1f,
) {
    fun resolvedArgb(defaultArgb: Int): Int = when (colorSlot) {
        TitleColorSlot.DEFAULT -> defaultArgb
        TitleColorSlot.PRESET_0 -> preset0Argb
        TitleColorSlot.PRESET_1 -> preset1Argb
    }

    fun presetArgb(index: Int): Int = when (index) {
        0 -> preset0Argb
        else -> preset1Argb
    }

    fun withPresetArgb(index: Int, argb: Int): TitleLineStyle = when (index) {
        0 -> copy(preset0Argb = argb, colorSlot = TitleColorSlot.PRESET_0)
        else -> copy(preset1Argb = argb, colorSlot = TitleColorSlot.PRESET_1)
    }

    fun withColorSlot(slot: TitleColorSlot): TitleLineStyle = copy(colorSlot = slot)

    fun withFontScale(scale: Float): TitleLineStyle = copy(fontScale = scale)

    fun sanitizedFontScale(
        min: Float = PlayerDisplayPrefs.FONT_MIN,
        max: Float = PlayerDisplayPrefs.FONT_MAX,
    ): Float = fontScale.let { if (it.isFinite()) it.coerceIn(min, max) else 1f }

    fun sanitized(): TitleLineStyle = copy(fontScale = sanitizedFontScale())

    companion object {
        /** 内置不可改默认色（与历史硬编码一致）。 */
        val DEFAULT_NAME_ARGB: Int = 0xFFF5F7FA.toInt()
        val DEFAULT_ARTIST_ARGB: Int = 0xB86FD4D4.toInt()
        val DEFAULT_SOURCE_ARGB: Int = 0x667A8899

        const val BASE_NAME_SP = 16f
        const val BASE_ARTIST_SP = 9.5f
        const val BASE_SOURCE_SP = 8f

        val NameDefault = TitleLineStyle(
            colorSlot = TitleColorSlot.DEFAULT,
            preset0Argb = 0xFFF8FAFC.toInt(),
            preset1Argb = 0xFF9AF0F0.toInt(),
        )
        val ArtistDefault = TitleLineStyle(
            colorSlot = TitleColorSlot.DEFAULT,
            preset0Argb = 0xFF6FD4D4.toInt(),
            preset1Argb = 0xFF7EB8FF.toInt(),
        )
        val SourceDefault = TitleLineStyle(
            colorSlot = TitleColorSlot.DEFAULT,
            preset0Argb = 0xFF7A8899.toInt(),
            preset1Argb = 0xFFB8C0CC.toInt(),
        )
    }
}

/** 编码：slot,p0,p1[,fontScale] */
fun encodeTitleLineStyle(style: TitleLineStyle): String =
    listOf(
        style.colorSlot.ordinal,
        style.preset0Argb,
        style.preset1Argb,
        style.sanitizedFontScale(),
    ).joinToString(",")

fun decodeTitleLineStyle(raw: String?, fallback: TitleLineStyle): TitleLineStyle {
    if (raw.isNullOrBlank()) return fallback
    val bits = raw.split(',')
    if (bits.size < 3) return fallback
    val slot = TitleColorSlot.fromOrdinal(bits[0].toIntOrNull() ?: 0)
    val p0 = bits[1].toIntOrNull() ?: fallback.preset0Argb
    val p1 = bits[2].toIntOrNull() ?: fallback.preset1Argb
    val fontScale = bits.getOrNull(3)?.toFloatOrNull()?.takeIf { it.isFinite() }
        ?: fallback.fontScale
    return TitleLineStyle(
        colorSlot = slot,
        preset0Argb = p0,
        preset1Argb = p1,
        fontScale = fontScale,
    ).sanitized()
}

/** 全屏播放页显示偏好（雨夜 / 字号 / UI 缩放 / 黑胶位置等），客户端持久化。 */
data class PlayerDisplayPrefs(
    val rainNightEnabled: Boolean = true,
    /** 歌词字号倍率：0.75 .. 1.50 */
    val fontScale: Float = 1f,
    /** 歌词行间距（单侧 padding，dp）：0 .. 28；计入行槽高度 */
    val lyricLineSpacingDp: Float = 10f,
    /** 播放行上方展示的「已播放」句数：0 .. 3（不含当前播放行） */
    val lyricPlayedCount: Int = 2,
    /** 播放行下方展示的「待播放」句数：0 .. 3（不含当前播放行） */
    val lyricUpcomingCount: Int = 2,
    /** 整体 UI 缩放：0.80 .. 1.25 */
    val uiScale: Float = 1f,
    /** 黑胶水平偏移（dp），负左正右 */
    val vinylOffsetXDp: Float = 0f,
    /** 黑胶垂直偏移（dp），负上正下；绝对居中开启时忽略 */
    val vinylOffsetYDp: Float = 0f,
    /** 黑胶绝对垂直居中（相对整屏）；开启后忽略垂直偏移 */
    val vinylAbsoluteCenter: Boolean = false,
    /** 歌词水平偏移（dp），负左正右 */
    val lyricOffsetXDp: Float = 0f,
    /**
     * 竖屏：歌词 band 整体垂直偏移（dp），负上正下；
     * band 内播放行仍相对视口居中跟滚。
     */
    val lyricOffsetYDp: Float = 0f,
    /**
     * 动态歌词：按黑胶右缘收缩歌词可用宽度；
     * 左右对称伸缩，保持中心（含 [lyricOffsetXDp]）不变。
     */
    val dynamicLyrics: Boolean = false,
    /** 完整封面：封面铺满中心，无轴心镂空 */
    val vinylFullCover: Boolean = false,
    /**
     * 黑胶整体大小（绕中心缩放盘面+封面）：[VINYL_SIZE_SCALE_MIN] .. [VINYL_SIZE_SCALE_MAX]
     */
    val vinylSizeScale: Float = 1f,
    /**
     * 外圈黑胶倍率：只放大/缩小黑圈纹路面，封面绝对尺寸不变（仍只随 [vinylSizeScale]）。
     * 黑胶外层关闭时忽略。
     */
    val vinylOuterScale: Float = 1f,
    /**
     * 黑胶外层：封面周围的纹路盘面。
     * 关闭后只保留圆形封面，外圈半径、中心半径、颜色与完整封面不可用。
     */
    val vinylOuterEnabled: Boolean = true,
    /**
     * 横屏专注页是否显示黑胶。关闭后只隐藏盘面和黑胶动画，
     * 左栏占位、歌词和曲谱位置都不变。
     */
    val landscapeVinylVisible: Boolean = true,
    /**
     * 中心黑胶半径：相对「整体大小 = 100%」时的基准盘比例；
     * 与 [vinylOuterScale] 解耦。完整封面开启时忽略。
     */
    val vinylCenterRadiusFrac: Float = 0.20f,
    /** 黑胶配色预设 */
    val vinylColorStyle: VinylColorStyle = VinylColorStyle.BLACK,
    /** 当前生效的自定义盘面色 ARGB（与活动预设位同步） */
    val vinylCustomBaseArgb: Int = 0xFF2A2A32.toInt(),
    /** 当前生效的自定义纹理色 ARGB（与活动预设位同步） */
    val vinylCustomGrooveArgb: Int = 0xFFE8E8F0.toInt(),
    /** 自选 5 档预设 */
    val vinylCustomPresets: List<VinylCustomPreset> = defaultVinylCustomPresets(),
    /** 当前自选预设位：0 .. 4 */
    val vinylCustomPresetIndex: Int = 0,
    /** 底部播放组件常显 */
    val transportAlwaysVisible: Boolean = false,
    /**
     * 吸附式播放组件：开启贴底（仅上方圆角）；
     * 关闭则悬浮，四角圆角，并用 [transportBottomInsetDp] 离底。
     */
    val transportDocked: Boolean = true,
    /**
     * 悬浮态离底距离（dp）；吸附开启时忽略且设置项不可编辑。
     */
    val transportBottomInsetDp: Float = 16f,
    /**
     * 竖屏：播放控件（进度条 / 模式 / 切歌 / 播放 / 喜欢）垂直偏移（dp），负上正下；
     * 不含底部设置条，设置条保持默认贴底区域。
     */
    val portraitTransportOffsetYDp: Float = 0f,
    /**
     * 黑胶选歌：横屏长按黑胶进入扑克牌式队列选歌。
     */
    val vinylSongPickEnabled: Boolean = false,
    /**
     * 活跃光晕：三光球对应低/中/高音，随频谱增强发光；
     * 开启时背景光球运动略加快。
     */
    val activeHalo: Boolean = false,
    /**
     * 点选歌词后自动播放：开启则从选中句开始播放；
     * 关闭则仅跳转进度，不改变播放/暂停状态。
     */
    val lyricTapAutoPlay: Boolean = false,
    /**
     * 播放页屏幕常亮：停留在当前方向的全屏播放页时不自动熄屏。
     * 竖屏 / 横屏各自一份偏好，互不影响。
     */
    val keepScreenOn: Boolean = false,
    /** 标题信息（歌名/歌手）水平对齐 */
    val titleAlign: TitleAlignMode = TitleAlignMode.VINYL,
    /** 标题垂直偏移（dp），负上正下；叠在默认上边距之上 */
    val titleOffsetYDp: Float = 0f,
    /** 歌名颜色样式 */
    val titleNameStyle: TitleLineStyle = TitleLineStyle.NameDefault,
    /** 制作人颜色样式（保留读写，横屏歌手改走 [titleSourceStyle]） */
    val titleArtistStyle: TitleLineStyle = TitleLineStyle.ArtistDefault,
    /** 横屏歌手颜色样式（原歌单行档位，配置键不变） */
    val titleSourceStyle: TitleLineStyle = TitleLineStyle.SourceDefault,
    /**
     * 黑胶手势阻尼（切歌灵敏度）：默认 0.5 与历史阈值一致；
     * 值越高越灵敏（提交位移/甩速阈值越低）。
     */
    val vinylGestureDamping: Float = 0.5f,
    /**
     * 黑胶连转速度倍率：1 = 历史 28 秒一圈。
     * 横屏 / 竖屏播放页各一份偏好。
     */
    val vinylSpinSpeed: Float = VINYL_SPIN_SPEED_DEFAULT,
    /** 横屏「播放中」歌词样式 */
    val lyricPlayingStyle: LyricRoleStyle = LyricRoleStyle.PlayingDefault,
    /** 横屏「已播放」歌词样式 */
    val lyricPlayedStyle: LyricRoleStyle = LyricRoleStyle.PlayedDefault,
    /** 横屏「未播放」歌词样式 */
    val lyricUnplayedStyle: LyricRoleStyle = LyricRoleStyle.UnplayedDefault,
    /** 自定义背景总开关（横/竖屏各一份；横屏这一份给专注模式） */
    val customBackgroundEnabled: Boolean = false,
    /** 5 档背景预设（横/竖屏文件隔离；横屏专注与动态共用这一份） */
    val backgroundPresets: List<PlayerBackgroundPreset> = defaultBackgroundPresets(),
    /** 专注 / 竖屏当前选用的背景预设位 0..4（仅 usable 时真正铺底） */
    val backgroundPresetIndex: Int = 0,
    /**
     * 横屏动态页的自定义背景开关。
     * 预设内容与专注共用，避免同一张背景设两遍；开不开、用哪一档分开记。
     */
    val dynamicCustomBackgroundEnabled: Boolean = false,
    /** 横屏动态页当前选用的背景预设位 0..4 */
    val dynamicBackgroundPresetIndex: Int = 0,
    /**
     * 竖屏歌词页背景透明度：0 .. 1。
     * 越高则阅读磨砂越淡、自定义背景越可见；0 为当前默认满强度磨砂。
     */
    val lyricBackgroundTransparency: Float = 0f,
    /**
     * 竖屏：底部灰色容器是否包含进度条 / 时长 / 播放控件。
     * 关闭时仅包裹设置条（历史行为）；开启后半透明底扩展到整块播放组件。
     */
    val portraitTransportContainerInclude: Boolean = false,
    /**
     * 竖屏歌词页：无操作一段时间后清屏（隐藏所选 chrome）。
     * 开启后歌词在整屏垂直居中，忽略 [lyricOffsetYDp]。
     */
    val portraitLyricAutoClear: Boolean = false,
    /** 无操作后清屏等待秒数 */
    val portraitLyricAutoClearSeconds: Int = AUTO_CLEAR_SECONDS_DEFAULT,
    /** 清屏范围：顶部标题栏 */
    val portraitLyricAutoClearTop: Boolean = true,
    /** 清屏范围：底部播放控件（进度 / 切歌 / 播放） */
    val portraitLyricAutoClearTransport: Boolean = true,
    /** 清屏范围：最底部工具栏 */
    val portraitLyricAutoClearToolbar: Boolean = true,
    /**
     * 竖屏设置：有翻译歌词时显示译文。横屏播放页共用。
     * 无译文的歌曲仍走原歌词。默认覆盖原文；[portraitLyricTranslationCoexist] 为并存。
     */
    val portraitLyricPreferTranslation: Boolean = false,
    /** 竖屏翻译：与原文并存（默认 false = 覆盖原歌词） */
    val portraitLyricTranslationCoexist: Boolean = false,
    /** 并存时原文在上（false 则原文在下） */
    val portraitLyricOriginalOnTop: Boolean = true,
    /** 并存时其余行也显示译文；关闭则只有播放中显示译文 */
    val portraitLyricOthersShowTranslation: Boolean = true,
    /** 竖屏：封面态进度条上方显示预览歌词 */
    val portraitPreviewLyricEnabled: Boolean = false,
    /** 预览歌词行数（含当前播放行）：1 .. 3 */
    val portraitPreviewLyricCount: Int = PREVIEW_LYRIC_COUNT_DEFAULT,
    /** 预览「播放中」颜色 ARGB */
    val portraitPreviewLyricPlayingArgb: Int = LyricRoleStyle.DEFAULT_PLAYING_ARGB,
    /** 预览「待播放」颜色 ARGB */
    val portraitPreviewLyricUpcomingArgb: Int = LyricRoleStyle.DEFAULT_UNPLAYED_ARGB,
    /**
     * 预览精美动画：开启则切句动画与歌词页一致，并尊重逐字渲染；
     * 关闭则无切句动画、强制整句显示。
     */
    val portraitPreviewLyricFancy: Boolean = false,
    /** 预览歌词水平对齐 */
    val portraitPreviewLyricAlign: PreviewLyricAlign = PreviewLyricAlign.CENTER,
    /**
     * 预览歌词垂直偏移（dp）：负值上移。
     * 贴底默认 0；向下会叠进度条，故上限为 0，主要留给上移。
     */
    val portraitPreviewLyricOffsetYDp: Float = 0f,
    /** 预览歌词行间距（dp） */
    val portraitPreviewLyricLineSpacingDp: Float = PREVIEW_LYRIC_LINE_SPACING_DEFAULT,
    /** 预览「播放中」字号（sp） */
    val portraitPreviewLyricPlayingFontSp: Float = PREVIEW_LYRIC_PLAYING_FONT_DEFAULT,
    /** 预览「待播放」字号（sp） */
    val portraitPreviewLyricUpcomingFontSp: Float = PREVIEW_LYRIC_UPCOMING_FONT_DEFAULT,
    /**
     * 竖屏播放页标题处显示歌手。默认关闭。
     * 打开后可点歌手名进入对应歌手页。
     */
    val portraitArtistVisible: Boolean = false,
    /** 歌手显示位置：歌名下方，或接到歌名末尾。 */
    val portraitArtistPlacement: PortraitArtistPlacement = PortraitArtistPlacement.Below,
    /**
     * 横屏弹幕陪伴：从高赞评论拉单向弹幕。
     * 关闭后密度 / 区域 / 流速仍保留，仅不可编辑。
     */
    val danmakuCompanionEnabled: Boolean = false,
    /** 同时在场弹幕条数档：1 .. 8 */
    val danmakuDensity: Int = DANMAKU_DENSITY_DEFAULT,
    /** 弹幕出现区域 */
    val danmakuRegion: DanmakuRegion = DanmakuRegion.UPPER,
    /** 流速倍率：0.5 .. 2.0 */
    val danmakuSpeed: Float = DANMAKU_SPEED_DEFAULT,
    /** 弹幕整体大小倍率：1 = 默认字号 / 头像 / 高度 */
    val danmakuScale: Float = DANMAKU_SCALE_DEFAULT,
    /**
     * 横屏播放页类型。竖屏偏好文件也会写入该键，但不参与竖屏布局。
     */
    val landscapePageType: LandscapePlayerPageType = LandscapePlayerPageType.Focus,
    /** 竖屏播放页样式。横屏偏好文件也会写入该键，但不参与横屏布局。 */
    val portraitPlayerMode: PortraitPlayerMode = PortraitPlayerMode.Classic,
    /** 梦境歌词字号倍率。不读经典模式的 [fontScale]。 */
    val dreamLyricScale: Float = 1f,
    /** 梦境歌词是否带译文。不读经典模式的译文开关。 */
    val dreamShowTranslation: Boolean = true,
    /** 梦境点选歌词后自动开播。不读经典模式的自动播放。 */
    val dreamLyricTapAutoPlay: Boolean = false,
    /** 梦境封面态是否显示歌手。 */
    val dreamArtistVisible: Boolean = true,
    /** 梦境歌名字号倍率，1 为设计稿 17sp。 */
    val dreamTitleScale: Float = 1f,
    /** 梦境歌手字号倍率，1 为设计稿 14sp。 */
    val dreamArtistScale: Float = 1f,
    /** 梦境播放页常亮。不读经典模式的常亮。 */
    val dreamKeepScreenOn: Boolean = false,
    /**
     * 横屏动态页：方封、歌名、歌手、专辑整列的水平偏移（dp），负左正右。
     * 专注页黑胶位移不共用这一项。
     */
    val dynamicCoverOffsetXDp: Float = 0f,
    /** 动态页右侧歌词水平偏移（dp），负左正右。不与专注页歌词位移共用。 */
    val dynamicLyricOffsetXDp: Float = 0f,
    /**
     * 动态页左侧封面外层磨砂。1 为现在的白框，0 为外层透出虚化封面。
     */
    val dynamicCoverGlass: Float = 1f,
    /** 动态页播放中歌词。默认深色，不改专注页样式。 */
    val dynamicLyricPlayingStyle: LyricRoleStyle = LyricRoleStyle.DynamicPlayingDefault,
    /** 动态页已播放歌词。 */
    val dynamicLyricPlayedStyle: LyricRoleStyle = LyricRoleStyle.DynamicPlayedDefault,
    /** 动态页未播放歌词。 */
    val dynamicLyricUnplayedStyle: LyricRoleStyle = LyricRoleStyle.DynamicUnplayedDefault,
    /** 影院页运镜强度：0 = 静止机位，1 = 完整推拉 / 漂移 / 视差。 */
    val cinemaCameraMotion: Float = CINEMA_CAMERA_MOTION_DEFAULT,
    /** 影院页歌词景深：关掉后所有歌词等大等亮，便于阅读。 */
    val cinemaLyricDepth: Boolean = true,
    /** 影院页频谱灯光：舞台光与封面光门跟随低频 / 中频 / 高频呼吸。 */
    val cinemaSpectrumLighting: Boolean = true,
    /** 电影页漂浮的点阵立方体 / 圆柱 / 棱锥。 */
    val movieDotShapes: Boolean = true,
    /** 电影页背景推拉、点阵与高亮字跟随低频和高频呼吸。 */
    val movieSpectrumPulse: Boolean = true,
    /** 电影页底部小字预告接下来两句。 */
    val movieUpcomingLines: Boolean = true,
) {
    fun activeCustomPreset(): VinylCustomPreset =
        vinylCustomPresets.getOrElse(vinylCustomPresetIndex.coerceIn(0, VINYL_CUSTOM_PRESET_COUNT - 1)) {
            VinylCustomPreset(vinylCustomBaseArgb, vinylCustomGrooveArgb)
        }

    /** 1.0× = 28 秒一圈；调速时按当前角继续转。 */
    fun vinylSpinPeriodMs(): Int {
        val speed = vinylSpinSpeed.finiteCoerceIn(
            VINYL_SPIN_SPEED_MIN,
            VINYL_SPIN_SPEED_MAX,
            VINYL_SPIN_SPEED_DEFAULT,
        )
        return (VINYL_SPIN_PERIOD_DEFAULT_MS / speed).roundToInt().coerceIn(
            VINYL_SPIN_PERIOD_MIN_MS,
            VINYL_SPIN_PERIOD_MAX_MS,
        )
    }

    /** 切换自选预设位，并同步当前生效色。 */
    fun withCustomPresetIndex(index: Int): PlayerDisplayPrefs {
        val i = index.coerceIn(0, VINYL_CUSTOM_PRESET_COUNT - 1)
        val presets = sanitizeCustomPresets(vinylCustomPresets, vinylCustomBaseArgb, vinylCustomGrooveArgb)
        val p = presets[i]
        return copy(
            vinylCustomPresets = presets,
            vinylCustomPresetIndex = i,
            vinylCustomBaseArgb = p.baseArgb,
            vinylCustomGrooveArgb = p.grooveArgb,
            vinylColorStyle = VinylColorStyle.CUSTOM,
        )
    }

    /** 更新当前预设位颜色并即时生效（自动保存路径用）。 */
    fun withActiveCustomColors(baseArgb: Int, grooveArgb: Int): PlayerDisplayPrefs {
        val i = vinylCustomPresetIndex.coerceIn(0, VINYL_CUSTOM_PRESET_COUNT - 1)
        val presets = sanitizeCustomPresets(vinylCustomPresets, vinylCustomBaseArgb, vinylCustomGrooveArgb)
            .toMutableList()
        presets[i] = VinylCustomPreset(baseArgb, grooveArgb)
        return copy(
            vinylCustomPresets = presets,
            vinylCustomPresetIndex = i,
            vinylCustomBaseArgb = baseArgb,
            vinylCustomGrooveArgb = grooveArgb,
            vinylColorStyle = VinylColorStyle.CUSTOM,
        )
    }

    /**
     * 自定义背景已开启且当前预设可用时返回该预设，否则 null。
     * [dynamic] 为真时读动态页自己的开关和档位，预设列表仍是同一份。
     */
    fun resolvedCustomBackground(dynamic: Boolean = false): PlayerBackgroundPreset? {
        val enabled = if (dynamic) dynamicCustomBackgroundEnabled else customBackgroundEnabled
        if (!enabled) return null
        val index = if (dynamic) dynamicBackgroundPresetIndex else backgroundPresetIndex
        val p = backgroundPresets.getOrElse(
            index.coerceIn(0, BACKGROUND_PRESET_COUNT - 1),
        ) { PlayerBackgroundPreset() }
        return p.takeIf { it.isUsable }
    }

    fun withBackgroundPresetIndex(index: Int, dynamic: Boolean = false): PlayerDisplayPrefs {
        val i = index.coerceIn(0, BACKGROUND_PRESET_COUNT - 1)
        val presets = sanitizeBackgroundPresets(backgroundPresets)
        return if (dynamic) {
            copy(backgroundPresets = presets, dynamicBackgroundPresetIndex = i)
        } else {
            copy(backgroundPresets = presets, backgroundPresetIndex = i)
        }
    }

    fun withBackgroundPresetAt(
        index: Int,
        preset: PlayerBackgroundPreset,
        dynamic: Boolean = false,
    ): PlayerDisplayPrefs {
        val i = index.coerceIn(0, BACKGROUND_PRESET_COUNT - 1)
        val presets = sanitizeBackgroundPresets(backgroundPresets).toMutableList()
        presets[i] = preset.sanitized()
        return if (dynamic) {
            copy(backgroundPresets = presets, dynamicBackgroundPresetIndex = i)
        } else {
            copy(backgroundPresets = presets, backgroundPresetIndex = i)
        }
    }

    fun resetBackgroundPresetAt(index: Int, dynamic: Boolean = false): PlayerDisplayPrefs {
        val i = index.coerceIn(0, BACKGROUND_PRESET_COUNT - 1)
        val presets = sanitizeBackgroundPresets(backgroundPresets).toMutableList()
        presets[i] = PlayerBackgroundPreset()
        return if (dynamic) {
            copy(backgroundPresets = presets, dynamicBackgroundPresetIndex = i)
        } else {
            copy(backgroundPresets = presets, backgroundPresetIndex = i)
        }
    }

    fun sanitized(): PlayerDisplayPrefs {
        val presets = sanitizeCustomPresets(
            vinylCustomPresets,
            vinylCustomBaseArgb,
            vinylCustomGrooveArgb,
        )
        val index = vinylCustomPresetIndex.coerceIn(0, VINYL_CUSTOM_PRESET_COUNT - 1)
        val active = presets[index]
        val bgPresets = sanitizeBackgroundPresets(backgroundPresets)
        val bgIndex = backgroundPresetIndex.coerceIn(0, BACKGROUND_PRESET_COUNT - 1)
        val dynamicBgIndex = dynamicBackgroundPresetIndex.coerceIn(0, BACKGROUND_PRESET_COUNT - 1)
        val clearNoneSelected = portraitLyricAutoClear &&
            !portraitLyricAutoClearTop &&
            !portraitLyricAutoClearTransport &&
            !portraitLyricAutoClearToolbar
        return copy(
            fontScale = fontScale.finiteCoerceIn(FONT_MIN, FONT_MAX, 1f),
            lyricLineSpacingDp = lyricLineSpacingDp.finiteCoerceIn(
                LINE_SPACING_MIN,
                LINE_SPACING_MAX,
                LINE_SPACING_DEFAULT,
            ),
            lyricPlayedCount = lyricPlayedCount.coerceIn(
                LYRIC_AROUND_MIN,
                PORTRAIT_LYRIC_AROUND_MAX,
            ),
            lyricUpcomingCount = lyricUpcomingCount.coerceIn(
                LYRIC_AROUND_MIN,
                PORTRAIT_LYRIC_AROUND_MAX,
            ),
            uiScale = uiScale.finiteCoerceIn(UI_MIN, UI_MAX, 1f),
            vinylOffsetXDp = vinylOffsetXDp.finiteCoerceIn(VINYL_OFFSET_MIN, VINYL_OFFSET_MAX, 0f),
            vinylOffsetYDp = vinylOffsetYDp.finiteCoerceIn(VINYL_OFFSET_Y_MIN, VINYL_OFFSET_Y_MAX, 0f),
            lyricOffsetXDp = lyricOffsetXDp.finiteCoerceIn(LYRIC_OFFSET_MIN, LYRIC_OFFSET_MAX, 0f),
            lyricOffsetYDp = lyricOffsetYDp.finiteCoerceIn(LYRIC_OFFSET_MIN, LYRIC_OFFSET_MAX, 0f),
            titleOffsetYDp = titleOffsetYDp.finiteCoerceIn(
                TITLE_OFFSET_Y_MIN,
                TITLE_OFFSET_Y_MAX,
                0f,
            ),
            dynamicCoverOffsetXDp = dynamicCoverOffsetXDp.finiteCoerceIn(
                DYNAMIC_COVER_OFFSET_X_MIN,
                DYNAMIC_COVER_OFFSET_X_MAX,
                0f,
            ),
            dynamicLyricOffsetXDp = dynamicLyricOffsetXDp.finiteCoerceIn(
                DYNAMIC_LYRIC_OFFSET_X_MIN,
                DYNAMIC_LYRIC_OFFSET_X_MAX,
                0f,
            ),
            dynamicCoverGlass = dynamicCoverGlass.finiteCoerceIn(
                DYNAMIC_COVER_GLASS_MIN,
                DYNAMIC_COVER_GLASS_MAX,
                1f,
            ),
            dynamicLyricPlayingStyle = dynamicLyricPlayingStyle.sanitized(),
            dynamicLyricPlayedStyle = dynamicLyricPlayedStyle.sanitized(),
            dynamicLyricUnplayedStyle = dynamicLyricUnplayedStyle.sanitized(),
            cinemaCameraMotion = cinemaCameraMotion.finiteCoerceIn(
                CINEMA_CAMERA_MOTION_MIN,
                CINEMA_CAMERA_MOTION_MAX,
                CINEMA_CAMERA_MOTION_DEFAULT,
            ),
            transportBottomInsetDp = transportBottomInsetDp.finiteCoerceIn(
                TRANSPORT_BOTTOM_INSET_MIN,
                TRANSPORT_BOTTOM_INSET_MAX,
                16f,
            ),
            portraitTransportOffsetYDp = portraitTransportOffsetYDp.finiteCoerceIn(
                PORTRAIT_TRANSPORT_OFFSET_Y_MIN,
                PORTRAIT_TRANSPORT_OFFSET_Y_MAX,
                0f,
            ),
            vinylSizeScale = vinylSizeScale.finiteCoerceIn(
                VINYL_SIZE_SCALE_MIN,
                VINYL_SIZE_SCALE_MAX,
                1f,
            ),
            vinylOuterScale = vinylOuterScale.finiteCoerceIn(
                VINYL_OUTER_SCALE_MIN,
                VINYL_OUTER_SCALE_MAX,
                1f,
            ),
            vinylCenterRadiusFrac = vinylCenterRadiusFrac.finiteCoerceIn(
                VINYL_CENTER_RADIUS_MIN,
                VINYL_CENTER_RADIUS_MAX,
                0.20f,
            ),
            vinylCustomPresets = presets,
            vinylCustomPresetIndex = index,
            vinylCustomBaseArgb = active.baseArgb,
            vinylCustomGrooveArgb = active.grooveArgb,
            vinylGestureDamping = vinylGestureDamping.finiteCoerceIn(
                VINYL_GESTURE_DAMPING_MIN,
                VINYL_GESTURE_DAMPING_MAX,
                0.5f,
            ),
            vinylSpinSpeed = vinylSpinSpeed.finiteCoerceIn(
                VINYL_SPIN_SPEED_MIN,
                VINYL_SPIN_SPEED_MAX,
                VINYL_SPIN_SPEED_DEFAULT,
            ),
            lyricPlayingStyle = lyricPlayingStyle.sanitized(),
            lyricPlayedStyle = lyricPlayedStyle.sanitized(),
            lyricUnplayedStyle = lyricUnplayedStyle.sanitized(),
            titleNameStyle = titleNameStyle.sanitized(),
            titleArtistStyle = titleArtistStyle.sanitized(),
            titleSourceStyle = titleSourceStyle.sanitized(),
            backgroundPresets = bgPresets,
            backgroundPresetIndex = bgIndex,
            dynamicBackgroundPresetIndex = dynamicBgIndex,
            lyricBackgroundTransparency = lyricBackgroundTransparency.finiteCoerceIn(
                LYRIC_BG_TRANSPARENCY_MIN,
                LYRIC_BG_TRANSPARENCY_MAX,
                0f,
            ),
            portraitLyricAutoClearSeconds = portraitLyricAutoClearSeconds.coerceIn(
                AUTO_CLEAR_SECONDS_MIN,
                AUTO_CLEAR_SECONDS_MAX,
            ),
            portraitLyricAutoClearTop = portraitLyricAutoClearTop || clearNoneSelected,
            portraitLyricAutoClearTransport = portraitLyricAutoClearTransport || clearNoneSelected,
            portraitLyricAutoClearToolbar = portraitLyricAutoClearToolbar || clearNoneSelected,
            portraitPreviewLyricCount = portraitPreviewLyricCount.coerceIn(
                PREVIEW_LYRIC_COUNT_MIN,
                PREVIEW_LYRIC_COUNT_MAX,
            ),
            portraitPreviewLyricOffsetYDp = portraitPreviewLyricOffsetYDp.finiteCoerceIn(
                PREVIEW_LYRIC_OFFSET_Y_MIN,
                PREVIEW_LYRIC_OFFSET_Y_MAX,
                0f,
            ),
            portraitPreviewLyricLineSpacingDp = portraitPreviewLyricLineSpacingDp.finiteCoerceIn(
                PREVIEW_LYRIC_LINE_SPACING_MIN,
                PREVIEW_LYRIC_LINE_SPACING_MAX,
                PREVIEW_LYRIC_LINE_SPACING_DEFAULT,
            ),
            portraitPreviewLyricPlayingFontSp = portraitPreviewLyricPlayingFontSp.finiteCoerceIn(
                PREVIEW_LYRIC_FONT_MIN,
                PREVIEW_LYRIC_FONT_MAX,
                PREVIEW_LYRIC_PLAYING_FONT_DEFAULT,
            ),
            portraitPreviewLyricUpcomingFontSp = portraitPreviewLyricUpcomingFontSp.finiteCoerceIn(
                PREVIEW_LYRIC_FONT_MIN,
                PREVIEW_LYRIC_FONT_MAX,
                PREVIEW_LYRIC_UPCOMING_FONT_DEFAULT,
            ),
            danmakuDensity = danmakuDensity.coerceIn(DANMAKU_DENSITY_MIN, DANMAKU_DENSITY_MAX),
            danmakuSpeed = danmakuSpeed.finiteCoerceIn(
                DANMAKU_SPEED_MIN,
                DANMAKU_SPEED_MAX,
                DANMAKU_SPEED_DEFAULT,
            ),
            danmakuScale = danmakuScale.finiteCoerceIn(
                DANMAKU_SCALE_MIN,
                DANMAKU_SCALE_MAX,
                DANMAKU_SCALE_DEFAULT,
            ),
            dreamLyricScale = dreamLyricScale.finiteCoerceIn(FONT_MIN, FONT_MAX, 1f),
            dreamTitleScale = dreamTitleScale.finiteCoerceIn(
                DREAM_TEXT_SCALE_MIN,
                DREAM_TEXT_SCALE_MAX,
                1f,
            ),
            dreamArtistScale = dreamArtistScale.finiteCoerceIn(
                DREAM_TEXT_SCALE_MIN,
                DREAM_TEXT_SCALE_MAX,
                1f,
            ),
        )
    }

    companion object {
        const val FONT_MIN = 0.75f
        const val FONT_MAX = 1.50f
        const val DREAM_TEXT_SCALE_MIN = 0.85f
        const val DREAM_TEXT_SCALE_MAX = 1.35f
        const val LINE_SPACING_MIN = 0f
        const val LINE_SPACING_MAX = 28f
        const val LINE_SPACING_DEFAULT = 10f
        /** 竖屏歌词样式：行间距默认与编辑器「0」一致 */
        const val PORTRAIT_LINE_SPACING_DEFAULT = 0f
        const val LYRIC_AROUND_MIN = 0
        const val LYRIC_AROUND_MAX = 3
        const val LYRIC_AROUND_DEFAULT = 2
        /** 竖屏展示区域更大，已播/未播可到 10 */
        const val PORTRAIT_LYRIC_AROUND_MAX = 10
        const val PORTRAIT_LYRIC_AROUND_DEFAULT = 6
        const val PREVIEW_LYRIC_COUNT_MIN = 1
        const val PREVIEW_LYRIC_COUNT_MAX = 3
        const val PREVIEW_LYRIC_COUNT_DEFAULT = 2
        /** 上移空间加大；禁止下移以免叠进度条 */
        const val PREVIEW_LYRIC_OFFSET_Y_MIN = -120f
        const val PREVIEW_LYRIC_OFFSET_Y_MAX = 0f
        const val PREVIEW_LYRIC_LINE_SPACING_MIN = 0f
        const val PREVIEW_LYRIC_LINE_SPACING_MAX = 20f
        const val PREVIEW_LYRIC_LINE_SPACING_DEFAULT = 4f
        const val PREVIEW_LYRIC_FONT_MIN = 12f
        const val PREVIEW_LYRIC_FONT_MAX = 28f
        const val PREVIEW_LYRIC_PLAYING_FONT_DEFAULT = 16f
        const val PREVIEW_LYRIC_UPCOMING_FONT_DEFAULT = 13f
        const val DANMAKU_DENSITY_MIN = 1
        const val DANMAKU_DENSITY_MAX = 8
        const val DANMAKU_DENSITY_DEFAULT = 4
        const val DANMAKU_OFFSET_Y_MIN = 6f
        const val DANMAKU_OFFSET_Y_MAX = 72f
        const val DANMAKU_OFFSET_Y_DEFAULT = 16f
        const val DANMAKU_SPEED_MIN = 0.50f
        const val DANMAKU_SPEED_MAX = 2.00f
        const val DANMAKU_SPEED_DEFAULT = 1.00f
        const val DANMAKU_SCALE_MIN = 0.75f
        const val DANMAKU_SCALE_MAX = 1.40f
        const val DANMAKU_SCALE_DEFAULT = 1.00f
        const val UI_MIN = 0.80f
        const val UI_MAX = 1.25f
        const val VINYL_OFFSET_MIN = -56f
        const val VINYL_OFFSET_MAX = 56f
        /** 竖屏黑胶垂直偏移：相对水平范围放大 1.5 倍 */
        const val VINYL_OFFSET_Y_MIN = -84f
        const val VINYL_OFFSET_Y_MAX = 84f
        const val LYRIC_OFFSET_MIN = -72f
        const val LYRIC_OFFSET_MAX = 72f
        /** 动态页封面信息列水平偏移 */
        const val DYNAMIC_COVER_OFFSET_X_MIN = -120f
        const val DYNAMIC_COVER_OFFSET_X_MAX = 200f
        const val DYNAMIC_LYRIC_OFFSET_X_MIN = -160f
        const val DYNAMIC_LYRIC_OFFSET_X_MAX = 160f
        const val DYNAMIC_COVER_GLASS_MIN = 0f
        const val DYNAMIC_COVER_GLASS_MAX = 1f
        /** 影院页运镜强度 */
        const val CINEMA_CAMERA_MOTION_MIN = 0f
        const val CINEMA_CAMERA_MOTION_MAX = 1f
        const val CINEMA_CAMERA_MOTION_DEFAULT = 0.80f
        /** 标题信息垂直偏移 */
        const val TITLE_OFFSET_Y_MIN = -40f
        const val TITLE_OFFSET_Y_MAX = 72f
        /** 悬浮播放组件离底距离 */
        const val TRANSPORT_BOTTOM_INSET_MIN = 8f
        const val TRANSPORT_BOTTOM_INSET_MAX = 48f
        /** 竖屏播放控件（不含设置条）垂直偏移 */
        const val PORTRAIT_TRANSPORT_OFFSET_Y_MIN = -48f
        const val PORTRAIT_TRANSPORT_OFFSET_Y_MAX = 48f
        const val VINYL_CUSTOM_PRESET_COUNT = 5
        const val BACKGROUND_PRESET_COUNT = 5
        const val BG_OFFSET_MIN = 0f
        const val BG_OFFSET_MAX = 1f
        const val BG_SCALE_MIN = 0.60f
        const val BG_SCALE_MAX = 2.50f
        const val VINYL_SIZE_SCALE_MIN = 0.75f
        const val VINYL_SIZE_SCALE_MAX = 1.35f
        const val VINYL_OUTER_SCALE_MIN = 0.88f
        const val VINYL_OUTER_SCALE_MAX = 1.35f
        /** 中心黑胶挖孔（相对基准整体盘）；须大于轴心镂空、小于封面外缘 */
        const val VINYL_CENTER_RADIUS_MIN = 0.10f
        const val VINYL_CENTER_RADIUS_MAX = 0.42f
        /** 黑胶切歌手势阻尼（灵敏度）：0.15 最钝 … 1.0 最灵敏；0.5 = 历史默认 */
        const val VINYL_GESTURE_DAMPING_MIN = 0.15f
        const val VINYL_GESTURE_DAMPING_MAX = 1.00f
        /** 黑胶连转：1.0× = 历史 28 秒一圈 */
        const val VINYL_SPIN_SPEED_MIN = 0.50f
        const val VINYL_SPIN_SPEED_MAX = 2.00f
        const val VINYL_SPIN_SPEED_DEFAULT = 1.00f
        const val VINYL_SPIN_PERIOD_DEFAULT_MS = 28_000
        const val VINYL_SPIN_PERIOD_MIN_MS = 14_000
        const val VINYL_SPIN_PERIOD_MAX_MS = 56_000
        /** 竖屏歌词页背景透明度：0=满强度磨砂，1=背景近乎全透可见 */
        const val LYRIC_BG_TRANSPARENCY_MIN = 0f
        const val LYRIC_BG_TRANSPARENCY_MAX = 1f
        const val AUTO_CLEAR_SECONDS_MIN = 2
        const val AUTO_CLEAR_SECONDS_MAX = 30
        const val AUTO_CLEAR_SECONDS_DEFAULT = 5
    }
}

private fun Float.finiteCoerceIn(min: Float, max: Float, fallback: Float): Float {
    if (!isFinite()) return fallback
    return coerceIn(min, max)
}

private fun PlayerBackgroundPreset.sanitized(): PlayerBackgroundPreset = copy(
    imagePath = imagePath.trim(),
    offsetX = offsetX.finiteCoerceIn(
        PlayerDisplayPrefs.BG_OFFSET_MIN,
        PlayerDisplayPrefs.BG_OFFSET_MAX,
        0.5f,
    ),
    offsetY = offsetY.finiteCoerceIn(
        PlayerDisplayPrefs.BG_OFFSET_MIN,
        PlayerDisplayPrefs.BG_OFFSET_MAX,
        0.5f,
    ),
    scale = scale.finiteCoerceIn(
        PlayerDisplayPrefs.BG_SCALE_MIN,
        PlayerDisplayPrefs.BG_SCALE_MAX,
        1f,
    ),
    locked = locked && imagePath.isNotBlank(),
    // 插件 overlay 不走偏好；用户槽位不得把 Crop 铺满写进去
    coverFill = false,
)

private fun sanitizeBackgroundPresets(
    presets: List<PlayerBackgroundPreset>,
): List<PlayerBackgroundPreset> {
    val defaults = defaultBackgroundPresets()
    return List(PlayerDisplayPrefs.BACKGROUND_PRESET_COUNT) { i ->
        presets.getOrElse(i) { defaults[i] }.sanitized()
    }
}

/** path|ox|oy|scale|locked;... */
internal fun encodeBackgroundPresets(presets: List<PlayerBackgroundPreset>): String =
    sanitizeBackgroundPresets(presets).joinToString(";") { p ->
        val path = p.imagePath.replace("|", "").replace(";", "")
        "$path|${p.offsetX}|${p.offsetY}|${p.scale}|${if (p.locked) 1 else 0}"
    }

internal fun decodeBackgroundPresets(raw: String?): List<PlayerBackgroundPreset> {
    if (raw.isNullOrBlank()) return defaultBackgroundPresets()
    val parts = raw.split(';')
    return List(PlayerDisplayPrefs.BACKGROUND_PRESET_COUNT) { i ->
        val seg = parts.getOrNull(i)?.split('|') ?: return@List PlayerBackgroundPreset()
        PlayerBackgroundPreset(
            imagePath = seg.getOrNull(0).orEmpty(),
            offsetX = seg.getOrNull(1)?.toFloatOrNull() ?: 0.5f,
            offsetY = seg.getOrNull(2)?.toFloatOrNull() ?: 0.5f,
            scale = seg.getOrNull(3)?.toFloatOrNull() ?: 1f,
            locked = seg.getOrNull(4) == "1",
        ).sanitized()
    }
}

private fun sanitizeCustomPresets(
    presets: List<VinylCustomPreset>,
    fallbackBase: Int,
    fallbackGroove: Int,
): List<VinylCustomPreset> {
    val defaults = defaultVinylCustomPresets(fallbackBase, fallbackGroove)
    return List(PlayerDisplayPrefs.VINYL_CUSTOM_PRESET_COUNT) { i ->
        presets.getOrElse(i) { defaults[i] }
    }
}

class PlayerDisplayPrefsStore(
    context: Context,
    /** 横屏默认；竖屏传入 [PREFS_PORTRAIT] 以完全隔离。 */
    private val prefsName: String = PREFS,
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val portraitStore = prefsName == PREFS_PORTRAIT

    fun load(): PlayerDisplayPrefs {
        val loaded = runCatching { loadUnchecked().sanitized() }.getOrNull()
        if (loaded != null) return loaded
        // 损坏/类型错乱时回落默认并覆写，避免冷启动反复崩溃
        val fallback = defaultPrefs()
        runCatching { save(fallback) }
        return fallback
    }

    private fun defaultPrefs(): PlayerDisplayPrefs {
        val base = PlayerDisplayPrefs()
        if (!portraitStore) return base
        return base.copy(
            lyricLineSpacingDp = PlayerDisplayPrefs.PORTRAIT_LINE_SPACING_DEFAULT,
            lyricPlayedCount = PlayerDisplayPrefs.PORTRAIT_LYRIC_AROUND_DEFAULT,
            lyricUpcomingCount = PlayerDisplayPrefs.PORTRAIT_LYRIC_AROUND_DEFAULT,
        )
    }

    private fun loadUnchecked(): PlayerDisplayPrefs {
        val legacyBase = prefs.safeInt(
            KEY_VINYL_CUSTOM_BASE,
            0xFF2A2A32.toInt(),
        )
        val legacyGroove = prefs.safeInt(
            KEY_VINYL_CUSTOM_GROOVE,
            0xFFE8E8F0.toInt(),
        )
        val presets = decodeVinylCustomPresets(
            raw = prefs.safeString(KEY_VINYL_CUSTOM_PRESETS, null),
            fallbackBase = legacyBase,
            fallbackGroove = legacyGroove,
        )
        val index = prefs.safeInt(KEY_VINYL_CUSTOM_PRESET_INDEX, 0)
            .coerceIn(0, PlayerDisplayPrefs.VINYL_CUSTOM_PRESET_COUNT - 1)
        val active = presets[index]
        val legacyLyricFont = prefs.safeFloat(KEY_FONT, 1f).let {
            if (it.isFinite()) {
                it.coerceIn(PlayerDisplayPrefs.FONT_MIN, PlayerDisplayPrefs.FONT_MAX)
            } else {
                1f
            }
        }
        return PlayerDisplayPrefs(
            rainNightEnabled = prefs.safeBoolean(KEY_RAIN, true),
            fontScale = legacyLyricFont,
            lyricLineSpacingDp = prefs.safeFloat(
                KEY_LINE_SPACING,
                if (portraitStore) {
                    PlayerDisplayPrefs.PORTRAIT_LINE_SPACING_DEFAULT
                } else {
                    PlayerDisplayPrefs.LINE_SPACING_DEFAULT
                },
            ),
            lyricPlayedCount = prefs.safeInt(
                KEY_PLAYED_COUNT,
                if (portraitStore) {
                    PlayerDisplayPrefs.PORTRAIT_LYRIC_AROUND_DEFAULT
                } else {
                    PlayerDisplayPrefs.LYRIC_AROUND_DEFAULT
                },
            ),
            lyricUpcomingCount = prefs.safeInt(
                KEY_UPCOMING_COUNT,
                if (portraitStore) {
                    PlayerDisplayPrefs.PORTRAIT_LYRIC_AROUND_DEFAULT
                } else {
                    PlayerDisplayPrefs.LYRIC_AROUND_DEFAULT
                },
            ),
            uiScale = prefs.safeFloat(KEY_UI, 1f),
            vinylOffsetXDp = prefs.safeFloat(KEY_VINYL_X, 0f),
            vinylOffsetYDp = prefs.safeFloat(KEY_VINYL_Y, 0f),
            vinylAbsoluteCenter = prefs.safeBoolean(KEY_VINYL_ABS, false),
            lyricOffsetXDp = prefs.safeFloat(KEY_LYRIC_X, 0f),
            lyricOffsetYDp = prefs.safeFloat(KEY_LYRIC_Y, 0f),
            dynamicLyrics = prefs.safeBoolean(KEY_DYNAMIC_LYRICS, false),
            vinylFullCover = prefs.safeBoolean(KEY_VINYL_FULL_COVER, false),
            vinylSizeScale = prefs.safeFloat(
                KEY_VINYL_SIZE_SCALE,
                prefs.safeFloat(KEY_VINYL_RADIUS_SCALE_LEGACY, 1f),
            ),
            vinylOuterScale = prefs.safeFloat(KEY_VINYL_OUTER_SCALE, 1f),
            vinylOuterEnabled = prefs.safeBoolean(KEY_VINYL_OUTER_ENABLED, true),
            landscapeVinylVisible = prefs.safeBoolean(KEY_LANDSCAPE_VINYL_VISIBLE, true),
            vinylCenterRadiusFrac = prefs.safeFloat(KEY_VINYL_CENTER_RADIUS, 0.20f),
            vinylColorStyle = VinylColorStyle.fromOrdinal(prefs.safeInt(KEY_VINYL_COLOR, 0)),
            vinylCustomBaseArgb = active.baseArgb,
            vinylCustomGrooveArgb = active.grooveArgb,
            vinylCustomPresets = presets,
            vinylCustomPresetIndex = index,
            transportAlwaysVisible = prefs.safeBoolean(KEY_TRANSPORT_ALWAYS, false),
            transportDocked = prefs.safeBoolean(KEY_TRANSPORT_DOCKED, true),
            transportBottomInsetDp = prefs.safeFloat(KEY_TRANSPORT_BOTTOM_INSET, 16f),
            portraitTransportOffsetYDp = prefs.safeFloat(KEY_PORTRAIT_TRANSPORT_OFFSET_Y, 0f),
            vinylSongPickEnabled = prefs.safeBoolean(KEY_VINYL_SONG_PICK, false),
            activeHalo = prefs.safeBoolean(KEY_ACTIVE_HALO, false),
            lyricTapAutoPlay = prefs.safeBoolean(KEY_LYRIC_TAP_AUTO_PLAY, false),
            keepScreenOn = prefs.safeBoolean(KEY_KEEP_SCREEN_ON, false),
            titleAlign = TitleAlignMode.fromOrdinal(
                prefs.safeInt(KEY_TITLE_ALIGN, TitleAlignMode.VINYL.ordinal),
            ),
            titleOffsetYDp = prefs.safeFloat(KEY_TITLE_OFFSET_Y, 0f),
            titleNameStyle = decodeTitleLineStyle(
                prefs.safeString(KEY_TITLE_NAME_STYLE, null),
                TitleLineStyle.NameDefault,
            ),
            titleArtistStyle = decodeTitleLineStyle(
                prefs.safeString(KEY_TITLE_ARTIST_STYLE, null),
                TitleLineStyle.ArtistDefault,
            ),
            titleSourceStyle = decodeTitleLineStyle(
                prefs.safeString(KEY_TITLE_SOURCE_STYLE, null),
                TitleLineStyle.SourceDefault,
            ),
            vinylGestureDamping = prefs.safeFloat(KEY_VINYL_GESTURE_DAMPING, 0.5f),
            vinylSpinSpeed = prefs.safeFloat(
                KEY_VINYL_SPIN_SPEED,
                PlayerDisplayPrefs.VINYL_SPIN_SPEED_DEFAULT,
            ),
            lyricPlayingStyle = decodeLyricRoleStyle(
                prefs.safeString(KEY_LYRIC_PLAYING_STYLE, null),
                // 旧版全局字号迁移到各角色
                LyricRoleStyle.PlayingDefault.copy(fontScale = legacyLyricFont),
            ),
            lyricPlayedStyle = decodeLyricRoleStyle(
                prefs.safeString(KEY_LYRIC_PLAYED_STYLE, null),
                LyricRoleStyle.PlayedDefault.copy(fontScale = legacyLyricFont),
            ),
            lyricUnplayedStyle = decodeLyricRoleStyle(
                prefs.safeString(KEY_LYRIC_UNPLAYED_STYLE, null),
                LyricRoleStyle.UnplayedDefault.copy(fontScale = legacyLyricFont),
            ),
            customBackgroundEnabled = prefs.safeBoolean(KEY_CUSTOM_BG_ENABLED, false),
            backgroundPresets = decodeBackgroundPresets(
                prefs.safeString(KEY_BG_PRESETS, null),
            ),
            backgroundPresetIndex = prefs.safeInt(KEY_BG_PRESET_INDEX, 0)
                .coerceIn(0, PlayerDisplayPrefs.BACKGROUND_PRESET_COUNT - 1),
            dynamicCustomBackgroundEnabled = prefs.safeBoolean(
                KEY_DYNAMIC_CUSTOM_BG_ENABLED,
                false,
            ),
            dynamicBackgroundPresetIndex = prefs.safeInt(KEY_DYNAMIC_BG_PRESET_INDEX, 0)
                .coerceIn(0, PlayerDisplayPrefs.BACKGROUND_PRESET_COUNT - 1),
            lyricBackgroundTransparency = prefs.safeFloat(KEY_LYRIC_BG_TRANSPARENCY, 0f),
            portraitTransportContainerInclude = prefs.safeBoolean(
                KEY_PORTRAIT_TRANSPORT_CONTAINER_INCLUDE,
                false,
            ),
            portraitLyricAutoClear = prefs.safeBoolean(KEY_PORTRAIT_LYRIC_AUTO_CLEAR, false),
            portraitLyricAutoClearSeconds = prefs.safeInt(
                KEY_PORTRAIT_LYRIC_AUTO_CLEAR_SECONDS,
                PlayerDisplayPrefs.AUTO_CLEAR_SECONDS_DEFAULT,
            ),
            portraitLyricAutoClearTop = prefs.safeBoolean(
                KEY_PORTRAIT_LYRIC_AUTO_CLEAR_TOP,
                true,
            ),
            portraitLyricAutoClearTransport = prefs.safeBoolean(
                KEY_PORTRAIT_LYRIC_AUTO_CLEAR_TRANSPORT,
                true,
            ),
            portraitLyricAutoClearToolbar = prefs.safeBoolean(
                KEY_PORTRAIT_LYRIC_AUTO_CLEAR_TOOLBAR,
                true,
            ),
            portraitLyricPreferTranslation = prefs.safeBoolean(
                KEY_PORTRAIT_LYRIC_PREFER_TRANSLATION,
                false,
            ),
            portraitLyricTranslationCoexist = prefs.safeBoolean(
                KEY_PORTRAIT_LYRIC_TRANSLATION_COEXIST,
                false,
            ),
            portraitLyricOriginalOnTop = prefs.safeBoolean(
                KEY_PORTRAIT_LYRIC_ORIGINAL_ON_TOP,
                true,
            ),
            portraitLyricOthersShowTranslation = prefs.safeBoolean(
                KEY_PORTRAIT_LYRIC_OTHERS_SHOW_TRANSLATION,
                true,
            ),
            portraitPreviewLyricEnabled = prefs.safeBoolean(
                KEY_PORTRAIT_PREVIEW_LYRIC_ENABLED,
                false,
            ),
            portraitPreviewLyricCount = prefs.safeInt(
                KEY_PORTRAIT_PREVIEW_LYRIC_COUNT,
                PlayerDisplayPrefs.PREVIEW_LYRIC_COUNT_DEFAULT,
            ),
            portraitPreviewLyricPlayingArgb = prefs.safeInt(
                KEY_PORTRAIT_PREVIEW_LYRIC_PLAYING_ARGB,
                LyricRoleStyle.DEFAULT_PLAYING_ARGB,
            ),
            portraitPreviewLyricUpcomingArgb = prefs.safeInt(
                KEY_PORTRAIT_PREVIEW_LYRIC_UPCOMING_ARGB,
                LyricRoleStyle.DEFAULT_UNPLAYED_ARGB,
            ),
            portraitPreviewLyricFancy = prefs.safeBoolean(
                KEY_PORTRAIT_PREVIEW_LYRIC_FANCY,
                false,
            ),
            portraitPreviewLyricAlign = PreviewLyricAlign.fromOrdinal(
                prefs.safeInt(KEY_PORTRAIT_PREVIEW_LYRIC_ALIGN, PreviewLyricAlign.CENTER.ordinal),
            ),
            portraitPreviewLyricOffsetYDp = prefs.safeFloat(
                KEY_PORTRAIT_PREVIEW_LYRIC_OFFSET_Y,
                0f,
            ),
            portraitPreviewLyricLineSpacingDp = prefs.safeFloat(
                KEY_PORTRAIT_PREVIEW_LYRIC_LINE_SPACING,
                PlayerDisplayPrefs.PREVIEW_LYRIC_LINE_SPACING_DEFAULT,
            ),
            portraitPreviewLyricPlayingFontSp = prefs.safeFloat(
                KEY_PORTRAIT_PREVIEW_LYRIC_PLAYING_FONT,
                PlayerDisplayPrefs.PREVIEW_LYRIC_PLAYING_FONT_DEFAULT,
            ),
            portraitPreviewLyricUpcomingFontSp = prefs.safeFloat(
                KEY_PORTRAIT_PREVIEW_LYRIC_UPCOMING_FONT,
                PlayerDisplayPrefs.PREVIEW_LYRIC_UPCOMING_FONT_DEFAULT,
            ),
            portraitArtistVisible = prefs.safeBoolean(KEY_PORTRAIT_ARTIST_VISIBLE, false),
            portraitArtistPlacement = PortraitArtistPlacement.fromOrdinal(
                prefs.safeInt(
                    KEY_PORTRAIT_ARTIST_PLACEMENT,
                    PortraitArtistPlacement.Below.ordinal,
                ),
            ),
            danmakuCompanionEnabled = prefs.safeBoolean(KEY_DANMAKU_ENABLED, false),
            danmakuDensity = prefs.safeInt(
                KEY_DANMAKU_DENSITY,
                PlayerDisplayPrefs.DANMAKU_DENSITY_DEFAULT,
            ),
            danmakuRegion = loadDanmakuRegion(),
            danmakuSpeed = prefs.safeFloat(
                KEY_DANMAKU_SPEED,
                PlayerDisplayPrefs.DANMAKU_SPEED_DEFAULT,
            ),
            danmakuScale = prefs.safeFloat(
                KEY_DANMAKU_SCALE,
                PlayerDisplayPrefs.DANMAKU_SCALE_DEFAULT,
            ),
            landscapePageType = LandscapePlayerPageType.fromOrdinal(
                prefs.safeInt(
                    KEY_LANDSCAPE_PAGE_TYPE,
                    LandscapePlayerPageType.Focus.ordinal,
                ),
            ),
            portraitPlayerMode = PortraitPlayerMode.fromOrdinal(
                prefs.safeInt(KEY_PORTRAIT_PLAYER_MODE, PortraitPlayerMode.Classic.ordinal),
            ),
            dreamLyricScale = prefs.safeFloat(KEY_DREAM_LYRIC_SCALE, 1f),
            dreamShowTranslation = prefs.safeBoolean(KEY_DREAM_SHOW_TRANSLATION, true),
            dreamLyricTapAutoPlay = prefs.safeBoolean(KEY_DREAM_LYRIC_TAP_AUTO_PLAY, false),
            dreamArtistVisible = prefs.safeBoolean(KEY_DREAM_ARTIST_VISIBLE, true),
            dreamTitleScale = prefs.safeFloat(KEY_DREAM_TITLE_SCALE, 1f),
            dreamArtistScale = prefs.safeFloat(KEY_DREAM_ARTIST_SCALE, 1f),
            dreamKeepScreenOn = prefs.safeBoolean(KEY_DREAM_KEEP_SCREEN_ON, false),
            dynamicCoverOffsetXDp = prefs.safeFloat(KEY_DYNAMIC_COVER_OFFSET_X, 0f),
            dynamicLyricOffsetXDp = prefs.safeFloat(KEY_DYNAMIC_LYRIC_OFFSET_X, 0f),
            dynamicCoverGlass = prefs.safeFloat(KEY_DYNAMIC_COVER_GLASS, 1f),
            dynamicLyricPlayingStyle = decodeLyricRoleStyle(
                prefs.safeString(KEY_DYNAMIC_LYRIC_PLAYING_STYLE, null),
                LyricRoleStyle.DynamicPlayingDefault,
            ),
            dynamicLyricPlayedStyle = decodeLyricRoleStyle(
                prefs.safeString(KEY_DYNAMIC_LYRIC_PLAYED_STYLE, null),
                LyricRoleStyle.DynamicPlayedDefault,
            ),
            dynamicLyricUnplayedStyle = decodeLyricRoleStyle(
                prefs.safeString(KEY_DYNAMIC_LYRIC_UNPLAYED_STYLE, null),
                LyricRoleStyle.DynamicUnplayedDefault,
            ),
            cinemaCameraMotion = prefs.safeFloat(
                KEY_CINEMA_CAMERA_MOTION,
                PlayerDisplayPrefs.CINEMA_CAMERA_MOTION_DEFAULT,
            ),
            cinemaLyricDepth = prefs.safeBoolean(KEY_CINEMA_LYRIC_DEPTH, true),
            cinemaSpectrumLighting = prefs.safeBoolean(KEY_CINEMA_SPECTRUM_LIGHTING, true),
            movieDotShapes = prefs.safeBoolean(KEY_MOVIE_DOT_SHAPES, true),
            movieSpectrumPulse = prefs.safeBoolean(KEY_MOVIE_SPECTRUM_PULSE, true),
            movieUpcomingLines = prefs.safeBoolean(KEY_MOVIE_UPCOMING_LINES, true),
        )
    }

    fun save(value: PlayerDisplayPrefs) {
        val v = value.sanitized()
        runCatching {
            prefs.edit()
                .putBoolean(KEY_RAIN, v.rainNightEnabled)
                .putFloat(KEY_FONT, v.fontScale)
                .putFloat(KEY_LINE_SPACING, v.lyricLineSpacingDp)
                .putInt(KEY_PLAYED_COUNT, v.lyricPlayedCount)
                .putInt(KEY_UPCOMING_COUNT, v.lyricUpcomingCount)
                .putFloat(KEY_UI, v.uiScale)
                .putFloat(KEY_VINYL_X, v.vinylOffsetXDp)
                .putFloat(KEY_VINYL_Y, v.vinylOffsetYDp)
                .putBoolean(KEY_VINYL_ABS, v.vinylAbsoluteCenter)
                .putFloat(KEY_LYRIC_X, v.lyricOffsetXDp)
                .putFloat(KEY_LYRIC_Y, v.lyricOffsetYDp)
                .putBoolean(KEY_DYNAMIC_LYRICS, v.dynamicLyrics)
                .putBoolean(KEY_VINYL_FULL_COVER, v.vinylFullCover)
                .putFloat(KEY_VINYL_SIZE_SCALE, v.vinylSizeScale)
                .putFloat(KEY_VINYL_OUTER_SCALE, v.vinylOuterScale)
                .putBoolean(KEY_VINYL_OUTER_ENABLED, v.vinylOuterEnabled)
                .putBoolean(KEY_LANDSCAPE_VINYL_VISIBLE, v.landscapeVinylVisible)
                .putFloat(KEY_VINYL_CENTER_RADIUS, v.vinylCenterRadiusFrac)
                .putInt(KEY_VINYL_COLOR, v.vinylColorStyle.ordinal)
                .putInt(KEY_VINYL_CUSTOM_BASE, v.vinylCustomBaseArgb)
                .putInt(KEY_VINYL_CUSTOM_GROOVE, v.vinylCustomGrooveArgb)
                .putString(KEY_VINYL_CUSTOM_PRESETS, encodeVinylCustomPresets(v.vinylCustomPresets))
                .putInt(KEY_VINYL_CUSTOM_PRESET_INDEX, v.vinylCustomPresetIndex)
                .putBoolean(KEY_TRANSPORT_ALWAYS, v.transportAlwaysVisible)
                .putBoolean(KEY_TRANSPORT_DOCKED, v.transportDocked)
                .putFloat(KEY_TRANSPORT_BOTTOM_INSET, v.transportBottomInsetDp)
                .putFloat(KEY_PORTRAIT_TRANSPORT_OFFSET_Y, v.portraitTransportOffsetYDp)
                .putBoolean(KEY_VINYL_SONG_PICK, v.vinylSongPickEnabled)
                .putBoolean(KEY_ACTIVE_HALO, v.activeHalo)
                .putBoolean(KEY_LYRIC_TAP_AUTO_PLAY, v.lyricTapAutoPlay)
                .putBoolean(KEY_KEEP_SCREEN_ON, v.keepScreenOn)
                .putInt(KEY_TITLE_ALIGN, v.titleAlign.ordinal)
                .putFloat(KEY_TITLE_OFFSET_Y, v.titleOffsetYDp)
                .putString(KEY_TITLE_NAME_STYLE, encodeTitleLineStyle(v.titleNameStyle))
                .putString(KEY_TITLE_ARTIST_STYLE, encodeTitleLineStyle(v.titleArtistStyle))
                .putString(KEY_TITLE_SOURCE_STYLE, encodeTitleLineStyle(v.titleSourceStyle))
                .putFloat(KEY_VINYL_GESTURE_DAMPING, v.vinylGestureDamping)
                .putFloat(KEY_VINYL_SPIN_SPEED, v.vinylSpinSpeed)
                .putString(KEY_LYRIC_PLAYING_STYLE, encodeLyricRoleStyle(v.lyricPlayingStyle))
                .putString(KEY_LYRIC_PLAYED_STYLE, encodeLyricRoleStyle(v.lyricPlayedStyle))
                .putString(KEY_LYRIC_UNPLAYED_STYLE, encodeLyricRoleStyle(v.lyricUnplayedStyle))
                .putBoolean(KEY_CUSTOM_BG_ENABLED, v.customBackgroundEnabled)
                .putString(KEY_BG_PRESETS, encodeBackgroundPresets(v.backgroundPresets))
                .putInt(KEY_BG_PRESET_INDEX, v.backgroundPresetIndex)
                .putBoolean(KEY_DYNAMIC_CUSTOM_BG_ENABLED, v.dynamicCustomBackgroundEnabled)
                .putInt(KEY_DYNAMIC_BG_PRESET_INDEX, v.dynamicBackgroundPresetIndex)
                .putFloat(KEY_LYRIC_BG_TRANSPARENCY, v.lyricBackgroundTransparency)
                .putBoolean(
                    KEY_PORTRAIT_TRANSPORT_CONTAINER_INCLUDE,
                    v.portraitTransportContainerInclude,
                )
                .putBoolean(KEY_PORTRAIT_LYRIC_AUTO_CLEAR, v.portraitLyricAutoClear)
                .putInt(KEY_PORTRAIT_LYRIC_AUTO_CLEAR_SECONDS, v.portraitLyricAutoClearSeconds)
                .putBoolean(KEY_PORTRAIT_LYRIC_AUTO_CLEAR_TOP, v.portraitLyricAutoClearTop)
                .putBoolean(
                    KEY_PORTRAIT_LYRIC_AUTO_CLEAR_TRANSPORT,
                    v.portraitLyricAutoClearTransport,
                )
                .putBoolean(KEY_PORTRAIT_LYRIC_AUTO_CLEAR_TOOLBAR, v.portraitLyricAutoClearToolbar)
                .putBoolean(
                    KEY_PORTRAIT_LYRIC_PREFER_TRANSLATION,
                    v.portraitLyricPreferTranslation,
                )
                .putBoolean(
                    KEY_PORTRAIT_LYRIC_TRANSLATION_COEXIST,
                    v.portraitLyricTranslationCoexist,
                )
                .putBoolean(
                    KEY_PORTRAIT_LYRIC_ORIGINAL_ON_TOP,
                    v.portraitLyricOriginalOnTop,
                )
                .putBoolean(
                    KEY_PORTRAIT_LYRIC_OTHERS_SHOW_TRANSLATION,
                    v.portraitLyricOthersShowTranslation,
                )
                .putBoolean(KEY_PORTRAIT_PREVIEW_LYRIC_ENABLED, v.portraitPreviewLyricEnabled)
                .putInt(KEY_PORTRAIT_PREVIEW_LYRIC_COUNT, v.portraitPreviewLyricCount)
                .putInt(KEY_PORTRAIT_PREVIEW_LYRIC_PLAYING_ARGB, v.portraitPreviewLyricPlayingArgb)
                .putInt(
                    KEY_PORTRAIT_PREVIEW_LYRIC_UPCOMING_ARGB,
                    v.portraitPreviewLyricUpcomingArgb,
                )
                .putBoolean(KEY_PORTRAIT_PREVIEW_LYRIC_FANCY, v.portraitPreviewLyricFancy)
                .putInt(KEY_PORTRAIT_PREVIEW_LYRIC_ALIGN, v.portraitPreviewLyricAlign.ordinal)
                .putFloat(KEY_PORTRAIT_PREVIEW_LYRIC_OFFSET_Y, v.portraitPreviewLyricOffsetYDp)
                .putFloat(
                    KEY_PORTRAIT_PREVIEW_LYRIC_LINE_SPACING,
                    v.portraitPreviewLyricLineSpacingDp,
                )
                .putFloat(
                    KEY_PORTRAIT_PREVIEW_LYRIC_PLAYING_FONT,
                    v.portraitPreviewLyricPlayingFontSp,
                )
                .putFloat(
                    KEY_PORTRAIT_PREVIEW_LYRIC_UPCOMING_FONT,
                    v.portraitPreviewLyricUpcomingFontSp,
                )
                .putBoolean(KEY_PORTRAIT_ARTIST_VISIBLE, v.portraitArtistVisible)
                .putInt(KEY_PORTRAIT_ARTIST_PLACEMENT, v.portraitArtistPlacement.ordinal)
                .putBoolean(KEY_DANMAKU_ENABLED, v.danmakuCompanionEnabled)
                .putInt(KEY_DANMAKU_DENSITY, v.danmakuDensity)
                .putInt(KEY_DANMAKU_REGION, v.danmakuRegion.ordinal)
                .putFloat(KEY_DANMAKU_SPEED, v.danmakuSpeed)
                .putFloat(KEY_DANMAKU_SCALE, v.danmakuScale)
                .putInt(KEY_LANDSCAPE_PAGE_TYPE, v.landscapePageType.ordinal)
                .putInt(KEY_PORTRAIT_PLAYER_MODE, v.portraitPlayerMode.ordinal)
                .putFloat(KEY_DREAM_LYRIC_SCALE, v.dreamLyricScale)
                .putBoolean(KEY_DREAM_SHOW_TRANSLATION, v.dreamShowTranslation)
                .putBoolean(KEY_DREAM_LYRIC_TAP_AUTO_PLAY, v.dreamLyricTapAutoPlay)
                .putBoolean(KEY_DREAM_ARTIST_VISIBLE, v.dreamArtistVisible)
                .putFloat(KEY_DREAM_TITLE_SCALE, v.dreamTitleScale)
                .putFloat(KEY_DREAM_ARTIST_SCALE, v.dreamArtistScale)
                .putBoolean(KEY_DREAM_KEEP_SCREEN_ON, v.dreamKeepScreenOn)
                .putFloat(KEY_DYNAMIC_COVER_OFFSET_X, v.dynamicCoverOffsetXDp)
                .putFloat(KEY_DYNAMIC_LYRIC_OFFSET_X, v.dynamicLyricOffsetXDp)
                .putFloat(KEY_DYNAMIC_COVER_GLASS, v.dynamicCoverGlass)
                .putString(
                    KEY_DYNAMIC_LYRIC_PLAYING_STYLE,
                    encodeLyricRoleStyle(v.dynamicLyricPlayingStyle),
                )
                .putString(
                    KEY_DYNAMIC_LYRIC_PLAYED_STYLE,
                    encodeLyricRoleStyle(v.dynamicLyricPlayedStyle),
                )
                .putString(
                    KEY_DYNAMIC_LYRIC_UNPLAYED_STYLE,
                    encodeLyricRoleStyle(v.dynamicLyricUnplayedStyle),
                )
                .putFloat(KEY_CINEMA_CAMERA_MOTION, v.cinemaCameraMotion)
                .putBoolean(KEY_CINEMA_LYRIC_DEPTH, v.cinemaLyricDepth)
                .putBoolean(KEY_CINEMA_SPECTRUM_LIGHTING, v.cinemaSpectrumLighting)
                .putBoolean(KEY_MOVIE_DOT_SHAPES, v.movieDotShapes)
                .putBoolean(KEY_MOVIE_SPECTRUM_PULSE, v.movieSpectrumPulse)
                .putBoolean(KEY_MOVIE_UPCOMING_LINES, v.movieUpcomingLines)
                .apply()
            changes.value = changes.value + 1
        }
    }

    private fun loadDanmakuRegion(): DanmakuRegion {
        if (prefs.contains(KEY_DANMAKU_REGION)) {
            return DanmakuRegion.fromOrdinal(
                prefs.safeInt(KEY_DANMAKU_REGION, DanmakuRegion.UPPER.ordinal),
            )
        }
        val legacyY = prefs.safeFloat(
            KEY_DANMAKU_OFFSET_Y,
            PlayerDisplayPrefs.DANMAKU_OFFSET_Y_DEFAULT,
        )
        val y = if (legacyY.isFinite()) legacyY else PlayerDisplayPrefs.DANMAKU_OFFSET_Y_DEFAULT
        return when {
            y < 12f -> DanmakuRegion.TOP
            y < 38f -> DanmakuRegion.UPPER
            y < 62f -> DanmakuRegion.LOWER
            else -> DanmakuRegion.BOTTOM
        }
    }

    companion object {
        private val changes = MutableStateFlow(0)
        val saved: StateFlow<Int> = changes.asStateFlow()

        const val PREFS = "zmusic_player_display"
        /** 竖屏播放页设置（与横屏互不覆盖） */
        const val PREFS_PORTRAIT = "zmusic_player_display_portrait"
        private const val KEY_RAIN = "rain_night"
        private const val KEY_FONT = "font_scale"
        private const val KEY_LINE_SPACING = "lyric_line_spacing_dp"
        private const val KEY_PLAYED_COUNT = "lyric_played_count"
        private const val KEY_UPCOMING_COUNT = "lyric_upcoming_count"
        private const val KEY_UI = "ui_scale"
        private const val KEY_VINYL_X = "vinyl_offset_x_dp"
        private const val KEY_VINYL_Y = "vinyl_offset_y_dp"
        private const val KEY_VINYL_ABS = "vinyl_absolute_center"
        private const val KEY_LYRIC_X = "lyric_offset_x_dp"
        private const val KEY_LYRIC_Y = "lyric_offset_y_dp"
        private const val KEY_DYNAMIC_LYRICS = "dynamic_lyrics"
        private const val KEY_VINYL_FULL_COVER = "vinyl_full_cover"
        private const val KEY_VINYL_SIZE_SCALE = "vinyl_size_scale"
        /** 旧键：迁移为 [KEY_VINYL_SIZE_SCALE] */
        private const val KEY_VINYL_RADIUS_SCALE_LEGACY = "vinyl_radius_scale"
        private const val KEY_VINYL_OUTER_SCALE = "vinyl_outer_scale"
        private const val KEY_VINYL_OUTER_ENABLED = "vinyl_outer_enabled"
        private const val KEY_LANDSCAPE_VINYL_VISIBLE = "landscape_vinyl_visible"
        private const val KEY_VINYL_CENTER_RADIUS = "vinyl_center_radius_frac"
        private const val KEY_VINYL_COLOR = "vinyl_color_style"
        private const val KEY_VINYL_CUSTOM_BASE = "vinyl_custom_base_argb"
        private const val KEY_VINYL_CUSTOM_GROOVE = "vinyl_custom_groove_argb"
        private const val KEY_VINYL_CUSTOM_PRESETS = "vinyl_custom_presets"
        private const val KEY_VINYL_CUSTOM_PRESET_INDEX = "vinyl_custom_preset_index"
        private const val KEY_TRANSPORT_ALWAYS = "transport_always_visible"
        private const val KEY_TRANSPORT_DOCKED = "transport_docked"
        private const val KEY_TRANSPORT_BOTTOM_INSET = "transport_bottom_inset_dp"
        private const val KEY_PORTRAIT_TRANSPORT_OFFSET_Y = "portrait_transport_offset_y_dp"
        private const val KEY_VINYL_SONG_PICK = "vinyl_song_pick_enabled"
        private const val KEY_ACTIVE_HALO = "active_halo"
        private const val KEY_LYRIC_TAP_AUTO_PLAY = "lyric_tap_auto_play"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_TITLE_ALIGN = "title_align"
        private const val KEY_TITLE_OFFSET_Y = "title_offset_y_dp"
        private const val KEY_TITLE_NAME_STYLE = "title_name_style"
        private const val KEY_TITLE_ARTIST_STYLE = "title_artist_style"
        private const val KEY_TITLE_SOURCE_STYLE = "title_source_style"
        private const val KEY_VINYL_GESTURE_DAMPING = "vinyl_gesture_damping"
        private const val KEY_VINYL_SPIN_SPEED = "vinyl_spin_speed"
        private const val KEY_LYRIC_PLAYING_STYLE = "lyric_playing_style"
        private const val KEY_LYRIC_PLAYED_STYLE = "lyric_played_style"
        private const val KEY_LYRIC_UNPLAYED_STYLE = "lyric_unplayed_style"
        private const val KEY_CUSTOM_BG_ENABLED = "custom_background_enabled"
        private const val KEY_BG_PRESETS = "background_presets"
        private const val KEY_BG_PRESET_INDEX = "background_preset_index"
        private const val KEY_DYNAMIC_CUSTOM_BG_ENABLED = "dynamic_custom_background_enabled"
        private const val KEY_DYNAMIC_BG_PRESET_INDEX = "dynamic_background_preset_index"
        private const val KEY_LYRIC_BG_TRANSPARENCY = "lyric_background_transparency"
        private const val KEY_PORTRAIT_TRANSPORT_CONTAINER_INCLUDE =
            "portrait_transport_container_include"
        private const val KEY_PORTRAIT_LYRIC_AUTO_CLEAR = "portrait_lyric_auto_clear"
        private const val KEY_PORTRAIT_LYRIC_AUTO_CLEAR_SECONDS =
            "portrait_lyric_auto_clear_seconds"
        private const val KEY_PORTRAIT_LYRIC_AUTO_CLEAR_TOP = "portrait_lyric_auto_clear_top"
        private const val KEY_PORTRAIT_LYRIC_AUTO_CLEAR_TRANSPORT =
            "portrait_lyric_auto_clear_transport"
        private const val KEY_PORTRAIT_LYRIC_AUTO_CLEAR_TOOLBAR =
            "portrait_lyric_auto_clear_toolbar"
        private const val KEY_PORTRAIT_LYRIC_PREFER_TRANSLATION =
            "portrait_lyric_prefer_translation"
        private const val KEY_PORTRAIT_LYRIC_TRANSLATION_COEXIST =
            "portrait_lyric_translation_coexist"
        private const val KEY_PORTRAIT_LYRIC_ORIGINAL_ON_TOP =
            "portrait_lyric_original_on_top"
        private const val KEY_PORTRAIT_LYRIC_OTHERS_SHOW_TRANSLATION =
            "portrait_lyric_others_show_translation"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_ENABLED = "portrait_preview_lyric_enabled"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_COUNT = "portrait_preview_lyric_count"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_PLAYING_ARGB =
            "portrait_preview_lyric_playing_argb"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_UPCOMING_ARGB =
            "portrait_preview_lyric_upcoming_argb"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_FANCY = "portrait_preview_lyric_fancy"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_ALIGN = "portrait_preview_lyric_align"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_OFFSET_Y = "portrait_preview_lyric_offset_y_dp"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_LINE_SPACING =
            "portrait_preview_lyric_line_spacing_dp"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_PLAYING_FONT =
            "portrait_preview_lyric_playing_font_sp"
        private const val KEY_PORTRAIT_PREVIEW_LYRIC_UPCOMING_FONT =
            "portrait_preview_lyric_upcoming_font_sp"
        private const val KEY_PORTRAIT_ARTIST_VISIBLE = "portrait_artist_visible"
        private const val KEY_PORTRAIT_ARTIST_PLACEMENT = "portrait_artist_placement"
        private const val KEY_DANMAKU_ENABLED = "danmaku_companion_enabled"
        private const val KEY_DANMAKU_DENSITY = "danmaku_density"
        private const val KEY_DANMAKU_REGION = "danmaku_region"
        private const val KEY_DANMAKU_OFFSET_Y = "danmaku_offset_y_percent"
        private const val KEY_DANMAKU_SPEED = "danmaku_speed"
        private const val KEY_DANMAKU_SCALE = "danmaku_scale"
        private const val KEY_LANDSCAPE_PAGE_TYPE = "landscape_page_type"
        private const val KEY_PORTRAIT_PLAYER_MODE = "portrait_player_mode"
        private const val KEY_DREAM_LYRIC_SCALE = "dream_lyric_scale"
        private const val KEY_DREAM_SHOW_TRANSLATION = "dream_show_translation"
        private const val KEY_DREAM_LYRIC_TAP_AUTO_PLAY = "dream_lyric_tap_auto_play"
        private const val KEY_DREAM_ARTIST_VISIBLE = "dream_artist_visible"
        private const val KEY_DREAM_TITLE_SCALE = "dream_title_scale"
        private const val KEY_DREAM_ARTIST_SCALE = "dream_artist_scale"
        private const val KEY_DREAM_KEEP_SCREEN_ON = "dream_keep_screen_on"
        private const val KEY_DYNAMIC_COVER_OFFSET_X = "dynamic_cover_offset_x_dp"
        private const val KEY_DYNAMIC_LYRIC_OFFSET_X = "dynamic_lyric_offset_x_dp"
        private const val KEY_DYNAMIC_COVER_GLASS = "dynamic_cover_glass"
        private const val KEY_DYNAMIC_LYRIC_PLAYING_STYLE = "dynamic_lyric_playing_style"
        private const val KEY_DYNAMIC_LYRIC_PLAYED_STYLE = "dynamic_lyric_played_style"
        private const val KEY_DYNAMIC_LYRIC_UNPLAYED_STYLE = "dynamic_lyric_unplayed_style"
        private const val KEY_CINEMA_CAMERA_MOTION = "cinema_camera_motion"
        private const val KEY_CINEMA_LYRIC_DEPTH = "cinema_lyric_depth"
        private const val KEY_CINEMA_SPECTRUM_LIGHTING = "cinema_spectrum_lighting"
        private const val KEY_MOVIE_DOT_SHAPES = "movie_dot_shapes"
        private const val KEY_MOVIE_SPECTRUM_PULSE = "movie_spectrum_pulse"
        private const val KEY_MOVIE_UPCOMING_LINES = "movie_upcoming_lines"
    }
}

private fun SharedPreferences.safeBoolean(key: String, default: Boolean): Boolean =
    try {
        getBoolean(key, default)
    } catch (_: ClassCastException) {
        default
    }

private fun SharedPreferences.safeFloat(key: String, default: Float): Float =
    try {
        getFloat(key, default)
    } catch (_: ClassCastException) {
        default
    }

private fun SharedPreferences.safeInt(key: String, default: Int): Int =
    try {
        getInt(key, default)
    } catch (_: ClassCastException) {
        default
    }

private fun SharedPreferences.safeString(key: String, default: String?): String? =
    try {
        getString(key, default)
    } catch (_: ClassCastException) {
        default
    }
