package com.driverhelper.app.ble

object BleReconnectPolicy {
    fun shouldReconnect(
        serviceEnabled: Boolean,
        preferredDeviceAddress: String?,
    ): Boolean {
        return serviceEnabled && !preferredDeviceAddress.isNullOrBlank()
    }
}
