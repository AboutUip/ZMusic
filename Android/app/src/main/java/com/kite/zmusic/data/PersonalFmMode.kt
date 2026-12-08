package com.kite.zmusic.data

import com.kite.zmusic.i18n.t

data class PersonalFmModeChoice(
    val mode: String,
    val submode: String? = null,
) {
    val isDefault: Boolean
        get() = mode == MODE_DEFAULT && submode.isNullOrBlank()

    fun label(): String = personalFmModeEntries()
        .firstOrNull { it.choice == this }
        ?.title
        ?: t("默认")

    companion object {
        const val MODE_DEFAULT = "DEFAULT"
        const val MODE_FAMILIAR = "FAMILIAR"
        const val MODE_EXPLORE = "EXPLORE"
        const val MODE_SCENE = "SCENE_RCMD"
        const val MODE_PUZZLE = "PUZZLE_MODE_RCMD"
        val Default = PersonalFmModeChoice(MODE_DEFAULT)
    }
}

data class PersonalFmModeEntry(
    val choice: PersonalFmModeChoice,
    val title: String,
)

internal val personalFmSceneCodes: List<String> = listOf(
    "EXERCISE", "FOCUS", "NIGHT_EMO", "SLEEP_HELP", "RELAX", "CHEERFUL", "LYRICAL",
    "CURE", "SWEET", "RHYTHM_BLUES", "RAINY", "GAMES", "RAP", "K_POP",
    "ORIGINAL_MUSICIAL", "ELECTRONIC", "COMMUTE", "TAKE_SHOWER", "COFFEE_SHOP",
    "ROCK", "INSPIRATIONAL", "CHINESE", "ENGLISH", "YUEYU", "MANYAO", "JINGDIAN",
    "LIGHT", "GUOFENG", "FOLK", "ACG", "GUDIAN", "JAZZ", "JAPANESE", "GLOBAL",
    "FRANCH", "BLUE", "DANCE", "LATIN", "PUNK", "COUNTRY", "MUSICAL", "YINGSHI",
)

fun PersonalFmModeChoice.pluginSurfaceId(): String {
    val mode = when (this.mode) {
        PersonalFmModeChoice.MODE_DEFAULT -> "default"
        PersonalFmModeChoice.MODE_FAMILIAR -> "familiar"
        PersonalFmModeChoice.MODE_EXPLORE -> "explore"
        PersonalFmModeChoice.MODE_PUZZLE -> "puzzle"
        PersonalFmModeChoice.MODE_SCENE -> "scene"
        else -> this.mode.lowercase()
    }
    val sub = submode?.trim()?.lowercase()?.replace('_', '-')
    val tail = if (sub.isNullOrEmpty()) mode else "$mode.$sub"
    return "component/player.fm-mode.$tail"
}

fun personalFmModeSurfaceIds(): List<String> {
    val heads = listOf(
        PersonalFmModeChoice.Default,
        PersonalFmModeChoice(PersonalFmModeChoice.MODE_FAMILIAR),
        PersonalFmModeChoice(PersonalFmModeChoice.MODE_EXPLORE),
        PersonalFmModeChoice(PersonalFmModeChoice.MODE_PUZZLE),
    )
    val scenes = personalFmSceneCodes.map {
        PersonalFmModeChoice(PersonalFmModeChoice.MODE_SCENE, it)
    }
    return (heads + scenes).map { it.pluginSurfaceId() }
}

fun personalFmModeEntries(): List<PersonalFmModeEntry> = buildList {
    add(PersonalFmModeEntry(PersonalFmModeChoice.Default, t("默认")))
    add(PersonalFmModeEntry(PersonalFmModeChoice(PersonalFmModeChoice.MODE_FAMILIAR), t("熟悉")))
    add(PersonalFmModeEntry(PersonalFmModeChoice(PersonalFmModeChoice.MODE_EXPLORE), t("探索")))
    add(PersonalFmModeEntry(PersonalFmModeChoice(PersonalFmModeChoice.MODE_PUZZLE), t("拼图")))
    personalFmSceneCodes.forEach { code -> scene(code, personalFmSceneTitle(code)) }
}

private fun personalFmSceneTitle(code: String): String = when (code) {
    "EXERCISE" -> t("运动")
    "FOCUS" -> t("专注")
    "NIGHT_EMO" -> t("伤感")
    "SLEEP_HELP" -> t("助眠")
    "RELAX" -> t("放松")
    "CHEERFUL" -> t("欢快")
    "LYRICAL" -> t("抒情")
    "CURE" -> t("治愈")
    "SWEET" -> t("情歌")
    "RHYTHM_BLUES" -> "R&B"
    "RAINY" -> t("雨天")
    "GAMES" -> t("游戏")
    "RAP" -> t("说唱")
    "K_POP" -> "K-Pop"
    "ORIGINAL_MUSICIAL" -> t("宝藏原创")
    "ELECTRONIC" -> t("电音")
    "COMMUTE" -> t("出行")
    "TAKE_SHOWER" -> t("洗澡")
    "COFFEE_SHOP" -> t("咖啡馆")
    "ROCK" -> t("摇滚")
    "INSPIRATIONAL" -> t("励志")
    "CHINESE" -> t("华语")
    "ENGLISH" -> t("欧美")
    "YUEYU" -> t("粤语")
    "MANYAO" -> t("慢摇DJ")
    "JINGDIAN" -> t("经典")
    "LIGHT" -> t("轻音乐")
    "GUOFENG" -> t("国风")
    "FOLK" -> t("民谣")
    "ACG" -> t("二次元")
    "GUDIAN" -> t("古典")
    "JAZZ" -> t("爵士")
    "JAPANESE" -> t("日语")
    "GLOBAL" -> t("全球")
    "FRANCH" -> t("法语")
    "BLUE" -> t("蓝调")
    "DANCE" -> t("舞蹈")
    "LATIN" -> t("拉丁")
    "PUNK" -> t("放克")
    "COUNTRY" -> t("乡村乐")
    "MUSICAL" -> t("音乐剧")
    "YINGSHI" -> t("影视")
    else -> code
}

private fun MutableList<PersonalFmModeEntry>.scene(submode: String, title: String) {
    add(
        PersonalFmModeEntry(
            PersonalFmModeChoice(PersonalFmModeChoice.MODE_SCENE, submode),
            title,
        ),
    )
}
