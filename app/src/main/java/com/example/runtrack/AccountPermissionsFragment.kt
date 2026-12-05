package com.example.runtrack

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.example.runtrack.settings.ActivityPrivacyFragment
import com.example.runtrack.settings.FriendRequestsFragment
import com.example.runtrack.settings.LoggedInDevicesFragment

/**
 * [SCR-08] Account Security & System Permissions Host Fragment.
 */
class AccountPermissionsFragment : Fragment() {

    private lateinit var tagBgLoc: TextView
    private lateinit var tagBatteryOpt: TextView
    private lateinit var tagBluetooth: TextView
    private lateinit var switch2Fa: SwitchCompat

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_hud_account_permissions, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        loadPreferences()
        checkPermissionsState()
        setupListeners(view)
    }

    override fun onResume() {
        super.onResume()
        checkPermissionsState()
    }

    private fun initViews(view: View) {
        tagBgLoc = view.findViewById(R.id.tagBgLoc)
        tagBatteryOpt = view.findViewById(R.id.tagBatteryOpt)
        tagBluetooth = view.findViewById(R.id.tagBluetooth)
        switch2Fa = view.findViewById(R.id.switch2Fa)
    }

    private fun loadPreferences() {
        val context = context ?: return
        val prefs = context.getSharedPreferences("runtrack_security", Context.MODE_PRIVATE)
        switch2Fa.isChecked = prefs.getBoolean("two_factor_auth", true)
    }

    private fun checkPermissionsState() {
        val context = context ?: return

        // 1. Background / Fine GPS Permission
        val hasFineLoc = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val hasBgLoc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            hasFineLoc
        }

        if (hasBgLoc && hasFineLoc) {
            tagBgLoc.text = "ĐÃ CẤP"
            tagBgLoc.setBackgroundResource(R.drawable.bg_badge_orange)
        } else if (hasFineLoc) {
            tagBgLoc.text = "CHƯA CẤP NGẦM"
            tagBgLoc.setBackgroundResource(R.drawable.hud_badge_cyan)
        } else {
            tagBgLoc.text = "CHƯA CẤP"
            tagBgLoc.setBackgroundResource(R.drawable.bg_badge_dark)
        }

        // 2. Battery Optimization
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isIgnoringBattery = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
        if (isIgnoringBattery) {
            tagBatteryOpt.text = "CHẠY LIÊN TỤC"
            tagBatteryOpt.setBackgroundResource(R.drawable.bg_badge_orange)
        } else {
            tagBatteryOpt.text = "TỐI ƯU PIN"
            tagBatteryOpt.setBackgroundResource(R.drawable.hud_badge_cyan)
        }

        // 3. Bluetooth State
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter ?: BluetoothAdapter.getDefaultAdapter()

        val hasBtPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        when {
            !hasBtPermission -> {
                tagBluetooth.text = "CHƯA CẤP QUYỀN"
                tagBluetooth.setBackgroundResource(R.drawable.bg_badge_dark)
            }
            adapter != null && adapter.isEnabled -> {
                tagBluetooth.text = "ĐÃ BẬT"
                tagBluetooth.setBackgroundResource(R.drawable.bg_badge_orange)
            }
            else -> {
                tagBluetooth.text = "ĐÃ TẮT"
                tagBluetooth.setBackgroundResource(R.drawable.hud_badge_cyan)
            }
        }
    }

    private fun setupListeners(view: View) {
        // Back Navigation
        view.findViewById<View>(R.id.btnBack)?.setOnClickListener {
            parentFragmentManager.popBackStack()
        }

        // Card 1: GPS Chạy ngầm -> App Permission Settings
        view.findViewById<View>(R.id.cardGpsBg)?.setOnClickListener {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", requireContext().packageName, null)
            }
            startActivity(intent)
        }

        // Card 2: Chạy dưới nền -> Battery Optimization Settings
        view.findViewById<View>(R.id.cardBatteryOpt)?.setOnClickListener {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            try {
                startActivity(intent)
            } catch (_: Exception) {
                val appIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", requireContext().packageName, null)
                }
                startActivity(appIntent)
            }
        }

        // Card 3: Bluetooth -> Bluetooth Settings or BLE Scanner
        view.findViewById<View>(R.id.cardBluetooth)?.setOnClickListener {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            try {
                startActivity(intent)
            } catch (_: Exception) {
                if (requireActivity() is HudSettingsActivity) {
                    (requireActivity() as HudSettingsActivity).navigateToFragment(BleDevicesFragment(), "BLE_DEVICES")
                }
            }
        }

        // Card 4: Đổi mật khẩu
        view.findViewById<View>(R.id.btnChangePassword)?.setOnClickListener {
            if (requireActivity() is HudSettingsActivity) {
                (requireActivity() as HudSettingsActivity).navigateToFragment(ChangePasswordFragment(), "CHANGE_PASSWORD")
            }
        }

        // Card 5: Thiết bị đã đăng nhập
        view.findViewById<View>(R.id.btnActiveDevices)?.setOnClickListener {
            if (requireActivity() is HudSettingsActivity) {
                (requireActivity() as HudSettingsActivity).navigateToFragment(LoggedInDevicesFragment(), "LOGGED_IN_DEVICES")
            }
        }

        // Card 6: Cho phép xem hồ sơ
        view.findViewById<View>(R.id.btnActivityPrivacy)?.setOnClickListener {
            if (requireActivity() is HudSettingsActivity) {
                (requireActivity() as HudSettingsActivity).navigateToFragment(ActivityPrivacyFragment(), "ACTIVITY_PRIVACY")
            }
        }

        // Card 7: Nhận lời mời kết bạn
        view.findViewById<View>(R.id.btnFriendRequests)?.setOnClickListener {
            if (requireActivity() is HudSettingsActivity) {
                (requireActivity() as HudSettingsActivity).navigateToFragment(FriendRequestsFragment(), "FRIEND_REQUESTS")
            }
        }

        // Card 8: Xác thực 2 lớp Switch
        switch2Fa.setOnCheckedChangeListener { _, isChecked ->
            val context = context ?: return@setOnCheckedChangeListener
            val prefs = context.getSharedPreferences("runtrack_security", Context.MODE_PRIVATE)
            prefs.edit().putBoolean("two_factor_auth", isChecked).apply()
            val statusMsg = if (isChecked) "Đã bật xác thực 2 lớp (2FA)" else "Đã tắt xác thực 2 lớp"
            Toast.makeText(context, statusMsg, Toast.LENGTH_SHORT).show()
        }
    }
}
