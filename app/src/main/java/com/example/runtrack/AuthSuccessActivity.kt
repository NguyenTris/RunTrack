package com.example.runtrack

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.runtrack.network.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AuthSuccessActivity : AppCompatActivity() {

    private var tvRunnerName: TextView? = null
    private var tvRunnerId: TextView? = null
    private var tvSessionDate: TextView? = null
    private var tvConnectionTime: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_auth_success)

        val root = findViewById<View>(R.id.root_layout)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        initViews()
        setupListeners()
        bindRealUserAndSessionData()
        fetchRealUserInfo()
    }

    private fun initViews() {
        tvRunnerName = findViewById(R.id.tv_runner_name)
        tvRunnerId = findViewById(R.id.tv_runner_id)
        tvSessionDate = findViewById(R.id.tv_session_date)
        tvConnectionTime = findViewById(R.id.tv_connection_time)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnEnterDashboard)?.setOnClickListener {
            startActivity(Intent(this, DashboardActivity::class.java))
            finish()
        }

        findViewById<View>(R.id.tvSwitchAccount)?.setOnClickListener {
            logout()
        }
    }

    private fun bindRealUserAndSessionData() {
        val now = Date()
        val dateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        val timeFormat = SimpleDateFormat("HH:mm:ss 'UTC'", Locale.getDefault())

        tvSessionDate?.text = dateFormat.format(now)
        tvConnectionTime?.text = "ĐÃ THIẾT LẬP KẾT NỐI / ${timeFormat.format(now)}"

        val cachedUserId = SessionManager.getUserId(this)
        val cachedFullName = SessionManager.getFullName(this)
        val cachedUsername = SessionManager.getUsername(this)

        val displayName = if (!cachedFullName.isNullOrBlank()) {
            cachedFullName
        } else {
            cachedUsername.substringBefore("@")
        }

        tvRunnerName?.text = displayName.uppercase(Locale.ROOT)

        if (cachedUserId > 0) {
            tvRunnerId?.text = String.format(Locale.ROOT, "PP-ID / %04d", cachedUserId)
        } else {
            tvRunnerId?.text = "PP-ID / ----"
        }
    }

    private fun fetchRealUserInfo() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = ApiClient.getAuthenticatedService(this@AuthSuccessActivity).getCurrentUser()
                if (response.isSuccessful && response.body() != null) {
                    val user = response.body()!!
                    SessionManager.saveUserId(this@AuthSuccessActivity, user.id)
                    val name = if (!user.full_name.isNullOrBlank()) user.full_name else user.email.substringBefore("@")
                    SessionManager.saveFullName(this@AuthSuccessActivity, name)
                    if (!user.avatar_url.isNullOrBlank()) {
                        SessionManager.saveAvatarUrl(this@AuthSuccessActivity, user.avatar_url)
                    }

                    withContext(Dispatchers.Main) {
                        tvRunnerName?.text = name.uppercase(Locale.ROOT)
                        tvRunnerId?.text = String.format(Locale.ROOT, "PP-ID / %04d", user.id)
                    }
                }
            } catch (e: Exception) {
                Log.e("AuthSuccessActivity", "Lỗi tải thông tin user: ${e.message}")
            }
        }
    }

    private fun logout() {
        SessionManager.setLoggedIn(this, false)
        val intent = Intent(this, LoginActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(intent)
        finish()
    }
}
