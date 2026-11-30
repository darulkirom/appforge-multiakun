package com.multiakun

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import java.util.concurrent.Executors

enum class Status { UNKNOWN, AVAILABLE, LIMITED, LOGGED_OUT }

data class AccountInfo(
    val status: Status = Status.UNKNOWN,
    /** Persentase terpakai; -1 jika tidak diketahui. */
    val percent: Int = -1,
    val resetAt: Long = 0,
    val limitedModels: String = "",
    val photo: ImageBitmap? = null,
)

private data class Limit(val percent: Double, val resetAt: Long, val scoped: Boolean, val model: String)

/** Cache status limit dan foto profil tiap akun. Isi pesan dari halaman dianggap tidak tepercaya. */
class InfoStore(context: Context) {
    private val prefs = context.getSharedPreferences("info", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "avatars").apply { mkdirs() }
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val removed = HashSet<String>()
    private val photoUrls = HashMap<String, String>()

    /** Dibaca langsung oleh Compose. */
    val items = mutableStateMapOf<String, AccountInfo>()

    init {
        (prefs.all.keys + dir.list().orEmpty()).forEach { id -> items[id] = read(id) }
    }

    fun get(id: String): AccountInfo = items[id] ?: AccountInfo()

    fun onMessage(id: String, message: String, cookieFor: (String) -> String?, userAgent: String) {
        if (id in removed || message.length > MAX_MESSAGE) return
        val json = runCatching { JSONObject(message) }.getOrNull() ?: return
        updateStatus(id, json)

        if (json.isNull("avatar")) return
        val url = json.optString("avatar")
        if (url.isEmpty()) {
            photoUrls.remove(id)
            File(dir, id).delete()
            items[id] = get(id).copy(photo = null)
        } else if (url.startsWith("https://") && photoUrls[id] != url) {
            photoUrls[id] = url
            val cookie = if (WebViewPool.isInternal(Uri.parse(url))) cookieFor(url) else null
            worker.execute {
                val bitmap = runCatching { download(url, cookie, userAgent) }.getOrNull()
                main.post {
                    if (bitmap == null) {
                        photoUrls.remove(id)
                    } else if (id !in removed) {
                        File(dir, id).outputStream().use {
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                        items[id] = get(id).copy(photo = bitmap.asImageBitmap())
                    }
                }
            }
        }
    }

    /**
     * Urutan prioritas: pesan limit di halaman, data pemakaian, belum masuk,
     * lalu kotak chat tanpa pesan limit (tersedia).
     */
    private fun updateStatus(id: String, json: JSONObject) {
        val old = get(id)
        val banner = json.optJSONObject("banner")
        val usage = json.optJSONObject("usage")?.let(::parseUsage)
        val ready = json.optBoolean("ready")
        // Limit yang belum lewat waktu reset tidak ditimpa oleh halaman tanpa kotak chat.
        val stillLimited = old.status == Status.LIMITED && System.currentTimeMillis() < old.resetAt
        val next = when {
            banner != null -> AccountInfo(
                status = Status.LIMITED,
                resetAt = banner.optLong("resetAt"),
                photo = old.photo,
            )
            usage != null && (ready || !stillLimited || usage.status == Status.LIMITED) ->
                usage.copy(photo = old.photo)
            json.optBoolean("loggedOut") -> AccountInfo(Status.LOGGED_OUT, photo = old.photo)
            ready && !stillLimited -> AccountInfo(Status.AVAILABLE, photo = old.photo)
            else -> old
        }
        items[id] = next
        write(id, next)
    }

    fun clear(id: String) {
        removed += id
        items.remove(id)
        photoUrls.remove(id)
        File(dir, id).delete()
        prefs.edit().remove(id).apply()
    }

    private fun parseUsage(usage: JSONObject): AccountInfo? {
        val found = ArrayList<Limit>()
        val list = usage.optJSONArray("limits")
        if (list != null && list.length() > 0) {
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val percent = item.optDouble("percent")
                if (percent.isNaN()) continue
                val model = item.optJSONObject("scope")?.optJSONObject("model")
                    ?.optString("display_name").orEmpty()
                found += Limit(percent, time(item), !item.isNull("scope"), model)
            }
        } else {
            for (key in listOf("five_hour", "seven_day")) {
                val item = usage.optJSONObject(key) ?: continue
                val percent = item.optDouble("utilization")
                if (!percent.isNaN()) found += Limit(percent, time(item), false, "")
            }
        }
        val general = found.filterNot { it.scoped }
        if (general.isEmpty()) return null
        val full = general.filter { it.percent >= 100 }
        val models = found.filter { it.scoped && it.percent >= 100 && it.model.isNotEmpty() }
            .joinToString { it.model }
        return AccountInfo(
            status = if (full.isEmpty()) Status.AVAILABLE else Status.LIMITED,
            percent = general.maxOf { it.percent }.toInt().coerceIn(0, 100),
            resetAt = full.maxOfOrNull { it.resetAt } ?: 0,
            limitedModels = models,
        )
    }

    private fun time(item: JSONObject): Long =
        if (item.isNull("resets_at")) {
            0
        } else {
            runCatching {
                OffsetDateTime.parse(item.getString("resets_at")).toInstant().toEpochMilli()
            }.getOrDefault(0)
        }

    /** Cookie hanya dikirim ke claude.ai dan tidak ikut terbawa saat dialihkan. */
    private fun download(start: String, cookie: String?, userAgent: String): Bitmap? {
        var url = URL(start)
        var send = cookie
        repeat(MAX_REDIRECTS) {
            if (url.protocol != "https") return null
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("User-Agent", userAgent)
                send?.let { value -> connection.setRequestProperty("Cookie", value) }
                val code = connection.responseCode
                if (code in 300..399) {
                    url = URL(url, connection.getHeaderField("Location") ?: return null)
                    send = null
                } else {
                    if (code != HttpURLConnection.HTTP_OK) return null
                    val out = ByteArrayOutputStream()
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            if (out.size() > MAX_IMAGE) return null
                        }
                    }
                    return decode(out.toByteArray())
                }
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > MAX_SIDE) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun read(id: String): AccountInfo {
        val photo = File(dir, id).takeIf { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
        return runCatching {
            val json = JSONObject(prefs.getString(id, null)!!)
            AccountInfo(
                Status.valueOf(json.getString("status")),
                json.getInt("percent"),
                json.getLong("resetAt"),
                json.getString("models"),
                photo,
            )
        }.getOrDefault(AccountInfo(photo = photo))
    }

    private fun write(id: String, info: AccountInfo) {
        val json = JSONObject()
            .put("status", info.status.name)
            .put("percent", info.percent)
            .put("resetAt", info.resetAt)
            .put("models", info.limitedModels)
        prefs.edit().putString(id, json.toString()).apply()
    }

    private companion object {
        const val MAX_MESSAGE = 100_000
        const val MAX_IMAGE = 4 * 1024 * 1024
        const val MAX_SIDE = 256
        const val MAX_REDIRECTS = 4
        const val TIMEOUT_MS = 15_000
    }
}
