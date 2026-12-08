package com.kite.zmusic.data

/** 播放绘制全文，给数据树读写。缺的键保持原值。 */
internal fun PlayerDisplayPrefs.toPluginMap(): Map<String, Any?> = mapOf(
    "rainNightEnabled" to rainNightEnabled,
    "fontScale" to fontScale.toDouble(),
    "lyricLineSpacingDp" to lyricLineSpacingDp.toDouble(),
    "lyricPlayedCount" to lyricPlayedCount,
    "lyricUpcomingCount" to lyricUpcomingCount,
    "uiScale" to uiScale.toDouble(),
    "vinylOffsetXDp" to vinylOffsetXDp.toDouble(),
    "vinylOffsetYDp" to vinylOffsetYDp.toDouble(),
    "vinylAbsoluteCenter" to vinylAbsoluteCenter,
    "lyricOffsetXDp" to lyricOffsetXDp.toDouble(),
    "lyricOffsetYDp" to lyricOffsetYDp.toDouble(),
    "dynamicLyrics" to dynamicLyrics,
    "vinylFullCover" to vinylFullCover,
    "vinylSizeScale" to vinylSizeScale.toDouble(),
    "vinylOuterScale" to vinylOuterScale.toDouble(),
    "vinylOuterEnabled" to vinylOuterEnabled,
    "landscapeVinylVisible" to landscapeVinylVisible,
    "vinylCenterRadiusFrac" to vinylCenterRadiusFrac.toDouble(),
    "vinylColorStyle" to vinylColorStyle.name,
    "vinylCustomBaseArgb" to vinylCustomBaseArgb,
    "vinylCustomGrooveArgb" to vinylCustomGrooveArgb,
    "vinylCustomPresets" to vinylCustomPresets.map { preset ->
        mapOf("baseArgb" to preset.baseArgb, "grooveArgb" to preset.grooveArgb)
    },
    "vinylCustomPresetIndex" to vinylCustomPresetIndex,
    "transportAlwaysVisible" to transportAlwaysVisible,
    "transportDocked" to transportDocked,
    "transportBottomInsetDp" to transportBottomInsetDp.toDouble(),
    "portraitTransportOffsetYDp" to portraitTransportOffsetYDp.toDouble(),
    "vinylSongPickEnabled" to vinylSongPickEnabled,
    "activeHalo" to activeHalo,
    "lyricTapAutoPlay" to lyricTapAutoPlay,
    "keepScreenOn" to keepScreenOn,
    "titleAlign" to titleAlign.name,
    "titleOffsetYDp" to titleOffsetYDp.toDouble(),
    "titleNameStyle" to titleNameStyle.toPluginMap(),
    "titleArtistStyle" to titleArtistStyle.toPluginMap(),
    "titleSourceStyle" to titleSourceStyle.toPluginMap(),
    "vinylGestureDamping" to vinylGestureDamping.toDouble(),
    "vinylSpinSpeed" to vinylSpinSpeed.toDouble(),
    "lyricPlayingStyle" to lyricPlayingStyle.toPluginMap(),
    "lyricPlayedStyle" to lyricPlayedStyle.toPluginMap(),
    "lyricUnplayedStyle" to lyricUnplayedStyle.toPluginMap(),
    "customBackgroundEnabled" to customBackgroundEnabled,
    "backgroundPresets" to backgroundPresets.map { it.toPluginMap() },
    "backgroundPresetIndex" to backgroundPresetIndex,
    "dynamicCustomBackgroundEnabled" to dynamicCustomBackgroundEnabled,
    "dynamicBackgroundPresetIndex" to dynamicBackgroundPresetIndex,
    "lyricBackgroundTransparency" to lyricBackgroundTransparency.toDouble(),
    "portraitTransportContainerInclude" to portraitTransportContainerInclude,
    "portraitLyricAutoClear" to portraitLyricAutoClear,
    "portraitLyricAutoClearSeconds" to portraitLyricAutoClearSeconds,
    "portraitLyricAutoClearTop" to portraitLyricAutoClearTop,
    "portraitLyricAutoClearTransport" to portraitLyricAutoClearTransport,
    "portraitLyricAutoClearToolbar" to portraitLyricAutoClearToolbar,
    "portraitLyricPreferTranslation" to portraitLyricPreferTranslation,
    "portraitLyricTranslationCoexist" to portraitLyricTranslationCoexist,
    "portraitLyricOriginalOnTop" to portraitLyricOriginalOnTop,
    "portraitLyricOthersShowTranslation" to portraitLyricOthersShowTranslation,
    "portraitPreviewLyricEnabled" to portraitPreviewLyricEnabled,
    "portraitPreviewLyricCount" to portraitPreviewLyricCount,
    "portraitPreviewLyricPlayingArgb" to portraitPreviewLyricPlayingArgb,
    "portraitPreviewLyricUpcomingArgb" to portraitPreviewLyricUpcomingArgb,
    "portraitPreviewLyricFancy" to portraitPreviewLyricFancy,
    "portraitPreviewLyricAlign" to portraitPreviewLyricAlign.name,
    "portraitPreviewLyricOffsetYDp" to portraitPreviewLyricOffsetYDp.toDouble(),
    "portraitPreviewLyricLineSpacingDp" to portraitPreviewLyricLineSpacingDp.toDouble(),
    "portraitPreviewLyricPlayingFontSp" to portraitPreviewLyricPlayingFontSp.toDouble(),
    "portraitPreviewLyricUpcomingFontSp" to portraitPreviewLyricUpcomingFontSp.toDouble(),
    "portraitArtistVisible" to portraitArtistVisible,
    "portraitArtistPlacement" to portraitArtistPlacement.name,
    "danmakuCompanionEnabled" to danmakuCompanionEnabled,
    "danmakuDensity" to danmakuDensity,
    "danmakuRegion" to danmakuRegion.name,
    "danmakuSpeed" to danmakuSpeed.toDouble(),
    "danmakuScale" to danmakuScale.toDouble(),
    "landscapePageType" to landscapePageType.name,
    "portraitPlayerMode" to portraitPlayerMode.name,
    "dreamLyricScale" to dreamLyricScale.toDouble(),
    "dreamShowTranslation" to dreamShowTranslation,
    "dreamLyricTapAutoPlay" to dreamLyricTapAutoPlay,
    "dreamArtistVisible" to dreamArtistVisible,
    "dreamTitleScale" to dreamTitleScale.toDouble(),
    "dreamArtistScale" to dreamArtistScale.toDouble(),
    "dreamKeepScreenOn" to dreamKeepScreenOn,
    "dynamicCoverOffsetXDp" to dynamicCoverOffsetXDp.toDouble(),
    "dynamicLyricOffsetXDp" to dynamicLyricOffsetXDp.toDouble(),
    "dynamicCoverGlass" to dynamicCoverGlass.toDouble(),
    "dynamicLyricPlayingStyle" to dynamicLyricPlayingStyle.toPluginMap(),
    "dynamicLyricPlayedStyle" to dynamicLyricPlayedStyle.toPluginMap(),
    "dynamicLyricUnplayedStyle" to dynamicLyricUnplayedStyle.toPluginMap(),
    "cinemaCameraMotion" to cinemaCameraMotion.toDouble(),
    "cinemaLyricDepth" to cinemaLyricDepth,
    "cinemaSpectrumLighting" to cinemaSpectrumLighting,
    "movieDotShapes" to movieDotShapes,
    "movieSpectrumPulse" to movieSpectrumPulse,
    "movieUpcomingLines" to movieUpcomingLines,
)

