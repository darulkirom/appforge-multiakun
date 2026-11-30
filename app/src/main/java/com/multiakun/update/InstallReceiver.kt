package com.multiakun.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat

/** Diisi activity agar receiver tahu apakah app sedang tampil. */
object AppState {
    @Volatile
    var visible = false
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = UpdatePrefs(context)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (AppState.visible && confirm != null) {
                    runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                } else {
                    // Layar konfirmasi tidak boleh dibuka dari latar belakang.
                    val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                    runCatching { context.packageManager.packageInstaller.abandonSession(id) }
                    prefs.needsConfirm = true
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                prefs.needsConfirm = false
                prefs.error = null
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> prefs.error =
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: status.toString()
        }
    }
}
