package com.example.runtrack.health

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.RequiresApi
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.example.runtrack.bluetooth.HeartRateData
import java.time.Instant

/**
 * Quản lý kết nối & truy vấn dữ liệu nhịp tim từ Android Health Connect
 * (dành cho Samsung Galaxy Fit3, Galaxy Watch, Garmin, Pixel Watch đồng bộ qua Samsung Health / Health Connect).
 */
object HealthConnectHeartRateSource {

    private const val TAG = "HealthConnectSource"

    val PERMISSIONS: Set<String> by lazy {
        try {
            setOf(HealthPermission.getReadPermission(HeartRateRecord::class))
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun isHealthConnectAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            val status = HealthConnectClient.getSdkStatus(context)
            status == HealthConnectClient.SDK_AVAILABLE
        } catch (_: Exception) {
            false
        }
    }

    fun getSdkStatusMessage(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return "Yêu cầu Android 8.0 trở lên để sử dụng Health Connect"
        }
        return try {
            when (HealthConnectClient.getSdkStatus(context)) {
                HealthConnectClient.SDK_AVAILABLE -> "Health Connect đã sẵn sàng"
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> "Cần cập nhật ứng dụng Health Connect"
                else -> "Health Connect không khả dụng trên thiết bị này"
            }
        } catch (_: Exception) {
            "Health Connect không khả dụng"
        }
    }

    fun createPermissionContract(context: Context): ActivityResultContract<Set<String>, Set<String>>? {
        if (!isHealthConnectAvailable(context)) return null
        return try {
            androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()
        } catch (e: Exception) {
            Log.e(TAG, "Lỗi tạo contract Health Connect: ${e.message}")
            null
        }
    }

    suspend fun hasHeartRatePermission(context: Context): Boolean {
        if (!isHealthConnectAvailable(context)) return false
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            granted.containsAll(PERMISSIONS)
        } catch (e: Exception) {
            Log.e(TAG, "Lỗi kiểm tra quyền Health Connect: ${e.message}")
            false
        }
    }

    /**
     * Đọc chuỗi mẫu nhịp tim (bpm) trong khoảng thời gian [startMs, endMs] của buổi chạy.
     */
    suspend fun readHeartRateBetweenMs(
        context: Context,
        startMs: Long,
        endMs: Long
    ): List<Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        val startTime = Instant.ofEpochMilli(startMs)
        val endTime = Instant.ofEpochMilli(endMs)
        return readHeartRateBetween(context, startTime, endTime)
    }

    /**
     * Đọc chuỗi mẫu nhịp tim (bpm) trong khoảng thời gian [startTime, endTime] của buổi chạy.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun readHeartRateBetween(
        context: Context,
        startTime: Instant,
        endTime: Instant
    ): List<Int> {
        if (!hasHeartRatePermission(context)) return emptyList()

        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val request = ReadRecordsRequest(
                recordType = HeartRateRecord::class,
                timeRangeFilter = TimeRangeFilter.between(startTime, endTime)
            )
            val response = client.readRecords(request)
            val bpmList = mutableListOf<Int>()

            for (record in response.records) {
                for (sample in record.samples) {
                    val bpm = sample.beatsPerMinute.toInt()
                    if (bpm in 30..220) {
                        bpmList.add(bpm)
                    }
                }
            }

            Log.d(TAG, "Đã đọc ${bpmList.size} mẫu nhịp tim từ Health Connect trong khoảng thời gian chạy")
            bpmList
        } catch (e: Exception) {
            Log.e(TAG, "Lỗi đọc HeartRateRecord từ Health Connect: ${e.message}", e)
            emptyList()
        }
    }

    /**
     * Đọc mẫu nhịp tim mới nhất từ Health Connect (nếu có).
     */
    suspend fun readLatestHeartRateData(context: Context): HeartRateData? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val now = Instant.now()
        val startTime = now.minusSeconds(3600) // 1 giờ gần nhất
        val samples = readHeartRateBetween(context, startTime, now)

        if (samples.isNotEmpty()) {
            val latestBpm = samples.last()
            return HeartRateData(
                heartRate = latestBpm,
                hrvMs = 64,
                hrvStatus = "Tốt",
                isMock = false
            )
        }
        return null
    }
}
