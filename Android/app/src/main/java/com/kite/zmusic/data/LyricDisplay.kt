package com.kite.zmusic.data

import com.kite.zmusic.i18n.t

internal fun LrcLine.sanitizedForDisplay(): LrcLine? {
    if (words.isNotEmpty()) {
        val kept = words.mapNotNull { word ->
            val t = word.text.replace('\u00A0', ' ')
            if (t.isEmpty()) null else word.copy(text = t)
        }
        if (kept.isEmpty()) return null
        val joined = kept.joinToString("") { it.text }
        val cleaned = LrcParser.sanitizeLyricText(joined) ?: return null
        return copy(text = cleaned, words = absoluteWordTimes(timeMs, kept))
    }
    return LrcParser.sanitizeLyricText(text)?.let { copy(text = it) }
}

internal data class DisplayLyricBundle(
    val lines: List<LrcLine>,
    val companions: List<LrcLine?>,
)

internal fun pickDisplayLyricLines(
    original: List<LrcLine>,
    translated: List<LrcLine>,
    wordOriginal: List<LrcLine>,
    wordTranslated: List<LrcLine>,
    preferTranslation: Boolean,
    wordByWord: Boolean,
): List<LrcLine> {
    val lineSource = if (preferTranslation && translated.isNotEmpty()) translated else original
    if (!wordByWord) {
        return lineSource.map { line ->
            if (line.words.isEmpty()) line else line.copy(words = emptyList())
        }
    }
    val wordSource = when {
        preferTranslation && wordTranslated.isNotEmpty() -> wordTranslated
        preferTranslation && translated.isNotEmpty() -> emptyList()
        else -> wordOriginal
    }
    if (wordSource.isEmpty()) return lineSource
    return wordSource.map { line ->
        line.copy(words = absoluteWordTimes(line.timeMs, line.words))
    }
}

/**
 * 播放页翻译：覆盖仍走单列；并存时 [lines] 永远是原文时间轴，
 * [companions] 按时间对齐的译文（无译文则为 null）。
 * 开关与并存方式来自竖屏个性化，横屏共用。
 */
internal fun pickDisplayLyricBundle(
    original: List<LrcLine>,
    translated: List<LrcLine>,
    wordOriginal: List<LrcLine>,
    wordTranslated: List<LrcLine>,
    preferTranslation: Boolean,
    coexist: Boolean,
    wordByWord: Boolean,
): DisplayLyricBundle {
    val bundle = if (!preferTranslation || translated.isEmpty()) {
        DisplayLyricBundle(
            lines = pickDisplayLyricLines(
                original = original,
                translated = translated,
                wordOriginal = wordOriginal,
                wordTranslated = wordTranslated,
                preferTranslation = false,
                wordByWord = wordByWord,
            ),
            companions = emptyList(),
        )
    } else if (!coexist) {
        DisplayLyricBundle(
            lines = pickDisplayLyricLines(
                original = original,
                translated = translated,
                wordOriginal = wordOriginal,
                wordTranslated = wordTranslated,
                preferTranslation = true,
                wordByWord = wordByWord,
            ),
            companions = emptyList(),
        )
    } else {
        val main = pickDisplayLyricLines(
            original = original,
            translated = emptyList(),
            wordOriginal = wordOriginal,
            wordTranslated = emptyList(),
            preferTranslation = false,
            wordByWord = wordByWord,
        )
        val trans = pickDisplayLyricLines(
            original = translated,
            translated = emptyList(),
            wordOriginal = wordTranslated,
            wordTranslated = emptyList(),
            preferTranslation = false,
            wordByWord = wordByWord,
        )
        DisplayLyricBundle(
            lines = main,
            companions = alignLyricCompanions(main, trans),
        )
    }
    if (bundle.lines.isNotEmpty()) return bundle
    // 没有可显示的行时，补一句普通歌词。样式、扇形位置、飞入都按这一句走。
    return DisplayLyricBundle(
        lines = listOf(LrcLine(timeMs = 0L, text = t(EmptyLyricText))),
        companions = emptyList(),
    )
}

private const val EmptyLyricText = "暂无歌词"

/** 是 [pickDisplayLyricBundle] 补的那一句，而不是真歌词（还在加载或确认没有词）。 */
internal fun isEmptyLyricFiller(lines: List<LrcLine>): Boolean {
    val only = lines.singleOrNull() ?: return false
    return only.timeMs == 0L && only.words.isEmpty() && only.text == t(EmptyLyricText)
}

internal fun alignLyricCompanions(
    primary: List<LrcLine>,
    translated: List<LrcLine>,
): List<LrcLine?> {
    if (primary.isEmpty() || translated.isEmpty()) {
        return List(primary.size) { null }
    }
    if (primary.size == translated.size) {
        var maxSkew = 0L
        for (i in primary.indices) {
            val skew = kotlin.math.abs(primary[i].timeMs - translated[i].timeMs)
            if (skew > maxSkew) maxSkew = skew
        }
        if (maxSkew <= 1_200L) return translated
    }
    return primary.map { src ->
        translated.minByOrNull { kotlin.math.abs(it.timeMs - src.timeMs) }
            ?.takeIf { kotlin.math.abs(it.timeMs - src.timeMs) <= 1_800L }
    }
}

internal fun orderedLyricPair(
    original: LrcLine,
    translation: LrcLine?,
    originalOnTop: Boolean,
): Pair<LrcLine, LrcLine?> {
    val trans = translation ?: return original to null
    return if (originalOnTop) original to trans else trans to original
}

/**
 * yrc 字时间一般是歌曲绝对毫秒；仅当明显是行内偏移时才加上行开始。
 */
internal fun absoluteWordTimes(lineStartMs: Long, words: List<LyricWord>): List<LyricWord> {
    if (words.isEmpty()) return words
    val first = words.first().timeMs
    val looksRelative = first < 1_000L && lineStartMs - first > 1_500L
    if (!looksRelative) return words
    return words.map { word -> word.copy(timeMs = word.timeMs + lineStartMs) }
}

/** 这个字唱到哪了。0 还没开始，1 已经唱完，中间按它自己的时长线性走。 */
internal fun lyricWordProgress(word: LyricWord, positionMs: Long): Float {
    val start = word.timeMs
    val dur = word.durationMs.coerceAtLeast(1L)
    val end = start + dur
    return when {
        positionMs <= start -> 0f
        positionMs >= end -> 1f
        else -> ((positionMs - start).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
    }
}

/**
 * 逐字渲染用的字时间。行开始早于首字时，把首字起点拉到行首并拉长时长，
 * 避免切到播放位后整行停在未唱色。时间轴固定，不会在首字真正开唱时跳回原时间
 * （否则第一个字会把填色动画播两遍）。
 */
internal fun LrcLine.karaokeWords(): List<LyricWord> {
    val base = absoluteWordTimes(timeMs, words)
    if (base.isEmpty()) return base
    val first = base.first()
    val lead = first.timeMs - timeMs
    if (lead <= 0L) return base
    return buildList(base.size) {
        add(first.copy(timeMs = timeMs, durationMs = first.durationMs + lead))
        addAll(base.subList(1, base.size))
    }
}
