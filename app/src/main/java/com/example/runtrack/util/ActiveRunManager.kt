package com.example.runtrack.util

import android.content.Context
import android.content.Intent
import com.example.runtrack.TrackingActivity
import com.example.runtrack.network.model.dashboard.RoutePointDto
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Singleton to manage active running session state across the app lifecycle.
 * Preserves active or paused run session parameters when navigating outside TrackingActivity.
 */
object ActiveRunManager {

    var isRunActive: Boolean = false
    var isPaused: Boolean = false
    var isAutoPaused: Boolean = false
    var elapsedSeconds: Int = 0
    var totalRealDistanceMeters: Double = 0.0
    val recordedPoints: MutableList<RoutePointDto> = mutableListOf()
    var routeName: String? = null
    var guidePoints: List<RoutePointDto> = emptyList()

    fun hasActiveRun(): Boolean = isRunActive

    fun startNewRun(name: String? = null, guidePts: List<RoutePointDto> = emptyList()) {
        isRunActive = true
        isPaused = false
        isAutoPaused = false
        elapsedSeconds = 0
        totalRealDistanceMeters = 0.0
        recordedPoints.clear()
        routeName = name
        guidePoints = guidePts
    }

    fun clearRun() {
        isRunActive = false
        isPaused = false
        isAutoPaused = false
        elapsedSeconds = 0
        totalRealDistanceMeters = 0.0
        recordedPoints.clear()
        routeName = null
        guidePoints = emptyList()
    }

    /**
     * Handles clicking on the THEO DÕI (nav_tracking) bottom navigation tab.
     * If an active run exists (running or paused): opens TrackingActivity directly.
     * If no active run exists: displays a dialog informing "Chưa bắt đầu hoạt động chạy nào" with a BẮT ĐẦU button.
     * When closed/dismissed, calls onDismissToActivityTab to return navigation selection to the Activity tab.
     */
    fun handleTrackingTabClick(context: Context, onDismissToActivityTab: (() -> Unit)? = null) {
        if (hasActiveRun()) {
            val intent = Intent(context, TrackingActivity::class.java)
            context.startActivity(intent)
        } else {
            MaterialAlertDialogBuilder(context)
                .setTitle("Thông báo")
                .setMessage("Chưa bắt đầu hoạt động chạy nào")
                .setPositiveButton("BẮT ĐẦU") { dialog, _ ->
                    dialog.dismiss()
                    val intent = Intent(context, TrackingActivity::class.java)
                    context.startActivity(intent)
                }
                .setNegativeButton("Đóng") { dialog, _ ->
                    dialog.dismiss()
                    onDismissToActivityTab?.invoke()
                }
                .setOnCancelListener {
                    onDismissToActivityTab?.invoke()
                }
                .show()
        }
    }
}
