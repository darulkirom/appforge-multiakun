package com.multiakun.sync

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Enkripsi sesi login dengan kata sandi pengguna (PBKDF2 + AES-256-GCM).
 * Format: base64(versi 1 byte, salt 16 byte, iv 12 byte, ciphertext).
 */
object Vault {
    const val ITERATIONS = 600_000
    private const val VERSION: Byte = 1
    private const val SALT_SIZE = 16
    private const val IV_SIZE = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val HEADER = 1 + SALT_SIZE + IV_SIZE
    private val random = SecureRandom()

    fun newSalt(): ByteArray = ByteArray(SALT_SIZE).also(random::nextBytes)

    fun derive(passphrase: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun seal(plain: String, key: ByteArray, salt: ByteArray): String {
        require(salt.size == SALT_SIZE)
        val iv = ByteArray(IV_SIZE).also(random::nextBytes)
        val encrypted = cipher(Cipher.ENCRYPT_MODE, key, iv).doFinal(plain.toByteArray())
        return Base64.getEncoder().encodeToString(byteArrayOf(VERSION) + salt + iv + encrypted)
    }

    fun saltOf(vault: String): ByteArray = decode(vault).copyOfRange(1, 1 + SALT_SIZE)

    /** Melempar exception jika kunci salah atau data diubah. */
    fun open(vault: String, key: ByteArray): String {
        val data = decode(vault)
        val iv = data.copyOfRange(1 + SALT_SIZE, HEADER)
        return String(cipher(Cipher.DECRYPT_MODE, key, iv).doFinal(data, HEADER, data.size - HEADER))
    }

    private fun decode(vault: String): ByteArray {
        val data = Base64.getDecoder().decode(vault)
        require(data.size > HEADER && data[0] == VERSION) { "format vault tidak dikenal" }
        return data
    }

    private fun cipher(mode: Int, key: ByteArray, iv: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        }
}
