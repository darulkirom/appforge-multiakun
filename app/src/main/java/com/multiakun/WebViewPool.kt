package com.multiakun

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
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
import com.multiakun.browser.ExternalLinks
import org.json.JSONObject

enum class FillResult { FILLED, OCCUPIED, FAILED }

/**
 * Satu WebView per akun, masing-masing dengan profil (cookie dan storage) sendiri.
 *
 * Jumlah WebView yang hidup dibatasi menurut RAM perangkat ([maxLive]). Yang paling lama tidak
 * dipakai dilepas; halamannya dimuat lagi dari alamat terakhir saat akun dibuka. Akun yang tampil
 * tidak pernah dilepas.
 */
@SuppressLint("RequiresFeature")
class WebViewPool(
    private val context: Context,
    private val store: AccountStore,
    private val onChooseFile: (ValueCallback<Array<Uri>>, Boolean) -> Unit,
    private val onCrash: () -> Unit,
) {
    private val views = HashMap<String, WebView>()
    private val lastProbe = HashMap<String, Long>()
    private val lastUsed = HashMap<String, Long>()
    private val failed = HashSet<String>()

    /** WebView yang dimuat sebentar hanya untuk membaca status akun, lalu dilepas. */
    private val temporary = HashSet<String>()

    /** Akun yang terakhir diminta tampil oleh UI. */
    private var current: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private var fillRequest = 0
    private val script by lazy { raw(R.raw.probe) }
    private val fillScript by lazy { raw(R.raw.fill) }
    private val maxLive = liveLimit()
    private val trimTask = Runnable { trim() }

    val info = InfoStore(context)
    private val downloads = Downloads(context)

    fun peek(id: String): WebView? = views[id]

    /** WebView untuk ditampilkan; menjadikan akun ini yang aktif. */
    fun get(id: String): WebView {
        temporary.remove(id)
        val view = views[id] ?: create(id)
        touch(id)
        return view
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(id: String): WebView {
        val created = WebView(context).apply {
            // Wajib dipanggil sebelum operasi lain pada WebView.
            WebViewCompat.setProfile(this, id)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = true
            // Saat tidak terlihat, renderer boleh dimatikan sistem lebih dulu daripada seluruh app.
            // Bila itu terjadi, onRenderProcessGone memuat ulang halaman akun yang tampil.
            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
            ProfileStore.getInstance().getOrCreateProfile(id)
                .cookieManager.setAcceptCookie(true)
            listen(this, id)
            webViewClient = client(id)
            val self = this
            // Unduhan seperti di Chrome: memakai sesi (cookie) akun milik WebView ini.
            setDownloadListener { url, userAgent, disposition, mime, _ ->
                downloads.start(self, url, userAgent, disposition, mime) { u ->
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
        views[id] = created
        return created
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
            get(id)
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
                // Status sudah terbaca; WebView sementara tidak perlu hidup lebih lama.
                if (id in temporary) handler.post { releaseTemporary(id) }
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

    /** Perbarui satu akun; bila belum termuat, dimuat sebentar di latar lalu dilepas lagi. */
    fun refresh(id: String) {
        if (id in views) {
            probe(id, force = true)
            return
        }
        temporary += id
        create(id)
        handler.postDelayed({ releaseTemporary(id) }, TEMPORARY_MS)
    }

    private fun releaseTemporary(id: String) {
        if (id in temporary && id != current) release(id)
    }

    /** Muat ulang hanya halaman yang gagal dimuat, setelah internet kembali. */
    fun reloadFailed() = failed.toList().forEach { views[it]?.reload() }

    private fun client(id: String) = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame || isInternal(request.url)) return false
            // Situs lain dibuka di Custom Tab, bukan di WebView ini, agar tidak berbagi sesi akun.
            if (!ExternalLinks.open(context, request.url)) {
                Toast.makeText(context, R.string.no_app, Toast.LENGTH_SHORT).show()
            }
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
            val visible = id == current
            destroy(id)
            // Hanya akun yang tampil yang perlu digambar ulang; yang di latar dimuat saat dibuka.
            if (visible) onCrash()
            return true
        }
    }

    private fun touch(id: String) {
        val now = SystemClock.elapsedRealtime()
        lastUsed[id] = now
        if (current == id) return
        // Akun yang baru ditinggalkan mulai dihitung menganggur dari sekarang.
        current?.let { lastUsed[it] = now }
        current = id
        trim()
    }

    /**
     * Lepas WebView yang paling lama tidak dipakai. Akun yang tampil tidak pernah dilepas.
     * Batas lunak [maxLive] hanya berlaku bagi yang sudah menganggur [IDLE_MS], supaya akun yang
     * masih membalas tidak terputus; batas keras [maxLive] + 1 berlaku selalu. [force] menyisakan
     * hanya akun yang tampil (dipakai saat memori sistem sempit).
     */
    fun trim(force: Boolean = false) {
        handler.removeCallbacks(trimTask)
        val now = SystemClock.elapsedRealtime()
        var live = views.size
        for (id in views.keys.filter { it != current }.sortedBy { lastUsed[it] ?: 0L }) {
            val idle = now - (lastUsed[id] ?: 0L) >= IDLE_MS
            val limit = when {
                force -> 1
                idle -> maxLive
                else -> maxLive + 1
            }
            if (live <= limit) break
            release(id)
            live--
        }
        // Sisanya belum menganggur cukup lama; periksa lagi nanti.
        if (!force && views.size > maxLive) handler.postDelayed(trimTask, TRIM_RECHECK_MS)
    }

    /** Simpan cookie dan alamat terakhir, lalu lepas WebView-nya. */
    private fun release(id: String) {
        ProfileStore.getInstance().getProfile(id)?.cookieManager?.flush()
        destroy(id)
    }

    private fun destroy(id: String) {
        lastProbe.remove(id)
        lastUsed.remove(id)
        temporary.remove(id)
        failed.remove(id)
        if (current == id) current = null
        views.remove(id)?.let { view ->
            view.url?.takeIf { isRestorable(Uri.parse(it)) }?.let { store.setLastUrl(id, it) }
            view.stopLoading()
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
        current = null
        downloads.close()
    }

    /** Batas WebView hidup menurut RAM total: 2 untuk sekitar 4 GB, 3 untuk 6 GB, 4 selebihnya. */
    private fun liveLimit(): Int {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val megabytes = memory.totalMem / (1024 * 1024)
        return when {
            megabytes <= 5_000 -> 2
            megabytes <= 8_000 -> 3
            else -> 4
        }
    }

    companion object {
        private const val PROBE_GAP_MS = 30_000L
        private const val RENDER_DELAY_MS = 2_500L
        private const val FILL_STEP_MS = 500L
        private const val FILL_ATTEMPTS = 40
        private const val IDLE_MS = 5 * 60_000L
        private const val TEMPORARY_MS = 45_000L
        private const val TRIM_RECHECK_MS = 60_000L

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
