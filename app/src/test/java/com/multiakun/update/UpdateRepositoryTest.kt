package com.multiakun.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateRepositoryTest {
    @Test
    fun codeOf_memakaiPatchSebagaiKode() {
        assertEquals(119L, UpdateRepository.codeOf("v1.4.19"))
        assertEquals(119L, UpdateRepository.codeOf("1.4.19"))
    }

    @Test
    fun codeOf_mengabaikanAkhiran() {
        assertEquals(120L, UpdateRepository.codeOf("v1.4.20-rc1"))
    }

    @Test
    fun codeOf_nullBilaBukanMajorMinorPatch() {
        assertNull(UpdateRepository.codeOf("latest"))
        assertNull(UpdateRepository.codeOf(""))
        assertNull(UpdateRepository.codeOf("v1.5"))
    }

    @Test
    fun parseNotes_hanyaButir() {
        val body = listOf("## Perubahan", "- Tema baru", "* Perbaikan kunci", "Teks biasa", "-tanpa spasi", "-")
            .joinToString("\n")
        assertEquals(listOf("Tema baru", "Perbaikan kunci"), UpdateRepository.parseNotes(body))
    }

    @Test
    fun parseNotes_dibatasiDuaPuluh() {
        val body = (1..30).joinToString("\n") { "- butir $it" }
        assertEquals(20, UpdateRepository.parseNotes(body).size)
    }
}
