package com.driverhelper.app.ble

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DialDiscoveryMatcherTest {
    @Test
    fun includesDeviceByNamePrefixEvenWithoutServiceUuid() {
        assertThat(
            DialDiscoveryMatcher.shouldInclude(
                advertisedName = "DriverHelper Dial",
                hasServiceUuid = false,
                preferredDeviceAddress = null,
                candidateAddress = "AA:BB",
            ),
        ).isTrue()
    }

    @Test
    fun includesPreferredDeviceByAddressEvenWithoutNameOrUuid() {
        assertThat(
            DialDiscoveryMatcher.shouldInclude(
                advertisedName = null,
                hasServiceUuid = false,
                preferredDeviceAddress = "AA:BB",
                candidateAddress = "AA:BB",
            ),
        ).isTrue()
    }

    @Test
    fun ignoresUnrelatedDevices() {
        assertThat(
            DialDiscoveryMatcher.shouldInclude(
                advertisedName = "Headphones",
                hasServiceUuid = false,
                preferredDeviceAddress = null,
                candidateAddress = "CC:DD",
            ),
        ).isFalse()
    }
}
