package com.driverhelper.app.location

class SpeedSmoother(
    private val alpha: Float = 0.42f,
    private val staleGapMillis: Long = 1_800L,
) {
    private var lastTimestampMillis: Long? = null
    private var ema: Float? = null

    fun addSample(timestampMillis: Long, speedMetersPerSecond: Float): Float {
        val clamped = speedMetersPerSecond.coerceAtLeast(0f)
        val lastTs = lastTimestampMillis
        val prev = ema

        val merged = when {
            lastTs == null || prev == null -> clamped
            timestampMillis - lastTs > staleGapMillis -> clamped
            else -> alpha * clamped + (1f - alpha) * prev
        }

        ema = merged
        lastTimestampMillis = timestampMillis
        return merged
    }
}
