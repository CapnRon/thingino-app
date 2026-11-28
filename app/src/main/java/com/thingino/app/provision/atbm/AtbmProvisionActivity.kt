package com.thingino.app.provision.atbm

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * Minimal prototype screen: provision an ATBM6461 camera over BLE.
 *
 * Launch for testing with:
 *   adb shell am start -n com.thingino.app/.provision.atbm.AtbmProvisionActivity
 */
class AtbmProvisionActivity : AppCompatActivity() {

    private lateinit var ssid: EditText
    private lateinit var psk: EditText
    private lateinit var status: TextView

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted.values.all { it }) startProvisioning()
            else status.text = "Bluetooth permission is required"
        }

    private val enableBluetooth =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { startProvisioning() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        root.addView(TextView(this).apply {
            text = "Provision over BLE (ATBM6461)\n\n" +
                "The camera must be factory-fresh (Wi-Fi reset) and advertising " +
                "its setup service. The credentials go to the Wi-Fi chip directly; " +
                "the camera joins the network once the transfer completes."
            textSize = 15f
        })

        ssid = EditText(this).apply {
            hint = "SSID"
            inputType = InputType.TYPE_CLASS_TEXT
        }
        root.addView(ssid)

        psk = EditText(this).apply {
            hint = "Password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        root.addView(psk)

        root.addView(Button(this).apply {
            text = "Provision over BLE"
            setOnClickListener { onProvisionClick() }
        })

        status = TextView(this).apply {
            text = "idle"
            gravity = Gravity.START
            setPadding(0, pad, 0, 0)
        }
        root.addView(status)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    private fun onProvisionClick() {
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            return
        }
        startProvisioning()
    }

    private fun startProvisioning() {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null) {
            status.text = "no Bluetooth adapter"
            return
        }
        @Suppress("DEPRECATION")
        if (!adapter.isEnabled) {
            enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }
        val s = ssid.text.toString().trim()
        if (s.isEmpty()) {
            status.text = "SSID is required"
            return
        }
        status.text = "starting\u2026"
        AtbmBleProvisioner(this).start(
            s, psk.text.toString(), "en", "US",
            object : AtbmBleProvisioner.Listener {
                override fun onStatus(message: String) {
                    runOnUiThread { status.text = message }
                }

                override fun onResult(success: Boolean, message: String) {
                    runOnUiThread { status.text = (if (success) "\u2713 " else "\u2717 ") + message }
                }
            })
    }
}