/** 梦境绘制。只含梦境自己的项，避免和经典竖屏的黑胶、预览歌词混在一起。 */
internal fun PlayerDisplayPrefs.dreamToPluginMap(): Map<String, Any?> = mapOf(
    "portraitPlayerMode" to portraitPlayerMode.name,
    "dreamLyricScale" to dreamLyricScale.toDouble(),
    "dreamShowTranslation" to dreamShowTranslation,
    "dreamLyricTapAutoPlay" to dreamLyricTapAutoPlay,
    "dreamArtistVisible" to dreamArtistVisible,
    "dreamTitleScale" to dreamTitleScale.toDouble(),
    "dreamArtistScale" to dreamArtistScale.toDouble(),
    "dreamKeepScreenOn" to dreamKeepScreenOn,
)

internal fun PlayerDisplayPrefs.mergePlugin(patch: Map<*, *>): PlayerDisplayPrefs = copy(
    rainNightEnabled = patch.bool("rainNightEnabled", rainNightEnabled),
    fontScale = patch.flt("fontScale", fontScale),
    lyricLineSpacingDp = patch.flt("lyricLineSpacingDp", lyricLineSpacingDp),
    lyricPlayedCount = patch.int("lyricPlayedCount", lyricPlayedCount),
    lyricUpcomingCount = patch.int("lyricUpcomingCount", lyricUpcomingCount),
    uiScale = patch.flt("uiScale", uiScale),
    vinylOffsetXDp = patch.flt("vinylOffsetXDp", vinylOffsetXDp),
    vinylOffsetYDp = patch.flt("vinylOffsetYDp", vinylOffsetYDp),
    vinylAbsoluteCenter = patch.bool("vinylAbsoluteCenter", vinylAbsoluteCenter),
    lyricOffsetXDp = patch.flt("lyricOffsetXDp", lyricOffsetXDp),
    lyricOffsetYDp = patch.flt("lyricOffsetYDp", lyricOffsetYDp),
    dynamicLyrics = patch.bool("dynamicLyrics", dynamicLyrics),
    vinylFullCover = patch.bool("vinylFullCover", vinylFullCover),
    vinylSizeScale = patch.flt("vinylSizeScale", vinylSizeScale),
    vinylOuterScale = patch.flt("vinylOuterScale", vinylOuterScale),
    vinylOuterEnabled = patch.bool("vinylOuterEnabled", vinylOuterEnabled),
    landscapeVinylVisible = patch.bool("landscapeVinylVisible", landscapeVinylVisible),
    vinylCenterRadiusFrac = patch.flt("vinylCenterRadiusFrac", vinylCenterRadiusFrac),
    vinylColorStyle = patch.enm("vinylColorStyle", vinylColorStyle),
    vinylCustomBaseArgb = patch.int("vinylCustomBaseArgb", vinylCustomBaseArgb),
    vinylCustomGrooveArgb = patch.int("vinylCustomGrooveArgb", vinylCustomGrooveArgb),
    vinylCustomPresets = patch.vinylPresets(vinylCustomPresets),
    vinylCustomPresetIndex = patch.int("vinylCustomPresetIndex", vinylCustomPresetIndex),
    transportAlwaysVisible = patch.bool("transportAlwaysVisible", transportAlwaysVisible),
    transportDocked = patch.bool("transportDocked", transportDocked),
    transportBottomInsetDp = patch.flt("transportBottomInsetDp", transportBottomInsetDp),
    portraitTransportOffsetYDp = patch.flt("portraitTransportOffsetYDp", portraitTransportOffsetYDp),
    vinylSongPickEnabled = patch.bool("vinylSongPickEnabled", vinylSongPickEnabled),
    activeHalo = patch.bool("activeHalo", activeHalo),
    lyricTapAutoPlay = patch.bool("lyricTapAutoPlay", lyricTapAutoPlay),
    keepScreenOn = patch.bool("keepScreenOn", keepScreenOn),
    titleAlign = patch.enm("titleAlign", titleAlign),
    titleOffsetYDp = patch.flt("titleOffsetYDp", titleOffsetYDp),
    titleNameStyle = patch.titleStyle("titleNameStyle", titleNameStyle),
    titleArtistStyle = patch.titleStyle("titleArtistStyle", titleArtistStyle),
    titleSourceStyle = patch.titleStyle("titleSourceStyle", titleSourceStyle),
    vinylGestureDamping = patch.flt("vinylGestureDamping", vinylGestureDamping),
    vinylSpinSpeed = patch.flt("vinylSpinSpeed", vinylSpinSpeed),
    lyricPlayingStyle = patch.lyricStyle("lyricPlayingStyle", lyricPlayingStyle),
    lyricPlayedStyle = patch.lyricStyle("lyricPlayedStyle", lyricPlayedStyle),
    lyricUnplayedStyle = patch.lyricStyle("lyricUnplayedStyle", lyricUnplayedStyle),
    customBackgroundEnabled = patch.bool("customBackgroundEnabled", customBackgroundEnabled),
    backgroundPresets = patch.backgroundPresets(backgroundPresets),
    backgroundPresetIndex = patch.int("backgroundPresetIndex", backgroundPresetIndex),
    dynamicCustomBackgroundEnabled = patch.bool(
        "dynamicCustomBackgroundEnabled",
        dynamicCustomBackgroundEnabled,
    ),
    dynamicBackgroundPresetIndex = patch.int("dynamicBackgroundPresetIndex", dynamicBackgroundPresetIndex),
    lyricBackgroundTransparency = patch.flt("lyricBackgroundTransparency", lyricBackgroundTransparency),
    portraitTransportContainerInclude = patch.bool(
        "portraitTransportContainerInclude",
        portraitTransportContainerInclude,
    ),
    portraitLyricAutoClear = patch.bool("portraitLyricAutoClear", portraitLyricAutoClear),
    portraitLyricAutoClearSeconds = patch.int("portraitLyricAutoClearSeconds", portraitLyricAutoClearSeconds),
    portraitLyricAutoClearTop = patch.bool("portraitLyricAutoClearTop", portraitLyricAutoClearTop),
    portraitLyricAutoClearTransport = patch.bool(
        "portraitLyricAutoClearTransport",
        portraitLyricAutoClearTransport,
    ),
    portraitLyricAutoClearToolbar = patch.bool("portraitLyricAutoClearToolbar", portraitLyricAutoClearToolbar),
    portraitLyricPreferTranslation = patch.bool("portraitLyricPreferTranslation", portraitLyricPreferTranslation),
    portraitLyricTranslationCoexist = patch.bool(
        "portraitLyricTranslationCoexist",
        portraitLyricTranslationCoexist,
    ),
    portraitLyricOriginalOnTop = patch.bool("portraitLyricOriginalOnTop", portraitLyricOriginalOnTop),
    portraitLyricOthersShowTranslation = patch.bool(
        "portraitLyricOthersShowTranslation",
        portraitLyricOthersShowTranslation,
    ),
    portraitPreviewLyricEnabled = patch.bool("portraitPreviewLyricEnabled", portraitPreviewLyricEnabled),
    portraitPreviewLyricCount = patch.int("portraitPreviewLyricCount", portraitPreviewLyricCount),
    portraitPreviewLyricPlayingArgb = patch.int("portraitPreviewLyricPlayingArgb", portraitPreviewLyricPlayingArgb),
    portraitPreviewLyricUpcomingArgb = patch.int(
        "portraitPreviewLyricUpcomingArgb",
        portraitPreviewLyricUpcomingArgb,
    ),
    portraitPreviewLyricFancy = patch.bool("portraitPreviewLyricFancy", portraitPreviewLyricFancy),
    portraitPreviewLyricAlign = patch.enm("portraitPreviewLyricAlign", portraitPreviewLyricAlign),
    portraitPreviewLyricOffsetYDp = patch.flt("portraitPreviewLyricOffsetYDp", portraitPreviewLyricOffsetYDp),
    portraitPreviewLyricLineSpacingDp = patch.flt(
        "portraitPreviewLyricLineSpacingDp",
        portraitPreviewLyricLineSpacingDp,
    ),
    portraitPreviewLyricPlayingFontSp = patch.flt(
        "portraitPreviewLyricPlayingFontSp",
        portraitPreviewLyricPlayingFontSp,
    ),
    portraitPreviewLyricUpcomingFontSp = patch.flt(
        "portraitPreviewLyricUpcomingFontSp",
        portraitPreviewLyricUpcomingFontSp,
    ),
    portraitArtistVisible = patch.bool("portraitArtistVisible", portraitArtistVisible),
    portraitArtistPlacement = patch.enm("portraitArtistPlacement", portraitArtistPlacement),
    danmakuCompanionEnabled = patch.bool("danmakuCompanionEnabled", danmakuCompanionEnabled),
    danmakuDensity = patch.int("danmakuDensity", danmakuDensity),
    danmakuRegion = patch.enm("danmakuRegion", danmakuRegion),
    danmakuSpeed = patch.flt("danmakuSpeed", danmakuSpeed),
    danmakuScale = patch.flt("danmakuScale", danmakuScale),
    landscapePageType = patch.enm("landscapePageType", landscapePageType),
    portraitPlayerMode = patch.enm("portraitPlayerMode", portraitPlayerMode),
    dreamLyricScale = patch.flt("dreamLyricScale", dreamLyricScale),
    dreamShowTranslation = patch.bool("dreamShowTranslation", dreamShowTranslation),
    dreamLyricTapAutoPlay = patch.bool("dreamLyricTapAutoPlay", dreamLyricTapAutoPlay),
    dreamArtistVisible = patch.bool("dreamArtistVisible", dreamArtistVisible),
    dreamTitleScale = patch.flt("dreamTitleScale", dreamTitleScale),
    dreamArtistScale = patch.flt("dreamArtistScale", dreamArtistScale),
    dreamKeepScreenOn = patch.bool("dreamKeepScreenOn", dreamKeepScreenOn),
    dynamicCoverOffsetXDp = patch.flt("dynamicCoverOffsetXDp", dynamicCoverOffsetXDp),
    dynamicLyricOffsetXDp = patch.flt("dynamicLyricOffsetXDp", dynamicLyricOffsetXDp),
    dynamicCoverGlass = patch.flt("dynamicCoverGlass", dynamicCoverGlass),
    dynamicLyricPlayingStyle = patch.lyricStyle("dynamicLyricPlayingStyle", dynamicLyricPlayingStyle),
    dynamicLyricPlayedStyle = patch.lyricStyle("dynamicLyricPlayedStyle", dynamicLyricPlayedStyle),
    dynamicLyricUnplayedStyle = patch.lyricStyle("dynamicLyricUnplayedStyle", dynamicLyricUnplayedStyle),
    cinemaCameraMotion = patch.flt("cinemaCameraMotion", cinemaCameraMotion),
    cinemaLyricDepth = patch.bool("cinemaLyricDepth", cinemaLyricDepth),
    cinemaSpectrumLighting = patch.bool("cinemaSpectrumLighting", cinemaSpectrumLighting),
    movieDotShapes = patch.bool("movieDotShapes", movieDotShapes),
    movieSpectrumPulse = patch.bool("movieSpectrumPulse", movieSpectrumPulse),
    movieUpcomingLines = patch.bool("movieUpcomingLines", movieUpcomingLines),
).sanitized()

