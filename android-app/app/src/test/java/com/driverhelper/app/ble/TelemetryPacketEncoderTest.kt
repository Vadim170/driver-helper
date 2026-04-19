package com.driverhelper.app.ble

import com.driverhelper.app.data.TelemetryPacket
import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Test

class TelemetryPacketEncoderTest {
    @Test
    fun encodesStableLittleEndianPacket() {
        val bytes = TelemetryPacketEncoder.encode(
            TelemetryPacket(
                sequence = 42,
                timestampMillis = 1_700_000_000_000,
                latitude = 55.7558,
                longitude = 37.6173,
                accuracyMeters = 3.5f,
                speedMetersPerSecond = 10f,
                speedKilometersPerHour = 36f,
                bearingDegrees = 180f,
                hasFix = true,
                isMock = false,
            ),
        )

        assertThat(bytes.size).isEqualTo(48)

        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertThat(buffer.get()).isEqualTo(BleProtocol.protocolVersion)
        assertThat(buffer.get().toInt() and 0x01).isEqualTo(1)
        buffer.short
        assertThat(buffer.int).isEqualTo(42)
        assertThat(buffer.long).isEqualTo(1_700_000_000_000)
        assertThat(buffer.double).isWithin(0.0001).of(55.7558)
        assertThat(buffer.double).isWithin(0.0001).of(37.6173)
        assertThat(buffer.float).isWithin(0.0001f).of(3.5f)
        assertThat(buffer.float).isWithin(0.0001f).of(10f)
        assertThat(buffer.float).isWithin(0.0001f).of(36f)
        assertThat(buffer.float).isWithin(0.0001f).of(180f)
    }
}
