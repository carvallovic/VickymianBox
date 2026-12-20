package com.vickymianbox.rommanager.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedEtaEstimatorTest {
    @Test
    fun estimatesSpeedEtaAndDetectsStall() {
        val estimator = SpeedEtaEstimator(windowMs = 10_000L, stallDisplayMs = 5_000L)
        val total = 10_000_000L

        estimator.sample(0L, total, nowMs = 1_000L)
        val mid = estimator.sample(1_000_000L, total, nowMs = 2_000L)
        assertEquals(1_000_000L, mid.downloadSpeed)
        assertEquals(9L, mid.etaSeconds)
        assertFalse(mid.stalled)

        val stalled = estimator.peek(1_000_000L, total, nowMs = 8_000L)
        assertTrue(stalled.stalled)
        assertEquals(0L, stalled.downloadSpeed)
        assertNull(stalled.etaSeconds)
    }
}
