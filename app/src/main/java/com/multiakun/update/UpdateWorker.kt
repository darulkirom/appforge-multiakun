package com.multiakun.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Mengunduh APK terbaru di latar belakang, memeriksanya, lalu memasang. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val prefs = UpdatePrefs(context)
        try {
            prefs.error = null
            val release = UpdateRepository.latest(context)
            if (release.code > UpdateRepository.installedCode(context)) {
                if (UpdateRepository.readyCode(context) != release.code) download(release)
                prefs.scheduledAt = 0
                Installer.install(context, UpdateRepository.apkFile(context))
            } else {
                prefs.scheduledAt = 0
            }
            Result.success()
        } catch (e: CancellationException) {
            // Dibatalkan (mis. jadwal dibatalkan pengguna): bukan kegagalan. CancellationException
            // turunan IllegalStateException, jadi harus ditangani sebelum yang lain.
            throw e
        } catch (e: IOException) {
            if (runAttemptCount < MAX_RETRY) Result.retry() else fail(prefs, e)
        } catch (e: Exception) {
            // Termasuk JSONException, SecurityException, dan galat PackageInstaller.
            fail(prefs, e)
        }
    }

    private fun fail(prefs: UpdatePrefs, error: Exception): Result {
        prefs.scheduledAt = 0
        prefs.error = error.message ?: error.javaClass.simpleName
        File(UpdateRepository.apkFile(applicationContext).path + ".part").delete()
        return Result.failure()
    }

    private suspend fun download(release: Release) {
        val target = UpdateRepository.apkFile(applicationContext)
        val part = File(target.path + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = UpdateRepository.open(release.url)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    var shown = -1
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        total += n
                        val percent = (total * 100 / release.size.coerceAtLeast(1)).toInt()
                        if (percent != shown) {
                            shown = percent
                            setProgress(workDataOf(PROGRESS to percent.coerceIn(0, 100)))
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        val wrongHash = release.sha256 != null && !actual.equals(release.sha256, ignoreCase = true)
        if (part.length() != release.size || wrongHash) {
            part.delete()
            throw IOException("Berkas unduhan rusak")
        }
        target.delete()
        if (!part.renameTo(target)) throw IOException("Berkas tidak bisa disimpan")
        if (UpdateRepository.readyCode(applicationContext) == null) {
            target.delete()
            throw IllegalStateException("APK tidak cocok")
        }
    }

    companion object {
        const val NAME = "app_update"
        const val PROGRESS = "progress"
        private const val MAX_RETRY = 3
    }
}