internal fun LyricOverlayPrefs.toPluginMap(): Map<String, Any?> = mapOf(
    "enabled" to enabled,
    "locked" to locked,
    "playedLines" to playedLines,
    "upcomingLines" to upcomingLines,
    "windowBackground" to windowBackground,
    "blurRadiusPx" to blurRadiusPx,
    "lyricBackground" to lyricBackground,
    "playedColorArgb" to playedColorArgb,
    "currentColorArgb" to currentColorArgb,
    "upcomingColorArgb" to upcomingColorArgb,
    "fontSizeSp" to fontSizeSp.toDouble(),
    "preferTranslation" to preferTranslation,
    "translationCoexist" to translationCoexist,
    "originalOnTop" to originalOnTop,
    "othersShowTranslation" to othersShowTranslation,
    "translationColorArgb" to translationColorArgb,
    "dynamicWidth" to dynamicWidth,
    "widthPercent" to widthPercent,
    "ignoreCutout" to ignoreCutout,
    "textAlign" to textAlign,
    "posX" to posX,
    "posY" to posY,
    "posRefW" to posRefW,
    "posRefH" to posRefH,
)

internal fun LyricOverlayPrefs.mergePlugin(patch: Map<*, *>): LyricOverlayPrefs = copy(
    enabled = patch.bool("enabled", enabled),
    locked = patch.bool("locked", locked),
    playedLines = patch.int("playedLines", playedLines),
    upcomingLines = patch.int("upcomingLines", upcomingLines),
    windowBackground = patch.bool("windowBackground", windowBackground),
    blurRadiusPx = patch.int("blurRadiusPx", blurRadiusPx),
    lyricBackground = patch.bool("lyricBackground", lyricBackground),
    playedColorArgb = patch.int("playedColorArgb", playedColorArgb),
    currentColorArgb = patch.int("currentColorArgb", currentColorArgb),
    upcomingColorArgb = patch.int("upcomingColorArgb", upcomingColorArgb),
    fontSizeSp = patch.flt("fontSizeSp", fontSizeSp),
    preferTranslation = patch.bool("preferTranslation", preferTranslation),
    translationCoexist = patch.bool("translationCoexist", translationCoexist),
    originalOnTop = patch.bool("originalOnTop", originalOnTop),
    othersShowTranslation = patch.bool("othersShowTranslation", othersShowTranslation),
    translationColorArgb = patch.int("translationColorArgb", translationColorArgb),
    dynamicWidth = patch.bool("dynamicWidth", dynamicWidth),
    widthPercent = patch.int("widthPercent", widthPercent),
    ignoreCutout = patch.bool("ignoreCutout", ignoreCutout),
    textAlign = patch.int("textAlign", textAlign),
    posX = patch.int("posX", posX),
    posY = patch.int("posY", posY),
    posRefW = patch.int("posRefW", posRefW),
    posRefH = patch.int("posRefH", posRefH),
)

