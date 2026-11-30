package com.multiakun

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Account(val id: String, val name: String)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Menyimpan nama akun, ID profil, halaman terakhir, dan tema. Kata sandi dan token tidak disentuh. */
class AccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("accounts", Context.MODE_PRIVATE)

    fun load(): List<Account> = runCatching {
        val array = JSONArray(prefs.getString("list", "[]"))
        List(array.length()) {
            val item = array.getJSONObject(it)
            Account(item.getString("id"), item.getString("name"))
        }
    }.getOrDefault(emptyList())

    fun save(accounts: List<Account>) {
        val array = JSONArray()
        accounts.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name)) }
        prefs.edit().putString("list", array.toString()).apply()
    }

    var activeId: String?
        get() = prefs.getString("active", null)
        set(value) = prefs.edit().putString("active", value).apply()

    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(prefs.getString("theme", null)!!) }
            .getOrDefault(ThemeMode.SYSTEM)
        set(value) = prefs.edit().putString("theme", value.name).apply()

    fun lastUrl(id: String): String? = prefs.getString("url_$id", null)

    fun setLastUrl(id: String, url: String?) =
        prefs.edit().putString("url_$id", url).apply()

    /** Profil yang belum bisa dihapus karena masih termuat di memori. */
    var pendingDelete: Set<String>
        get() = prefs.getStringSet("pending", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("pending", value).apply()

    fun newId(): String = "acc_" + System.currentTimeMillis()
}
