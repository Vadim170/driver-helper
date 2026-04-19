package com.driverhelper.app.data

data class TelemetryPacket(
    val sequence: Int,
    val timestampMillis: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMetersPerSecond: Float,
    val speedKilometersPerHour: Float,
    val bearingDegrees: Float,
    val hasFix: Boolean,
    val isMock: Boolean,
)
