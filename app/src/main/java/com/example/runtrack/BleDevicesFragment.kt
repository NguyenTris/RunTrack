package com.example.runtrack

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.BuildConfig
import com.example.runtrack.bluetooth.BlePeripheralDevice
import com.example.runtrack.bluetooth.BlePeripheralDevicesAdapter
import com.example.runtrack.bluetooth.BleStorageHelper
import com.example.runtrack.bluetooth.HeartRateManager
import com.example.runtrack.health.HealthConnectHeartRateSource
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * [SCR-BLE-01] Quản lý thiết bị ngoại vi BLE.
 * Hiển thị 2 nhóm: "Đang kết nối" và "Đã kết nối" (Lịch sử kết nối lưu trong SharedPreferences).
 */
class BleDevicesFragment : Fragment() {

    private lateinit var rvActive: RecyclerView
    private lateinit var rvPaired: RecyclerView
    private lateinit var tvActiveEmpty: TextView
    private lateinit var tvPairedEmpty: TextView
    private lateinit var btnScanNewDevices: View

    private lateinit var activeAdapter: BlePeripheralDevicesAdapter
    private lateinit var pairedAdapter: BlePeripheralDevicesAdapter

    private val activeConnectedList = mutableListOf<BlePeripheralDevice>()
    private val pairedHistoryList = mutableListOf<BlePeripheralDevice>()

    private val healthConnectPermissionLauncher = registerForActivityResult(
        androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()
    ) { grantedPermissions ->
        val ctx = context ?: return@registerForActivityResult
        if (grantedPermissions.containsAll(com.example.runtrack.health.HealthConnectHeartRateSource.PERMISSIONS)) {
            Toast.makeText(ctx, "Đã cấp quyền Health Connect thành công!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(ctx, "Chưa cấp quyền đọc nhịp tim từ Health Connect", Toast.LENGTH_SHORT).show()
        }
        checkHealthConnectState()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_hud_ble_devices, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        loadData()
        setupRecyclerViews()
        setupListeners(view)
    }

    override fun onResume() {
        super.onResume()
        checkHealthConnectState()
    }

    private fun initViews(view: View) {
        rvActive = view.findViewById(R.id.rv_active_devices)
        rvPaired = view.findViewById(R.id.rv_paired_devices)
        tvActiveEmpty = view.findViewById(R.id.tv_active_empty)
        tvPairedEmpty = view.findViewById(R.id.tv_paired_empty)
        btnScanNewDevices = view.findViewById(R.id.btnScanNewDevices)
    }

    private fun loadData() {
        val context = context ?: return
        val allHistory = BleStorageHelper.getPairedHistoryDevices(context)

        activeConnectedList.clear()
        pairedHistoryList.clear()

        for (device in allHistory) {
            if (device.isConnected) {
                activeConnectedList.add(device)
            } else {
                pairedHistoryList.add(device)
            }
        }
    }

    private fun setupRecyclerViews() {
        val context = context ?: return

        // Setup Active Devices Adapter
        rvActive.layoutManager = LinearLayoutManager(context)
        activeAdapter = BlePeripheralDevicesAdapter(
            devices = activeConnectedList,
            isActiveConnectedMode = true,
            onActionClick = { device, pos ->
                disconnectDevice(device, pos)
            }
        )
        rvActive.adapter = activeAdapter

        // Setup Paired History Devices Adapter
        rvPaired.layoutManager = LinearLayoutManager(context)
        pairedAdapter = BlePeripheralDevicesAdapter(
            devices = pairedHistoryList,
            isActiveConnectedMode = false,
            onActionClick = { device, pos ->
                connectDevice(device, pos)
            }
        )
        rvPaired.adapter = pairedAdapter

        checkEmptyStates()
    }

    private fun disconnectDevice(device: BlePeripheralDevice, position: Int) {
        val context = context ?: return

        // Update state
        device.isConnected = false
        val timeStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        device.lastConnectedTime = timeStr

        // Remove from active & add to history
        val removedItem = activeAdapter.removeAt(position)
        pairedAdapter.addItem(removedItem)

        // Save to SharedPreferences
        BleStorageHelper.savePairedDevice(context, device)

        checkEmptyStates()
        Toast.makeText(context, "Đã ngắt kết nối với ${device.name}", Toast.LENGTH_SHORT).show()
    }

    private fun connectDevice(device: BlePeripheralDevice, position: Int) {
        val context = context ?: return

        // Update state
        device.isConnected = true

        // Remove from history & add to active
        val removedItem = pairedAdapter.removeAt(position)
        activeAdapter.addItem(removedItem)

        // Save to SharedPreferences
        BleStorageHelper.savePairedDevice(context, device)

        checkEmptyStates()
        Toast.makeText(context, "Đã kết nối thành công với ${device.name}", Toast.LENGTH_SHORT).show()
    }

    private fun setupListeners(view: View) {
        view.findViewById<View>(R.id.btnBack)?.setOnClickListener {
            parentFragmentManager.popBackStack()
        }

        btnScanNewDevices.setOnClickListener {
            val activity = requireActivity()
            if (activity is HudSettingsActivity) {
                activity.navigateToFragment(BleScannerFragment(), "BLE_SCANNER")
            }
        }

        val btnHealthConnect = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_connect_health_connect)
        btnHealthConnect?.setOnClickListener {
            val ctx = context ?: return@setOnClickListener
            lifecycleScope.launch {
                if (HealthConnectHeartRateSource.hasHeartRatePermission(ctx)) {
                    Toast.makeText(ctx, "Health Connect đã sẵn sàng đồng bộ nhịp tim Galaxy Fit3", Toast.LENGTH_SHORT).show()
                } else {
                    val permissions = HealthConnectHeartRateSource.PERMISSIONS
                    healthConnectPermissionLauncher.launch(permissions)
                }
            }
        }

        val layoutMock = view.findViewById<View>(R.id.layout_mock_hr_debug)
        val switchMock = view.findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switch_mock_hr)

