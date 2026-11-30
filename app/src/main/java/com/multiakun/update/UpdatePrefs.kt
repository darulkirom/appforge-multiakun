package com.multiakun.update

import android.content.Context

class UpdatePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("update", Context.MODE_PRIVATE)

    var scheduledAt: Long
        get() = prefs.getLong("scheduled", 0)
        set(value) = prefs.edit().putLong("scheduled", value).apply()

    /** APK sudah diunduh tetapi sistem meminta konfirmasi saat app tidak tampil. */
    var needsConfirm: Boolean
        get() = prefs.getBoolean("confirm", false)
        set(value) = prefs.edit().putBoolean("confirm", value).apply()

    var error: String?
        get() = prefs.getString("error", null)
        set(value) = prefs.edit().putString("error", value).apply()
}