private fun LyricRoleStyle.toPluginMap(): Map<String, Any?> = mapOf(
    "italic" to italic,
    "bold" to bold,
    "colorSlot" to colorSlot.name,
    "preset0Argb" to preset0Argb,
    "preset1Argb" to preset1Argb,
    "preset2Argb" to preset2Argb,
    "fontScale" to fontScale.toDouble(),
)

private fun TitleLineStyle.toPluginMap(): Map<String, Any?> = mapOf(
    "colorSlot" to colorSlot.name,
    "preset0Argb" to preset0Argb,
    "preset1Argb" to preset1Argb,
    "fontScale" to fontScale.toDouble(),
)

private fun PlayerBackgroundPreset.toPluginMap(): Map<String, Any?> = mapOf(
    "imagePath" to imagePath,
    "offsetX" to offsetX.toDouble(),
    "offsetY" to offsetY.toDouble(),
    "scale" to scale.toDouble(),
    "locked" to locked,
    "coverFill" to coverFill,
)

private fun Map<*, *>.bool(key: String, current: Boolean): Boolean = when (val value = this[key]) {
    null -> current
    is Boolean -> value
    is String -> value.equals("true", true) || value == "1"
    is Number -> value.toInt() != 0
    else -> current
}

private fun Map<*, *>.flt(key: String, current: Float): Float = when (val value = this[key]) {
    null -> current
    is Number -> value.toFloat()
    is String -> value.toFloatOrNull() ?: current
    else -> current
}

