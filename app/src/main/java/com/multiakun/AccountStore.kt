package com.multiakun

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Account(val id: String, val name: String)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Palet aksen manual; nilai adalah hue (derajat) untuk membangun skema warna. */
enum class Palette(val hue: Float) {
    VIOLET(262f),
    BLUE(215f),
    TEAL(175f),
    GREEN(125f),
    ORANGE(28f),
    ROSE(340f),
}

/** Pengaturan tampilan di luar mode terang/gelap. Berlaku langsung tanpa memuat ulang activity. */
data class ThemeSettings(
    val dynamic: Boolean = true,
    val palette: Palette = Palette.VIOLET,
    val amoled: Boolean = false,
)

/** Menyimpan nama akun, ID profil, halaman terakhir, dan tema. Kata sandi dan token tidak disentuh. */
class AccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("accounts", Context.MODE_PRIVATE)

    /**
     * Entri yang rusak dilewati. Jika seluruh daftar tidak terbaca atau kosong, dipakai salinan
     * daftar sebelumnya, supaya pemanggil tidak menggantinya dengan satu akun kosong lalu menimpanya.
     */
    fun load(): List<Account> =
        parse(prefs.getString(LIST, null))?.takeIf { it.isNotEmpty() }
            ?: parse(prefs.getString(BACKUP, null)).orEmpty()

    fun save(accounts: List<Account>) {
        val array = JSONArray()
        accounts.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name)) }
        val previous = prefs.getString(LIST, null)
        prefs.edit().apply {
            // Daftar sebelumnya disimpan sebagai salinan bila sah dan tidak kosong.
            if (parse(previous)?.isNotEmpty() == true) putString(BACKUP, previous)
            putString(LIST, array.toString())
        }.apply()
    }

    private fun parse(raw: String?): List<Account>? {
        val text = raw ?: return null
        return runCatching {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id")
                val name = item.optString("name")
                if (id.isNotEmpty() && name.isNotEmpty()) Account(id, name) else null
            }
        }.getOrNull()
    }

    var activeId: String?
        get() = prefs.getString("active", null)
        set(value) = prefs.edit().putString("active", value).apply()

    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(prefs.getString("theme", null)!!) }
            .getOrDefault(ThemeMode.SYSTEM)
        set(value) = prefs.edit().putString("theme", value.name).apply()

    var themeSettings: ThemeSettings
        get() = ThemeSettings(
            dynamic = prefs.getBoolean("theme_dynamic", true),
            palette = runCatching { Palette.valueOf(prefs.getString("theme_palette", null)!!) }
                .getOrDefault(Palette.VIOLET),
            amoled = prefs.getBoolean("theme_amoled", false),
        )
        set(value) = prefs.edit()
            .putBoolean("theme_dynamic", value.dynamic)
            .putString("theme_palette", value.palette.name)
            .putBoolean("theme_amoled", value.amoled)
            .apply()

    fun lastUrl(id: String): String? = prefs.getString("url_$id", null)

    fun setLastUrl(id: String, url: String?) =
        prefs.edit().putString("url_$id", url).apply()

    /** Profil yang belum bisa dihapus karena masih termuat di memori. */
    var pendingDelete: Set<String>
        get() = prefs.getStringSet("pending", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("pending", value).apply()

    fun newId(): String = "acc_" + System.currentTimeMillis()

    private companion object {
        const val LIST = "list"
        const val BACKUP = "list_bak"
    }
}
