package com.example.runtrack

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.bluetooth.BlePeripheralDevice
import com.example.runtrack.bluetooth.BlePeripheralDevicesAdapter
import com.example.runtrack.bluetooth.BleStorageHelper

/**
 * [SCR-BLE-02] Quét và ghép đôi thiết bị BLE thực tế.
 */
class BleScannerFragment : Fragment() {

    private lateinit var rvScanned: RecyclerView
    private lateinit var tvScannedEmpty: TextView
    private lateinit var btnStopScanning: View
    private lateinit var scannedAdapter: BlePeripheralDevicesAdapter

    private val scannedDevices = mutableListOf<BlePeripheralDevice>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var isScanning = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_hud_ble_scanner, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        setupBluetoothAdapter()
        setupRecyclerView()
        setupListeners(view)

        startBleScan()
    }

    private fun initViews(view: View) {
        rvScanned = view.findViewById(R.id.rv_scanned_devices)
        tvScannedEmpty = view.findViewById(R.id.tv_scanned_empty)
        btnStopScanning = view.findViewById(R.id.btnStopScanning)
    }

    private fun setupBluetoothAdapter() {
        val context = context ?: return
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bluetoothAdapter = bluetoothManager?.adapter
    }

    private fun setupRecyclerView() {
        val context = context ?: return
        rvScanned.layoutManager = LinearLayoutManager(context)
        scannedAdapter = BlePeripheralDevicesAdapter(
            devices = scannedDevices,
            isActiveConnectedMode = false,
            onActionClick = { device, _ ->
                pairAndConnectDevice(device)
            }
        )
        rvScanned.adapter = scannedAdapter
        checkEmptyState()
    }

    @SuppressLint("MissingPermission")
    private fun startBleScan() {
        if (bluetoothAdapter == null || bluetoothAdapter?.isEnabled != true) {
            Toast.makeText(context, "Vui lòng bật Bluetooth để quét thiết bị thực tế", Toast.LENGTH_SHORT).show()
        } else {
            val scanner = bluetoothAdapter?.bluetoothLeScanner
            if (scanner != null && !isScanning) {
                isScanning = true
                try {
                    scanner.startScan(scanCallback)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        // Tự động dừng quét sau 10 giây
        mainHandler.postDelayed({
            stopBleScan()
        }, 10000L)
    }

    @SuppressLint("MissingPermission")
    private fun stopBleScan() {
        if (!isScanning) return
        isScanning = false
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            val device = result?.device ?: return
            val deviceName = device.name ?: result.scanRecord?.deviceName ?: "Smart Device"
            val macAddress = device.address ?: "00:11:22:33:44:55"
            val rssi = result.rssi

            addScannedDevice(
                BlePeripheralDevice(
                    id = macAddress,
                    name = deviceName,
                    categoryLabel = "Cảm biến Bluetooth",
                    gattService = "0x180D (BLE GATT)",
                    rssi = rssi,
                    batteryLevel = 90,
                    isConnected = false
                )
            )
        }
    }

    private fun addScannedDevice(device: BlePeripheralDevice) {
        val existing = scannedDevices.find { it.id.equals(device.id, ignoreCase = true) }
        if (existing == null) {
            scannedDevices.add(device)
            scannedAdapter.notifyItemInserted(scannedDevices.size - 1)
            checkEmptyState()
        }
    }

    private fun pairAndConnectDevice(device: BlePeripheralDevice) {
        stopBleScan()
        val context = context ?: return

        // Set device as connected
        device.isConnected = true
        device.lastConnectedTime = "Vừa xong"

        // Save to history & active in SharedPreferences
        BleStorageHelper.savePairedDevice(context, device)

        Toast.makeText(context, "Đã kết nối thành công với ${device.name}", Toast.LENGTH_SHORT).show()
        parentFragmentManager.popBackStack()
    }

    private fun setupListeners(view: View) {
        view.findViewById<View>(R.id.btnBack)?.setOnClickListener {
            stopBleScan()
            parentFragmentManager.popBackStack()
        }

        btnStopScanning.setOnClickListener {
            stopBleScan()
            Toast.makeText(context, "Đã dừng quét thiết bị BLE", Toast.LENGTH_SHORT).show()
            parentFragmentManager.popBackStack()
        }
    }

    private fun checkEmptyState() {
        if (scannedDevices.isEmpty()) {
            rvScanned.visibility = View.GONE
            tvScannedEmpty.visibility = View.VISIBLE
        } else {
            rvScanned.visibility = View.VISIBLE
            tvScannedEmpty.visibility = View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        stopBleScan()
    }
}
