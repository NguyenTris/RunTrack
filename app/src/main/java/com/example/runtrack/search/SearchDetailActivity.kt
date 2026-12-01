package com.example.runtrack.search

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.runtrack.R
import com.example.runtrack.chat.ChatDetailActivity
import com.example.runtrack.club.ClubActivity
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.community.ClubDetailResponse
import com.google.android.material.button.MaterialButton
import com.google.android.material.imageview.ShapeableImageView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class SearchDetailActivity : AppCompatActivity() {

    private lateinit var tvTopTitle: TextView
    private lateinit var ivAvatar: ShapeableImageView
    private lateinit var ivGroupIcon: ImageView
    private lateinit var tvName: TextView
    private lateinit var tvSubtitle: TextView

    private lateinit var layoutFriendSection: LinearLayout
    private lateinit var layoutClubSection: LinearLayout

    private lateinit var btnFriendAdd: MaterialButton
    private lateinit var btnFriendChat: MaterialButton
    private lateinit var btnClubJoin: MaterialButton

    private var tvClubTotalDist: TextView? = null
    private var tvClubSchedule: TextView? = null
    private var tvClubLocation: TextView? = null

    private var isFriendAdded = false
    private var isClubJoined = false
    private var currentClubId: Int = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_search_detail)

        val root = findViewById<View>(R.id.root_search_detail)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        val itemId = intent.getStringExtra("EXTRA_ITEM_ID")
        currentClubId = itemId?.toIntOrNull() ?: 1
        val name = intent.getStringExtra("EXTRA_ITEM_NAME") ?: "RunTrack Club"
        val subtitle = intent.getStringExtra("EXTRA_ITEM_SUBTITLE") ?: ""
        val typeName = intent.getStringExtra("EXTRA_ITEM_TYPE") ?: SearchType.FRIEND.name
        val type = try { SearchType.valueOf(typeName) } catch (e: Exception) { SearchType.FRIEND }

        initViews()
        setupListeners(name, subtitle, type)
        bindData(name, subtitle, type)

        if (type == SearchType.CLUB) {
            fetchRealClubDetail(currentClubId)
        }
    }

    private fun initViews() {
        tvTopTitle = findViewById(R.id.tv_detail_top_title)
        ivAvatar = findViewById(R.id.iv_profile_avatar)
        ivGroupIcon = findViewById(R.id.iv_profile_group_icon)
        tvName = findViewById(R.id.tv_profile_name)
        tvSubtitle = findViewById(R.id.tv_profile_subtitle)

        layoutFriendSection = findViewById(R.id.layout_friend_section)
        layoutClubSection = findViewById(R.id.layout_club_section)

        btnFriendAdd = findViewById(R.id.btn_friend_add)
        btnFriendChat = findViewById(R.id.btn_friend_chat)
        btnClubJoin = findViewById(R.id.btn_club_join)

        tvClubTotalDist = findViewById(R.id.tv_club_total_dist)
        tvClubSchedule = findViewById(R.id.tv_club_schedule)
        tvClubLocation = findViewById(R.id.tv_club_location)
    }

    private fun setupListeners(name: String, subtitle: String, type: SearchType) {
        findViewById<ImageView>(R.id.btn_detail_back)?.setOnClickListener { finish() }

        btnFriendAdd.setOnClickListener {
            isFriendAdded = !isFriendAdded
            if (isFriendAdded) {
                btnFriendAdd.text = "Đã gửi lời mời"
                btnFriendAdd.setBackgroundColor(Color.parseColor("#22262B"))
                btnFriendAdd.setTextColor(Color.parseColor("#8E8E93"))
                Toast.makeText(this, "Đã gửi lời mời kết bạn đến $name", Toast.LENGTH_SHORT).show()
            } else {
                btnFriendAdd.text = "Kết bạn"
                btnFriendAdd.setBackgroundColor(Color.parseColor("#F4C073"))
                btnFriendAdd.setTextColor(Color.parseColor("#121212"))
                Toast.makeText(this, "Đã hủy lời mời kết bạn", Toast.LENGTH_SHORT).show()
            }
        }

        btnFriendChat.setOnClickListener {
            val intent = Intent(this, ChatDetailActivity::class.java).apply {
                putExtra("EXTRA_CHAT_NAME", name)
                putExtra("EXTRA_LAST_MSG", subtitle)
                putExtra("EXTRA_IS_GROUP", type == SearchType.CLUB)
                putExtra("EXTRA_IS_ONLINE", true)
            }
            startActivity(intent)
        }
    }

    private fun fetchRealClubDetail(clubId: Int) {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@SearchDetailActivity).getClubDetail(clubId)
                }
                if (response.isSuccessful && response.body() != null) {
                    bindRealClubDetail(response.body()!!)
                }
            } catch (e: Exception) {
                Log.e("SearchDetailActivity", "Lỗi tải chi tiết CLB: ${e.message}")
            }
        }
    }

    private fun bindRealClubDetail(detail: ClubDetailResponse) {
        tvName.text = detail.name
        val desc = if (detail.description.isNotBlank()) " • ${detail.description}" else ""
        tvSubtitle.text = "${detail.member_count} thành viên$desc"

        tvClubTotalDist?.text = String.format(Locale.US, "%.1f KM • %d thành viên tuần này", detail.total_distance_km, detail.active_members_week)

        val latest = detail.latest_event
        if (latest != null && latest.title.isNotBlank()) {
            val timeStr = if (latest.event_time.isNotBlank()) " [${latest.event_time}]" else ""
            tvClubSchedule?.text = "${latest.title}$timeStr"
        } else {
            tvClubSchedule?.text = "Cuối tuần & Sáng các ngày trong tuần"
        }

        val loc = if (!detail.location.isNullOrBlank()) detail.location else "Hà Nội"
        tvClubLocation?.text = loc

        isClubJoined = detail.is_joined
        updateClubJoinButtonState(detail.club_id)
    }

    private fun updateClubJoinButtonState(clubId: Int) {
        if (isClubJoined) {
            btnClubJoin.text = "VÀO PHÒNG CLB"
            btnClubJoin.setBackgroundColor(Color.parseColor("#F4C073"))
            btnClubJoin.setTextColor(Color.parseColor("#121212"))
            btnClubJoin.setOnClickListener {
                val intent = Intent(this, ClubActivity::class.java).apply {
                    putExtra(ClubActivity.EXTRA_CLUB_ID, clubId)
                }
                startActivity(intent)
            }
        } else {
            btnClubJoin.text = "THAM GIA CLB"
            btnClubJoin.setBackgroundColor(Color.parseColor("#F4C073"))
            btnClubJoin.setTextColor(Color.parseColor("#121212"))
            btnClubJoin.setOnClickListener {
                toggleClubJoinInDetail(clubId)
            }
        }
    }

    private fun toggleClubJoinInDetail(clubId: Int) {
        btnClubJoin.isEnabled = false
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@SearchDetailActivity).toggleJoinClub(clubId)
                }
                btnClubJoin.isEnabled = true
                if (response.isSuccessful && response.body() != null) {
                    val updated = response.body()!!
                    isClubJoined = updated.is_joined
                    Toast.makeText(this@SearchDetailActivity, "Chào mừng bạn đến với ${updated.name}!", Toast.LENGTH_SHORT).show()
                    updateClubJoinButtonState(clubId)

                    val intent = Intent(this@SearchDetailActivity, ClubActivity::class.java).apply {
                        putExtra(ClubActivity.EXTRA_CLUB_ID, clubId)
                    }
                    startActivity(intent)
                } else {
                    Toast.makeText(this@SearchDetailActivity, "Không thể gia nhập CLB", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                btnClubJoin.isEnabled = true
                Toast.makeText(this@SearchDetailActivity, "Lỗi kết nối khi tham gia CLB", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bindData(name: String, subtitle: String, type: SearchType) {
        tvName.text = name
        tvSubtitle.text = subtitle

        if (type == SearchType.CLUB) {
            tvTopTitle.text = "Thông tin CLB"
            ivGroupIcon.visibility = View.VISIBLE
            ivAvatar.visibility = View.GONE
            layoutFriendSection.visibility = View.GONE
            layoutClubSection.visibility = View.VISIBLE
            updateClubJoinButtonState(currentClubId)
        } else {
            tvTopTitle.text = "Hồ sơ Runner"
            ivGroupIcon.visibility = View.GONE
            ivAvatar.visibility = View.VISIBLE
            ivAvatar.setImageResource(R.drawable.ic_person_chat)
            layoutFriendSection.visibility = View.VISIBLE
            layoutClubSection.visibility = View.GONE
        }
    }
}
