package com.driverhelper.app.ble

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BleReconnectPolicyTest {
    @Test
    fun reconnectsOnlyWhenServiceEnabledAndDeviceSaved() {
        assertThat(BleReconnectPolicy.shouldReconnect(serviceEnabled = true, preferredDeviceAddress = "AA:BB"))
            .isTrue()
        assertThat(BleReconnectPolicy.shouldReconnect(serviceEnabled = false, preferredDeviceAddress = "AA:BB"))
            .isFalse()
        assertThat(BleReconnectPolicy.shouldReconnect(serviceEnabled = true, preferredDeviceAddress = null))
            .isFalse()
    }
}
