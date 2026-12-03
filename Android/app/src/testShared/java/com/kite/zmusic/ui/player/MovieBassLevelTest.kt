package com.kite.zmusic.ui.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MovieBassLevelTest {
    @Test
    fun silenceStaysOff() {
        assertEquals(0f, movieBassLevel(0f), 0.0001f)
        assertEquals(0f, movieBassLevel(-1f), 0.0001f)
    }

    @Test
    fun quietBassIsLiftedAndFullKickStaysBelowWhite() {
        val quiet = movieBassLevel(0.16f)
        assertTrue(quiet > 0.16f)
        val full = movieBassLevel(1f)
        assertEquals(0.82f, full, 0.0001f)
        assertTrue(full > quiet)
    }

    @Test
    fun glyphRectShrinksLineBoxToTheEmSquare() {
        val line = Rect(10f, 0f, 50f, 48f)
        val glyph = movieGlyphRect(line, sizePx = 40f)
        assertEquals(10f, glyph.left, 0.01f)
        assertEquals(50f, glyph.right, 0.01f)
        assertEquals(40f, glyph.height, 0.01f)
        assertEquals(24f, glyph.center.y, 0.01f)
    }

    @Test
    fun glyphRectCapsABoxThatSpansTheWholeLine() {
        val wide = Rect(0f, 4f, 800f, 44f)
        val glyph = movieGlyphRect(wide, sizePx = 40f)
        assertEquals(54f, glyph.width, 0.01f)
        assertEquals(0f, glyph.left, 0.01f)
    }

    @Test
    fun nextPreviewSitsOnTheRimAwayFromCenter() {
        val right = movieNextPreview(0f, 1f, w = 1000f, h = 500f, padX = 40f, padY = 20f)
        val down = movieNextPreview(0.25f, 1f, w = 1000f, h = 500f, padX = 40f, padY = 20f)
        val left = movieNextPreview(0.5f, 1f, w = 1000f, h = 500f, padX = 40f, padY = 20f)
        val up = movieNextPreview(0.75f, 1f, w = 1000f, h = 500f, padX = 40f, padY = 20f)
        assertTrue(right.first > 300f)
        assertEquals(0f, right.second, 1f)
        assertTrue(down.second > 120f)
        assertTrue(left.first < -300f)
        assertTrue(up.second < -120f)
    }

    @Test
    fun nextPreviewStepsOffAWideCurrentLine() {
        val preview = movieNextPreview(
            u = 0f,
            v = 1f,
            w = 1000f,
            h = 500f,
            padX = 40f,
            padY = 20f,
            clearX = 400f,
            clearY = 40f,
        )
        assertTrue(abs(preview.first) > 400f || abs(preview.second) > 40f)
        assertTrue(abs(preview.second) > 40f)
    }

    @Test
    fun restShiftIsSymmetricAndStaysInsideTheFrame() {
        assertEquals(0f, movieRestShift(0.5f, span = 80f, lo = -100f, hi = 100f), 0.01f)
        assertEquals(-80f, movieRestShift(0f, span = 80f, lo = -100f, hi = 100f), 0.01f)
        assertEquals(40f, movieRestShift(1f, span = 80f, lo = -40f, hi = 40f), 0.01f)
        assertEquals(10f, movieRestShift(0.2f, span = 80f, lo = 10f, hi = 10f), 0.01f)
    }

    @Test
    fun holdKeepsItsOwnEndingInsteadOfTheCenter() {
        val arrival = movieHoldFrame(
            u = 0f,
            ox0 = 80f,
            oy0 = -40f,
            ox1 = 140f,
            oy1 = 30f,
            distScale1 = 1.08f,
            focus0 = -300f,
            focus1 = 300f,
            longLine = false,
            focal = 400f,
            dist = 500f,
        )
        val done = movieHoldFrame(
            u = 1f,
            ox0 = 80f,
            oy0 = -40f,
            ox1 = 140f,
            oy1 = 30f,
            distScale1 = 1.08f,
            focus0 = -300f,
            focus1 = 300f,
            longLine = false,
            focal = 400f,
            dist = 500f,
        )
        assertEquals(80f, arrival.ox, 0.01f)
        assertEquals(-40f, arrival.oy, 0.01f)
        assertEquals(1f, arrival.distScale, 0.01f)
        assertEquals(140f, done.ox, 0.01f)
        assertEquals(30f, done.oy, 0.01f)
        assertEquals(1.08f, done.distScale, 0.01f)
    }

    @Test
    fun longLineShowsTheStartThenTheEndAwayFromCenter() {
        val start = movieHoldFrame(
            u = 0f,
            ox0 = 40f,
            oy0 = 20f,
            ox1 = 90f,
            oy1 = -30f,
            distScale1 = 1.05f,
            focus0 = -400f,
            focus1 = 360f,
            longLine = true,
            focal = 500f,
            dist = 500f,
            lookX0 = -70f,
            lookY0 = 16f,
        )
        val done = movieHoldFrame(
            u = 1f,
            ox0 = 40f,
            oy0 = 20f,
            ox1 = 90f,
            oy1 = -30f,
            distScale1 = 1.05f,
            focus0 = -400f,
            focus1 = 360f,
            longLine = true,
            focal = 500f,
            dist = 500f,
            lookX0 = -70f,
            lookY0 = 16f,
        )
        assertEquals(-70f - (-400f) * 500f / 500f, start.ox, 0.01f)
        assertEquals(16f, start.oy, 0.01f)
        assertEquals(-70f, -400f * 500f / 500f + start.ox, 0.01f)
        val dist = 500f * done.distScale
        assertEquals(90f - 360f * 500f / dist, done.ox, 0.01f)
        assertEquals(-30f, done.oy, 0.01f)
        assertEquals(90f, 360f * 500f / dist + done.ox, 0.01f)
        assertTrue(done.ox < start.ox)
    }

    @Test
    fun nextLineGathersOnABaselineAndCompressesWhenTheLineIsShort() {
        val longWindow = movieGatherWindowMs(spanMs = 4_000L, leadMs = 380L)
        assertEquals(MovieGatherBaselineMs, longWindow)
        assertEquals(0f, movieNextGather(0L, longWindow), 0.001f)
        assertEquals(1f, movieNextGather(longWindow, longWindow), 0.001f)
        assertEquals(1f, movieNextGather(4_000L, longWindow), 0.001f)
        assertTrue(movieNextGather(longWindow / 5, longWindow) < 0.2f)
        val short = movieGatherWindowMs(spanMs = 800L, leadMs = 400L)
        assertEquals(400L, short)
        assertTrue(short < MovieGatherBaselineMs)
        assertEquals(1f, movieNextGather(short, short), 0.001f)
        assertEquals(0f, movieGatherGlyph(0f), 0.001f)
        assertEquals(1f, movieGatherGlyph(1f), 0.001f)
    }

    @Test
    fun inkStaysCoverUntilTheWholeLineEndsThenEasesToWhite() {
        val cover = Color(0.9f, 0.2f, 0.45f, 1f)
        val idle = movieInk(0f, 1f, cover)
        val singing = movieInk(0.4f, 1f, cover)
        val sungStillPlaying = movieInk(1f, 1f, cover, settle = 0f)
        val mid = movieInk(1f, 1f, cover, settle = 0.5f)
        val done = movieInk(1f, 1f, cover, settle = 1f)
        assertEquals(1f, idle.red, 0.01f)
        assertTrue(idle.alpha < 0.6f)
        assertEquals(cover.red, singing.red, 0.01f)
        assertEquals(cover.green, singing.green, 0.01f)
        assertEquals(cover.blue, singing.blue, 0.01f)
        assertEquals(cover.red, sungStillPlaying.red, 0.01f)
        assertEquals(cover.blue, sungStillPlaying.blue, 0.01f)
        assertTrue(mid.red > cover.red && mid.red < done.red)
        assertTrue(done.red > 0.95f)
        assertTrue(done.green > 0.94f)
        assertTrue(done.blue > 0.93f)
        assertEquals(1f, done.alpha, 0.01f)
        assertEquals(0f, movieLineSettle(1_000L, 5_000L), 0.001f)
        assertEquals(0f, movieLineSettle(5_000L, 5_000L), 0.001f)
        assertEquals(1f, movieLineSettle(5_000L + MovieLineSettleMs, 5_000L), 0.001f)
        assertTrue(movieLineSettle(5_000L + MovieLineSettleMs / 2, 5_000L) in 0.2f..0.8f)
    }

    @Test
    fun overflowAndFocusSpanUseTheInkNotTheWholeFrame() {
        assertTrue(movieLineOverflows(inkW = 900f, viewW = 1000f))
        assertTrue(!movieLineOverflows(inkW = 800f, viewW = 1000f))
        val span = movieFocusSpan(layoutW = 1000f, lineLeft = 100f, lineRight = 900f, pad = 20f)
        assertEquals(-380f, span.first, 0.01f)
        assertEquals(380f, span.second, 0.01f)
    }
}
