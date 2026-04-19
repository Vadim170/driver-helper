package com.driverhelper.app.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.driverhelper.app.data.BleConnectionSnapshot
import com.driverhelper.app.data.BleLinkState
import com.driverhelper.app.data.DiscoveredDial
import com.driverhelper.app.data.TelemetryPacket
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class BleRepository(
    context: Context,
    private val dialPreferences: DialPreferences,
) {
    private val appContext = context.applicationContext
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter
    private val scanner: BluetoothLeScanner?
        get() = bluetoothAdapter?.bluetoothLeScanner

    private val discoveredDeviceMap = ConcurrentHashMap<String, DiscoveredDial>()
    private val _discoveredDevices = MutableStateFlow<List<DiscoveredDial>>(emptyList())
    private val _connectionState = MutableStateFlow(
        BleConnectionSnapshot(
            preferredDeviceAddress = dialPreferences.preferredDeviceAddress(),
            preferredDeviceName = dialPreferences.preferredDeviceName(),
        ),
    )

    val discoveredDevices: StateFlow<List<DiscoveredDial>> = _discoveredDevices.asStateFlow()
    val connectionState: StateFlow<BleConnectionSnapshot> = _connectionState.asStateFlow()

    @Volatile
    private var userScanning = false

    @Volatile
    private var maintainConnection = false

    @Volatile
    private var scanRunning = false

    @Volatile
    private var currentGatt: BluetoothGatt? = null

    @Volatile
    private var telemetryCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile
    private var statusCharacteristic: BluetoothGattCharacteristic? = null

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            val advertisedName = result.scanRecord?.deviceName ?: safeDeviceName(device)
            val hasServiceUuid = result.scanRecord?.serviceUuids?.any { uuid ->
                uuid.uuid == BleProtocol.serviceUuid
            } == true
            val preferredAddress = dialPreferences.preferredDeviceAddress()
            if (!DialDiscoveryMatcher.shouldInclude(advertisedName, hasServiceUuid, preferredAddress, address)) {
                return
            }

            val name = advertisedName ?: "DriverHelper Dial"
            discoveredDeviceMap[address] = DiscoveredDial(
                address = address,
                name = name,
                rssi = result.rssi,
                isBonded = device.bondState == BluetoothDevice.BOND_BONDED,
                isPreferred = preferredAddress == address,
            )
            publishDevices()

            if (BleReconnectPolicy.shouldReconnect(maintainConnection, preferredAddress) && preferredAddress == address) {
                connectDevice(device, name)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            updateConnection {
                it.copy(
                    linkState = BleLinkState.ERROR,
                    lastError = "BLE scan failed: $errorCode",
                )
            }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    currentGatt = gatt
                    safeDiscoverServices(gatt)
                    updateConnection {
                        it.copy(
                            linkState = BleLinkState.CONNECTING,
                            connectedDeviceAddress = safeDeviceAddress(gatt.device),
                            connectedDeviceName = safeDeviceName(gatt.device),
                            lastError = null,
                        )
                    }
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    clearGatt()
                    updateConnection {
                        it.copy(
                            linkState = if (maintainConnection) BleLinkState.SCANNING else BleLinkState.IDLE,
                            connectedDeviceAddress = null,
                            connectedDeviceName = null,
                            lastError = if (status == BluetoothGatt.GATT_SUCCESS) null else "Disconnected (status=$status)",
                        )
                    }
                    refreshScanning()
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                updateConnection {
                    it.copy(
                        linkState = BleLinkState.ERROR,
                        lastError = "Service discovery failed: $status",
                    )
                }
                return
            }

            val service = gatt.getService(BleProtocol.serviceUuid)
            telemetryCharacteristic = service?.getCharacteristic(BleProtocol.telemetryCharacteristicUuid)
            statusCharacteristic = service?.getCharacteristic(BleProtocol.statusCharacteristicUuid)
            statusCharacteristic?.let { enableNotifications(gatt, it) }

            updateConnection {
                it.copy(
                    linkState = BleLinkState.CONNECTED,
                    connectedDeviceAddress = safeDeviceAddress(gatt.device),
                    connectedDeviceName = safeDeviceName(gatt.device),
                    lastError = null,
                )
            }
            refreshScanning()
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (characteristic.uuid != BleProtocol.statusCharacteristicUuid) return
            val payload = characteristic.value ?: return
            val message = payload.toString(Charsets.UTF_8).ifBlank {
                payload.joinToString(" ") { "%02X".format(it) }
            }
            updateConnection {
                it.copy(lastDialMessage = message)
            }
        }
    }

    fun setUserScanning(enabled: Boolean) {
        userScanning = enabled
        refreshScanning()
    }

    fun setMaintainConnection(enabled: Boolean) {
        maintainConnection = enabled
        if (!enabled) {
            disconnect()
        }
        refreshScanning()
    }

    fun savePreferredDevice(address: String, name: String?) {
        dialPreferences.savePreferredDevice(address, name)
        updateConnection {
            it.copy(
                preferredDeviceAddress = address,
                preferredDeviceName = name,
                lastError = null,
            )
        }
        publishDevices()
    }

    fun connectPreferredNow() {
        val preferredAddress = dialPreferences.preferredDeviceAddress() ?: return
        val knownDevice = discoveredDeviceMap[preferredAddress]
        if (knownDevice != null) {
            bluetoothAdapter?.getRemoteDevice(knownDevice.address)?.let { connectDevice(it, knownDevice.name) }
            return
        }
        refreshScanning()
    }

    fun disconnect() {
        clearGatt()
        updateConnection {
            it.copy(
                linkState = if (userScanning) BleLinkState.SCANNING else BleLinkState.IDLE,
                connectedDeviceAddress = null,
                connectedDeviceName = null,
            )
        }
    }

    fun sendTelemetry(packet: TelemetryPacket): Boolean {
        val gatt = currentGatt ?: return false
        val characteristic = telemetryCharacteristic ?: return false
        val payload = TelemetryPacketEncoder.encode(packet)

        return try {
            val wrote = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(
                    characteristic,
                    payload,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                ) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.value = payload
                @Suppress("DEPRECATION")
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(characteristic)
            }

            if (wrote) {
                updateConnection {
                    it.copy(lastWriteAtMillis = System.currentTimeMillis())
                }
            }

            wrote
        } catch (securityException: SecurityException) {
            updateConnection {
                it.copy(
                    linkState = BleLinkState.ERROR,
                    lastError = "Bluetooth permission lost while sending telemetry",
                )
            }
            false
        }
    }

    private fun publishDevices() {
        val preferredAddress = dialPreferences.preferredDeviceAddress()
        _discoveredDevices.value = discoveredDeviceMap.values
            .map {
                it.copy(
                    isPreferred = preferredAddress == it.address,
                )
            }
            .sortedWith(compareByDescending<DiscoveredDial> { it.isPreferred }.thenByDescending { it.rssi })
    }

    private fun updateConnection(transform: (BleConnectionSnapshot) -> BleConnectionSnapshot) {
        _connectionState.value = transform(_connectionState.value)
    }

    private fun refreshScanning() {
        val shouldScan = userScanning ||
            (
                BleReconnectPolicy.shouldReconnect(
                    serviceEnabled = maintainConnection,
                    preferredDeviceAddress = dialPreferences.preferredDeviceAddress(),
                ) && currentGatt == null
                )

        if (!hasRequiredBlePermissions()) {
            stopScan()
            return
        }

        if (shouldScan) {
            startScan()
        } else {
            stopScan()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        if (scanRunning) return
        val activeScanner = scanner ?: return

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            activeScanner.startScan(null, settings, scanCallback)
            scanRunning = true
            updateConnection {
                if (it.linkState == BleLinkState.CONNECTED || it.linkState == BleLinkState.CONNECTING) {
                    it
                } else {
                    it.copy(linkState = BleLinkState.SCANNING, lastError = null)
                }
            }
        } catch (securityException: SecurityException) {
            updateConnection {
                it.copy(
                    linkState = BleLinkState.ERROR,
                    lastError = "Bluetooth permission missing for scan",
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (!scanRunning) return
        try {
            scanner?.stopScan(scanCallback)
        } catch (_: SecurityException) {
        } finally {
            scanRunning = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectDevice(device: BluetoothDevice, fallbackName: String) {
        if (currentGatt != null || !hasRequiredConnectPermission()) return

        stopScan()
        updateConnection {
            it.copy(
                linkState = BleLinkState.CONNECTING,
                connectedDeviceAddress = safeDeviceAddress(device),
                connectedDeviceName = safeDeviceName(device) ?: fallbackName,
                lastError = null,
            )
        }

        try {
            device.createBond()
        } catch (_: SecurityException) {
        }

        currentGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } else {
            @Suppress("DEPRECATION")
            device.connectGatt(appContext, false, gattCallback)
        }
    }

    @SuppressLint("MissingPermission")
    private fun clearGatt() {
        telemetryCharacteristic = null
        statusCharacteristic = null
        try {
            currentGatt?.disconnect()
        } catch (_: SecurityException) {
        }
        currentGatt?.close()
        currentGatt = null
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
    ) {
        if (!hasRequiredConnectPermission()) return
        gatt.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(CLIENT_CONFIGURATION_UUID) ?: return
        val enableValue = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, enableValue)
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = enableValue
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        }
    }

    private fun hasRequiredBlePermissions(): Boolean {
        return hasRequiredConnectPermission() &&
            (
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(
                        appContext,
                        Manifest.permission.BLUETOOTH_SCAN,
                    ) == PackageManager.PERMISSION_GRANTED
                )
    }

    private fun hasRequiredConnectPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun safeDeviceName(device: BluetoothDevice): String? {
        return try {
            device.name
        } catch (_: SecurityException) {
            null
        }
    }

    private fun safeDeviceAddress(device: BluetoothDevice): String? {
        return try {
            device.address
        } catch (_: SecurityException) {
            null
        }
    }

    private fun safeDiscoverServices(gatt: BluetoothGatt) {
        try {
            gatt.discoverServices()
        } catch (securityException: SecurityException) {
            updateConnection {
                it.copy(
                    linkState = BleLinkState.ERROR,
                    lastError = "Bluetooth permission lost during service discovery",
                )
            }
        }
    }

    companion object {
        private val CLIENT_CONFIGURATION_UUID = java.util.UUID.fromString(
            "00002902-0000-1000-8000-00805f9b34fb",
        )
    }
}