private fun Map<*, *>.int(key: String, current: Int): Int = when (val value = this[key]) {
    null -> current
    is Number -> value.toInt()
    is String -> value.toIntOrNull() ?: current
    else -> current
}

private inline fun <reified T : Enum<T>> Map<*, *>.enm(key: String, current: T): T {
    val name = this[key] as? String ?: return current
    return enumValues<T>().firstOrNull { it.name.equals(name, true) } ?: current
}

private fun Map<*, *>.lyricStyle(key: String, current: LyricRoleStyle): LyricRoleStyle {
    val raw = this[key] as? Map<*, *> ?: return current
    return current.copy(
        italic = raw.bool("italic", current.italic),
        bold = raw.bool("bold", current.bold),
        colorSlot = raw.enm("colorSlot", current.colorSlot),
        preset0Argb = raw.int("preset0Argb", current.preset0Argb),
        preset1Argb = raw.int("preset1Argb", current.preset1Argb),
        preset2Argb = raw.int("preset2Argb", current.preset2Argb),
        fontScale = raw.flt("fontScale", current.fontScale),
    )
}

private fun Map<*, *>.titleStyle(key: String, current: TitleLineStyle): TitleLineStyle {
    val raw = this[key] as? Map<*, *> ?: return current
    return current.copy(
        colorSlot = raw.enm("colorSlot", current.colorSlot),
        preset0Argb = raw.int("preset0Argb", current.preset0Argb),
        preset1Argb = raw.int("preset1Argb", current.preset1Argb),
        fontScale = raw.flt("fontScale", current.fontScale),
    )
}

