package com.multiakun.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

enum class Failure {
    URL, TOKEN, PASSWORD_SHORT, NEED_PASSWORD, WRONG_PASSWORD,
    NO_BACKUP, NO_LOGIN, NETWORK, SERVER, BAD_DATA,
}

class SyncException(val failure: Failure) : Exception(failure.name)

/** Klien Worker sinkronisasi. Hanya HTTPS, tanpa mengikuti pengalihan. */
class SyncApi(private val baseUrl: String, private val token: String) {
    suspend fun download(): JSONObject = request("GET", null)

    suspend fun upload(body: JSONObject) {
        request("PUT", body)
    }

    private suspend fun request(method: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            try {
                val url = URL(baseUrl.trimEnd('/') + "/v1/backup")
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
                            if (method == "GET") Failure.NO_BACKUP else Failure.URL,
                        )
                        else -> throw SyncException(Failure.SERVER)
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (e: IOException) {
                throw SyncException(Failure.NETWORK)
            }
        }

    private fun parse(text: String): JSONObject =
        runCatching { JSONObject(text) }.getOrNull() ?: throw SyncException(Failure.BAD_DATA)

    private companion object {
        const val TIMEOUT_MS = 15_000
    }
}
