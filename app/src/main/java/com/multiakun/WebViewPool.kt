package com.multiakun

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

enum class FillResult { FILLED, OCCUPIED, FAILED }

/** Satu WebView per akun, masing-masing dengan profil (cookie dan storage) sendiri. */
@SuppressLint("RequiresFeature")
class WebViewPool(
    private val context: Context,
    private val store: AccountStore,
    private val onChooseFile: (ValueCallback<Array<Uri>>, Boolean) -> Unit,
    private val onCrash: () -> Unit,
) {
    private val views = HashMap<String, WebView>()
    private val lastProbe = HashMap<String, Long>()
    private val failed = HashSet<String>()
    private val handler = Handler(Looper.getMainLooper())
    private var fillRequest = 0
    private val script by lazy { raw(R.raw.probe) }
    private val fillScript by lazy { raw(R.raw.fill) }

    val info = InfoStore(context)
    private val downloads = Downloads(context)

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
            listen(this, id)
            // Catat nama file dari tautan unduhan (blob: tidak membawa nama).
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(this, Downloads.NAME_JS, setOf("https://claude.ai"))
            }
            webViewClient = client(id)
            val view = this
            // Unduhan seperti di Chrome: memakai sesi (cookie) akun milik WebView ini.
            setDownloadListener { url, userAgent, disposition, mime, _ ->
                downloads.start(view, url, userAgent, disposition, mime) { u ->
                    ProfileStore.getInstance().getProfile(id)?.cookieManager?.getCookie(u)
                }
            }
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

    /**
     * Membuka halaman akun lalu menempel teks ke kotak chat setelah halaman tampil di layar.
     * Hanya permintaan terakhir yang dijalankan. Pengiriman tetap dilakukan pengguna.
     */
    fun openWithText(id: String, url: String, text: String, onResult: (FillResult) -> Unit) {
        val request = ++fillRequest
        val path = Uri.parse(url).path.orEmpty()
        val call = "($fillScript\n)(${JSONObject.quote(text)}, ${JSONObject.quote(path)})"
        val existing = views[id]
        if (existing == null) {
            store.setLastUrl(id, url)
            get(id)
            scheduleFill(request, id, call, FILL_ATTEMPTS, onResult)
        } else {
            // Tandai halaman lama agar tidak diisi sebelum halaman baru dimuat.
            existing.evaluateJavascript("window.__multiakunStale = true") {
                if (request == fillRequest && views[id] === existing) {
                    existing.loadUrl(url)
                    scheduleFill(request, id, call, FILL_ATTEMPTS, onResult)
                }
            }
        }
    }

    private fun scheduleFill(
        request: Int,
        id: String,
        call: String,
        left: Int,
        onResult: (FillResult) -> Unit,
    ) {
        handler.postDelayed({
            if (request != fillRequest) return@postDelayed
            val view = views[id]
            when {
                view == null || left <= 0 -> onResult(FillResult.FAILED)
                // Tidak mengisi halaman yang tidak terlihat.
                !view.isShown -> scheduleFill(request, id, call, left - 1, onResult)
                else -> view.evaluateJavascript(call) { value ->
                    if (request != fillRequest) return@evaluateJavascript
                    when (value) {
                        "\"filled\"" -> onResult(FillResult.FILLED)
                        "\"occupied\"" -> onResult(FillResult.OCCUPIED)
                        "\"failed\"" -> onResult(FillResult.FAILED)
                        else -> scheduleFill(request, id, call, left - 1, onResult)
                    }
                }
            }
        }, FILL_STEP_MS)
    }

    private fun raw(resource: Int): String =
        context.resources.openRawResource(resource).bufferedReader().use { it.readText() }

    /** Jalur pesan hanya tersedia untuk halaman dari https://claude.ai. */
    private fun listen(webView: WebView, id: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(
            webView,
            "multiakunBridge",
            setOf("https://claude.ai"),
        ) { view, message, _, isMainFrame, _ ->
            val data = message.data
            if (isMainFrame && data != null) {
                info.onMessage(
                    id,
                    data,
                    { url -> ProfileStore.getInstance().getProfile(id)?.cookieManager?.getCookie(url) },
                    view.settings.userAgentString,
                )
            }
        }
        // Menerima isi file dari tautan blob: yang diminta Downloads.
        WebViewCompat.addWebMessageListener(
            webView,
            "multiakunDownload",
            setOf("https://claude.ai"),
        ) { _, message, _, isMainFrame, _ ->
            val data = message.data
            if (isMainFrame && data != null) downloads.onBlobMessage(data)
        }
    }

    private fun probe(id: String, force: Boolean = false) {
        val view = views[id] ?: return
        val url = view.url ?: return
        if (!isInternal(Uri.parse(url))) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - (lastProbe[id] ?: -PROBE_GAP_MS) < PROBE_GAP_MS) return
        lastProbe[id] = now
        view.evaluateJavascript(script, null)
    }

    /** Perbarui akun yang sedang termuat. */
    fun refreshLoaded() = views.keys.toList().forEach { probe(it) }

    /** Perbarui satu akun; dimuat di latar bila belum pernah dibuka. */
    fun refresh(id: String) {
        if (id in views) probe(id, force = true) else get(id)
    }

    /** Muat ulang hanya halaman yang gagal dimuat, setelah internet kembali. */
    fun reloadFailed() = failed.toList().forEach { views[it]?.reload() }

    private fun client(id: String) = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame || isInternal(request.url)) return false
            // Situs lain dibuka di browser agar tidak berbagi sesi akun.
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                .onFailure { Toast.makeText(context, R.string.no_app, Toast.LENGTH_SHORT).show() }
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            failed.remove(id)
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError,
        ) {
            if (request.isForMainFrame) failed.add(id)
        }

        override fun onPageFinished(view: WebView, url: String) {
            // Beri waktu halaman merender menu pengguna.
            handler.postDelayed({ if (views[id] === view) probe(id) }, RENDER_DELAY_MS)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            destroy(id)
            onCrash()
            return true
        }
    }

    private fun destroy(id: String) {
        lastProbe.remove(id)
        failed.remove(id)
        views.remove(id)?.let { view ->
            view.url?.takeIf { isRestorable(Uri.parse(it)) }?.let { store.setLastUrl(id, it) }
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
    }

    /** Hapus sesi akun. Mengembalikan false jika profil baru bisa dihapus saat app dibuka lagi. */
    fun delete(id: String): Boolean {
        destroy(id)
        info.clear(id)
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

    fun destroyAll() {
        handler.removeCallbacksAndMessages(null)
        views.keys.toList().forEach(::destroy)
        downloads.close()
    }

    companion object {
        private const val PROBE_GAP_MS = 30_000L
        private const val RENDER_DELAY_MS = 2_500L
        private const val FILL_STEP_MS = 500L
        private const val FILL_ATTEMPTS = 40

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
