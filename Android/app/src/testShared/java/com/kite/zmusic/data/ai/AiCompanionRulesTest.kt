package com.kite.zmusic.data.ai

import com.kite.zmusic.studio.StudioArrangement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiCompanionRulesTest {
    @Test
    fun customPersonaUsesOnlyTheSavedPrompt() {
        assertEquals("", companionPersonaLayer(AiCompanionPersona.Custom, "  "))
        assertEquals("慢一点", companionPersonaLayer(AiCompanionPersona.Custom, " 慢一点 "))
        assertTrue(companionPersonaLayer(AiCompanionPersona.Cool, "").contains("说话短"))
    }

    @Test
    fun systemPromptPutsRulesBeforePersonaAndModel() {
        val prompt = companionSystemPrompt("模型原话", "人设")
        assertTrue(prompt.startsWith("你是用户的朋友小萱"))
        assertTrue(prompt.contains("chat.say"))
        assertTrue(prompt.indexOf("人设") < prompt.indexOf("模型原话"))
        assertTrue(prompt.contains("mcp_call"))
        assertTrue(prompt.contains("mcp_doc"))
    }

    @Test
    fun playPauseAndSeekAreWakesButNormalProgressIsNot() {
        assertFalse(companionSeeked(previousMs = 1_000, positionMs = 1_400, elapsedWallMs = 400))
        assertTrue(companionSeeked(previousMs = 10_000, positionMs = 1_000, elapsedWallMs = 200))
        assertTrue(companionSeeked(previousMs = 1_000, positionMs = 20_000, elapsedWallMs = 300))
        assertEquals("开始播放了", companionControlNote(wasPlaying = false, playing = true, seeked = false, positionMs = 0))
        assertEquals("停止播放了", companionControlNote(wasPlaying = true, playing = false, seeked = false, positionMs = 4_000))
        assertEquals(
            "开始播放了，进度调到了 8000 毫秒",
            companionControlNote(wasPlaying = false, playing = true, seeked = true, positionMs = 8_000),
        )
        assertNull(companionControlNote(wasPlaying = null, playing = true, seeked = false, positionMs = 0))
        assertTrue(companionStopped(previousId = 3, nextId = 0))
        assertFalse(companionStopped(previousId = 3, nextId = 4))
    }

    @Test
    fun rapidPlayPauseSpeaksOnceThenSummarizes() {
        val first = pushTransport(null, playing = false, positionMs = 1_000, toggle = true, seek = false)
        assertEquals(1, first.pokes)
        assertEquals("停止播放了", transportImmediate(toggle = true, seek = false, playing = false, positionMs = 1_000))
        assertNull(transportQuietSummary(first))
        var burst = first
        repeat(7) {
            burst = pushTransport(burst, playing = it % 2 == 0, positionMs = 1_000, toggle = true, seek = false)
        }
        assertEquals(8, burst.pokes)
        assertEquals("来回按了 8 次，现在在播", transportQuietSummary(burst.copy(playing = true)))
    }

    @Test
    fun rapidSkipsCollapseToTheSongThatStayed() {
        var burst: SkipBurst? = null
        repeat(5) { index ->
            burst = pushSkip(burst, id = index + 1L, name = "歌$index", artists = "甲")
        }
        assertEquals("连切了 5 首，停在：5 歌4 甲", skipQuietText(burst!!))
        assertEquals("切到了另一首：7 夜 乙", skipQuietText(SkipBurst(1, 7, "夜", "乙")))
    }

    @Test
    fun svgKeepsAnimationAndDropsScript() {
        val raw = """
            <svg viewBox="0 0 200 100" onclick="alert(1)">
              <script>alert(1)</script>
              <circle r="8"><animate attributeName="cx" from="0" to="200" dur="2s" repeatCount="indefinite"/></circle>
            </svg>
        """.trimIndent()
        val svg = prepareCompanionSvg(raw)
        assertTrue(svg!!.contains("<animate"))
        assertFalse(svg.contains("<script"))
        assertFalse(svg.contains("onclick"))
        assertEquals(2f, companionSvgAspect(svg), 0.01f)
        assertNull(prepareCompanionSvg("hello"))
        assertTrue(companionSvgPage(svg).contains(svg))
    }

    @Test
    fun pageSizeIsCapped() {
        assertEquals(1 to 20, companionPage(0, 100))
        assertEquals(2 to 10, companionPage(2, 10))
    }

    @Test
    fun positionWakeRejectsThePastAndFiresOnce() {
        assertNull(armPositionWake(trackId = 1, atMs = 1_000, positionMs = 1_000, durationMs = 5_000))
        assertNull(armPositionWake(trackId = 1, atMs = 9_000, positionMs = 0, durationMs = 5_000))
        val armed = armPositionWake(trackId = 1, atMs = 2_000, positionMs = 500, durationMs = 5_000)
        assertEquals(2_000L, armed?.atMs)
        val (waiting, fired) = tickWake(armed, trackId = 1, positionMs = 1_500)
        assertFalse(fired)
        val (done, now) = tickWake(waiting, trackId = 1, positionMs = 2_000)
        assertTrue(now)
        val (_, again) = tickWake(done, trackId = 1, positionMs = 500)
        assertFalse(again)
        assertNull(wakeForTrack(done, trackId = 2))
    }

    @Test
    fun onlyARealSongChangeWakes() {
        assertFalse(companionTrackChanged(previousId = 0, nextId = 8))
        assertFalse(companionTrackChanged(previousId = 8, nextId = 0))
        assertFalse(companionTrackChanged(previousId = 8, nextId = 8))
        assertTrue(companionTrackChanged(previousId = 8, nextId = 9))
    }

    @Test
    fun lyricWakeNeedsTheSameLine() {
        val armed = armLyricWake(
            trackId = 4,
            lineIndex = 2,
            lineText = "高潮",
            lineAtMs = 3_000,
            positionMs = 1_000,
        )
        assertTrue(lyricStillMatches(armed!!, "高潮"))
        assertFalse(lyricStillMatches(armed, "别的"))
        assertNull(
            armLyricWake(
                trackId = 4,
                lineIndex = 2,
                lineText = "高潮",
                lineAtMs = 500,
                positionMs = 1_000,
            ),
        )
    }

    @Test
    fun surfaceBudgetAllowsOneOfEachPerTurn() {
        val budget = CompanionSurfaceBudget()
        assertTrue(budget.takeIsland())
        assertFalse(budget.takeIsland())
        assertTrue(budget.takeDialog())
        assertTrue(budget.takeNotice())
        budget.reset()
        assertTrue(budget.takeIsland())
    }

    @Test
    fun climaxWindowFollowsTheLoudestStretch() {
        val mix = FloatArray(30) { index -> if (index in 10..14) 1f else 0f }
        val arrangement = StudioArrangement(
            trackId = 1,
            durationMs = 30_000,
            frameStepMs = 1_000f,
            mix = mix,
            low = mix,
            mid = mix,
            high = mix,
            bands = emptyList(),
            onsets = IntArray(0),
            bpm = 120f,
            beatOriginMs = 0,
            beatPeriodMs = 500f,
            tempoConfidence = 1f,
            cellMs = 100f,
        )
        val window = arrangement.climaxWindow(spanMs = 8_000)
        assertEquals(7_000, window?.first)
        assertEquals(15_000, window?.second)
        val flat = arrangement.copyMix(FloatArray(30))
        assertNull(flat.climaxWindow())
    }

    @Test
    fun searchQueryAndSongIdAcceptTheNamesModelsUse() {
        val query = org.json.JSONObject().put("query", "晴天")
        assertEquals("晴天", companionSearchQuery(query))
        val id = org.json.JSONObject().put("id", "186016")
        assertEquals(186016L, companionSongId(id))
        assertEquals(null, companionSongId(org.json.JSONObject().put("songId", "186016")))
        assertEquals(null, companionSongId(org.json.JSONObject().put("id", "不是数字")))
    }

    private fun StudioArrangement.copyMix(next: FloatArray) = StudioArrangement(
        trackId = trackId,
        durationMs = durationMs,
        frameStepMs = frameStepMs,
        mix = next,
        low = low,
        mid = mid,
        high = high,
        bands = bands,
        onsets = onsets,
        bpm = bpm,
        beatOriginMs = beatOriginMs,
        beatPeriodMs = beatPeriodMs,
        tempoConfidence = tempoConfidence,
        cellMs = cellMs,
    )
}
