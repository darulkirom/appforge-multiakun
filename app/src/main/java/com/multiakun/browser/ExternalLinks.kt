package com.multiakun.browser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.multiakun.security.AppLock

/**
 * Membuka tautan keluar dari halaman akun. Tautan web tampil sebagai Chrome Custom Tab: tetap
 * terasa di dalam app, ada tombol tutup untuk kembali, dan tidak berbagi sesi akun karena cookie
 * Custom Tab milik browser, bukan profil WebView. Tautan selain http(s) (mailto:, tel:, dll.)
 * diteruskan ke aplikasi yang menanganinya.
 */
object ExternalLinks {
    /** Mengembalikan false bila tidak ada aplikasi yang bisa membukanya. */
    fun open(context: Context, uri: Uri): Boolean = runCatching {
        if (uri.scheme == "https" || uri.scheme == "http") {
            openTab(context, uri)
        } else {
            val view = Intent(Intent.ACTION_VIEW, uri)
            if (context !is Activity) view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(view)
        }
    }.isSuccess

    private fun openTab(context: Context, uri: Uri) {
        // Konteks activity sudah mengikuti tema pilihan pengguna, jadi tab ikut terang atau gelap.
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val tab = CustomTabsIntent.Builder()
            .setShowTitle(true)
            .setUrlBarHidingEnabled(true)
            .setShareState(CustomTabsIntent.SHARE_STATE_ON)
            .setColorScheme(
                if (night) CustomTabsIntent.COLOR_SCHEME_DARK else CustomTabsIntent.COLOR_SCHEME_LIGHT,
            )
            .build()
        if (context !is Activity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        tab.launchUrl(context, uri)
        // Membaca halaman di tab bisa lama; jangan langsung meminta autentikasi saat kembali.
        AppLock.graceMs = AppLock.EXTERNAL_GRACE_MS
    }
}
