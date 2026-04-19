package com.driverhelper.app.data

enum class BleLinkState {
    IDLE,
    SCANNING,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class BleConnectionSnapshot(
    val linkState: BleLinkState = BleLinkState.IDLE,
    val preferredDeviceAddress: String? = null,
    val preferredDeviceName: String? = null,
    val connectedDeviceAddress: String? = null,
    val connectedDeviceName: String? = null,
    val lastDialMessage: String? = null,
    val lastError: String? = null,
    val lastWriteAtMillis: Long? = null,
)
