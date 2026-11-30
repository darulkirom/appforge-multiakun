package com.multiakun.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cek internet dengan permintaan HTTP sungguhan, bukan status data/Wi-Fi.
 * Hanya balasan 204 yang dianggap online, jadi halaman login hotspot atau
 * halaman kuota habis tidak lolos.
 */
object Connectivity {
    private val ENDPOINTS = listOf(
        "https://www.gstatic.com/generate_204",
        "https://cp.cloudflare.com/generate_204",
    )
    private const val TIMEOUT_MS = 5_000

    suspend fun isOnline(): Boolean = withContext(Dispatchers.IO) { ENDPOINTS.any(::reachable) }

    private fun reachable(address: String): Boolean = runCatching {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.responseCode == HttpURLConnection.HTTP_NO_CONTENT
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(false)
}
