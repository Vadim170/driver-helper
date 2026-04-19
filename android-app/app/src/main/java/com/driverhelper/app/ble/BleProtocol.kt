package com.driverhelper.app.ble

import java.util.UUID

object BleProtocol {
    val serviceUuid: UUID = UUID.fromString("7f22f28a-2b7b-4a6b-9d4b-91f2f4937d10")
    val telemetryCharacteristicUuid: UUID = UUID.fromString("7f22f28a-2b7b-4a6b-9d4b-91f2f4937d11")
    val statusCharacteristicUuid: UUID = UUID.fromString("7f22f28a-2b7b-4a6b-9d4b-91f2f4937d12")
    const val protocolVersion: Byte = 1
}