        if (BuildConfig.DEBUG) {
            layoutMock?.visibility = View.VISIBLE
            switchMock?.isChecked = HeartRateManager.isMockModeEnabled

            switchMock?.setOnCheckedChangeListener { _, isChecked ->
                HeartRateManager.setMockMode(isChecked)
                val msg = if (isChecked) "Đã bật giả lập nhịp tim (115–172 bpm)" else "Đã tắt giả lập nhịp tim"
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
            }
        } else {
            layoutMock?.visibility = View.GONE
        }
    }

    private fun checkHealthConnectState() {
        val context = context ?: return
        val tvStatus = view?.findViewById<TextView>(R.id.tv_health_connect_status)
        val btnConnect = view?.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_connect_health_connect) ?: return

        if (!HealthConnectHeartRateSource.isHealthConnectAvailable(context)) {
            tvStatus?.text = HealthConnectHeartRateSource.getSdkStatusMessage(context)
            btnConnect.isEnabled = false
            btnConnect.text = "KHÔNG HỖ TRỢ"
            return
        }

        lifecycleScope.launch {
            val hasPermission = HealthConnectHeartRateSource.hasHeartRatePermission(context)
            if (hasPermission) {
                tvStatus?.text = "Đã kết nối • Sẵn sàng đọc nhịp tim Galaxy Fit3"
                tvStatus?.setTextColor(ContextCompat.getColor(context, R.color.neon_green))
                btnConnect.text = "ĐÃ KẾT NỐI"
                btnConnect.isEnabled = true
            } else {
                tvStatus?.text = "Chưa cấp quyền đọc nhịp tim Health Connect"
                tvStatus?.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                btnConnect.text = "CẤP QUYỀN"
                btnConnect.isEnabled = true
            }
        }
    }

    private fun checkEmptyStates() {
        if (activeConnectedList.isEmpty()) {
            rvActive.visibility = View.GONE
            tvActiveEmpty.visibility = View.VISIBLE
        } else {
            rvActive.visibility = View.VISIBLE
            tvActiveEmpty.visibility = View.GONE
        }

        if (pairedHistoryList.isEmpty()) {
            rvPaired.visibility = View.GONE
            tvPairedEmpty.visibility = View.VISIBLE
        } else {
            rvPaired.visibility = View.VISIBLE
            tvPairedEmpty.visibility = View.GONE
        }
    }
}
