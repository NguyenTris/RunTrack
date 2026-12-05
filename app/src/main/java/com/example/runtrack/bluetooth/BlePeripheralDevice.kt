package com.example.runtrack.bluetooth

/**
 * Data class representing a BLE Peripheral device (Heart rate sensor, Footpod, Smartwatch, etc.)
 */
data class BlePeripheralDevice(
    val id: String,                   // MAC Address or Unique ID
    val name: String,                 // Device Display Name
    val categoryLabel: String,        // e.g. "Cảm biến nhịp tim", "Footpod", "Smartwatch"
    val gattService: String,          // e.g. "0x180D (Heart Rate)"
    var batteryLevel: Int = 85,
    var rssi: Int = -52,
    var liveMetricsText: String = "",
    var lastConnectedTime: String = "Vừa xong",
    var isConnected: Boolean = false
) {
    fun toFormattedString(): String {
        return "$id|$name|$categoryLabel|$gattService|$batteryLevel|$rssi|$liveMetricsText|$lastConnectedTime|$isConnected"
    }

    companion object {
        fun fromFormattedString(raw: String): BlePeripheralDevice? {
            val parts = raw.split("|")
            if (parts.size < 9) return null
            return BlePeripheralDevice(
                id = parts[0],
                name = parts[1],
                categoryLabel = parts[2],
                gattService = parts[3],
                batteryLevel = parts[4].toIntOrNull() ?: 85,
                rssi = parts[5].toIntOrNull() ?: -52,
                liveMetricsText = parts[6],
                lastConnectedTime = parts[7],
                isConnected = parts[8].toBoolean()
            )
        }
    }
}
