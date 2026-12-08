package com.kite.zmusic.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.DisplayLyricBundle
import com.kite.zmusic.data.PlayerDisplayPrefs
import com.kite.zmusic.data.pickDisplayLyricBundle
import com.kite.zmusic.data.sanitizedForDisplay
import com.kite.zmusic.playback.PlaybackUiState
import com.kite.zmusic.ui.plugin.pluginLyricLines

@Composable
internal fun rememberDisplayLyrics(
    state: PlaybackUiState,
    portraitPrefs: PlayerDisplayPrefs,
): DisplayLyricBundle {
    val app = LocalContext.current.applicationContext as ZMusicApplication
    val wordRender by app.lyricRenderStore.wordRender.collectAsStateWithLifecycle()
    val prefer = portraitPrefs.portraitLyricPreferTranslation
    return pickDisplayLyricBundle(
        original = pluginLyricLines("lyric.original", state.lyricLines).mapNotNull { it.sanitizedForDisplay() },
        translated = pluginLyricLines("lyric.translated", state.translatedLyricLines).mapNotNull { it.sanitizedForDisplay() },
        wordOriginal = pluginLyricLines("lyric.word", state.wordLyricLines).mapNotNull { it.sanitizedForDisplay() },
        wordTranslated = pluginLyricLines("lyric.wordTranslated", state.translatedWordLyricLines).mapNotNull { it.sanitizedForDisplay() },
        preferTranslation = prefer,
        coexist = prefer && portraitPrefs.portraitLyricTranslationCoexist,
        wordByWord = wordRender.usesWordTiming,
    )
}
