package com.driverhelper.app.location

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SpeedSmootherTest {
    @Test
    fun firstSampleIsRawSpeed() {
        val smoother = SpeedSmoother(alpha = 0.5f)
        assertThat(smoother.addSample(1_000, 12f)).isWithin(0.0001f).of(12f)
    }

    @Test
    fun exponentialBlendBetweenSamples() {
        val smoother = SpeedSmoother(alpha = 0.5f)
        smoother.addSample(1_000, 10f)
        val blended = smoother.addSample(1_200, 30f)
        assertThat(blended).isWithin(0.0001f).of(20f)
    }

    @Test
    fun staleGapResetsBlend() {
        val smoother = SpeedSmoother(alpha = 0.5f, staleGapMillis = 500L)
        smoother.addSample(1_000, 10f)
        val afterLongPause = smoother.addSample(10_000, 25f)
        assertThat(afterLongPause).isWithin(0.0001f).of(25f)
    }

    @Test
    fun negativeSpeedClampedToZeroBeforeBlend() {
        val smoother = SpeedSmoother(alpha = 0.5f)
        assertThat(smoother.addSample(1_000, -3f)).isWithin(0.0001f).of(0f)
    }
}
