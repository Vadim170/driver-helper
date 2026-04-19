package com.driverhelper.app.ble

import com.driverhelper.app.data.TelemetryPacket
import java.nio.ByteBuffer
import java.nio.ByteOrder

object TelemetryPacketEncoder {
    fun encode(packet: TelemetryPacket): ByteArray {
        val flags = buildFlags(packet)
        return ByteBuffer.allocate(PACKET_SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put(BleProtocol.protocolVersion)
            .put(flags)
            .putShort(0)
            .putInt(packet.sequence)
            .putLong(packet.timestampMillis)
            .putDouble(packet.latitude)
            .putDouble(packet.longitude)
            .putFloat(packet.accuracyMeters)
            .putFloat(packet.speedMetersPerSecond)
            .putFloat(packet.speedKilometersPerHour)
            .putFloat(packet.bearingDegrees)
            .array()
    }

    private fun buildFlags(packet: TelemetryPacket): Byte {
        var flags = 0
        if (packet.hasFix) {
            flags = flags or 0x01
        }
        if (packet.isMock) {
            flags = flags or 0x02
        }
        return flags.toByte()
    }

    private const val PACKET_SIZE_BYTES = 48
}
