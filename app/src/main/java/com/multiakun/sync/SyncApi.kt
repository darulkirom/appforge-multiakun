package com.multiakun.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

enum class Failure {
    URL, TOKEN, PASSWORD_SHORT, NEED_PASSWORD, WRONG_PASSWORD,
    NO_BACKUP, NO_LOGIN, NETWORK, SERVER, BAD_DATA, STALE,
}

/** [latest] diisi untuk STALE: id cadangan terbaru di server. */
class SyncException(val failure: Failure, val latest: Long = 0) : Exception(failure.name)

private const val BACKUP = "/v1/backup"

/** Klien Worker sinkronisasi. Hanya HTTPS, tanpa mengikuti pengalihan. */
class SyncApi(private val baseUrl: String, private val token: String) {
    suspend fun download(): JSONObject = call("GET", BACKUP)

    /** Mengembalikan id cadangan baru di server. */
    suspend fun upload(body: JSONObject): Long = call("PUT", BACKUP, body).optLong("id")

    suspend fun call(method: String, path: String, body: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            try {
                val url = URL(baseUrl.trimEnd('/') + path)
                val connection = url.openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = method
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = TIMEOUT_MS
                    connection.readTimeout = TIMEOUT_MS
                    connection.useCaches = false
                    connection.setRequestProperty("Authorization", "Bearer $token")
                    if (body != null) {
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", "application/json")
                        connection.outputStream.use { it.write(body.toString().toByteArray()) }
                    }
                    when (connection.responseCode) {
                        200 -> parse(connection.inputStream.bufferedReader().use { it.readText() })
                        401 -> throw SyncException(Failure.TOKEN)
                        404 -> throw SyncException(
                            when {
                                path != BACKUP -> Failure.SERVER
                                method == "GET" -> Failure.NO_BACKUP
                                else -> Failure.URL
                            },
                        )
                        409 -> throw SyncException(Failure.STALE, latestOf(connection))
                        else -> throw SyncException(Failure.SERVER)
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (e: IOException) {
                throw SyncException(Failure.NETWORK)
            }
        }

    private fun latestOf(connection: HttpURLConnection): Long = runCatching {
        JSONObject(connection.errorStream.bufferedReader().use { it.readText() }).optLong("latestId")
    }.getOrDefault(0)

    private fun parse(text: String): JSONObject =
        runCatching { JSONObject(text) }.getOrNull() ?: throw SyncException(Failure.BAD_DATA)

    private companion object {
        const val TIMEOUT_MS = 15_000
    }
}
