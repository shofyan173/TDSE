package com.shofyan173.tdse.security

import android.content.Context

/**
 * Stores only lock preferences. Authentication must be performed by a trusted
 * Android biometric/device-credential prompt before protected data is shown.
 */
class AppLockState(context: Context) {
    private val prefs = context.getSharedPreferences("tdse_lock_state", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) { check(prefs.edit().putBoolean(KEY_ENABLED, value).commit()) }

    var autoLockMinutes: Int
        get() = prefs.getInt(KEY_TIMEOUT, 1).coerceIn(0, 240)
        set(value) { check(prefs.edit().putInt(KEY_TIMEOUT, value.coerceIn(0, 240)).commit()) }

    companion object {
        private const val KEY_ENABLED = "lock_enabled"
        private const val KEY_TIMEOUT = "auto_lock_minutes"
    }
}
