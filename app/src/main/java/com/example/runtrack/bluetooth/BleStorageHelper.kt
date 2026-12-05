package com.example.runtrack.bluetooth

import android.content.Context
import android.content.SharedPreferences

/**
 * Helper class quản lý lưu trữ danh sách thiết bị BLE đã từng kết nối vào SharedPreferences.
 */
object BleStorageHelper {

    private const val PREF_NAME = "ble_device_history_prefs"
    private const val KEY_HISTORY_DEVICES = "key_history_devices_set"

    private fun getPreferences(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Lấy danh sách thiết bị đã từng kết nối từ SharedPreferences.
     */
    fun getPairedHistoryDevices(context: Context): MutableList<BlePeripheralDevice> {
        val rawSet = getPreferences(context).getStringSet(KEY_HISTORY_DEVICES, null)
        val result = mutableListOf<BlePeripheralDevice>()

        if (!rawSet.isNullOrEmpty()) {
            for (item in rawSet) {
                val dev = BlePeripheralDevice.fromFormattedString(item)
                if (dev != null) {
                    result.add(dev)
                }
            }
        }
        return result
    }

    /**
     * Thêm hoặc cập nhật thông tin thiết bị trong danh sách lịch sử.
     */
    fun savePairedDevice(context: Context, device: BlePeripheralDevice) {
        val history = getPairedHistoryDevices(context)
        val index = history.indexOfFirst { it.id.equals(device.id, ignoreCase = true) }

        if (index >= 0) {
            history[index] = device
        } else {
            history.add(0, device)
        }

        saveHistoryList(context, history)
    }

    /**
     * Cập nhật trạng thái kết nối của một thiết bị cụ thể.
     */
    fun updateDeviceConnectionStatus(
        context: Context,
        deviceId: String,
        isConnected: Boolean,
        lastConnectedTime: String? = null
    ) {
        val history = getPairedHistoryDevices(context)
        val device = history.find { it.id.equals(deviceId, ignoreCase = true) }
        if (device != null) {
            device.isConnected = isConnected
            if (!lastConnectedTime.isNullOrEmpty()) {
                device.lastConnectedTime = lastConnectedTime
            }
            saveHistoryList(context, history)
        }
    }

    /**
     * Xóa thiết bị khỏi lịch sử.
     */
    fun removePairedDevice(context: Context, deviceId: String) {
        val history = getPairedHistoryDevices(context)
        val updated = history.filterNot { it.id.equals(deviceId, ignoreCase = true) }
        saveHistoryList(context, updated)
    }

    /**
     * Lưu danh sách history vào SharedPreferences.
     */
    private fun saveHistoryList(context: Context, list: List<BlePeripheralDevice>) {
        val stringSet = list.map { it.toFormattedString() }.toSet()
        getPreferences(context).edit()
            .putStringSet(KEY_HISTORY_DEVICES, stringSet)
            .apply()
    }
}
