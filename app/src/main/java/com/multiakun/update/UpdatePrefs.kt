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

    /** Waktu pengecekan rilis terakhir yang berhasil. */
    var checkedAt: Long
        get() = prefs.getLong("checked_at", 0)
        set(value) = prefs.edit().putLong("checked_at", value).apply()

    /** Kode versi terakhir yang dimunculkan dialognya secara otomatis, dan kapan. */
    var promptedCode: Long
        get() = prefs.getLong("prompted_code", 0)
        set(value) = prefs.edit().putLong("prompted_code", value).apply()

    var promptedAt: Long
        get() = prefs.getLong("prompted_at", 0)
        set(value) = prefs.edit().putLong("prompted_at", value).apply()

    /** ETag dan isi respons rilis terakhir, untuk permintaan bersyarat ke GitHub. */
    var etag: String?
        get() = prefs.getString("etag", null)
        set(value) = prefs.edit().putString("etag", value).apply()

    var releaseJson: String?
        get() = prefs.getString("release_json", null)
        set(value) = prefs.edit().putString("release_json", value).apply()
}
