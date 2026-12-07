package com.example.runtrack.club

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.R
import com.example.runtrack.chat.ChatDetailActivity
import com.example.runtrack.chat.ConversationIdHelper
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.community.ClubDetailResponse
import com.example.runtrack.network.model.community.ClubEventItemDto
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class ClubActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CLUB_ID = "EXTRA_CLUB_ID"
    }

    private lateinit var tvTopTitle: TextView
    private lateinit var tvClubMainName: TextView
    private lateinit var tvClubMainSub: TextView
    private lateinit var tvClubTotalKm: TextView
    private lateinit var tvClubInfoDesc: TextView
    private lateinit var tvClubLatestAnnouncement: TextView

    private lateinit var btnTabOverview: TextView
    private lateinit var btnTabMembers: TextView
    private lateinit var btnTabEvents: TextView
    private lateinit var btnTabInvite: TextView

    private lateinit var layoutOverview: View
    private lateinit var layoutListContainer: View
    private lateinit var etSearch: EditText
    private lateinit var rvClubList: RecyclerView
    private var btnCreateClubEvent: MaterialButton? = null

    private var clubId: Int = 1
    private var clubName: String = "RunTrack Club"
    private var currentTab = 0
    private var isClubOwner: Boolean = false

    private var clubMembers: List<ClubMember> = emptyList()
    private var clubEvents: MutableList<ClubEvent> = mutableListOf()
    private var inviteFriends: MutableList<ClubInviteFriend> = mutableListOf()
    private var memberUserIds: Set<Int> = emptySet()

    private var memberAdapter: ClubMemberAdapter? = null
    private var eventAdapter: ClubEventAdapter? = null
    private var inviteAdapter: ClubInviteAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_club)

        clubId = intent.getIntExtra(EXTRA_CLUB_ID, 1)
        applyWindowInsets()
        initViews()
        setupListeners()
        selectTab(0)
    }

    override fun onResume() {
        super.onResume()
        loadClubDetail()
    }

    private fun applyWindowInsets() {
        val root = findViewById<View>(R.id.root_activity_club) ?: return
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
    }

    private fun initViews() {
        tvTopTitle = findViewById(R.id.tv_club_top_title)
        tvClubMainName = findViewById(R.id.tv_club_main_name)
        tvClubMainSub = findViewById(R.id.tv_club_main_sub)
        tvClubTotalKm = findViewById(R.id.tv_club_total_km)
        tvClubInfoDesc = findViewById(R.id.tv_club_info_desc)
        tvClubLatestAnnouncement = findViewById(R.id.tv_club_latest_announcement)

        btnTabOverview = findViewById(R.id.btn_tab_overview)
        btnTabMembers = findViewById(R.id.btn_tab_members)
        btnTabEvents = findViewById(R.id.btn_tab_events)
        btnTabInvite = findViewById(R.id.btn_tab_invite)

        layoutOverview = findViewById(R.id.layout_club_overview)
        layoutListContainer = findViewById(R.id.layout_club_list_container)
        etSearch = findViewById(R.id.et_club_search)
        btnCreateClubEvent = findViewById(R.id.btn_create_club_event)
        rvClubList = findViewById(R.id.rv_club_list)
        rvClubList.layoutManager = LinearLayoutManager(this)
    }

    private fun setupListeners() {
        findViewById<ImageView>(R.id.btn_club_back)?.setOnClickListener { finish() }
        btnTabOverview.setOnClickListener { selectTab(0) }
        btnTabMembers.setOnClickListener { selectTab(1) }
        btnTabEvents.setOnClickListener { selectTab(2) }
        btnTabInvite.setOnClickListener { selectTab(3) }

        findViewById<MaterialButton>(R.id.btn_club_chat)?.setOnClickListener {
            val convId = ConversationIdHelper.forClub(clubId)
            val intent = Intent(this, ChatDetailActivity::class.java).apply {
                convId?.let { putExtra("EXTRA_CONVERSATION_ID", it) }
                putExtra("EXTRA_CHAT_NAME", clubName)
                putExtra("EXTRA_CLUB_ID", clubId)
                putExtra("EXTRA_IS_GROUP", true)
                putExtra("EXTRA_LAST_MSG", "Chào mừng bạn đến phòng chat $clubName")
            }
            startActivity(intent)
        }

        btnCreateClubEvent?.setOnClickListener {
            showCreateClubEventDialog()
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterList(s?.toString()?.trim().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun loadClubDetail() {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ClubActivity).getClubDetail(clubId)
                }
                if (response.isSuccessful && response.body() != null) {
                    bindClubDetail(response.body()!!)
                } else {
                    Toast.makeText(this@ClubActivity, "Không thể tải thông tin CLB", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@ClubActivity, "Lỗi kết nối máy chủ CLB", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bindClubDetail(detail: ClubDetailResponse) {
        clubName = detail.name.ifBlank { clubName }
        isClubOwner = detail.is_owner
        tvClubMainName.text = clubName
        val locStr = if (!detail.location.isNullOrBlank()) " • ${detail.location}" else ""
        tvClubMainSub.text = "${detail.member_count} thành viên$locStr"

        tvClubTotalKm.text = String.format(Locale.US, "%.1f KM • %d thành viên chạy tuần này", detail.total_distance_km, detail.active_members_week)

        val createdStr = if (!detail.created_at.isNullOrBlank()) "Thành lập: ${detail.created_at}" else "Thành lập: Chưa rõ"
        val descStr = if (detail.description.isNotBlank()) " • ${detail.description}" else ""
        tvClubInfoDesc.text = "$createdStr$descStr"

        val latest = detail.latest_event
        if (latest != null && latest.title.isNotBlank()) {
            val timeStr = if (latest.event_time.isNotBlank()) " [${latest.event_time}]" else ""
            val locEventStr = if (latest.location.isNotBlank()) " tại ${latest.location}" else ""
            tvClubLatestAnnouncement.text = "${latest.title}$timeStr$locEventStr"
            tvClubLatestAnnouncement.setTextColor(Color.parseColor("#F4C073"))
        } else {
            tvClubLatestAnnouncement.text = "Chưa có thông báo hoặc sự kiện mới nào từ câu lạc bộ."
            tvClubLatestAnnouncement.setTextColor(Color.parseColor("#8E8E93"))
        }

        memberUserIds = detail.members.map { it.user_id }.toSet()

        clubMembers = detail.members.map { m ->
            ClubMember(
                id = m.user_id.toString(),
                name = m.full_name,
                role = m.role,
                kmWeekly = String.format(Locale.US, "%.1f KM", m.total_km),
                avatarUrl = m.avatar_url
            )
        }

        val btnDanger = findViewById<MaterialButton>(R.id.btn_club_danger_action)
        if (detail.is_owner) {
            btnDanger?.visibility = View.VISIBLE
            btnDanger?.text = "GIẢI TÁN CÂU LẠC BỘ"
            btnDanger?.setTextColor(Color.parseColor("#FF5252"))
            btnDanger?.setOnClickListener {
                confirmDisbandClub()
            }
        } else if (detail.is_joined) {
            btnDanger?.visibility = View.VISIBLE
            btnDanger?.text = "RỜI CÂU LẠC BỘ"
            btnDanger?.setTextColor(Color.parseColor("#FFA726"))
            btnDanger?.setOnClickListener {
                confirmLeaveClub()
            }
        } else {
            btnDanger?.visibility = View.GONE
        }

        clubEvents = detail.events.map { it.toUiModel() }.toMutableList()
        selectTab(currentTab)
    }

    private fun confirmDisbandClub() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Giải tán câu lạc bộ")
            .setMessage("Toàn bộ thành viên, sự kiện và lịch sử trò chuyện của CLB sẽ bị xóa vĩnh viễn. Bạn có chắc chắn muốn giải tán?")
            .setPositiveButton("Giải tán") { dialog, _ ->
                dialog.dismiss()
                disbandClubApi()
            }
            .setNegativeButton("Hủy") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun disbandClubApi() {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ClubActivity).disbandClub(clubId)
                }
                if (response.isSuccessful) {
                    Toast.makeText(this@ClubActivity, "Đã giải tán câu lạc bộ thành công", Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    Toast.makeText(this@ClubActivity, "Không thể giải tán câu lạc bộ", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@ClubActivity, "Lỗi kết nối khi giải tán câu lạc bộ", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun confirmLeaveClub() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Rời câu lạc bộ")
            .setMessage("Bạn có chắc chắn muốn rời khỏi câu lạc bộ $clubName?")
            .setPositiveButton("Rời CLB") { dialog, _ ->
                dialog.dismiss()
                leaveClubApi()
            }
            .setNegativeButton("Hủy") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun leaveClubApi() {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ClubActivity).leaveClub(clubId)
                }
                if (response.isSuccessful) {
                    Toast.makeText(this@ClubActivity, "Đã rời câu lạc bộ thành công", Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    Toast.makeText(this@ClubActivity, "Không thể rời câu lạc bộ", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@ClubActivity, "Lỗi kết nối khi rời câu lạc bộ", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadFriendsForInvite() {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ClubActivity).getFriendsOverview()
                }
                if (response.isSuccessful && response.body() != null) {
                    val overview = response.body()!!
                    inviteFriends = overview.friends
                        .filter { friend -> friend.id !in memberUserIds }
                        .map { friend ->
                            ClubInviteFriend(
                                id = friend.id.toString(),
                                userId = friend.id,
                                name = friend.fullName,
                                location = "Bạn bè • RunTrack",
                                avatarUrl = friend.avatarUrl,
                                isInvited = false
                            )
                        }.toMutableList()

                    inviteAdapter = ClubInviteAdapter(inviteFriends) { invite ->
                        sendClubInvite(invite)
                    }
                    rvClubList.adapter = inviteAdapter
                } else {
                    Toast.makeText(this@ClubActivity, "Không thể tải danh sách bạn bè", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@ClubActivity, "Lỗi khi tải danh sách bạn bè", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun sendClubInvite(invite: ClubInviteFriend) {
        if (invite.isInvited) return
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ClubActivity).inviteFriendToClub(clubId, invite.userId)
                }
                if (response.isSuccessful) {
                    invite.isInvited = true
                    inviteAdapter?.notifyDataSetChanged()
                    Toast.makeText(this@ClubActivity, "Đã gửi lời mời tới ${invite.name}", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@ClubActivity, "Không thể gửi lời mời (hoặc đã gửi trước đó)", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@ClubActivity, "Lỗi kết nối khi gửi lời mời", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun ClubEventItemDto.toUiModel(): ClubEvent {
        return ClubEvent(
            id = event_id.toString(),
            title = title,
            time = event_time,
            location = location,
            registeredCount = "$registered_count người đã đăng ký",
            isJoined = is_registered
        )
    }

    private fun toggleEventRegister(event: ClubEvent) {
        val eventId = event.id.toIntOrNull() ?: return
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ClubActivity).toggleClubEventRegister(eventId)
                }
                if (response.isSuccessful && response.body() != null) {
                    val updated = response.body()!!.toUiModel()
                    val index = clubEvents.indexOfFirst { it.id == updated.id }
                    if (index >= 0) clubEvents[index] = updated
                    eventAdapter?.updateList(clubEvents.toList())
                    val msg = if (updated.isJoined) "Đã đăng ký ${updated.title}" else "Đã hủy đăng ký ${updated.title}"
                    Toast.makeText(this@ClubActivity, msg, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@ClubActivity, "Thao tác sự kiện thất bại", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@ClubActivity, "Lỗi kết nối khi đăng ký sự kiện", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun selectTab(tabIndex: Int) {
        currentTab = tabIndex
        tvTopTitle.text = when (tabIndex) {
            0 -> "RunTrack - Nhóm - $clubName"
            1 -> "RunTrack - Nhóm - Thành viên"
            2 -> "RunTrack - Nhóm - Sự kiện"
            else -> "RunTrack - Nhóm - Mời bạn bè"
        }

        updateTabButtonUI(btnTabOverview, tabIndex == 0)
        updateTabButtonUI(btnTabMembers, tabIndex == 1)
        updateTabButtonUI(btnTabEvents, tabIndex == 2)
        updateTabButtonUI(btnTabInvite, tabIndex == 3)

        if (tabIndex == 0) {
            layoutOverview.visibility = View.VISIBLE
            layoutListContainer.visibility = View.GONE
            return
        }

        layoutOverview.visibility = View.GONE
        layoutListContainer.visibility = View.VISIBLE

        if (tabIndex == 2 && isClubOwner) {
            btnCreateClubEvent?.visibility = View.VISIBLE
        } else {
            btnCreateClubEvent?.visibility = View.GONE
        }

        etSearch.text.clear()
        bindListTab(tabIndex)
    }

    private fun showCreateClubEventDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_create_club_event, null)
        val etTitle = dialogView.findViewById<android.widget.EditText>(R.id.et_dialog_event_title)
        val etTime = dialogView.findViewById<android.widget.EditText>(R.id.et_dialog_event_time)
        val etLocation = dialogView.findViewById<android.widget.EditText>(R.id.et_dialog_event_location)
        val etDescription = dialogView.findViewById<android.widget.EditText>(R.id.et_dialog_event_description)
        val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btn_dialog_event_cancel)
        val btnSubmit = dialogView.findViewById<MaterialButton>(R.id.btn_dialog_event_submit)

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnCancel.setOnClickListener { dialog.dismiss() }

        btnSubmit.setOnClickListener {
            val title = etTitle.text.toString().trim()
            val time = etTime.text.toString().trim()
            val location = etLocation.text.toString().trim()
            val description = etDescription.text.toString().trim()

            if (title.isEmpty() || time.isEmpty() || location.isEmpty()) {
                Toast.makeText(this, "Vui lòng nhập Tên, Thời gian và Địa điểm sự kiện", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            btnSubmit.isEnabled = false
            lifecycleScope.launch {
                try {
                    val request = com.example.runtrack.network.model.community.CreateClubEventRequest(
                        title = title,
                        event_time = time,
                        location = location,
                        description = description
                    )
                    val response = withContext(Dispatchers.IO) {
                        ApiClient.getAuthenticatedService(this@ClubActivity).createClubEvent(clubId, request)
                    }
                    if (response.isSuccessful) {
                        Toast.makeText(this@ClubActivity, "Tạo sự kiện '$title' thành công!", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        loadClubDetail()
                    } else {
                        Toast.makeText(this@ClubActivity, "Không thể tạo sự kiện", Toast.LENGTH_SHORT).show()
                        btnSubmit.isEnabled = true
                    }
                } catch (_: Exception) {
                    Toast.makeText(this@ClubActivity, "Lỗi kết nối khi tạo sự kiện", Toast.LENGTH_SHORT).show()
                    btnSubmit.isEnabled = true
                }
            }
        }

        dialog.show()
    }

    private fun bindListTab(tabIndex: Int) {
        when (tabIndex) {
            1 -> {
                etSearch.hint = "Tìm kiếm thành viên trong nhóm..."
                memberAdapter = ClubMemberAdapter(clubMembers) { member ->
                    Toast.makeText(this, "Thành viên: ${member.name}", Toast.LENGTH_SHORT).show()
                }
                rvClubList.adapter = memberAdapter
            }
            2 -> {
                etSearch.hint = "Tìm kiếm sự kiện chạy..."
                eventAdapter = ClubEventAdapter(clubEvents.toList()) { event ->
                    toggleEventRegister(event)
                }
                rvClubList.adapter = eventAdapter
            }
            else -> {
                etSearch.hint = "Tìm kiếm bạn bè để mời..."
                loadFriendsForInvite()
            }
        }
    }

    private fun updateTabButtonUI(tv: TextView, isSelected: Boolean) {
        if (isSelected) {
            tv.background = ContextCompat.getDrawable(this, R.drawable.bg_search_tab_selected)
            tv.setTextColor(Color.parseColor("#121212"))
        } else {
            tv.background = ContextCompat.getDrawable(this, R.drawable.bg_search_tab_unselected)
            tv.setTextColor(Color.parseColor("#8A8A8A"))
        }
    }

    private fun filterList(query: String) {
        when (currentTab) {
            1 -> {
                val filtered = if (query.isEmpty()) clubMembers else clubMembers.filter {
                    it.name.contains(query, ignoreCase = true)
                }
                memberAdapter?.updateList(filtered)
            }
            2 -> {
                val filtered = if (query.isEmpty()) clubEvents.toList() else clubEvents.filter {
                    it.title.contains(query, ignoreCase = true)
                }
                eventAdapter?.updateList(filtered)
            }
            3 -> {
                val filtered = if (query.isEmpty()) inviteFriends else inviteFriends.filter {
                    it.name.contains(query, ignoreCase = true)
                }
                inviteAdapter?.updateList(filtered)
            }
        }
    }
}
