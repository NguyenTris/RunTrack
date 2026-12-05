package com.example.runtrack.settings

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.example.runtrack.R

/**
 * [SCR-PRIV-02] Friend Requests & Approval Policy Settings Screen.
 */
class FriendRequestsFragment : Fragment() {

    private lateinit var cardManual: View
    private lateinit var radioManual: TextView
    private lateinit var cardAuto: View
    private lateinit var radioAuto: TextView

    private lateinit var switchSearchContact: SwitchCompat
    private lateinit var switchSuggestClub: SwitchCompat
    private lateinit var btnSave: TextView

    private var isAutoAccept = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_hud_friend_requests, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        loadPreferences()
        setupListeners(view)
        updateRadioUI()
    }

    private fun initViews(view: View) {
        cardManual = view.findViewById(R.id.card_req_manual)
        radioManual = view.findViewById(R.id.radio_manual_indicator)
        cardAuto = view.findViewById(R.id.card_req_auto)
        radioAuto = view.findViewById(R.id.radio_auto_indicator)

        switchSearchContact = view.findViewById(R.id.switch_allow_search_contact)
        switchSuggestClub = view.findViewById(R.id.switch_suggest_club)
        btnSave = view.findViewById(R.id.btnSaveFriendRequests)
    }

    private fun loadPreferences() {
        val prefs = requireContext().getSharedPreferences("runtrack_friend_requests", Context.MODE_PRIVATE)
        isAutoAccept = prefs.getBoolean("auto_accept_requests", false)
        switchSearchContact.isChecked = prefs.getBoolean("search_contact", true)
        switchSuggestClub.isChecked = prefs.getBoolean("suggest_club", true)
    }

    private fun setupListeners(view: View) {
        view.findViewById<View>(R.id.btnBack)?.setOnClickListener {
            parentFragmentManager.popBackStack()
        }

        cardManual.setOnClickListener {
            isAutoAccept = false
            updateRadioUI()
        }

        cardAuto.setOnClickListener {
            isAutoAccept = true
            updateRadioUI()
        }

        btnSave.setOnClickListener {
            savePreferences()
        }
    }

    private fun updateRadioUI() {
        val context = context ?: return
        val activeColor = ContextCompat.getColor(context, R.color.kinetic_orange)
        val dimColor = ContextCompat.getColor(context, R.color.hud_text_dim)

        radioManual.text = if (!isAutoAccept) "●" else "○"
        radioManual.setTextColor(if (!isAutoAccept) activeColor else dimColor)

        radioAuto.text = if (isAutoAccept) "●" else "○"
        radioAuto.setTextColor(if (isAutoAccept) activeColor else dimColor)
    }

    private fun savePreferences() {
        val prefs = requireContext().getSharedPreferences("runtrack_friend_requests", Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("auto_accept_requests", isAutoAccept)
            .putBoolean("search_contact", switchSearchContact.isChecked)
            .putBoolean("suggest_club", switchSuggestClub.isChecked)
            .apply()

        Toast.makeText(requireContext(), "Đã lưu cấu hình nhận lời mời kết bạn! ✓", Toast.LENGTH_SHORT).show()
        parentFragmentManager.popBackStack()
    }
}
