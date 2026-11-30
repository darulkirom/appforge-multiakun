package com.multiakun

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat

/** Satu WebView per akun, masing-masing dengan profil (cookie dan storage) sendiri. */
@SuppressLint("RequiresFeature")
class WebViewPool(
    private val context: Context,
    private val store: AccountStore,
    private val onChooseFile: (ValueCallback<Array<Uri>>, Boolean) -> Unit,
    private val onCrash: () -> Unit,
) {
    private val views = HashMap<String, WebView>()

    fun peek(id: String): WebView? = views[id]

    @SuppressLint("SetJavaScriptEnabled")
    fun get(id: String): WebView = views.getOrPut(id) {
        WebView(context).apply {
            // Wajib dipanggil sebelum operasi lain pada WebView.
            WebViewCompat.setProfile(this, id)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = true
            ProfileStore.getInstance().getOrCreateProfile(id)
                .cookieManager.setAcceptCookie(true)
            webViewClient = client(id)
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    view: WebView,
                    callback: ValueCallback<Array<Uri>>,
                    params: FileChooserParams,
                ): Boolean {
                    onChooseFile(callback, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                    return true
                }
            }
            loadUrl(store.lastUrl(id) ?: context.getString(R.string.home_url))
        }
    }

    private fun client(id: String) = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame || isInternal(request.url)) return false
            // Situs lain dibuka di browser agar tidak berbagi sesi akun.
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                .onFailure { Toast.makeText(context, R.string.no_app, Toast.LENGTH_SHORT).show() }
            return true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            destroy(id)
            onCrash()
            return true
        }
    }

    private fun destroy(id: String) {
        views.remove(id)?.let { view ->
            view.url?.takeIf { isRestorable(Uri.parse(it)) }?.let { store.setLastUrl(id, it) }
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
    }

    /** Hapus sesi akun. Mengembalikan false jika profil baru bisa dihapus saat app dibuka lagi. */
    fun delete(id: String): Boolean {
        destroy(id)
        store.setLastUrl(id, null)
        val profiles = ProfileStore.getInstance()
        profiles.getProfile(id)?.let {
            it.cookieManager.removeAllCookies(null)
            it.cookieManager.flush()
            it.webStorage.deleteAllData()
        }
        return runCatching { profiles.deleteProfile(id) }.isSuccess
    }

    fun flush() {
        views.keys.forEach { ProfileStore.getInstance().getProfile(it)?.cookieManager?.flush() }
    }

    fun destroyAll() = views.keys.toList().forEach(::destroy)

    companion object {
        fun isInternal(url: Uri): Boolean {
            val host = url.host.orEmpty()
            return url.scheme == "https" && (host == "claude.ai" || host.endsWith(".claude.ai"))
        }

        /** Tautan chat, proyek, dan halaman baru tidak berisi token masuk. */
        fun isLoginLink(url: Uri): Boolean =
            isInternal(url) && url.pathSegments.firstOrNull() !in setOf(null, "chat", "project", "new")

        private fun isRestorable(url: Uri): Boolean =
            isInternal(url) && url.pathSegments.firstOrNull() != "magic-link"
    }
}
