package com.driverhelper.app

import android.app.Application
import com.driverhelper.app.ble.BleRepository
import com.driverhelper.app.ble.DialPreferences
import com.driverhelper.app.service.ServiceStateStore

class DriverHelperApp : Application() {
    lateinit var dialPreferences: DialPreferences
        private set

    lateinit var serviceStateStore: ServiceStateStore
        private set

    lateinit var bleRepository: BleRepository
        private set

    override fun onCreate() {
        super.onCreate()
        dialPreferences = DialPreferences(this)
        serviceStateStore = ServiceStateStore()
        bleRepository = BleRepository(this, dialPreferences)
    }
}
