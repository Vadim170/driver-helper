package com.driverhelper.app.ble

import android.content.Context

class DialPreferences(context: Context) {
    private val sharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun savePreferredDevice(address: String, name: String?) {
        sharedPreferences.edit()
            .putString(KEY_ADDRESS, address)
            .putString(KEY_NAME, name)
            .apply()
    }

    fun preferredDeviceAddress(): String? = sharedPreferences.getString(KEY_ADDRESS, null)

    fun preferredDeviceName(): String? = sharedPreferences.getString(KEY_NAME, null)

    companion object {
        private const val PREFS_NAME = "dial_prefs"
        private const val KEY_ADDRESS = "preferred_address"
        private const val KEY_NAME = "preferred_name"
    }
}
