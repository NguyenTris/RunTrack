package com.example.runtrack

import com.example.runtrack.bluetooth.BlePeripheralDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlePeripheralDevicesTest {

    @Test
    fun testDeviceModelAttributesAndSerialization() {
        val device = BlePeripheralDevice(
            id = "A4:C1:38:8F:92:10",
            name = "Polar H10 Chest Strap",
            categoryLabel = "Cảm biến nhịp tim",
            gattService = "0x180D (Heart Rate)",
            batteryLevel = 88,
            rssi = -52,
            liveMetricsText = "62 BPM",
            lastConnectedTime = "Vừa xong",
            isConnected = true
        )

        assertTrue(device.isConnected)
        assertEquals("Polar H10 Chest Strap", device.name)
        assertEquals("A4:C1:38:8F:92:10", device.id)

        val formatted = device.toFormattedString()
        val parsed = BlePeripheralDevice.fromFormattedString(formatted)

        assertNotNull(parsed)
        assertEquals(device.id, parsed?.id)
        assertEquals(device.name, parsed?.name)
        assertEquals(device.categoryLabel, parsed?.categoryLabel)
        assertEquals(device.gattService, parsed?.gattService)
        assertEquals(device.batteryLevel, parsed?.batteryLevel)
        assertEquals(device.rssi, parsed?.rssi)
        assertEquals(device.liveMetricsText, parsed?.liveMetricsText)
        assertEquals(device.isConnected, parsed?.isConnected)
    }

    @Test
    fun testDisconnectDeviceStateTransition() {
        val activeList = mutableListOf(
            BlePeripheralDevice(
                id = "dev_1",
                name = "COROS Heart Rate Monitor",
                categoryLabel = "Cảm biến nhịp tim",
                gattService = "0x180D",
                isConnected = true
            ),
            BlePeripheralDevice(
                id = "dev_2",
                name = "Garmin Footpod",
                categoryLabel = "Cảm biến bước chạy",
                gattService = "0x1814",
                isConnected = true
            )
        )
        val historyList = mutableListOf<BlePeripheralDevice>()

        assertEquals(2, activeList.size)
        assertEquals(0, historyList.size)

        // Disconnect dev_1
        val deviceToDisconnect = activeList.removeAt(0)
        deviceToDisconnect.isConnected = false
        deviceToDisconnect.lastConnectedTime = "05/12/2026 18:30"
        historyList.add(0, deviceToDisconnect)

        assertEquals(1, activeList.size)
        assertEquals(1, historyList.size)
        assertFalse(historyList[0].isConnected)
        assertEquals("dev_1", historyList[0].id)
    }

    @Test
    fun testConnectDeviceStateTransition() {
        val activeList = mutableListOf<BlePeripheralDevice>()
        val historyList = mutableListOf(
            BlePeripheralDevice(
                id = "dev_3",
                name = "Stryd Power Meter",
                categoryLabel = "Cảm biến công suất",
                gattService = "0x1818",
                lastConnectedTime = "2 giờ trước",
                isConnected = false
            )
        )

        assertEquals(0, activeList.size)
        assertEquals(1, historyList.size)

        // Connect dev_3
        val deviceToConnect = historyList.removeAt(0)
        deviceToConnect.isConnected = true
        deviceToConnect.lastConnectedTime = "Vừa xong"
        activeList.add(0, deviceToConnect)

        assertEquals(1, activeList.size)
        assertEquals(0, historyList.size)
        assertTrue(activeList[0].isConnected)
        assertEquals("dev_3", activeList[0].id)
    }

    @Test
    fun testFilterConnectedAndHistoryLists() {
        val allDevices = listOf(
            BlePeripheralDevice(id = "1", name = "Device 1", categoryLabel = "HRM", gattService = "0x180D", isConnected = true),
            BlePeripheralDevice(id = "2", name = "Device 2", categoryLabel = "Pod", gattService = "0x1814", isConnected = false),
            BlePeripheralDevice(id = "3", name = "Device 3", categoryLabel = "Watch", gattService = "0x180A", isConnected = true)
        )

        val connected = allDevices.filter { it.isConnected }
        val history = allDevices.filter { !it.isConnected }

        assertEquals(2, connected.size)
        assertEquals(1, history.size)
        assertEquals("1", connected[0].id)
        assertEquals("3", connected[1].id)
        assertEquals("2", history[0].id)
    }
}
