package com.vicinity.app

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * First-run setup. Every requirement is listed with its live state and a button
 * that opens the exact system screen where it can be switched on.
 */
class SetupActivity : AppCompatActivity() {

    private lateinit var wifiState: TextView
    private lateinit var wifiButton: TextView
    private lateinit var locationState: TextView
    private lateinit var locationButton: TextView
    private lateinit var permissionState: TextView
    private lateinit var permissionButton: TextView
    private lateinit var continueButton: TextView
    private lateinit var unsupported: TextView

    private var askedOnce = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)

        wifiState = findViewById(R.id.wifiState)
        wifiButton = findViewById(R.id.wifiButton)
        locationState = findViewById(R.id.locationState)
        locationButton = findViewById(R.id.locationButton)
        permissionState = findViewById(R.id.permissionState)
        permissionButton = findViewById(R.id.permissionButton)
        continueButton = findViewById(R.id.continueButton)
        unsupported = findViewById(R.id.unsupportedText)

        wifiButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        locationButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
        permissionButton.setOnClickListener { requestPermissionsOrOpenSettings() }
        continueButton.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }

        val locationRow = findViewById<View>(R.id.locationRow)
        locationRow.visibility = if (Requirements.needsLocationService()) View.VISIBLE else View.GONE
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun requestPermissionsOrOpenSettings() {
        val missing = Requirements.runtimePermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            refresh()
            return
        }
        val blocked = askedOnce && missing.any { !shouldShowRequestPermissionRationale(it) }
        if (blocked) {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)
                )
            )
        } else {
            askedOnce = true
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun refresh() {
        val wifiOk = Requirements.wifiOn(this)
        wifiState.text = if (wifiOk) "On" else "Off"
        wifiButton.text = if (wifiOk) "Manage" else "Turn on"

        val locationOk = Requirements.locationOn(this)
        locationState.text = if (locationOk) "On" else "Off"
        locationButton.text = if (locationOk) "Manage" else "Open settings"

        val permissionsOk = Requirements.permissionsGranted(this)
        permissionState.text = if (permissionsOk) "Allowed" else "Not allowed"
        permissionButton.text = if (permissionsOk) "Manage" else "Allow"

        unsupported.visibility =
            if (Requirements.wifiDirectSupported(this)) View.GONE else View.VISIBLE

        val ready = Requirements.ready(this)
        continueButton.isEnabled = ready
        continueButton.alpha = if (ready) 1f else 0.45f
        continueButton.text =
            if (ready) "Start using Vicinity" else "Complete the steps above"
    }
}
