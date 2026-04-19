package com.driverhelper.app.service

import com.driverhelper.app.data.TelemetryPacket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ServiceRuntimeState(
    val isRunning: Boolean = false,
    val latestTelemetry: TelemetryPacket? = null,
    val lastLocationSummary: String = "GPS: waiting for first fix",
    val lastError: String? = null,
)

class ServiceStateStore {
    private val _state = MutableStateFlow(ServiceRuntimeState())
    val state: StateFlow<ServiceRuntimeState> = _state.asStateFlow()

    fun update(transform: (ServiceRuntimeState) -> ServiceRuntimeState) {
        _state.value = transform(_state.value)
    }
}
