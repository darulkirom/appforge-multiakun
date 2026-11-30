package com.multiakun.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cek koneksi dengan permintaan HTTPS sungguhan ke claude.ai, bukan status data/Wi-Fi.
 * Halaman kuota habis tidak bisa meniru sertifikat claude.ai, jadi dianggap offline.
 */
object Connectivity {
    private const val ENDPOINT = "https://claude.ai/cdn-cgi/trace"
    private const val SOCKET_TIMEOUT_MS = 7_000
    private const val TOTAL_TIMEOUT_MS = 8_000L

    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun isOnline(): Boolean {
        // Permintaan dijalankan terpisah agar batas waktu total tetap berlaku
        // walau DNS atau soket tertahan (misalnya saat VPN aktif).
        val request = worker.async { reachable() }
        return withTimeoutOrNull(TOTAL_TIMEOUT_MS) { request.await() } ?: false
    }

    private fun reachable(): Boolean = runCatching {
        val connection = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = SOCKET_TIMEOUT_MS
            connection.readTimeout = SOCKET_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            // Selalu koneksi baru, jangan memakai soket lama.
            connection.setRequestProperty("Connection", "close")
            // Balasan HTTP apa pun lewat TLS yang sah berarti server terjangkau.
            connection.responseCode > 0
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(false)
}

/**
 * Memeriksa berkala. Perubahan jaringan hanya dipakai sebagai pemicu agar
 * pemeriksaan dilakukan segera; hasilnya tetap dari permintaan sungguhan.
 */
class ConnectionMonitor(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val trigger = Channel<Unit>(Channel.CONFLATED)

    fun checkNow() {
        trigger.trySend(Unit)
    }

    suspend fun run(onResult: (Boolean) -> Unit) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = checkNow()
            override fun onLost(network: Network) = checkNow()
        }
        val registered = runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
        try {
            var failures = 0
            while (true) {
                val online = Connectivity.isOnline()
                if (online) {
                    failures = 0
                    onResult(true)
                } else if (++failures >= FAILURES_NEEDED) {
                    onResult(false)
                }
                val wait = when {
                    online -> ONLINE_INTERVAL_MS
                    failures < FAILURES_NEEDED -> CONFIRM_DELAY_MS
                    else -> OFFLINE_INTERVAL_MS
                }
                withTimeoutOrNull(wait) { trigger.receive() }
            }
        } finally {
            if (registered) manager.unregisterNetworkCallback(callback)
        }
    }

    private companion object {
        // Dua kegagalan berturut-turut agar dialog tidak berkedip.
        const val FAILURES_NEEDED = 2
        const val ONLINE_INTERVAL_MS = 8_000L
        const val CONFIRM_DELAY_MS = 1_000L
        const val OFFLINE_INTERVAL_MS = 3_000L
    }
}
