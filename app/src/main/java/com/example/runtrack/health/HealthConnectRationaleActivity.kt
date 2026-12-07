package com.example.runtrack.health

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.runtrack.R

/**
 * Activity hiển thị giải thích quyền Health Connect (ACTION_SHOW_PERMISSIONS_RATIONALE)
 * theo chuẩn Android Health Connect.
 */
class HealthConnectRationaleActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_health_connect_rationale)

        findViewById<TextView>(R.id.tv_rationale_desc)?.text =
            "RunTrack cần truy cập dữ liệu Nhịp tim (Heart Rate) từ Health Connect để tự động đồng bộ chỉ số từ đồng hồ Samsung Galaxy Fit3 và Smartwatch của bạn vào các buổi chạy bộ."

        findViewById<Button>(R.id.btn_close_rationale)?.setOnClickListener {
            finish()
        }
    }
}
