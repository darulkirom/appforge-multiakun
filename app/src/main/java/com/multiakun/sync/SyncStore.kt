package com.multiakun.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val ALIAS = "multiakun_sync"
private const val IV_SIZE = 12

/** Pengaturan sinkronisasi. Token dan kunci enkripsi dilindungi Android Keystore. */
class SyncStore(context: Context) {
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)

    var url: String?
        get() = prefs.getString("url", null)
        set(value) = prefs.edit().putString("url", value).apply()

    var token: String?
        get() = reveal("token")?.let { String(it) }
        set(value) = hide("token", value?.toByteArray())

    var key: ByteArray?
        get() = reveal("key")
        set(value) = hide("key", value)

    var salt: ByteArray?
        get() = prefs.getString("salt", null)?.let { Base64.getDecoder().decode(it) }
        set(value) = prefs.edit()
            .putString("salt", value?.let { Base64.getEncoder().encodeToString(it) }).apply()

    var auto: Boolean
        get() = prefs.getBoolean("auto", false)
        set(value) = prefs.edit().putBoolean("auto", value).apply()

    /** Waktu cadangan atau pemulihan terakhir yang berhasil; 0 berarti belum pernah. */
    var lastSync: Long
        get() = prefs.getLong("last", 0)
        set(value) = prefs.edit().putLong("last", value).apply()

    var fingerprint: String?
        get() = prefs.getString("fingerprint", null)
        set(value) = prefs.edit().putString("fingerprint", value).apply()

    var autoFailed: Boolean
        get() = prefs.getBoolean("auto_failed", false)
        set(value) = prefs.edit().putBoolean("auto_failed", value).apply()

    /** Id cadangan di server yang terakhir dilihat HP ini; 0 berarti belum ada. */
    var base: Long
        get() = prefs.getLong("base", 0)
        set(value) = prefs.edit().putLong("base", value).apply()

    /** Jumlah akun yang sudah masuk saat cadangan atau pemulihan terakhir yang berhasil. */
    var logins: Int
        get() = prefs.getInt("logins", 0)
        set(value) = prefs.edit().putInt("logins", value).apply()

    fun clear() = prefs.edit().clear().apply()

    private fun hide(name: String, value: ByteArray?) {
        val stored = value?.let {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, deviceKey())
            Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(it))
        }
        prefs.edit().putString(name, stored).apply()
    }

    private fun reveal(name: String): ByteArray? = runCatching {
        val data = Base64.getDecoder().decode(prefs.getString(name, null)!!)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deviceKey(), GCMParameterSpec(128, data, 0, IV_SIZE))
        cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE)
    }.getOrNull()

    private fun deviceKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }
}
