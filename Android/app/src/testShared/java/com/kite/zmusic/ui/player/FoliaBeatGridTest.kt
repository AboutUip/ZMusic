package com.kite.zmusic.ui.player

import com.kite.zmusic.studio.StudioArrangement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoliaBeatGridTest {
    @Test
    fun steadyGridIsOnlyPlainBeats() {
        val push = FoliaBeatGrid.push(enabled = true, trackId = 7L, arrangement = arrangement())
        val events = push.events!!
        assertEquals("grid:7:0:500.0:5", push.key)
        assertEquals(listOf(0.0, 0.5, 1.0, 1.5, 2.0), events.map { it.tSec })
    }

    @Test
    fun phaseStartsAtTheEstimatedOrigin() {
        val events = FoliaBeatGrid.push(
            enabled = true,
            trackId = 7L,
            arrangement = arrangement(origin = 250, duration = 1_000),
        ).events!!
        assertEquals(listOf(0.25, 0.75), events.map { it.tSec })
    }

    @Test
    fun lowConfidenceStaysOnSpectrum() {
        val weak = FoliaBeatGrid.push(
            enabled = true,
            trackId = 7L,
            arrangement = arrangement(confidence = 0.19f),
        )
        assertNull(weak.events)
        assertTrue(weak.key.startsWith("skip:7:"))
        val fallback = FoliaBeatGrid.push(
            enabled = true,
            trackId = 7L,
            arrangement = arrangement(confidence = 0f, bpm = 120f),
        )
        assertNull(fallback.events)
    }

    @Test
    fun trustedBoundaryStillSends() {
        val events = FoliaBeatGrid.push(
            enabled = true,
            trackId = 7L,
            arrangement = arrangement(confidence = 0.2f),
        ).events
        assertEquals(5, events?.size)
    }

    @Test
    fun missingArrangementWaitsAndDisableClears() {
        val waiting = FoliaBeatGrid.push(enabled = true, trackId = 7L, arrangement = null)
        assertEquals("wait:7", waiting.key)
        assertNull(waiting.events)
        val other = FoliaBeatGrid.push(enabled = true, trackId = 7L, arrangement = arrangement(trackId = 8L))
        assertEquals("wait:7", other.key)
        assertNull(other.events)
        val off = FoliaBeatGrid.push(enabled = false, trackId = 7L, arrangement = arrangement())
        assertEquals("off", off.key)
        assertEquals(emptyList<FoliaBeatEvent>(), off.events)
    }

    @Test
    fun unusablePeriodSendsNothing() {
        assertNull(
            FoliaBeatGrid.push(
                enabled = true,
                trackId = 7L,
                arrangement = arrangement(period = 0f),
            ).events,
        )
        assertNull(
            FoliaBeatGrid.push(
                enabled = true,
                trackId = 7L,
                arrangement = arrangement(origin = 5_000, duration = 1_000),
            ).events,
        )
    }

    private fun arrangement(
        confidence: Float = 0.8f,
        origin: Int = 0,
        period: Float = 500f,
        duration: Int = 2_000,
        trackId: Long = 7L,
        bpm: Float = 120f,
    ) = StudioArrangement(
        trackId = trackId,
        durationMs = duration,
        frameStepMs = 23f,
        mix = FloatArray(0),
        low = FloatArray(0),
        mid = FloatArray(0),
        high = FloatArray(0),
        bands = emptyList(),
        onsets = IntArray(0),
        bpm = bpm,
        beatOriginMs = origin,
        beatPeriodMs = period,
        tempoConfidence = confidence,
        cellMs = 125f,
    )
}
