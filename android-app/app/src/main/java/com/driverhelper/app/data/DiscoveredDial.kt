package com.driverhelper.app.data

data class DiscoveredDial(
    val address: String,
    val name: String,
    val rssi: Int,
    val isBonded: Boolean,
    val isPreferred: Boolean,
)
