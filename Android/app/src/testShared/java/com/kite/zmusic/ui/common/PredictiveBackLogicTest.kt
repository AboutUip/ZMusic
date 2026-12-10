package com.kite.zmusic.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictiveBackLogicTest {
    @Test
    fun rightEdgeExitMatchesTheFollowDirection() {
        val width = 1080
        assertEquals(-1, predictiveBackHorizontalSign(BACK_EDGE_RIGHT))
        assertEquals(-width, predictiveBackExitOffset(BACK_EDGE_RIGHT, 1f, width))
        assertEquals(-width, predictiveBackExitOffset(BACK_EDGE_RIGHT, 0.2f, width))
        val layer = predictiveBackLayerParams(
            progress = 1f,
            swipeEdge = BACK_EDGE_RIGHT,
            axis = PredictiveBackAxis.Horizontal,
            width = width.toFloat(),
            height = 2400f,
        )
        assertTrue(layer.translationX < 0f)
        assertEquals(-width.toFloat(), layer.translationX, 0.01f)
    }

    @Test
    fun leftEdgeAndButtonCloseStillExitToTheRight() {
        val width = 1080
        assertEquals(1, predictiveBackHorizontalSign(BACK_EDGE_LEFT))
        assertEquals(width, predictiveBackExitOffset(BACK_EDGE_LEFT, 1f, width))
        assertEquals(width, predictiveBackExitOffset(BACK_EDGE_LEFT, 0.4f, width))
        assertEquals(width, predictiveBackExitOffset(BACK_EDGE_RIGHT, 0f, width))
        assertEquals(width, predictiveBackExitOffset(BACK_EDGE_LEFT, 0f, width))
        val layer = predictiveBackLayerParams(
            progress = 1f,
            swipeEdge = BACK_EDGE_LEFT,
            axis = PredictiveBackAxis.Horizontal,
            width = width.toFloat(),
            height = 2400f,
        )
        assertEquals(width.toFloat(), layer.translationX, 0.01f)
    }

    @Test
    fun verticalGestureDoesNotUseTheHorizontalSign() {
        val layer = predictiveBackLayerParams(
            progress = 1f,
            swipeEdge = BACK_EDGE_RIGHT,
            axis = PredictiveBackAxis.Vertical,
            width = 1080f,
            height = 2400f,
        )
        assertEquals(0f, layer.translationX, 0.01f)
        assertEquals(2400f, layer.translationY, 0.01f)
    }
}
