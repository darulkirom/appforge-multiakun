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

    /** Rilis terbaru di GitHub. Panggil di luar thread utama. */
    fun latest(context: Context): Release {
        val connection = open(context.getString(R.string.releases_api))
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        val body = try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val json = JSONObject(body)
        val version = json.getString("tag_name").removePrefix("v")
        val notes = parseNotes(if (json.isNull("body")) "" else json.optString("body"))
        val assets = json.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.getString("name") != ASSET) continue
            val digest = if (asset.isNull("digest")) "" else asset.optString("digest")
            return Release(
                version = version,
                code = CODE_BASE + version.substringAfterLast('.').toLong(),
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
}
