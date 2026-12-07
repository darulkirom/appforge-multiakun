package com.multiakun.update

import org.junit.Assert.assertEquals
import org.junit.Test

class ParseNotesTest {
    @Test
    fun takesOnlyBulletLines() {
        val body = "## Yang berubah\n- Tema baru\n* Perbaikan bug\n\n**Full Changelog**: https://x\n-bukan butir"
        assertEquals(listOf("Tema baru", "Perbaikan bug"), UpdateRepository.parseNotes(body))
    }

    @Test
    fun emptyBodyGivesNoNotes() {
        assertEquals(emptyList<String>(), UpdateRepository.parseNotes(""))
    }

    @Test
    fun limitsToTwentyItems() {
        val body = (1..30).joinToString("\n") { "- butir $it" }
        assertEquals(20, UpdateRepository.parseNotes(body).size)
    }
}
