package com.vicinity.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Every prerequisite the app needs before it can place a direct call.
 * The same checks drive the setup screen and its settings deep links.
 */
object Requirements {

    fun wifiDirectSupported(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)

    fun wifiOn(context: Context): Boolean {
        val manager = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
        return manager.isWifiEnabled
    }

    /** Android 12 and 12L require location services for Wi-Fi peer discovery. */
    fun needsLocationService(): Boolean = Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2

    fun locationOn(context: Context): Boolean {
        if (!needsLocationService()) return true
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return false
        return manager.isLocationEnabled
    }

    fun runtimePermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            list += Manifest.permission.ACCESS_FINE_LOCATION
        }
        return list.toTypedArray()
    }

    fun permissionsGranted(context: Context): Boolean = runtimePermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun ready(context: Context): Boolean =
        wifiDirectSupported(context) && wifiOn(context) &&
            locationOn(context) && permissionsGranted(context)
}
