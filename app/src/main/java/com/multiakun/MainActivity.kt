package com.multiakun

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import com.multiakun.net.Connectivity
import com.multiakun.ui.AppTheme
import com.multiakun.ui.MainScreen
import com.multiakun.ui.OfflineDialog
import com.multiakun.ui.SplashScreen
import com.multiakun.ui.UnsupportedScreen
import com.multiakun.ui.UpdateDialogs
import com.multiakun.update.AppState
import com.multiakun.update.UpdateController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@SuppressLint("RequiresFeature")
class MainActivity : ComponentActivity() {
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pool: WebViewPool? = null
    private var updates: UpdateController? = null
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
        val store = AccountStore(this)
        cleanPending(store)
        val views = WebViewPool(this, store, ::chooseFile) { generation.intValue++ }
        pool = views
        val updater = UpdateController(this, lifecycleScope)
        updates = updater
        val coldStart = savedInstanceState == null
        setContent {
            AppTheme {
                var splash by rememberSaveable { mutableStateOf(coldStart) }
                if (splash) {
                    SplashScreen { splash = false }
                } else {
                    MainScreen(
                        store = store,
                        pool = views,
                        updates = updater,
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
                        OfflineDialog(retrying, ::retry)
                    }
                }
            }
        }
        watchConnection()
    }

    /** Memeriksa internet berkala selama app tampil. */
    private fun watchConnection() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var failures = 0
                while (true) {
                    if (Connectivity.isOnline()) {
                        failures = 0
                        onOnline()
                        delay(ONLINE_INTERVAL_MS)
                    } else {
                        // Dua kegagalan berturut-turut agar dialog tidak berkedip.
                        if (++failures >= 2) online = false
                        delay(OFFLINE_INTERVAL_MS)
                    }
                }
            }
        }
    }

    private fun onOnline() {
        if (!online) {
            online = true
            pool?.reloadFailed()
        }
        updates?.autoCheck()
    }

    private fun retry() {
        lifecycleScope.launch {
            retrying = true
            if (Connectivity.isOnline()) onOnline()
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
        super.onStop()
    }

    override fun onDestroy() {
        pool?.destroyAll()
        super.onDestroy()
    }

    private companion object {
        const val ONLINE_INTERVAL_MS = 15_000L
        const val OFFLINE_INTERVAL_MS = 3_000L
    }
}
