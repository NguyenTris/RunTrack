package com.example.runtrack.club

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.R
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.community.ClubInvitationDto
import com.example.runtrack.network.model.search.ClubResponse
import com.example.runtrack.search.SearchActivity
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MyClubsActivity : AppCompatActivity() {

    private lateinit var layoutInvitationsSection: View
    private lateinit var tvInvitationsHeader: TextView
    private lateinit var rvClubInvitations: RecyclerView

    private lateinit var tvJoinedClubsHeader: TextView
    private lateinit var tvEmptyJoinedClubs: TextView
    private lateinit var rvJoinedClubs: RecyclerView

    private var invitationsAdapter: PendingInvitationsAdapter? = null
    private var joinedClubsAdapter: JoinedClubsAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_my_clubs)

        val root = findViewById<View>(R.id.root_my_clubs)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
                insets
            }
        }

        initViews()
        setupListeners()
    }

    override fun onResume() {
        super.onResume()
        loadMyClubsData()
    }

    private fun initViews() {
        layoutInvitationsSection = findViewById(R.id.layout_invitations_section)
        tvInvitationsHeader = findViewById(R.id.tv_invitations_header)
        rvClubInvitations = findViewById(R.id.rv_club_invitations)
        rvClubInvitations.layoutManager = LinearLayoutManager(this)

        tvJoinedClubsHeader = findViewById(R.id.tv_joined_clubs_header)
        tvEmptyJoinedClubs = findViewById(R.id.tv_empty_joined_clubs)
        rvJoinedClubs = findViewById(R.id.rv_joined_clubs)
        rvJoinedClubs.layoutManager = LinearLayoutManager(this)
    }

    private fun setupListeners() {
        findViewById<ImageView>(R.id.btn_my_clubs_back)?.setOnClickListener { finish() }
        findViewById<ImageView>(R.id.btn_discover_clubs)?.setOnClickListener {
            startActivity(Intent(this, SearchActivity::class.java))
        }
        findViewById<View>(R.id.btn_create_club_header)?.setOnClickListener {
            showCreateClubDialog()
        }
    }

    private fun showCreateClubDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_create_club, null)
        val etName = dialogView.findViewById<android.widget.EditText>(R.id.et_dialog_club_name)
        val etLocation = dialogView.findViewById<android.widget.EditText>(R.id.et_dialog_club_location)
        val etDescription = dialogView.findViewById<android.widget.EditText>(R.id.et_dialog_club_description)
        val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btn_dialog_cancel)
        val btnSubmit = dialogView.findViewById<MaterialButton>(R.id.btn_dialog_submit)

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnCancel.setOnClickListener { dialog.dismiss() }

        btnSubmit.setOnClickListener {
            val name = etName.text.toString().trim()
            val location = etLocation.text.toString().trim()
            val description = etDescription.text.toString().trim()

            if (name.isEmpty()) {
                Toast.makeText(this, "Vui lòng nhập tên câu lạc bộ", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            btnSubmit.isEnabled = false
            lifecycleScope.launch {
                try {
                    val request = com.example.runtrack.network.model.community.CreateClubRequest(
                        name = name,
                        description = description,
                        location = location
                    )
                    val response = withContext(Dispatchers.IO) {
                        ApiClient.getAuthenticatedService(this@MyClubsActivity).createClub(request)
                    }
                    if (response.isSuccessful && response.body() != null) {
                        val newClub = response.body()!!
                        Toast.makeText(this@MyClubsActivity, "Tạo câu lạc bộ '${newClub.name}' thành công!", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        loadMyClubsData()

                        val intent = Intent(this@MyClubsActivity, ClubActivity::class.java).apply {
                            putExtra(ClubActivity.EXTRA_CLUB_ID, newClub.club_id)
                        }
                        startActivity(intent)
                    } else {
                        Toast.makeText(this@MyClubsActivity, "Tạo CLB thất bại: Tên CLB có thể đã bị trùng", Toast.LENGTH_SHORT).show()
                        btnSubmit.isEnabled = true
                    }
                } catch (_: Exception) {
                    Toast.makeText(this@MyClubsActivity, "Lỗi kết nối khi tạo câu lạc bộ", Toast.LENGTH_SHORT).show()
                    btnSubmit.isEnabled = true
                }
            }
        }

        dialog.show()
    }

    private fun loadMyClubsData() {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@MyClubsActivity).getMyClubs()
                }
                if (response.isSuccessful && response.body() != null) {
                    val data = response.body()!!
                    bindInvitations(data.pending_invitations)
                    bindJoinedClubs(data.joined_clubs)
                } else {
                    Toast.makeText(this@MyClubsActivity, "Không thể tải danh sách CLB của tôi", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@MyClubsActivity, "Lỗi kết nối máy chủ", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bindInvitations(invitations: List<ClubInvitationDto>) {
        if (invitations.isNotEmpty()) {
            layoutInvitationsSection.visibility = View.VISIBLE
            tvInvitationsHeader.text = "LỜI MỜI VÀO CLB (${invitations.size})"
            invitationsAdapter = PendingInvitationsAdapter(
                invitations,
                onAccept = { inv -> acceptInvitation(inv) },
                onReject = { inv -> rejectInvitation(inv) }
            )
            rvClubInvitations.adapter = invitationsAdapter
        } else {
            layoutInvitationsSection.visibility = View.GONE
        }
    }

    private fun bindJoinedClubs(clubs: List<ClubResponse>) {
        tvJoinedClubsHeader.text = "CÁC CÂU LẠC BỘ ĐÃ THAM GIA (${clubs.size})"
        if (clubs.isNotEmpty()) {
            tvEmptyJoinedClubs.visibility = View.GONE
            rvJoinedClubs.visibility = View.VISIBLE
            joinedClubsAdapter = JoinedClubsAdapter(clubs) { club ->
                val intent = Intent(this, ClubActivity::class.java).apply {
                    putExtra(ClubActivity.EXTRA_CLUB_ID, club.club_id)
                }
                startActivity(intent)
            }
            rvJoinedClubs.adapter = joinedClubsAdapter
        } else {
            tvEmptyJoinedClubs.visibility = View.VISIBLE
            rvJoinedClubs.visibility = View.GONE
        }
    }

    private fun acceptInvitation(invitation: ClubInvitationDto) {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@MyClubsActivity).acceptClubInvitation(invitation.id)
                }
                if (response.isSuccessful) {
                    Toast.makeText(this@MyClubsActivity, "Đã chấp nhận gia nhập ${invitation.club_name}!", Toast.LENGTH_SHORT).show()
                    loadMyClubsData()
                } else {
                    Toast.makeText(this@MyClubsActivity, "Không thể chấp nhận lời mời", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@MyClubsActivity, "Lỗi kết nối khi nhận lời mời", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun rejectInvitation(invitation: ClubInvitationDto) {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@MyClubsActivity).rejectClubInvitation(invitation.id)
                }
                if (response.isSuccessful) {
                    Toast.makeText(this@MyClubsActivity, "Đã từ chối lời mời từ ${invitation.club_name}", Toast.LENGTH_SHORT).show()
                    loadMyClubsData()
                } else {
                    Toast.makeText(this@MyClubsActivity, "Không thể từ chối lời mời", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@MyClubsActivity, "Lỗi kết nối khi từ chối lời mời", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ==========================================
    // ADAPTERS INTERN
    // ==========================================
    private class PendingInvitationsAdapter(
        private val list: List<ClubInvitationDto>,
        private val onAccept: (ClubInvitationDto) -> Unit,
        private val onReject: (ClubInvitationDto) -> Unit
    ) : RecyclerView.Adapter<PendingInvitationsAdapter.ViewHolder>() {

        class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tv_invitation_club_name)
            val tvSub: TextView = view.findViewById(R.id.tv_invitation_inviter_sub)
            val btnAccept: MaterialButton = view.findViewById(R.id.btn_accept_invitation)
            val btnReject: MaterialButton = view.findViewById(R.id.btn_reject_invitation)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_pending_invitation, parent, false)
            return ViewHolder(v)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = list[position]
            holder.tvName.text = item.club_name
            val inviterName = item.inviter_name.ifBlank { "Bạn bè" }
            holder.tvSub.text = "Lời mời từ $inviterName • ${item.club_member_count} thành viên"

            holder.btnAccept.setOnClickListener { onAccept(item) }
            holder.btnReject.setOnClickListener { onReject(item) }
        }

        override fun getItemCount(): Int = list.size
    }

    private class JoinedClubsAdapter(
        private val list: List<ClubResponse>,
        private val onItemClick: (ClubResponse) -> Unit
    ) : RecyclerView.Adapter<JoinedClubsAdapter.ViewHolder>() {

        class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tv_joined_club_name)
            val tvSub: TextView = view.findViewById(R.id.tv_joined_club_sub)
            val btnOpen: MaterialButton = view.findViewById(R.id.btn_open_joined_club)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_joined_club, parent, false)
            return ViewHolder(v)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = list[position]
            holder.tvName.text = item.name
            val desc = if (item.description.isNotBlank()) " • ${item.description}" else ""
            holder.tvSub.text = "${item.member_count} thành viên$desc"

            holder.itemView.setOnClickListener { onItemClick(item) }
            holder.btnOpen.setOnClickListener { onItemClick(item) }
        }

        override fun getItemCount(): Int = list.size
    }
}
