package com.multiakun.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.multiakun.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

enum class CheckResult { NONE, LATEST, FAILED }

/** Jarak minimal antar pengecekan otomatis, dan antar dialog otomatis untuk versi yang sama. */
private const val RECHECK_MS = 6 * 60 * 60 * 1000L
private const val PROMPT_GAP_MS = 24 * 60 * 60 * 1000L

/** Keadaan update yang dibaca layar. */
class UpdateController(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = UpdatePrefs(context)
    private val work = WorkManager.getInstance(context)
    private var dismissed = false

    var available by mutableStateOf<Release?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var result by mutableStateOf(CheckResult.NONE)
        private set
    var progress by mutableStateOf<Int?>(null)
        private set
    var prompt by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var scheduledAt by mutableStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        scope.launch {
            work.getWorkInfosForUniqueWorkFlow(UpdateWorker.NAME).collect { list ->
                val info = list.firstOrNull()
                progress = if (info?.state == WorkInfo.State.RUNNING) {
                    info.progress.getInt(UpdateWorker.PROGRESS, 0)
                } else {
                    null
                }
                reload()
            }
        }
        // APK lama yang sudah terpasang tidak perlu disimpan lagi.
        scope.launch(Dispatchers.IO) { UpdateRepository.discardStale(context) }
    }

    fun reload() {
        scheduledAt = prefs.scheduledAt
        error = prefs.error
        ready = prefs.needsConfirm && UpdateRepository.readyCode(context) != null
    }

    /** Dipanggil tiap app tampil; hanya benar-benar memeriksa bila pengecekan terakhir sudah lama. */
    fun autoCheck() {
        if (System.currentTimeMillis() - prefs.checkedAt >= RECHECK_MS) check(manual = false)
    }

    fun check(manual: Boolean) {
        if (checking) return
        checking = true
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { UpdateRepository.latest(context) }
            }.onSuccess { release ->
                val now = System.currentTimeMillis()
                prefs.checkedAt = now
                if (release.code > UpdateRepository.installedCode(context)) {
                    available = release
                    result = CheckResult.NONE
                    // Otomatis: jangan ganggu bila sudah ditunda, dijadwalkan, atau versi yang sama
                    // baru saja ditawarkan.
                    val sameRecently = prefs.promptedCode == release.code &&
                        now - prefs.promptedAt < PROMPT_GAP_MS
                    val quiet = dismissed || prefs.scheduledAt != 0L || sameRecently
                    if (manual || !quiet) {
                        prompt = true
                        if (!manual) {
                            prefs.promptedCode = release.code
                            prefs.promptedAt = now
                        }
                    }
                } else {
                    available = null
                    result = CheckResult.LATEST
                }
            }.onFailure {
                if (manual) result = CheckResult.FAILED
            }
            checking = false
        }
    }

    fun showPrompt() {
        prompt = true
    }

    fun later() {
        prompt = false
        dismissed = true
    }

    fun updateNow() {
        // Mengulang saat unduhan berjalan akan memulainya dari nol (kebijakan REPLACE).
        if (progress != null || !canInstall()) return
        prompt = false
        prefs.scheduledAt = 0
        enqueue(0)
        reload()
    }

    /** Jadwalkan pada jam terdekat berikutnya. */
    fun schedule(hour: Int, minute: Int) {
        if (progress != null || !canInstall()) return
        val time = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
        }.timeInMillis
        prompt = false
        prefs.scheduledAt = time
        enqueue(time - System.currentTimeMillis())
        reload()
    }

    fun cancelSchedule() {
        work.cancelUniqueWork(UpdateWorker.NAME)
        prefs.scheduledAt = 0
        reload()
    }

    fun installReady() {
        if (!canInstall()) return
        prefs.needsConfirm = false
        ready = false
        scope.launch(Dispatchers.IO) {
            runCatching { Installer.install(context, UpdateRepository.apkFile(context)) }
                .onFailure { prefs.error = it.message ?: it.javaClass.simpleName }
        }
    }

    fun dismissReady() {
        ready = false
    }

    private fun canInstall(): Boolean {
        if (context.packageManager.canRequestPackageInstalls()) return true
        Toast.makeText(context, R.string.update_allow_install, Toast.LENGTH_LONG).show()
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )
        runCatching { context.startActivity(intent) }
        return false
    }

    private fun enqueue(delay: Long) {
        val request = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
            )
            .build()
        work.enqueueUniqueWork(UpdateWorker.NAME, ExistingWorkPolicy.REPLACE, request)
    }
}
