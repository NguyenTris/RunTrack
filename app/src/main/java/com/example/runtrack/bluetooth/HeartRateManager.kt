package com.example.runtrack.bluetooth

import android.content.Context
import android.util.Log
import java.util.concurrent.CopyOnWriteArrayList

data class HeartRateData(
    val heartRate: Int,
    val hrvMs: Int = 64,
    val hrvStatus: String = "Tốt",
    val isMock: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Quản lý luồng nhịp tim thực tế tập trung (BLE Heart Rate chuẩn 0x180D/0x2A37).
 * Cho phép các Activity (DashboardActivity, TrackingActivity, BleDevicesFragment)
 * đăng ký nhận dữ liệu nhịp tim thời gian thực đồng bộ.
 */
object HeartRateManager {

    private const val TAG = "HeartRateManager"

    interface Listener {
        fun onHeartRateDataReceived(data: HeartRateData) {}
        fun onConnectionStateChanged(state: BleHeartRateManager.ConnectionState, message: String) {}
    }

    private val listeners = CopyOnWriteArrayList<Listener>()
    private var bleManager: BleHeartRateManager? = null

    var currentHeartRateData: HeartRateData? = null
        private set

    var currentState: BleHeartRateManager.ConnectionState = BleHeartRateManager.ConnectionState.DISCONNECTED
        private set

    fun registerListener(listener: Listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
        currentHeartRateData?.let { listener.onHeartRateDataReceived(it) }
        listener.onConnectionStateChanged(currentState, getStatusMessage())
    }

    fun unregisterListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun getBleManager(context: Context): BleHeartRateManager {
        if (bleManager == null) {
            val mgr = BleHeartRateManager(context.applicationContext)
            mgr.setHrvListener(object : BleHeartRateManager.HrvListener {
                override fun onStateChanged(state: BleHeartRateManager.ConnectionState, message: String) {
                    currentState = state
                    notifyStateChanged(state, message)
                }

                override fun onHrvDataReceived(hrvMs: Int, statusLabel: String, heartRate: Int) {
                    if (heartRate > 0) {
                        val data = HeartRateData(
                            heartRate = heartRate,
                            hrvMs = hrvMs,
                            hrvStatus = statusLabel,
                            isMock = false
                        )
                        currentHeartRateData = data
                        notifyHeartRateData(data)
                    }
                }

                override fun onError(error: String) {
                    notifyStateChanged(BleHeartRateManager.ConnectionState.DISCONNECTED, error)
                }
            })
            bleManager = mgr
        }
        return bleManager!!
    }

    fun updateHeartRateData(data: HeartRateData) {
        currentHeartRateData = data
        notifyHeartRateData(data)
    }

    private fun notifyHeartRateData(data: HeartRateData) {
        for (l in listeners) {
            try {
                l.onHeartRateDataReceived(data)
            } catch (e: Exception) {
                Log.e(TAG, "Lỗi notify heart rate data: ${e.message}")
            }
        }
    }

    private fun notifyStateChanged(state: BleHeartRateManager.ConnectionState, message: String) {
        for (l in listeners) {
            try {
                l.onConnectionStateChanged(state, message)
            } catch (e: Exception) {
                Log.e(TAG, "Lỗi notify state changed: ${e.message}")
            }
        }
    }

    private fun getStatusMessage(): String {
        return when (currentState) {
            BleHeartRateManager.ConnectionState.CONNECTED -> "Đã kết nối Smartwatch"
            BleHeartRateManager.ConnectionState.CONNECTING -> "Đang kết nối..."
            BleHeartRateManager.ConnectionState.SCANNING -> "Đang quét tìm thiết bị..."
            BleHeartRateManager.ConnectionState.DISCONNECTED -> "Chưa kết nối nhịp tim"
        }
    }
}
