package com.thingino.app.provision.atbm

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.UUID

/**
 * BLE SmartConfig provisioning for the ATBM6461 (service 0xFAC1).
 *
 * Two phases so the UI can show feedback:
 *   scan()      - reports nearby cameras (name/address/RSSI) while scanning
 *   provision() - connects to one address and sends the recovered frames
 */
@SuppressLint("MissingPermission")
class AtbmBleProvisioner(private val context: Context) {

    companion object {
        val SERVICE: UUID = UUID.fromString("0000fac1-0000-1000-8000-00805f9b34fb")
        val WRITE: UUID = UUID.fromString("0000fac2-0000-1000-8000-00805f9b34fb")
        val NOTIFY: UUID = UUID.fromString("0000fac3-0000-1000-8000-00805f9b34fb")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        // Advertised while ble_smart_cfg runs (the GATT service itself is FAC1).
        private val ADVERTISED: Set<UUID> = setOf(
            UUID.fromString("0000bbb0-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000bbb1-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000ccc0-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000ddd0-0000-1000-8000-00805f9b34fb"),
        )
        private const val FRAME_GAP_MS = 150L
        private const val CONNECT_TIMEOUT_MS = 20_000L
    }

    interface Listener {
        fun onLog(message: String)
        fun onResult(success: Boolean, message: String)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var frames: List<ByteArray> = emptyList()
    private var index = 0
    private var acks = 0
    private var listener: Listener? = null
    private var done = false
    private var connected = false
    private var scanner: android.bluetooth.le.BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null

    fun scan(onDevice: (name: String?, address: String, rssi: Int) -> Unit,
             seconds: Long = 15): Boolean {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: return false
        if (!adapter.isEnabled) return false
        val sc = adapter.bluetoothLeScanner ?: return false
        scanner = sc
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name
                val uuids = result.scanRecord?.serviceUuids?.map { it.uuid } ?: emptyList()
                val isCamera = (name != null && name.equals("AltoBeam", ignoreCase = true)) ||
                    uuids.any { it == SERVICE || ADVERTISED.contains(it) }
                if (isCamera) onDevice(name, result.device.address, result.rssi)
            }
        }
        scanCallback = cb
        sc.startScan(null, settings, cb)
        handler.postDelayed({ stopScan() }, seconds * 1000)
        return true
    }

    fun stopScan() {
        val cb = scanCallback ?: return
        scanCallback = null
        try {
            scanner?.stopScan(cb)
        } catch (_: Exception) {
        }
        scanner = null
    }

    fun provision(address: String, ssid: String, psk: String,
                  language: String = "en", region: String = "US",
                  oneBased: Boolean = true, l: Listener) {
        listener = l
        done = false
        stopScan()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            finish(false, "Bluetooth is off")
            return
        }
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            finish(false, "invalid address")
            return
        }
        frames = AtbmSmartConfig.buildFrames(ssid, psk, language, region, oneBased)
        index = 0
        acks = 0
        connected = false
        l.onLog("connecting to $address\u2026")
        handler.postDelayed({
            if (!done && !connected) finish(false, "connection timed out")
        }, CONNECT_TIMEOUT_MS)
        gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(context, false, gattCallback,
                android.bluetooth.BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(context, false, gattCallback)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true
                listener?.onLog("connected, discovering services\u2026")
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false
                if (!done) finish(false, "disconnected")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = g.getService(SERVICE)
            if (status != BluetoothGatt.GATT_SUCCESS || service == null) {
                finish(false, "provisioning service 0xFAC1 not found")
                return
            }
            writeChar = service.getCharacteristic(WRITE)
            val notify = service.getCharacteristic(NOTIFY)
            if (writeChar == null || notify == null) {
                finish(false, "provisioning characteristics missing")
                return
            }
            listener?.onLog("subscribing to status notifications\u2026")
            g.setCharacteristicNotification(notify, true)
            val cccd = notify.getDescriptor(CCCD)
            if (cccd != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(cccd)
                }
            }
            listener?.onLog("sending ${frames.size} frames\u2026")
            handler.postDelayed({ writeNext() }, 300)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt,
                                           ch: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                finish(false, "write failed (status $status)")
                return
            }
            index++
            handler.postDelayed({ writeNext() }, FRAME_GAP_MS)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt,
                                             ch: BluetoothGattCharacteristic, value: ByteArray) {
            acks++
            listener?.onLog("ack ${acks}: ${value.joinToString(" ") { "%02x".format(it) }}")
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            acks++
            listener?.onLog("ack $acks")
        }
    }

    private fun writeNext() {
        if (done) return
        val g = gatt ?: return
        val ch = writeChar ?: return
        if (index >= frames.size) {
            listener?.onLog("all frames sent ($acks ack(s))")
            handler.postDelayed({
                finish(true, "credentials sent; the camera should join your Wi-Fi")
            }, 2500)
            return
        }
        val frame = frames[index]
        listener?.onLog("frame ${index + 1}/${frames.size}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, frame, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        } else {
            @Suppress("DEPRECATION")
            ch.value = frame
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
    }

    private fun close() {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
    }

    private fun finish(success: Boolean, message: String) {
        if (done) return
        done = true
        handler.removeCallbacksAndMessages(null)
        close()
        listener?.onResult(success, message)
    }
}
