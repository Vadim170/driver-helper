package com.driverhelper.app.ble

object DialDiscoveryMatcher {
    fun shouldInclude(
        advertisedName: String?,
        hasServiceUuid: Boolean,
        preferredDeviceAddress: String?,
        candidateAddress: String,
    ): Boolean {
        if (hasServiceUuid) {
            return true
        }

        if (!preferredDeviceAddress.isNullOrBlank() && preferredDeviceAddress.equals(candidateAddress, ignoreCase = true)) {
            return true
        }

        return advertisedName
            ?.trim()
            ?.startsWith("DriverHelper Dial", ignoreCase = true)
            ?: false
    }
}
