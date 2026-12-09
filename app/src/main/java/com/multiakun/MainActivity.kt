package com.multiakun

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import com.multiakun.net.ConnectionMonitor
import com.multiakun.net.Connectivity
import com.multiakun.security.AppLock
import com.multiakun.security.LocalSecurity
import com.multiakun.security.SecurityController
import com.multiakun.sync.SyncController
import com.multiakun.ui.AppTheme
import com.multiakun.ui.LockScreen
import com.multiakun.ui.MainScreen
import com.multiakun.ui.OfflineDialog
import com.multiakun.ui.SplashScreen
import com.multiakun.ui.UnsupportedScreen
import com.multiakun.ui.UpdateDialogs
import com.multiakun.update.AppState
import com.multiakun.update.UpdateController
import kotlinx.coroutines.launch

// Tingkat onTrimMemory yang berarti memori sistem sempit (konstanta ComponentCallbacks2 sudah
// usang sejak API 34, nilainya tetap).
private const val TRIM_RUNNING_LOW = 10
private const val TRIM_RUNNING_CRITICAL = 15
private const val TRIM_BACKGROUND = 40

@SuppressLint("RequiresFeature")
class MainActivity : FragmentActivity() {
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pool: WebViewPool? = null
    private var updates: UpdateController? = null
    private var sync: SyncController? = null
    private var security: SecurityController? = null
    private val generation = mutableIntStateOf(0)
    private var online by mutableStateOf(true)
    private var retrying by mutableStateOf(false)

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            val clip = data?.clipData
            val uris = if (result.resultCode == RESULT_OK && clip != null) {
                Array(clip.itemCount) { clip.getItemAt(it).uri }
            } else {
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
            }
            fileCallback?.onReceiveValue(uris)
            fileCallback = null
        }

    /**
     * Memaksa mode terang/gelap pada konteks activity. WebView membaca tema konteks ini
     * untuk menentukan prefers-color-scheme, jadi halaman ikut berubah.
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        val night = when (AccountStore(newBase).theme) {
            ThemeMode.SYSTEM -> return
            ThemeMode.LIGHT -> Configuration.UI_MODE_NIGHT_NO
            ThemeMode.DARK -> Configuration.UI_MODE_NIGHT_YES
        }
        applyOverrideConfiguration(
            Configuration().apply {
                fontScale = 0f // 0 = jangan timpa ukuran font sistem
                uiMode = night
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            setContent { AppTheme { UnsupportedScreen() } }
            return
        }
        val guard = SecurityController(this)
        security = guard
        // Kunci layar sudah dihapus: jangan mengunci pengguna di luar aplikasi.
        if (guard.lock && !guard.available()) guard.setLock(false)
        AppLock.enabled = guard.lock
        guard.applyWindow()
        val store = AccountStore(this)
        cleanPending(store)
        val views = WebViewPool(this, store, ::chooseFile) { generation.intValue++ }
        pool = views
        val updater = UpdateController(this, lifecycleScope)
        updates = updater
        val syncer = SyncController(this, store, views, ::recreate)
        sync = syncer
        val monitor = ConnectionMonitor(this)
        val coldStart = savedInstanceState == null
        val startId = activeAccountId(store)
        setContent {
            AppTheme {
                var splash by rememberSaveable { mutableStateOf(coldStart) }
                CompositionLocalProvider(LocalSecurity provides guard) {
                    if (AppLock.enabled && AppLock.locked) {
                        LockScreen(onAuthenticate = guard::authenticate)
                    } else if (splash) {
                        SplashScreen(
                            // Halaman akun aktif dimuat selama splash tampil.
                            loadProgress = { views.get(startId).progress },
                            offline = !online,
                        ) { splash = false }
                    } else {
                        MainScreen(
                            store = store,
                            pool = views,
                            updates = updater,
                            sync = syncer,
                            generation = generation.intValue,
                            onThemeChange = { mode ->
                                if (mode != store.theme) {
                                    store.theme = mode
                                    recreate()
                                }
                            },
                            onExit = ::finishToBackground,
                        )
                        if (online) {
                            UpdateDialogs(updater)
                        } else {
                            OfflineDialog(retrying) { retry(monitor) }
                        }
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                monitor.run { connected -> if (connected) onOnline() else online = false }
            }
        }
    }

    /** Pastikan ada akun aktif sebelum splash mulai memuat halamannya. */
    private fun activeAccountId(store: AccountStore): String {
        val accounts = store.load().ifEmpty {
            listOf(Account(store.newId(), getString(R.string.default_account, 1)))
                .also(store::save)
        }
        val id = accounts.firstOrNull { it.id == store.activeId }?.id ?: accounts.first().id
        store.activeId = id
        return id
    }

    private fun onOnline() {
        if (!online) {
            online = true
            pool?.reloadFailed()
        }
        updates?.autoCheck()
    }

    private fun retry(monitor: ConnectionMonitor) {
        lifecycleScope.launch {
            retrying = true
            if (Connectivity.isOnline()) onOnline()
            monitor.checkNow()
            retrying = false
        }
    }

    /** Dijalankan sebelum WebView mana pun dibuat, jadi profil belum termuat. */
    private fun cleanPending(store: AccountStore) {
        store.pendingDelete = store.pendingDelete.filterNot { id ->
            runCatching { ProfileStore.getInstance().deleteProfile(id) }.isSuccess
        }.toSet()
    }

    private fun chooseFile(callback: ValueCallback<Array<Uri>>, multiple: Boolean) {
        fileCallback?.onReceiveValue(null)
        fileCallback = callback
        val intent = Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        runCatching { filePicker.launch(intent) }.onFailure {
            fileCallback?.onReceiveValue(null)
            fileCallback = null
        }
    }

    private fun finishToBackground() {
        moveTaskToBack(true)
    }

    override fun onStart() {
        super.onStart()
        AppState.visible = true
        // Batas longgar (setelah dari tab browser) hanya berlaku untuk satu kali kembali.
        val grace = AppLock.graceMs
        AppLock.graceMs = AppLock.GRACE_MS
        val guard = security ?: return
        if (!AppLock.enabled) return
        if (!guard.available()) {
            guard.setLock(false)
        } else if (!AppLock.locked && AppLock.leftAt > 0 &&
            SystemClock.elapsedRealtime() - AppLock.leftAt > grace
        ) {
            AppLock.locked = true
        }
    }

    override fun onResume() {
        super.onResume()
        updates?.reload()
    }

    override fun onPause() {
        pool?.flush()
        super.onPause()
    }

    override fun onStop() {
        AppState.visible = false
        // Dibuat ulang karena konfigurasi (mis. ganti tema) bukan meninggalkan app.
        if (!isChangingConfigurations) AppLock.leftAt = SystemClock.elapsedRealtime()
        sync?.autoBackup()
        super.onStop()
    }

    /**
     * Memori sistem sempit: sisakan hanya WebView akun yang tampil. Tingkat UI_HIDDEN (20) sengaja
     * tidak termasuk, supaya akun lain yang sedang membalas tidak terputus saat pengguna sebentar
     * membuka aplikasi lain.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val tight = level == TRIM_RUNNING_LOW || level == TRIM_RUNNING_CRITICAL ||
            level >= TRIM_BACKGROUND
        if (tight) pool?.trim(force = true)
    }

    override fun onDestroy() {
        pool?.destroyAll()
        super.onDestroy()
    }
}
