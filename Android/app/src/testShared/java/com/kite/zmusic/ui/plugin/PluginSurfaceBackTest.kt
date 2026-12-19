package com.kite.zmusic.ui.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSurfaceBackTest {
    @Test
    fun overlayWithoutDispatcherOwnerDoesNotInstallBackHandler() {
        assertNull(pluginSurfaceBackHandlerEnabled(false, surfaceEnabled = true, intercept = "consume"))
        assertNull(pluginSurfaceBackHandlerEnabled(false, surfaceEnabled = false, intercept = "consume"))
        assertNull(pluginSurfaceBackHandlerEnabled(false, surfaceEnabled = true, intercept = "observe"))
        assertNull(pluginSurfaceBackHandlerEnabled(false, surfaceEnabled = true, intercept = ""))
    }

    @Test
    fun activityStillConsumesBackOnlyWhenInterceptAsks() {
        assertTrue(pluginSurfaceBackHandlerEnabled(true, surfaceEnabled = true, intercept = "consume")!!)
        assertTrue(pluginSurfaceBackHandlerEnabled(true, surfaceEnabled = false, intercept = "consume")!!)
        assertFalse(pluginSurfaceBackHandlerEnabled(true, surfaceEnabled = true, intercept = "observe")!!)
        assertFalse(pluginSurfaceBackHandlerEnabled(true, surfaceEnabled = false, intercept = "observe")!!)
        assertFalse(pluginSurfaceBackHandlerEnabled(true, surfaceEnabled = true, intercept = "")!!)
    }
}
