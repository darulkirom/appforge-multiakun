package com.multiakun.sync

import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.multiakun.Account
import com.multiakun.AccountStore
import com.multiakun.R
import com.multiakun.ThemeMode
import com.multiakun.WebViewPool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

private const val MIN_PASSWORD = 8
private val ACCOUNT_ID = Regex("acc_\\d{1,20}")

/** Cakupan tingkat proses agar unggahan tidak batal saat activity dibuat ulang. */
private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
private val syncLock = Mutex()

private class Snapshot(
    val accounts: JSONArray,
    val sessions: JSONObject,
    val theme: String,
    val hasLogin: Boolean,
    /** Jumlah akun yang punya cookie login. */
    val logins: Int,
    val fingerprint: String,
)

class SyncController(
    private val context: Context,
    private val accounts: AccountStore,
    private val pool: WebViewPool,
    private val onRestored: () -> Unit,
) {
    private val store = SyncStore(context)

    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf<Failure?>(null)
        private set
    var lastSync by mutableLongStateOf(store.lastSync)
        private set
    var auto by mutableStateOf(store.auto)
        private set
    var autoFailed by mutableStateOf(store.autoFailed)
        private set
    var hasToken by mutableStateOf(store.token != null)
        private set
    var hasPassword by mutableStateOf(store.key != null)
        private set

    val url: String
        get() = store.url ?: context.getString(R.string.sync_default_url)

    fun reload() {
        lastSync = store.lastSync
        auto = store.auto
        autoFailed = store.autoFailed
        hasToken = store.token != null
        hasPassword = store.key != null
    }

    fun enableAuto(enabled: Boolean) {
        store.auto = enabled
        auto = enabled
    }

    fun forget() {
        store.clear()
        failure = null
        reload()
    }

    fun backup(url: String, token: String, password: String) = run {
        val api = api(url, token)
        val (key, salt) = if (password.isNotEmpty()) {
            if (password.length < MIN_PASSWORD) throw SyncException(Failure.PASSWORD_SHORT)
            val salt = Vault.newSalt()
            withContext(Dispatchers.Default) { Vault.derive(password, salt) } to salt
        } else {
            val key = store.key
            val salt = store.salt
            if (key == null || salt == null) throw SyncException(Failure.NEED_PASSWORD)
            key to salt
        }
        val snapshot = snapshot()
        // Perangkat tanpa akun yang masuk tidak boleh menimpa cadangan yang berisi.
        if (!snapshot.hasLogin) throw SyncException(Failure.NO_LOGIN)
        val id = try {
            upload(api.first, snapshot, key, salt, store.base)
        } catch (e: SyncException) {
            // Server punya cadangan yang belum dilihat HP ini. Setelah id terbarunya dicatat,
            // menekan Cadangkan sekali lagi akan menimpanya secara sadar.
            if (e.failure == Failure.STALE && e.latest > 0) store.base = e.latest
            throw e
        }
        remember(url, token, key, salt, snapshot.fingerprint, id, snapshot.logins)
        toast(R.string.sync_backup_done)
    }

    fun restore(url: String, token: String, password: String) = run {
        val api = api(url, token)
        val data = api.first.download()
        val vault = data.optString("vault")
        val salt = runCatching { Vault.saltOf(vault) }.getOrNull()
            ?: throw SyncException(Failure.BAD_DATA)
        val key = if (password.isNotEmpty()) {
            withContext(Dispatchers.Default) { Vault.derive(password, salt) }
        } else {
            store.key?.takeIf { store.salt?.contentEquals(salt) == true }
                ?: throw SyncException(Failure.NEED_PASSWORD)
        }
        val sessions = runCatching { JSONObject(Vault.open(vault, key)) }.getOrNull()
            ?: throw SyncException(Failure.WRONG_PASSWORD)
        val restored = parseAccounts(data.optJSONArray("accounts"))
        apply(restored, sessions, data.optString("theme"))
        val after = snapshot()
        remember(url, token, key, salt, after.fingerprint, data.optLong("id"), after.logins)
        toast(R.string.sync_restore_done)
        onRestored()
    }

    /** Dipanggil saat aplikasi ditinggalkan; hanya mengunggah bila ada perubahan. */
    fun autoBackup() {
        if (!store.auto || store.lastSync == 0L || busy) return
        val url = store.url ?: return
        val token = store.token ?: return
        val key = store.key ?: return
        val salt = store.salt ?: return
        val snapshot = runCatching { snapshot() }.getOrNull() ?: return
        if (!snapshot.hasLogin || snapshot.fingerprint == store.fingerprint) return
        // Akun yang masuk berkurang (mis. sesi kedaluwarsa): jangan menimpa cadangan yang lebih
        // lengkap. Cadangan manual tetap bisa dilakukan.
        if (snapshot.logins < store.logins) {
            store.autoFailed = true
            reload()
            return
        }
        syncScope.launch {
            syncLock.withLock {
                runCatching { upload(SyncApi(url, token), snapshot, key, salt, store.base) }
                    .onSuccess { id ->
                        store.base = id
                        store.logins = snapshot.logins
                        store.fingerprint = snapshot.fingerprint
                        store.lastSync = System.currentTimeMillis()
                        store.autoFailed = false
                    }
                    .onFailure { store.autoFailed = true }
                reload()
            }
        }
    }

    private fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        failure = null
        syncScope.launch {
            try {
                syncLock.withLock { block() }
            } catch (e: SyncException) {
                failure = e.failure
            } catch (e: Exception) {
                failure = Failure.BAD_DATA
            } finally {
                busy = false
                reload()
            }
        }
    }

    /** Isian kosong berarti memakai token yang tersimpan. */
    private fun api(url: String, token: String): Pair<SyncApi, String> {
        if (!url.startsWith("https://")) throw SyncException(Failure.URL)
        val value = token.ifEmpty { store.token.orEmpty() }
        if (value.isEmpty() || value.any { it.code !in 33..126 }) {
            throw SyncException(Failure.TOKEN)
        }
        return SyncApi(url, value) to value
    }

    private fun remember(
        url: String,
        token: String,
        key: ByteArray,
        salt: ByteArray,
        print: String,
        base: Long,
        logins: Int,
    ) {
        val value = token.ifEmpty { store.token.orEmpty() }
        store.url = url
        store.token = value
        store.key = key
        store.salt = salt
        store.fingerprint = print
        store.base = base
        store.logins = logins
        store.lastSync = System.currentTimeMillis()
        store.autoFailed = false
    }

    private fun snapshot(): Snapshot {
        val meta = JSONArray()
        val sessions = JSONObject()
        val theme = accounts.theme.name
        val identity = StringBuilder(theme)
        var logins = 0
        accounts.load().forEach { account ->
            val info = pool.info.get(account.id)
            meta.put(
                JSONObject()
                    .put("id", account.id)
                    .put("name", account.name)
                    .put("status", info.status.name)
                    .put("percent", info.percent)
                    .put("resetAt", info.resetAt),
            )
            val cookies = Sessions.capture(account.id)
            val login = Sessions.loginPart(cookies)
            if (login.isNotEmpty()) logins++
            sessions.put(account.id, JSONArray(cookies))
            // Persentase dan cookie lain sering berubah, jadi tidak memicu unggahan.
            identity.append(account.id).append(account.name)
                .append(info.status).append(info.resetAt).append(login)
        }
        return Snapshot(meta, sessions, theme, logins > 0, logins, hash(identity.toString()))
    }

    private suspend fun upload(
        api: SyncApi,
        snapshot: Snapshot,
        key: ByteArray,
        salt: ByteArray,
        base: Long,
    ): Long {
        val vault = withContext(Dispatchers.Default) {
            Vault.seal(snapshot.sessions.toString(), key, salt)
        }
        return api.upload(
            JSONObject()
                .put("device", Build.MODEL.take(100).ifEmpty { "Android" })
                .put("theme", snapshot.theme)
                .put("accounts", snapshot.accounts)
                .put("vault", vault)
                .put("baseId", base),
        )
    }

    private fun parseAccounts(array: JSONArray?): List<Account> {
        val list = (0 until (array?.length() ?: 0)).mapNotNull { index ->
            val item = array?.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id")
            val name = item.optString("name")
            if (ACCOUNT_ID.matches(id) && name.isNotBlank()) Account(id, name) else null
        }.distinctBy { it.id }
        if (list.isEmpty()) throw SyncException(Failure.BAD_DATA)
        return list
    }

    /** Akun lokal yang sudah masuk tetap dipertahankan; akun kosong diganti. */
    private suspend fun apply(restored: List<Account>, sessions: JSONObject, theme: String) {
        val ids = restored.map { it.id }.toSet()
        val kept = accounts.load().filter { it.id !in ids && Sessions.hasLogin(it.id) }
        pool.destroyAll()
        var success = true
        restored.forEach { account ->
            val array = sessions.optJSONArray(account.id) ?: JSONArray()
            val values = List(array.length()) { array.getString(it) }
            if (!Sessions.restore(account.id, values)) success = false
            accounts.setLastUrl(account.id, null)
        }
        accounts.pendingDelete = accounts.pendingDelete - ids
        val merged = restored + kept
        accounts.save(merged)
        if (merged.none { it.id == accounts.activeId }) accounts.activeId = merged.first().id
        runCatching { ThemeMode.valueOf(theme) }.onSuccess { accounts.theme = it }
        if (!success) toast(R.string.sync_partial)
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun toast(message: Int) =
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
}
