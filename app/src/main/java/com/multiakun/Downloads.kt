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
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Mengunduh file dari WebView seperti Chrome: lewat DownloadManager (ada notifikasi dan hasilnya
 * masuk folder Download), memakai cookie akun yang sedang dibuka. Tautan blob: dan data: disimpan
 * langsung ke folder Download.
 */
class Downloads(private val context: Context) {
    private val io: ExecutorService = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())

    /** Permintaan blob yang menunggu jawaban halaman, menurut id acak yang dikirim ke halaman. */
    private val pendingBlobs = ConcurrentHashMap<String, Pending>()

    private class Pending(val disposition: String?)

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
                if (!post { fetch(url, ua, referer, disposition, mime, cookie) }) {
                    toast(R.string.download_failed)
                }
            }
            "blob" -> {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    toast(R.string.download_failed)
                    return
                }
                val id = UUID.randomUUID().toString()
                pendingBlobs[id] = Pending(disposition)
                // Permintaan yang tak dijawab (mis. halaman tanpa jalur pesan) dibuang.
                main.postDelayed({ pendingBlobs.remove(id) }, BLOB_TIMEOUT_MS)
                view.evaluateJavascript(
                    BLOB_JS + JSONObject.quote(url) + "," + JSONObject.quote(id) + ")",
                    null,
                )
            }
            "data" -> if (!post { saveDataUrl(url, null, disposition) }) toast(R.string.download_failed)
            else -> toast(R.string.download_failed)
        }
    }

    /**
     * Jawaban dari halaman untuk permintaan blob di atas, dicocokkan lewat id. Pesan tanpa
     * permintaan yang menunggu, tanpa id yang dikenal, atau terlalu besar diabaikan.
     */
    fun onBlobMessage(json: String) {
        if (pendingBlobs.isEmpty() || json.length > MAX_JSON) return
        // Isi file bisa besar, jadi jangan diurai di thread utama.
        post {
            val obj = runCatching { JSONObject(json) }.getOrNull() ?: return@post
            val pending = pendingBlobs.remove(obj.optString("id")) ?: return@post
            val error = obj.optString("error")
            when {
                error == "big" -> toast(R.string.download_too_big)
                error.isNotEmpty() -> toast(R.string.download_failed)
                else -> saveDataUrl(
                    obj.optString("data"),
                    obj.optString("mime").ifBlank { null },
                    pending.disposition,
                )
            }
        }
    }

    fun close() {
        io.shutdown()
    }

    /** Menjalankan di thread latar; false bila sudah ditutup (mis. saat pemulihan akun). */
    private fun post(block: () -> Unit): Boolean {
        if (io.isShutdown) return false
        return runCatching { io.execute(block) }.isSuccess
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
        val name = fileName(target.url, target.disposition ?: disposition, finalMime)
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
     * ditambahkan ke DownloadManager ikut terkirim saat pengalihan ke situs lain. Pengalihan ke
     * skema selain http(s), atau dari https turun ke http, ditolak.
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
                    val next = URL(URL(current), location)
                    val allowed = next.protocol == "https" ||
                        (next.protocol == "http" && URL(current).protocol == "http")
                    if (!allowed) return Target(current, 0, null, null)
                    current = next.toString()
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

    private fun saveDataUrl(dataUrl: String, mimeHint: String?, disposition: String?) {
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
        val mime = mimeHint ?: header.substringBefore(';').ifBlank { OCTET }
        val name = fileName("blob:", disposition, mime)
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

    private fun fileName(url: String, disposition: String?, mime: String?): String {
        val scheme = Uri.parse(url).scheme
        val raw = if (scheme == "http" || scheme == "https" || !disposition.isNullOrBlank()) {
            URLUtil.guessFileName(url, disposition, mime)
        } else {
            val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            "unduhan-${System.currentTimeMillis()}" + (ext?.let { ".$it" } ?: "")
        }
        val safe = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().takeLast(MAX_NAME)
        // Nama kosong atau hanya titik ("." dan "..") bukan nama file.
        return if (safe.isEmpty() || safe.all { it == '.' }) "unduhan" else safe
    }

    private fun toast(res: Int, vararg args: Any) {
        main.post {
            Toast.makeText(context, context.getString(res, *args), Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val MAX_HOPS = 6
        private const val TIMEOUT_MS = 15_000
        private const val MAX_NAME = 200
        private const val BLOB_TIMEOUT_MS = 120_000L
        private const val OCTET = "application/octet-stream"

        // Batas ukuran blob: isinya lewat sebagai teks base64, jadi dibatasi agar memori aman.
        private const val MAX_BLOB = 40L * 1024 * 1024

        // Panjang pesan terbesar yang masuk akal: base64 (4/3 ukuran) ditambah awalan dan id.
        private const val MAX_JSON = MAX_BLOB * 4 / 3 + 64 * 1024

        /**
         * Membaca blob di halaman lalu mengirimnya lewat jalur pesan "multiakunDownload", beserta
         * id permintaan agar jawabannya cocok dengan unduhan yang diminta.
         */
        private val BLOB_JS = """
            (async function (u, id) {
              if (typeof multiakunDownload === 'undefined') return;
              const send = function (o) {
                o.id = id;
                multiakunDownload.postMessage(JSON.stringify(o));
              };
              try {
                const b = await (await fetch(u)).blob();
                if (b.size > $MAX_BLOB) {
                  send({ error: 'big' });
                  return;
                }
                const r = new FileReader();
                r.onload = function () { send({ mime: b.type, data: r.result }); };
                r.onerror = function () { send({ error: 'read' }); };
                r.readAsDataURL(b);
              } catch (e) {
                send({ error: 'fetch' });
              }
            })(
        """.trimIndent()
    }
}
