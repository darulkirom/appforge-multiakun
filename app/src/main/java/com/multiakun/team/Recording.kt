package com.multiakun.team

const val MAX_RESULT = 100_000

enum class Capture { ADDED, IGNORED, FULL }

/** Hasil yang sedang dikumpulkan untuk satu tugas dari salinan pengguna. */
data class Recording(
    val taskId: Long,
    val accountId: String,
    val title: String,
    /** Teks tugas yang disalin aplikasi sendiri; tidak ikut dicatat. */
    val prompt: String,
    val result: String,
    val history: List<String> = emptyList(),
) {
    /** Salinan baru ditambahkan di bawah; salinan yang sudah tercatat diabaikan. */
    fun add(piece: String): Pair<Recording, Capture> {
        val text = piece.trim()
        if (text.isEmpty() || text == prompt.trim() || result.contains(text)) {
            return this to Capture.IGNORED
        }
        val next = if (result.isBlank()) text else "$result\n\n$text"
        if (next.length > MAX_RESULT) return this to Capture.FULL
        return copy(result = next, history = history + result) to Capture.ADDED
    }

    /** Batalkan salinan terakhir; null bila tidak ada yang bisa dibatalkan. */
    fun undo(): Recording? = history.lastOrNull()?.let {
        copy(result = it, history = history.dropLast(1))
    }
}
