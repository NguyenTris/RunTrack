package com.example.runtrack.bluetooth

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.runtrack.BuildConfig
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

data class HeartRateData(
    val heartRate: Int,
    val hrvMs: Int = 64,
    val hrvStatus: String = "Tốt",
    val isMock: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Quản lý luồng nhịp tim tập trung (BLE Heart Rate + Mock Heart Rate cho Emulator).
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
    private val mainHandler by lazy {
        try {
            Handler(Looper.getMainLooper())
        } catch (_: Throwable) {
            null
        }
    }

    var isMockModeEnabled: Boolean = false
        private set

    var currentHeartRateData: HeartRateData? = null
        private set

    var currentState: BleHeartRateManager.ConnectionState = BleHeartRateManager.ConnectionState.DISCONNECTED
        private set

    // Biến điều khiển sóng nhịp tim giả lập
    private var mockRunnable: Runnable? = null
    private var mockCurrentBpm = 118
    private var mockDirection = 1 // 1: tăng, -1: giảm

    fun registerListener(listener: Listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
        // Gửi ngay trạng thái và dữ liệu gần nhất nếu có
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
                    if (!isMockModeEnabled) {
                        currentState = state
                        notifyStateChanged(state, message)
                    }
                }

                override fun onHrvDataReceived(hrvMs: Int, statusLabel: String, heartRate: Int) {
                    if (!isMockModeEnabled && heartRate > 0) {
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
                    if (!isMockModeEnabled) {
                        notifyStateChanged(BleHeartRateManager.ConnectionState.DISCONNECTED, error)
                    }
                }
            })
            bleManager = mgr
        }
        return bleManager!!
    }

    /**
     * Bật/Tắt chế độ giả lập nhịp tim (Mock Heart Rate) trên máy ảo Android (chỉ dành cho debug)
     */
    fun setMockMode(enabled: Boolean) {
        if (!BuildConfig.DEBUG && enabled) {
            Log.w(TAG, "Chỉ cho phép bật Mock Heart Rate ở bản DEBUG")
            return
        }

        isMockModeEnabled = enabled
        if (enabled) {
            Log.d(TAG, "Đã bật chế độ Giả lập nhịp tim (Mock HR)")
            currentState = BleHeartRateManager.ConnectionState.CONNECTED
            notifyStateChanged(currentState, "Đã kết nối (Giả lập nhịp tim)")
            startMockGenerator()
        } else {
            Log.d(TAG, "Đã tắt chế độ Giả lập nhịp tim (Mock HR)")
            stopMockGenerator()
            currentState = BleHeartRateManager.ConnectionState.DISCONNECTED
            currentHeartRateData = null
            notifyStateChanged(currentState, "Chưa kết nối nhịp tim")
        }
    }

    fun toggleMockMode(): Boolean {
        setMockMode(!isMockModeEnabled)
        return isMockModeEnabled
    }

    private fun startMockGenerator() {
        stopMockGenerator()
        mockCurrentBpm = 118
        mockDirection = 1

        mockRunnable = object : Runnable {
            override fun run() {
                if (!isMockModeEnabled) return

                // Giả lập chuỗi nhịp tim tự nhiên dao động qua các vùng (115 - 172+ bpm)
                val step = Random.nextInt(1, 4) * mockDirection
                mockCurrentBpm += step

                if (mockCurrentBpm >= 172) {
                    mockCurrentBpm = 172
                    mockDirection = -1
                } else if (mockCurrentBpm <= 115) {
                    mockCurrentBpm = 115
                    mockDirection = 1
                }

                // Thêm jitter ngẫu nhiên nhẹ (-1, 0, 1) cho tự nhiên
                val displayBpm = (mockCurrentBpm + Random.nextInt(-1, 2)).coerceIn(110, 185)

                val hrvStatus = when {
                    displayBpm >= 160 -> "Mệt mỏi"
                    displayBpm >= 140 -> "Bình thường"
                    else -> "Tốt"
                }
                val mockHrv = (64 - (displayBpm - 120) / 3).coerceIn(35, 80)

                val data = HeartRateData(
                    heartRate = displayBpm,
                    hrvMs = mockHrv,
                    hrvStatus = hrvStatus,
                    isMock = true
                )
                currentHeartRateData = data
                notifyHeartRateData(data)

                mainHandler?.postDelayed(this, 1500L) // Cập nhật mỗi 1.5 giây
            }
        }

        val runnable = mockRunnable
        if (runnable != null) {
            runnable.run()
            mainHandler?.post(runnable)
        }
    }

    private fun stopMockGenerator() {
        mockRunnable?.let { runnable -> mainHandler?.removeCallbacks(runnable) }
        mockRunnable = null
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
            BleHeartRateManager.ConnectionState.CONNECTED -> if (isMockModeEnabled) "Đã kết nối (Giả lập nhịp tim)" else "Đã kết nối Smartwatch"
            BleHeartRateManager.ConnectionState.CONNECTING -> "Đang kết nối..."
            BleHeartRateManager.ConnectionState.SCANNING -> "Đang quét tìm thiết bị..."
            BleHeartRateManager.ConnectionState.DISCONNECTED -> "Chưa kết nối nhịp tim"
        }
    }
}
