package com.thingino.app.provision.atbm

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.util.UUID

/**
 * BLE SmartConfig provisioning for the ATBM6461 (service 0xFAC1).
 *
 * The camera must be in its fresh/unprovisioned state and advertising the
 * smart-config application ("AltoBeam"); see docs/ATBM6461-BLE.md.
 */
@SuppressLint("MissingPermission")
class AtbmBleProvisioner(private val context: Context) {

    companion object {
        val SERVICE: UUID = UUID.fromString("0000fac1-0000-1000-8000-00805f9b34fb")
        val WRITE: UUID = UUID.fromString("0000fac2-0000-1000-8000-00805f9b34fb")
        val NOTIFY: UUID = UUID.fromString("0000fac3-0000-1000-8000-00805f9b34fb")
        private const val SCAN_TIMEOUT_MS = 15_000L
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val FRAME_GAP_MS = 150L
        // Advertised while the smart-config app is running (the GATT service
        // itself is 0xFAC1; the advertisement uses a different UUID set).
        private val ADVERTISED: Set<UUID> = setOf(
            UUID.fromString("0000bbb0-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000bbb1-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000ccc0-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000ddd0-0000-1000-8000-00805f9b34fb"),
        )
    }

    interface Listener {
        fun onStatus(message: String)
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

    fun start(ssid: String, psk: String, language: String, region: String, l: Listener) {
        listener = l
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            finish(false, "Bluetooth is off")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            finish(false, "No BLE scanner available")
            return
        }
        frames = AtbmSmartConfig.buildFrames(ssid, psk, language, region)
        l.onStatus("scanning for an ATBM6461 in setup mode (AltoBeam)\u2026")
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        // No service filter: the advertisement uses bbb0/bbb1/ccc0/ddd0 while
        // the provisioning GATT service is 0xFAC1, and the demo app uses a
        // different name. Match by name or by any of the advertised UUIDs.
        scanner.startScan(null, settings, scanCallback)
        handler.postDelayed({
            if (!done && gatt == null) {
                scanner.stopScan(scanCallback)
                finish(false, "camera not found - is it fresh and in setup mode?")
            }
        }, SCAN_TIMEOUT_MS)
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (done || gatt != null) return
            val name = result.scanRecord?.deviceName ?: result.device.name
            val uuids = result.scanRecord?.serviceUuids?.map { it.uuid } ?: emptyList()
            val isCamera = (name != null && name.equals("AltoBeam", ignoreCase = true)) ||
                uuids.any { it == SERVICE || ADVERTISED.contains(it) }
            if (!isCamera) return
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
            adapter.bluetoothLeScanner?.stopScan(this)
            listener?.onStatus("found ${result.device.address} (${name ?: "?"}), connecting\u2026")
            handler.postDelayed({
                if (!done && !connected) {
                    close()
                    finish(false, "connection timed out")
                }
            }, CONNECT_TIMEOUT_MS)
            gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                result.device.connectGatt(context, false, gattCallback, android.bluetooth.BluetoothDevice.TRANSPORT_LE)
            } else {
                result.device.connectGatt(context, false, gattCallback)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            finish(false, "BLE scan failed (code $errorCode)")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true
                listener?.onStatus("connected, discovering services\u2026")
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false
                if (!done) finish(false, "disconnected")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = g.getService(SERVICE)
            if (status != BluetoothGatt.GATT_SUCCESS || service == null) {
                finish(false, "provisioning service not found")
                return
            }
            writeChar = service.getCharacteristic(WRITE)
            val notify = service.getCharacteristic(NOTIFY)
            if (writeChar == null || notify == null) {
                finish(false, "provisioning characteristics missing")
                return
            }
            g.setCharacteristicNotification(notify, true)
            val cccd = notify.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"))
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
            listener?.onStatus("sending ${frames.size} frames\u2026")
            handler.postDelayed({ writeNext() }, 300)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                finish(false, "write failed (status $status)")
                return
            }
            index++
            handler.postDelayed({ writeNext() }, FRAME_GAP_MS)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            acks++
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            acks++
        }
    }

    private fun writeNext() {
        if (done) return
        val g = gatt ?: return
        val ch = writeChar ?: return
        if (index >= frames.size) {
            listener?.onStatus("all frames sent ($acks ack(s)), camera is joining\u2026")
            handler.postDelayed({
                finish(true, "credentials sent; the camera should appear on your Wi-Fi")
            }, 3000)
            return
        }
        val frame = frames[index]
        listener?.onStatus("frame ${index + 1}/${frames.size}")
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