private fun Map<*, *>.vinylPresets(current: List<VinylCustomPreset>): List<VinylCustomPreset> {
    val raw = this["vinylCustomPresets"] as? List<*> ?: return current
    val parsed = raw.mapNotNull { item ->
        val map = item as? Map<*, *> ?: return@mapNotNull null
        val base = map.int("baseArgb", Int.MIN_VALUE)
        val groove = map.int("grooveArgb", Int.MIN_VALUE)
        if (base == Int.MIN_VALUE || groove == Int.MIN_VALUE) null else VinylCustomPreset(base, groove)
    }
    return parsed.ifEmpty { current }
}

private fun Map<*, *>.backgroundPresets(current: List<PlayerBackgroundPreset>): List<PlayerBackgroundPreset> {
    val raw = this["backgroundPresets"] as? List<*> ?: return current
    val parsed = raw.mapNotNull { item ->
        val map = item as? Map<*, *> ?: return@mapNotNull null
        PlayerBackgroundPreset(
            imagePath = map["imagePath"] as? String ?: "",
            offsetX = map.flt("offsetX", 0.5f),
            offsetY = map.flt("offsetY", 0.5f),
            scale = map.flt("scale", 1f),
            locked = map.bool("locked", false),
            coverFill = map.bool("coverFill", false),
        )
    }
    return parsed.ifEmpty { current }
}
