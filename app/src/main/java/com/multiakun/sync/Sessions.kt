package com.multiakun.sync

import android.annotation.SuppressLint
import android.webkit.CookieManager
import androidx.webkit.CookieManagerCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/** Baca dan tulis cookie claude.ai tiap profil. Semua fungsi dipanggil di main thread. */
@SuppressLint("RequiresFeature")
object Sessions {
    private const val SITE = "https://claude.ai"
    private const val FALLBACK_ATTRIBUTES = "; Path=/; Secure; HttpOnly; Max-Age=2592000"

    fun capture(id: String): List<String> {
        val cookies = ProfileStore.getInstance().getProfile(id)?.cookieManager ?: return emptyList()
        cookies.flush()
        return read(cookies).filterNot { isDeviceBound(name(it)) }.sorted()
    }

    fun loginPart(cookies: List<String>): List<String> =
        cookies.filter { name(it).startsWith("sessionKey") }.map { it.substringBefore(';') }

    fun hasLogin(id: String): Boolean = loginPart(capture(id)).isNotEmpty()

    suspend fun restore(id: String, values: List<String>): Boolean {
        val cookies = ProfileStore.getInstance().getOrCreateProfile(id).cookieManager
        cookies.setAcceptCookie(true)
        var success = true
        for (value in values) {
            val accepted = suspendCoroutine<Boolean> { next ->
                cookies.setCookie(SITE, value) { next.resume(it) }
            }
            if (!accepted && name(value).startsWith("sessionKey")) success = false
        }
        cookies.flush()
        return success
    }

    /** Dengan atribut lengkap bila WebView mendukung; jika tidak, hanya nama dan nilai. */
    private fun read(cookies: CookieManager): List<String> =
        if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
            CookieManagerCompat.getCookieInfo(cookies, SITE).toList()
        } else {
            cookies.getCookie(SITE).orEmpty().split(';')
                .map { it.trim() }
                .filter { it.contains('=') }
                .map { it + FALLBACK_ATTRIBUTES }
        }

    private fun name(cookie: String) = cookie.substringBefore('=').trim()

    /** Cookie Cloudflare terikat perangkat dan jaringan, jadi tidak ikut dicadangkan. */
    private fun isDeviceBound(name: String) =
        name.startsWith("__cf") || name.startsWith("_cf") || name.startsWith("cf_")
}
