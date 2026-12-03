package dev.cooler.control.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Runtime permissions the scanner needs.
 *
 * API 31 split Bluetooth into `SCAN` / `CONNECT`; below that a BLE scan still requires fine
 * location, which is what trips most users up.
 */
fun requiredBlePermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
} else {
    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
}

/** Permissions that are still missing, ready to hand to `RequestMultiplePermissions`. */
fun missingBlePermissions(context: Context): Array<String> =
    requiredBlePermissions().filter {
        context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
    }.toTypedArray()

/** True when the control channel can be opened at all. */
fun hasConnectPermission(context: Context): Boolean {
    val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Manifest.permission.BLUETOOTH_CONNECT
    } else {
        Manifest.permission.BLUETOOTH
    }
    return context.checkSelfPermission(needed) == PackageManager.PERMISSION_GRANTED
}
