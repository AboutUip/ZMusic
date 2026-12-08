package com.kite.zmusic.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoliaCoverRouteTest {
    @Test
        fun httpsStaysProxiedSoCoversCanBeRead() {
        assertEquals("proxy", foliaCoverRoute("https"))
        assertEquals("proxy", foliaCoverRoute("HTTP"))
        assertEquals("content", foliaCoverRoute("content"))
        assertEquals("drop", foliaCoverRoute("file"))
        assertEquals("drop", foliaCoverRoute(null))
    }

    @Test
    fun contentAllowlistReplacesAsAWhole() {
        FoliaCoverGate.replace(listOf("content://media/1", null, ""))
        assertTrue(FoliaCoverGate.allows("content://media/1"))
        FoliaCoverGate.replace(listOf("content://media/2"))
        assertFalse(FoliaCoverGate.allows("content://media/1"))
        assertTrue(FoliaCoverGate.allows("content://media/2"))
    }
}
