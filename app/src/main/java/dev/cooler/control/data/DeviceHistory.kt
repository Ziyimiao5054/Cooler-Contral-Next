package dev.cooler.control.data

import android.content.Context

/**
 * Remembers the last cooler the user connected to, so the app can re-attach by itself once that
 * device shows up in a scan.
 *
 * Cleared on an explicit disconnect: "I turned it off" is a decision, and silently reconnecting on
 * the next launch would undo it.
 */
class DeviceHistory private constructor(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("device_history", Context.MODE_PRIVATE)

    val lastAddress: String? get() = prefs.getString(KEY_ADDRESS, null)

    val lastName: String? get() = prefs.getString(KEY_NAME, null)

    val lastProtocolId: String? get() = prefs.getString(KEY_PROTOCOL, null)

    fun remember(address: String, name: String, protocolId: String?) {
        prefs.edit()
            .putString(KEY_ADDRESS, address)
            .putString(KEY_NAME, name)
            .putString(KEY_PROTOCOL, protocolId)
            .apply()
    }

    fun clear() = prefs.edit().clear().apply()

    companion object {
        private const val KEY_ADDRESS = "last_address"
        private const val KEY_NAME = "last_name"
        private const val KEY_PROTOCOL = "last_protocol"

        @Volatile
        private var instance: DeviceHistory? = null

        fun get(context: Context): DeviceHistory =
            instance ?: synchronized(this) {
                instance ?: DeviceHistory(context).also { instance = it }
            }
    }
}
