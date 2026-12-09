package com.multiakun.security

import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.multiakun.R

/** Keadaan kunci tingkat proses: tetap ada saat activity dibuat ulang (mis. ganti tema). */
object AppLock {
    var enabled by mutableStateOf(false)

    /** Proses baru selalu terkunci; dibuka setelah autentikasi berhasil. */
    var locked by mutableStateOf(true)

    /** Waktu (elapsedRealtime) app terakhir ditinggalkan. */
    var leftAt = 0L

    /** Lama app boleh ditinggalkan sebelum meminta autentikasi lagi. */
    const val GRACE_MS = 30_000L

    /** Batas yang lebih longgar saat pengguna pergi ke tab browser dari dalam app. */
    const val EXTERNAL_GRACE_MS = 5 * 60_000L

    /** Batas untuk kembalinya app berikutnya; dikembalikan ke [GRACE_MS] setelah dipakai. */
    var graceMs = GRACE_MS
}

val LocalSecurity = staticCompositionLocalOf<SecurityController?> { null }

private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/**
 * Kunci aplikasi (sidik jari, wajah, atau PIN layar) dan penyembunyian isi layar. Aplikasi ini
 * menyimpan sesi login banyak akun, jadi isinya layak dilindungi bila HP jatuh ke tangan lain.
 */
class SecurityController(private val activity: FragmentActivity) {
    private val prefs = activity.getSharedPreferences("security", Context.MODE_PRIVATE)

    var lock by mutableStateOf(prefs.getBoolean("lock", false))
        private set
    var secure by mutableStateOf(prefs.getBoolean("secure", false))
        private set

    /** Ada kunci layar atau biometrik yang terdaftar di HP. */
    fun available(): Boolean =
        BiometricManager.from(activity).canAuthenticate(AUTHENTICATORS) ==
            BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Mengembalikan false bila HP belum punya kunci layar atau biometrik. Nama JVM dibedakan agar
     * tidak bentrok dengan setter bawaan properti.
     */
    @JvmName("changeLock")
    fun setLock(on: Boolean): Boolean {
        if (on && !available()) return false
        lock = on
        prefs.edit().putBoolean("lock", on).apply()
        AppLock.enabled = on
        // Pengguna baru saja berada di dalam app, jadi tidak perlu langsung dikunci.
        if (on) AppLock.locked = false
        applyWindow()
        return true
    }

    @JvmName("changeSecure")
    fun setSecure(on: Boolean) {
        secure = on
        prefs.edit().putBoolean("secure", on).apply()
        applyWindow()
    }

    /**
     * FLAG_SECURE memblokir tangkapan layar dan pratinjau di aplikasi terbaru. Bila hanya kunci
     * yang aktif, pratinjau di aplikasi terbaru disembunyikan (Android 13 ke atas).
     */
    fun applyWindow() {
        val window = activity.window
        if (secure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            activity.setRecentsScreenshotEnabled(!(secure || lock))
        }
    }

    fun authenticate() {
        runCatching {
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    AppLock.locked = false
                }
            }
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.getString(R.string.lock_prompt_title))
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build()
            prompt.authenticate(info)
        }
    }
}
