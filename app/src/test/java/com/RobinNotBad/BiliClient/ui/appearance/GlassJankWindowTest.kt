package com.RobinNotBad.BiliClient.ui.appearance

import org.junit.Assert.*
import org.junit.Test

class GlassJankWindowTest {
    @Test fun tripsOnlyAfterConsecutiveSlowFrames() {
        val window = GlassJankWindow(jankThresholdMs = 32L, tripFrames = 3)
        assertFalse(window.sampleFrame(40))
        assertFalse(window.sampleFrame(40))
        assertTrue(window.sampleFrame(40))
    }

    @Test fun aFastFrameResetsTheStreak() {
        val window = GlassJankWindow(jankThresholdMs = 32L, tripFrames = 3)
        assertFalse(window.sampleFrame(40))
        assertFalse(window.sampleFrame(40))
        assertFalse(window.sampleFrame(16))
        assertFalse(window.sampleFrame(40))
        assertFalse(window.sampleFrame(40))
        assertTrue(window.sampleFrame(40))
    }

    @Test fun zeroOrInvalidDurationIsIgnored() {
        val window = GlassJankWindow(jankThresholdMs = 32L, tripFrames = 2)
        assertFalse(window.sampleFrame(0))
        assertFalse(window.sampleFrame(-1))
        assertFalse(window.sampleFrame(40))
        assertTrue(window.sampleFrame(40))
    }
}
