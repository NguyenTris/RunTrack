package com.example.runtrack.chat

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.R
import com.example.runtrack.SessionManager
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.chat.ChatMessageDto
import com.example.runtrack.network.model.chat.SendMessageRequest
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.imageview.ShapeableImageView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatDetailActivity : AppCompatActivity() {

    private lateinit var rvMessages: RecyclerView
    private lateinit var etInput: EditText
    private lateinit var btnSend: FloatingActionButton
    private lateinit var messageAdapter: ChatMessageAdapter
    private lateinit var wsClient: ChatWebSocketClient

    private var tvDetailStatus: TextView? = null
    private var viewOnlineDot: View? = null
    private var tvTypingIndicator: TextView? = null
    private var btnUnfriend: MaterialButton? = null
    private var tvNotFriendsBanner: TextView? = null

    private var conversationId: String? = null
    private var receiverId: Int? = null
    private var clubId: Int? = null
    private var partnerAvatarUrl: String? = null
    private var partnerName: String = "Người dùng"
    private var isGroup: Boolean = false
    private var currentUserId: Int = 0

    private val messages = mutableListOf<ChatMessage>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isSendingTyping = false

    private val stopTypingRunnable = Runnable {
        val convId = conversationId
        if (isSendingTyping && convId != null) {
            isSendingTyping = false
            wsClient.sendTyping(convId, false)
        }
    }

    private val hidePartnerTypingRunnable = Runnable {
        tvTypingIndicator?.visibility = View.GONE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_chat_detail)

        currentUserId = SessionManager.getUserId(this)
        readIntentExtras()

        initHeader(partnerName, isGroup, intent.getBooleanExtra("EXTRA_IS_ONLINE", false))
        initMessagesRecyclerView()
        initInput()
        ChatKeyboardInsetHelper.applyChatInsetsAndAutoScroll(findViewById(R.id.root_chat_detail), rvMessages, etInput)
        initWebSocket()

        resolveConversationAndLoad()
        startFallbackPolling()
    }

    override fun onStart() {
        super.onStart()
        wsClient.connect()
    }

    override fun onStop() {
        super.onStop()
        mainHandler.removeCallbacks(stopTypingRunnable)
        mainHandler.removeCallbacks(hidePartnerTypingRunnable)
        if (isSendingTyping) {
            isSendingTyping = false
            conversationId?.let { wsClient.sendTyping(it, false) }
        }
        wsClient.disconnect()
    }

    private fun readIntentExtras() {
        val rawConvId = intent.getStringExtra("EXTRA_CONVERSATION_ID")?.takeIf { it.isNotBlank() }
        partnerAvatarUrl = intent.getStringExtra("EXTRA_AVATAR_URL")
        val rId = intent.getIntExtra("EXTRA_RECEIVER_ID", -1)
        if (rId != -1) receiverId = rId
        val cId = intent.getIntExtra("EXTRA_CLUB_ID", -1)
        if (cId != -1) clubId = cId
        partnerName = intent.getStringExtra("EXTRA_CHAT_NAME") ?: "Người dùng"
        isGroup = intent.getBooleanExtra("EXTRA_IS_GROUP", false)
        conversationId = ConversationIdHelper.resolve(rawConvId, currentUserId, receiverId, clubId, isGroup)
    }

    private fun resolveConversationAndLoad() {
        if (conversationId != null) { loadMessagesFromServer(scrollToBottom = true); markConversationReadViaRest(); return }
        val targetId = receiverId ?: return
        if (isGroup || currentUserId > 0) return
        lifecycleScope.launch {
            val fetchedId = ChatDetailUiHelper.fetchAndCacheCurrentUserId(this@ChatDetailActivity)
            if (fetchedId <= 0) return@launch
            currentUserId = fetchedId
            conversationId = ConversationIdHelper.forDirectMessage(fetchedId, targetId)
            loadMessagesFromServer(scrollToBottom = true); markConversationReadViaRest()
            if (wsClient.isConnected()) conversationId?.let { wsClient.sendRead(it) }
        }
    }

    private fun initHeader(name: String, group: Boolean, isOnline: Boolean) {
        findViewById<ImageView>(R.id.btn_detail_back)?.setOnClickListener { finish() }
        findViewById<TextView>(R.id.tv_detail_name)?.text = name
        tvDetailStatus = findViewById(R.id.tv_detail_status)
        viewOnlineDot = findViewById(R.id.view_detail_online_dot)
        tvTypingIndicator = findViewById(R.id.tv_typing_indicator)
        btnUnfriend = findViewById(R.id.btn_unfriend_chat)
        tvNotFriendsBanner = findViewById(R.id.tv_not_friends_banner)
        val ivGroup = findViewById<ImageView>(R.id.iv_detail_group_icon)
        val ivAvatar = findViewById<ShapeableImageView>(R.id.iv_detail_avatar)
        if (group) {
            ivGroup?.visibility = View.VISIBLE
            ivAvatar?.visibility = View.GONE
            viewOnlineDot?.visibility = View.GONE
            tvDetailStatus?.text = "Nhóm chạy RunTrack"
            tvDetailStatus?.setTextColor(Color.parseColor("#9CA3AF"))
            btnUnfriend?.visibility = View.GONE
        } else {
            ivGroup?.visibility = View.GONE
            ivAvatar?.visibility = View.VISIBLE
            setupUnfriendButton()
            ChatDetailUiHelper.loadAvatar(this, ivAvatar, partnerAvatarUrl)
            updateOnlineStatus(isOnline)
        }
    }

    private fun setupUnfriendButton() {
        val targetId = receiverId ?: run { btnUnfriend?.visibility = View.GONE; return }
        btnUnfriend?.visibility = View.VISIBLE
        btnUnfriend?.setOnClickListener {
            ChatDetailUiHelper.showUnfriendDialog(this, lifecycleScope, targetId, partnerName) { disableChatForNonFriends() }
        }
    }

    private fun updateOnlineStatus(isOnline: Boolean) {
        if (isGroup) return
        viewOnlineDot?.visibility = if (isOnline) View.VISIBLE else View.GONE
        tvDetailStatus?.text = if (isOnline) "Đang hoạt động" else "Ngoại tuyến"
        tvDetailStatus?.setTextColor(Color.parseColor(if (isOnline) "#22C55E" else "#9CA3AF"))
    }

    private fun initMessagesRecyclerView() {
        rvMessages = findViewById(R.id.rv_detail_messages)
        rvMessages.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        messageAdapter = ChatMessageAdapter(messages)
        rvMessages.adapter = messageAdapter
    }

    private fun initInput() {
        etInput = findViewById(R.id.et_message_input)
        btnSend = findViewById(R.id.btn_send_message)

        btnSend.setOnClickListener {
            val text = etInput.text.toString().trim()
            if (text.isNotEmpty()) sendMessage(text)
        }

        etInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                handleLocalTyping(s?.isNotBlank() == true)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun handleLocalTyping(hasText: Boolean) {
        val convId = conversationId ?: return
        mainHandler.removeCallbacks(stopTypingRunnable)
        if (hasText) {
            if (!isSendingTyping) {
                isSendingTyping = true
                wsClient.sendTyping(convId, true)
            }
            mainHandler.postDelayed(stopTypingRunnable, 1500L)
        } else if (isSendingTyping) {
            isSendingTyping = false
            wsClient.sendTyping(convId, false)
        }
    }

    private fun initWebSocket() {
        wsClient = ChatWebSocketClient(this, object : ChatWsListener {
            override fun onConnected() {
                conversationId?.let { wsClient.sendRead(it) }
            }

            override fun onNewMessage(conversationId: String, message: ChatMessageDto) {
                handleIncomingMessage(conversationId, message)
            }

            override fun onTyping(conversationId: String, userId: Int, userName: String, isTyping: Boolean) {
                if (conversationId != this@ChatDetailActivity.conversationId || userId == currentUserId) return
                mainHandler.removeCallbacks(hidePartnerTypingRunnable)
                if (isTyping) {
                    val label = if (isGroup && userName.isNotBlank()) "$userName đang nhập..." else "Đang nhập..."
                    tvTypingIndicator?.text = label
                    tvTypingIndicator?.visibility = View.VISIBLE
                    ChatKeyboardInsetHelper.scrollToLatest(rvMessages, smooth = true)
                    mainHandler.postDelayed(hidePartnerTypingRunnable, 4000L)
                } else {
                    tvTypingIndicator?.visibility = View.GONE
                }
            }

            override fun onReadReceipt(conversationId: String, readerId: Int) {
                if (conversationId == this@ChatDetailActivity.conversationId && readerId != currentUserId) {
                    messageAdapter.markAllMineAsRead()
                }
            }

            override fun onPresence(userId: Int, isOnline: Boolean) {
                if (!isGroup && receiverId != null && userId == receiverId) {
                    updateOnlineStatus(isOnline)
                }
            }
        })
    }

    private fun handleIncomingMessage(convId: String, dto: ChatMessageDto) {
        if (conversationId == null) conversationId = convId
        if (convId != conversationId) return
        val msg = ChatDateHelper.fromDto(dto, currentUserId)
        if (messageAdapter.addOrUpdateMessage(msg) && messageAdapter.itemCount > 0) {
            rvMessages.smoothScrollToPosition(messageAdapter.itemCount - 1)
        }
        if (!msg.isFromMe) {
            tvTypingIndicator?.visibility = View.GONE
            wsClient.sendRead(convId)
        }
    }

    private fun sendMessage(content: String) {
        etInput.text.clear()
        mainHandler.removeCallbacks(stopTypingRunnable)
        if (isSendingTyping) {
            isSendingTyping = false
            conversationId?.let { wsClient.sendTyping(it, false) }
        }
        if (wsClient.isConnected() && wsClient.sendMessage(conversationId, receiverId, clubId, content)) return
        sendMessageViaRest(content)
    }

    private fun sendMessageViaRest(content: String) {
        lifecycleScope.launch {
            try {
                val req = SendMessageRequest(conversationId, receiverId, clubId, content)
                val res = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ChatDetailActivity).sendMessage(req)
                }
                if (res.isSuccessful && res.body() != null) {
                    val dto = res.body()!!
                    if (conversationId == null) conversationId = dto.conversationId
                    handleIncomingMessage(dto.conversationId, dto.copy(isFromMe = true))
                } else if (res.code() == 403) {
                    disableChatForNonFriends()
                    Toast.makeText(this@ChatDetailActivity, "Hai người chưa kết bạn nên không thể nhắn tin", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@ChatDetailActivity, "Không thể gửi tin nhắn", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this@ChatDetailActivity, "Lỗi kết nối: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadMessagesFromServer(scrollToBottom: Boolean = false) {
        val convId = conversationId ?: return
        lifecycleScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    ApiClient.getAuthenticatedService(this@ChatDetailActivity).getChatMessages(convId)
                }
                if (res.isSuccessful && res.body() != null) {
                    val newMessages = res.body()!!.map { ChatDateHelper.fromDto(it, currentUserId) }
                    val hadNew = newMessages.size > messageAdapter.itemCount
                    messageAdapter.updateList(newMessages)
                    if ((scrollToBottom || hadNew) && messageAdapter.itemCount > 0) {
                        rvMessages.smoothScrollToPosition(messageAdapter.itemCount - 1)
                    }
                } else if (res.code() == 403) {
                    disableChatForNonFriends()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun markConversationReadViaRest() {
        val convId = conversationId ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { ApiClient.getAuthenticatedService(this@ChatDetailActivity).markConversationRead(convId) }
        }
    }

    private fun disableChatForNonFriends() {
        ChatDetailUiHelper.disableChatForNonFriends(btnUnfriend, tvNotFriendsBanner, etInput, btnSend)
    }

    private fun startFallbackPolling() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(10000L)
                    if (!wsClient.isConnected()) loadMessagesFromServer()
                }
            }
        }
    }
}
