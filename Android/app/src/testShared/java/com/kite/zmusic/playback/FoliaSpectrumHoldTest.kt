package com.kite.zmusic.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class FoliaSpectrumHoldTest {
    @Test
    fun consumeReturnsTheLoudestSampleThenClears() {
        FoliaSpectrumHold.consume()
        FoliaSpectrumHold.note(AudioSpectrumBands(foliaBass = 0.2f, foliaTreble = 0.1f))
        FoliaSpectrumHold.note(AudioSpectrumBands(foliaBass = 0.85f, foliaMid = 0.4f))
        FoliaSpectrumHold.note(AudioSpectrumBands(foliaBass = 0.3f, foliaTreble = 0.55f))
        val held = FoliaSpectrumHold.consume()
        assertEquals(0.85f, held.foliaBass)
        assertEquals(0.4f, held.foliaMid)
        assertEquals(0f, held.foliaTreble)
        assertEquals(AudioSpectrumBands.ZERO, FoliaSpectrumHold.consume())
    }
}
