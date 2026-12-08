package com.multiakun.update

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import com.multiakun.R
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Release(
    val version: String,
    val code: Long,
    val url: String,
    val size: Long,
    val sha256: String?,
    /** Butir catatan perubahan dari isi rilis GitHub; kosong bila rilis tanpa catatan. */
    val notes: List<String> = emptyList(),
)

object UpdateRepository {
    private const val ASSET = "MultiAkun.apk"
    private const val CODE_BASE = 100L
    private const val TIMEOUT_MS = 15_000
    private const val MAX_NOTES = 20
    private const val HTTP_TOO_MANY = 429

    private val patchNumber = Regex("""^v?\d+\.\d+\.(\d+)""")

    /**
     * Kode versi dari tag rilis "major.minor.patch": patch ditambah [CODE_BASE] ("v1.4.19" menjadi
     * 119), sama dengan rumus versionCode di build. Akhiran seperti "-rc1" diabaikan. Null bila
     * tag bukan berbentuk major.minor.patch.
     */
    fun codeOf(tag: String): Long? =
        patchNumber.find(tag)?.groupValues?.get(1)?.toLongOrNull()?.let { CODE_BASE + it }

    /**
     * Rilis terbaru di GitHub. Panggil di luar thread utama. Memakai permintaan bersyarat (ETag):
     * jawaban 304 tidak dihitung sebagai batas permintaan GitHub (60 per jam tanpa token).
     */
    fun latest(context: Context): Release {
        val prefs = UpdatePrefs(context)
        val cached = prefs.releaseJson
        val connection = open(context.getString(R.string.releases_api))
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        val etag = prefs.etag
        if (etag != null && cached != null) connection.setRequestProperty("If-None-Match", etag)
        val body = try {
            when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val text = connection.inputStream.bufferedReader().use { it.readText() }
                    prefs.releaseJson = text
                    prefs.etag = connection.getHeaderField("ETag")
                    text
                }
                HttpURLConnection.HTTP_NOT_MODIFIED -> cached ?: throw IOException("Cache rilis kosong")
                HttpURLConnection.HTTP_FORBIDDEN, HTTP_TOO_MANY ->
                    throw IOException("Batas permintaan GitHub tercapai, coba lagi nanti")
                else -> throw IOException("HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
        return parse(body)
    }

    private fun parse(body: String): Release {
        val json = JSONObject(body)
        val tag = json.getString("tag_name")
        val code = codeOf(tag) ?: throw IOException("Versi rilis tidak dikenal: $tag")
        val notes = parseNotes(if (json.isNull("body")) "" else json.optString("body"))
        val assets = json.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.getString("name") != ASSET) continue
            val digest = if (asset.isNull("digest")) "" else asset.optString("digest")
            return Release(
                version = tag.removePrefix("v"),
                code = code,
                url = asset.getString("browser_download_url"),
                size = asset.getLong("size"),
                sha256 = digest.removePrefix("sha256:").ifEmpty { null },
                notes = notes,
            )
        }
        throw IOException("APK tidak ada di rilis")
    }

    /** Hanya baris butir ("- " atau "* "); judul dan tautan penuh dari GitHub dilewati. */
    fun parseNotes(body: String): List<String> = body.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("- ") || it.startsWith("* ") }
        .map { it.drop(2).trim() }
        .filter { it.isNotEmpty() }
        .take(MAX_NOTES)
        .toList()

    fun open(address: String): HttpURLConnection {
        val url = URL(address)
        if (url.protocol != "https") throw IOException("Hanya HTTPS")
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "MultiAkun")
        return connection
    }

    fun installedCode(context: Context): Long = PackageInfoCompat.getLongVersionCode(
        context.packageManager.getPackageInfo(context.packageName, 0),
    )

    fun apkFile(context: Context) = File(context.cacheDir, "update.apk")

    /** Versi APK terunduh jika paketnya benar dan lebih baru dari yang terpasang. */
    fun readyCode(context: Context): Long? {
        val file = apkFile(context)
        if (!file.exists()) return null
        val info = context.packageManager.getPackageArchiveInfo(file.path, 0) ?: return null
        val code = PackageInfoCompat.getLongVersionCode(info)
        return code.takeIf { info.packageName == context.packageName && it > installedCode(context) }
    }

    /** Hapus APK terunduh yang sudah terpasang atau tidak berguna lagi, agar cache tidak menumpuk. */
    fun discardStale(context: Context) {
        val file = apkFile(context)
        if (file.exists() && readyCode(context) == null) file.delete()
    }
}
