package com.example.runtrack.chat

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.R
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.chat.ChatMessageDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatActivity : AppCompatActivity() {

    private lateinit var rvChatList: RecyclerView
    private lateinit var chatAdapter: ChatAdapter
    private lateinit var etSearch: EditText
    private lateinit var tvEmptyState: TextView

    private lateinit var btnTabAll: TextView
    private lateinit var btnTabFriends: TextView
    private lateinit var btnTabGroups: TextView
    private lateinit var wsClient: ChatWebSocketClient

    private var currentFilter = ChatFilterType.ALL
    private var currentQuery = ""
    private var allConversations = listOf<ChatItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_chat)

        findViewById<View>(R.id.root_layout_chat)?.let { root ->
            ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                root.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        initViews()
        setupListeners()
        setupRecyclerView()
        initWebSocket()
        loadConversationsFromServer()
    }

    override fun onStart() {
        super.onStart()
        wsClient.connect()
    }

    override fun onResume() {
        super.onResume()
        loadConversationsFromServer()
    }

    override fun onStop() {
        super.onStop()
        wsClient.disconnect()
    }

    private fun initViews() {
        rvChatList = findViewById(R.id.rv_chat_list)
        etSearch = findViewById(R.id.et_search_chat)
        tvEmptyState = findViewById(R.id.tv_empty_state)
        btnTabAll = findViewById(R.id.btn_tab_all)
        btnTabFriends = findViewById(R.id.btn_tab_friends)
        btnTabGroups = findViewById(R.id.btn_tab_groups)
    }

    private fun setupListeners() {
        findViewById<ImageView>(R.id.btn_back)?.setOnClickListener { finish() }
        findViewById<ImageView>(R.id.btn_manage_friends)?.setOnClickListener {
            startActivity(Intent(this, com.example.runtrack.friends.FriendsActivity::class.java))
        }

        btnTabAll.setOnClickListener { setTabSelected(ChatFilterType.ALL) }
        btnTabFriends.setOnClickListener { setTabSelected(ChatFilterType.FRIENDS) }
        btnTabGroups.setOnClickListener { setTabSelected(ChatFilterType.GROUPS) }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString()?.trim().orEmpty()
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun setupRecyclerView() {
        rvChatList.layoutManager = LinearLayoutManager(this)
        chatAdapter = ChatAdapter(emptyList()) { item ->
            val intent = Intent(this, ChatDetailActivity::class.java).apply {
                putExtra("EXTRA_CONVERSATION_ID", item.id)
                putExtra("EXTRA_CHAT_NAME", item.name)
                putExtra("EXTRA_LAST_MSG", item.lastMessage)
                putExtra("EXTRA_IS_GROUP", item.isGroup)
                putExtra("EXTRA_IS_ONLINE", item.isOnline)
                putExtra("EXTRA_AVATAR_URL", item.avatarUrl)
                item.receiverId?.let { putExtra("EXTRA_RECEIVER_ID", it) }
                item.clubId?.let { putExtra("EXTRA_CLUB_ID", it) }
            }
            startActivity(intent)
        }
        rvChatList.adapter = chatAdapter
    }

    private fun initWebSocket() {
        wsClient = ChatWebSocketClient(this, object : ChatWsListener {
            override fun onNewMessage(conversationId: String, message: ChatMessageDto) {
                loadConversationsFromServer()
            }

            override fun onPresence(userId: Int, isOnline: Boolean) {
                var changed = false
                allConversations = allConversations.map { item ->
                    if (!item.isGroup && item.receiverId == userId && item.isOnline != isOnline) {
                        changed = true
                        item.copy(isOnline = isOnline)
                    } else {
                        item
                    }
                }
                if (changed) applyFilters()
            }
        })
    }

    private fun loadConversationsFromServer() {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ChatActivity).getConversations()
                }
                if (response.isSuccessful && response.body() != null) {
                    allConversations = response.body()!!.map { dto ->
                        val category = if (dto.isGroup) ChatFilterType.GROUPS else ChatFilterType.FRIENDS
                        ChatItem(
                            id = dto.conversationId,
                            name = dto.name,
                            lastMessage = dto.lastMessage,
                            time = dto.time,
                            unreadCount = dto.unreadCount,
                            isOnline = dto.isOnline,
                            isGroup = dto.isGroup,
                            avatarUrl = dto.avatarUrl,
                            category = category,
                            receiverId = dto.receiverId,
                            clubId = dto.clubId
                        )
                    }
                    applyFilters()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun setTabSelected(filterType: ChatFilterType) {
        if (currentFilter == filterType) return
        currentFilter = filterType
        styleTab(btnTabAll, filterType == ChatFilterType.ALL)
        styleTab(btnTabFriends, filterType == ChatFilterType.FRIENDS)
        styleTab(btnTabGroups, filterType == ChatFilterType.GROUPS)
        applyFilters()
    }

    private fun styleTab(tab: TextView, selected: Boolean) {
        val bgRes = if (selected) R.drawable.bg_chat_tab_selected else R.drawable.bg_chat_tab_unselected
        tab.background = ContextCompat.getDrawable(this, bgRes)
        tab.setTextColor(if (selected) Color.WHITE else Color.parseColor("#9CA3AF"))
    }

    private fun applyFilters() {
        val filteredList = allConversations.filter { item ->
            val matchesCategory = when (currentFilter) {
                ChatFilterType.ALL -> true
                ChatFilterType.FRIENDS -> item.category == ChatFilterType.FRIENDS
                ChatFilterType.GROUPS -> item.category == ChatFilterType.GROUPS
            }
            val matchesQuery = currentQuery.isEmpty() ||
                item.name.contains(currentQuery, ignoreCase = true) ||
                item.lastMessage.contains(currentQuery, ignoreCase = true)
            matchesCategory && matchesQuery
        }

        chatAdapter.updateList(filteredList)
        tvEmptyState.visibility = if (filteredList.isEmpty()) View.VISIBLE else View.GONE
        rvChatList.visibility = if (filteredList.isEmpty()) View.GONE else View.VISIBLE
    }
}
