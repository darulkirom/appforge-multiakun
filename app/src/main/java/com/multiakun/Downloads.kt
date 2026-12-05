package com.multiakun

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Mengunduh file dari WebView seperti Chrome: lewat DownloadManager (ada notifikasi dan hasilnya
 * masuk folder Download), memakai cookie akun yang sedang dibuka. Tautan blob: dan data: disimpan
 * langsung ke folder Download dengan nama asli dari halaman (atribut download).
 */
class Downloads(private val context: Context) {
    private val io: ExecutorService = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())
    private val pendingBlobs = AtomicInteger(0)

    @Volatile
    private var blobDisposition: String? = null

    /** Dipanggil DownloadListener milik WebView, di thread utama. */
    fun start(
        view: WebView,
        url: String,
        userAgent: String?,
        disposition: String?,
        mime: String?,
        cookie: (String) -> String?,
    ) {
        when (Uri.parse(url).scheme) {
            "http", "https" -> {
                val ua = userAgent?.takeIf { it.isNotBlank() } ?: view.settings.userAgentString
                val referer = view.url
                io.execute { fetch(url, ua, referer, disposition, mime, cookie) }
            }
            "blob" -> {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    toast(R.string.download_failed)
                    return
                }
                blobDisposition = disposition
                pendingBlobs.incrementAndGet()
                view.evaluateJavascript(BLOB_JS + JSONObject.quote(url) + ")", null)
            }
            "data" -> io.execute { saveDataUrl(url, null, disposition, null) }
            else -> toast(R.string.download_failed)
        }
    }

    /** Jawaban dari halaman untuk permintaan blob di atas. Pesan yang tidak diminta diabaikan. */
    fun onBlobMessage(json: String) {
        if (pendingBlobs.get() <= 0) return
        pendingBlobs.decrementAndGet()
        val disposition = blobDisposition
        // Isi file bisa besar, jadi jangan diurai di thread utama.
        io.execute {
            val obj = runCatching { JSONObject(json) }.getOrNull()
            when {
                obj == null -> toast(R.string.download_failed)
                obj.optString("error") == "big" -> toast(R.string.download_too_big)
                obj.optString("error").isNotEmpty() -> toast(R.string.download_failed)
                else -> saveDataUrl(
                    obj.optString("data"),
                    obj.optString("mime").ifBlank { null },
                    disposition,
                    obj.optString("name").ifBlank { null },
                )
            }
        }
    }

    fun close() {
        io.shutdown()
    }

    // ---------- http(s) ----------

    private fun fetch(
        url: String,
        ua: String,
        referer: String?,
        disposition: String?,
        mime: String?,
        cookie: (String) -> String?,
    ) {
        val target = runCatching { resolve(url, ua, referer, cookie) }.getOrNull()
        if (target == null) {
            toast(R.string.download_failed)
            return
        }
        if (target.code !in 200..299) {
            if (target.code > 0) toast(R.string.download_failed_code, target.code)
            else toast(R.string.download_failed)
            return
        }
        val finalMime = target.mime?.takeUnless { it == OCTET } ?: mime?.takeIf { it.isNotBlank() }
        val name = fileName(target.url, target.disposition ?: disposition, finalMime, null)
        val ok = runCatching {
            val request = DownloadManager.Request(Uri.parse(target.url)).apply {
                if (finalMime != null) setMimeType(finalMime)
                addRequestHeader("User-Agent", ua)
                if (referer != null) addRequestHeader("Referer", referer)
                // Cookie akun hanya dikirim ke claude.ai, tidak ke situs lain.
                if (WebViewPool.isInternal(Uri.parse(target.url))) {
                    cookie(target.url)?.let { addRequestHeader("Cookie", it) }
                }
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                if (Build.VERSION.SDK_INT >= 29) {
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                } else {
                    // Android 8 dan 9 butuh izin penyimpanan untuk folder publik; pakai folder app.
                    setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, name)
                }
            }
            context.getSystemService(DownloadManager::class.java).enqueue(request)
        }.isSuccess
        if (ok) toast(R.string.download_start, name) else toast(R.string.download_failed)
    }

    private class Target(val url: String, val code: Int, val mime: String?, val disposition: String?)

    /**
     * Mengikuti pengalihan sendiri supaya cookie hanya menyertai alamat claude.ai. Header yang
     * ditambahkan ke DownloadManager ikut terkirim saat pengalihan ke situs lain.
     */
    private fun resolve(
        start: String,
        ua: String,
        referer: String?,
        cookie: (String) -> String?,
    ): Target {
        var current = start
        for (hop in 0 until MAX_HOPS) {
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                conn.setRequestProperty("User-Agent", ua)
                if (referer != null) conn.setRequestProperty("Referer", referer)
                if (WebViewPool.isInternal(Uri.parse(current))) {
                    cookie(current)?.let { conn.setRequestProperty("Cookie", it) }
                }
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                if (code in 300..399 && location != null) {
                    current = URL(URL(current), location).toString()
                } else {
                    return Target(
                        current,
                        code,
                        conn.contentType?.substringBefore(';')?.trim()?.lowercase(),
                        conn.getHeaderField("Content-Disposition"),
                    )
                }
            } finally {
                conn.disconnect()
            }
        }
        return Target(current, 0, null, null)
    }

    // ---------- blob: dan data: ----------

    private fun saveDataUrl(
        dataUrl: String,
        mimeHint: String?,
        disposition: String?,
        nameHint: String?,
    ) {
        val comma = dataUrl.indexOf(',')
        if (!dataUrl.startsWith("data:") || comma < 0) {
            toast(R.string.download_failed)
            return
        }
        val header = dataUrl.substring(5, comma)
        val payload = dataUrl.substring(comma + 1)
        val bytes = runCatching {
            if (header.endsWith(";base64")) Base64.decode(payload, Base64.DEFAULT)
            else Uri.decode(payload).toByteArray()
        }.getOrNull()
        if (bytes == null) {
            toast(R.string.download_failed)
            return
        }
        var mime = mimeHint ?: header.substringBefore(';').ifBlank { OCTET }
        val name = fileName("blob:", disposition, mime, nameHint)
        // Blob tanpa tipe: tebak dari ekstensi nama file supaya aplikasi lain bisa membukanya.
        if (mime == OCTET) {
            val ext = name.substringAfterLast('.', "").lowercase()
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { mime = it }
        }
        if (save(name, mime, bytes)) toast(R.string.download_saved, name)
        else toast(R.string.download_failed)
    }

    private fun save(name: String, mime: String, bytes: ByteArray): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("insert gagal")
            resolver.openOutputStream(uri)!!.use { it.write(bytes) }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: error("folder tidak ada")
            var file = File(dir, name)
            if (file.exists()) file = File(dir, "${System.currentTimeMillis()}-$name")
            file.writeBytes(bytes)
        }
        true
    }.getOrDefault(false)

    // ---------- util ----------

    private fun fileName(url: String, disposition: String?, mime: String?, hint: String?): String {
        val scheme = Uri.parse(url).scheme
        val raw = when {
            !hint.isNullOrBlank() -> {
                // Nama dari halaman tanpa ekstensi: lengkapi dari tipe file.
                val ext = mime?.takeUnless { it == OCTET }
                    ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                if (hint.contains('.') || ext == null) hint else "$hint.$ext"
            }
            scheme == "http" || scheme == "https" || !disposition.isNullOrBlank() ->
                URLUtil.guessFileName(url, disposition, mime)
            else -> {
                val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                "unduhan-${System.currentTimeMillis()}" + (ext?.let { ".$it" } ?: "")
            }
        }
        return raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "unduhan" }
    }

    private fun toast(res: Int, vararg args: Any) {
        main.post {
            Toast.makeText(context, context.getString(res, *args), Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val MAX_HOPS = 6
        private const val TIMEOUT_MS = 15_000
        private const val OCTET = "application/octet-stream"

        // Batas ukuran blob: isinya lewat sebagai teks base64, jadi dibatasi agar memori aman.
        private const val MAX_BLOB = 40L * 1024 * 1024

        /**
         * Dipasang di awal setiap halaman claude.ai: mencatat nama file (atribut download) dari
         * tautan yang diklik, supaya nama aslinya tidak hilang saat tautan berupa blob:.
         */
        val NAME_JS = """
            (function () {
              if (window.__maNames) return;
              var m = window.__maNames = {};
              function rec(a) {
                try {
                  if (a && a.hasAttribute && a.hasAttribute('download') && a.href) {
                    m[a.href] = a.getAttribute('download') || '';
                  }
                } catch (e) {}
              }
              var c = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function () {
                rec(this);
                return c.apply(this, arguments);
              };
              document.addEventListener('click', function (e) {
                var t = e.target;
                while (t && t.tagName !== 'A') t = t.parentElement;
                rec(t);
              }, true);
            })();
        """.trimIndent()

        /** Membaca blob di halaman lalu mengirimnya lewat jalur pesan "multiakunDownload". */
        private val BLOB_JS = """
            (async function (u) {
              if (typeof multiakunDownload === 'undefined') return;
              try {
                const n = (window.__maNames || {})[u] || '';
                const b = await (await fetch(u)).blob();
                if (b.size > $MAX_BLOB) {
                  multiakunDownload.postMessage(JSON.stringify({ error: 'big' }));
                  return;
                }
                const r = new FileReader();
                r.onload = function () {
                  multiakunDownload.postMessage(JSON.stringify({ mime: b.type, name: n, data: r.result }));
                };
                r.onerror = function () {
                  multiakunDownload.postMessage(JSON.stringify({ error: 'read' }));
                };
                r.readAsDataURL(b);
              } catch (e) {
                multiakunDownload.postMessage(JSON.stringify({ error: 'fetch' }));
              }
            })(
        """.trimIndent()
    }
}
