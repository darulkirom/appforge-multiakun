package com.multiakun.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

class VaultTest {
    private val salt = Vault.newSalt()
    private val key = Vault.derive("kata sandi uji", salt, 1_000)
    private val text = "{\"acc_1\":[\"sessionKey=contoh; Secure\"]}"

    @Test
    fun pbkdf2MatchesKnownVector() {
        val expected = "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b"
        val actual = Vault.derive("password", "salt".toByteArray(), 1)
        assertEquals(expected, actual.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun roundTrip() {
        val vault = Vault.seal(text, key, salt)
        assertEquals(text, Vault.open(vault, key))
        assertArrayEquals(salt, Vault.saltOf(vault))
        assertFalse(String(Base64.getDecoder().decode(vault)).contains("sessionKey"))
    }

    @Test
    fun eachSealUsesNewIv() {
        assertNotEquals(Vault.seal(text, key, salt), Vault.seal(text, key, salt))
    }

    @Test
    fun wrongPassphraseFails() {
        val vault = Vault.seal(text, key, salt)
        val wrong = Vault.derive("kata sandi salah", salt, 1_000)
        assertThrows(Exception::class.java) { Vault.open(vault, wrong) }
    }

    @Test
    fun tamperedDataFails() {
        val data = Base64.getDecoder().decode(Vault.seal(text, key, salt))
        data[data.size - 1] = (data[data.size - 1].toInt() xor 1).toByte()
        val vault = Base64.getEncoder().encodeToString(data)
        assertThrows(Exception::class.java) { Vault.open(vault, key) }
    }
}
