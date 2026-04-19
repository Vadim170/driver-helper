package com.driverhelper.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.PermissionChecker
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.driverhelper.app.data.BleConnectionSnapshot
import com.driverhelper.app.data.BleLinkState
import com.driverhelper.app.data.DiscoveredDial
import com.driverhelper.app.databinding.ActivityMainBinding
import com.driverhelper.app.service.ServiceRuntimeState
import com.driverhelper.app.service.TelemetryForegroundService
import com.driverhelper.app.ui.DeviceAdapter
import java.util.Locale
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val appContainer by lazy { application as DriverHelperApp }
    private val adapter by lazy {
        DeviceAdapter { device ->
            appContainer.bleRepository.savePreferredDevice(device.address, device.name)
            if (hasBasePermissions()) {
                ensureBluetoothEnabled()
                appContainer.bleRepository.connectPreferredNow()
            }
        }
    }

    private val multiplePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (hasBasePermissions()) {
            appContainer.bleRepository.setUserScanning(true)
        }
        if (hasBasePermissions() && needsBackgroundPermission()) {
            requestBackgroundPermission()
        }
        renderPermissionStatus()
    }

    private val backgroundPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        if (hasBasePermissions()) {
            appContainer.bleRepository.setUserScanning(true)
        }
        renderPermissionStatus()
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (hasBasePermissions()) {
            appContainer.bleRepository.setUserScanning(true)
        }
        renderPermissionStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.deviceRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.deviceRecyclerView.adapter = adapter

        binding.requestPermissionsButton.setOnClickListener {
            requestRequiredPermissions()
        }

        binding.serviceToggleButton.setOnClickListener {
            if (appContainer.serviceStateStore.state.value.isRunning) {
                stopService(Intent(this, TelemetryForegroundService::class.java))
            } else {
                if (!hasAllRequiredPermissions()) {
                    requestRequiredPermissions()
                    return@setOnClickListener
                }
                ensureBluetoothEnabled()
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, TelemetryForegroundService::class.java)
                        .setAction(TelemetryForegroundService.ACTION_START),
                )
            }
        }

        observeUi()
    }

    override fun onStart() {
        super.onStart()
        ensureBluetoothEnabled()
        appContainer.bleRepository.setUserScanning(true)
        renderPermissionStatus()
    }

    override fun onStop() {
        appContainer.bleRepository.setUserScanning(false)
        super.onStop()
    }

    private fun observeUi() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    appContainer.bleRepository.discoveredDevices,
                    appContainer.bleRepository.connectionState,
                    appContainer.serviceStateStore.state,
                ) { devices, connection, service ->
                    Triple(devices, connection, service)
                }.collect { (devices, connection, service) ->
                    render(devices, connection, service)
                }
            }
        }
    }

    private fun render(
        devices: List<DiscoveredDial>,
        connection: BleConnectionSnapshot,
        service: ServiceRuntimeState,
    ) {
        adapter.submitList(devices)
        binding.serviceToggleButton.text =
            getString(if (service.isRunning) R.string.stop_service else R.string.start_service)

        binding.connectionText.text = buildString {
            append(getString(R.string.connection_label))
            append(": ")
            append(
                when (connection.linkState) {
                    BleLinkState.IDLE -> getString(R.string.connection_idle)
                    BleLinkState.SCANNING -> getString(R.string.connection_scanning)
                    BleLinkState.CONNECTING -> getString(R.string.connection_connecting)
                    BleLinkState.CONNECTED -> getString(R.string.connection_connected)
                    BleLinkState.ERROR -> getString(R.string.connection_error)
                },
            )
            if (!connection.connectedDeviceName.isNullOrBlank()) {
                append(" • ")
                append(connection.connectedDeviceName)
            } else if (!connection.connectedDeviceAddress.isNullOrBlank()) {
                append(" • ")
                append(connection.connectedDeviceAddress)
            }
        }

        binding.preferenceText.text = buildString {
            append(getString(R.string.preferred_device_label))
            append(": ")
            append(connection.preferredDeviceName ?: connection.preferredDeviceAddress ?: getString(R.string.none))
        }

        binding.locationText.text = service.lastLocationSummary

        val latestTelemetry = service.latestTelemetry
        binding.speedText.text = if (latestTelemetry == null) {
            getString(R.string.speed_placeholder)
        } else {
            getString(
                R.string.speed_value_template,
                String.format(Locale.US, "%.1f", latestTelemetry.speedKilometersPerHour),
            )
        }

        binding.statusText.text = service.lastError
            ?: connection.lastError
            ?: connection.lastDialMessage
            ?: getString(R.string.status_ready)
    }

    private fun renderPermissionStatus() {
        binding.permissionsText.text = buildString {
            append(getString(R.string.permissions_label))
            append(": ")
            append(
                when {
                    hasAllRequiredPermissions() -> getString(R.string.permissions_granted)
                    hasBasePermissions() -> getString(R.string.permissions_need_background)
                    else -> getString(R.string.permissions_missing)
                },
            )
        }
    }

    private fun requestRequiredPermissions() {
        val missingBasePermissions = requiredBasePermissions().filterNot(::hasPermission)
        if (missingBasePermissions.isNotEmpty()) {
            multiplePermissionLauncher.launch(missingBasePermissions.toTypedArray())
            return
        }

        if (needsBackgroundPermission()) {
            requestBackgroundPermission()
        }
    }

    private fun requestBackgroundPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            backgroundPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    private fun ensureBluetoothEnabled() {
        val bleAdapter = BluetoothAdapter.getDefaultAdapter() ?: return
        if (!bleAdapter.isEnabled) {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }
    }

    private fun requiredBasePermissions(): List<String> {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions += Manifest.permission.BLUETOOTH_SCAN
            permissions += Manifest.permission.BLUETOOTH_CONNECT
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }

        return permissions
    }

    private fun hasBasePermissions(): Boolean = requiredBasePermissions().all(::hasPermission)

    private fun needsBackgroundPermission(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }

    private fun hasAllRequiredPermissions(): Boolean = hasBasePermissions() && !needsBackgroundPermission()

    private fun hasPermission(permission: String): Boolean {
        return PermissionChecker.checkSelfPermission(this, permission) == PermissionChecker.PERMISSION_GRANTED
    }
}
