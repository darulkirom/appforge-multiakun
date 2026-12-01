package com.multiakun.team

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingTest {
    private val start = Recording(1, "acc_1", "UI", "isi tugas", "")

    @Test
    fun copiesAreAppended() {
        val (first, one) = start.add("  satu  ")
        val (second, two) = first.add("dua")
        assertEquals(Capture.ADDED, one)
        assertEquals(Capture.ADDED, two)
        assertEquals("satu\n\ndua", second.result)
    }

    @Test
    fun promptEmptyAndDuplicatesAreIgnored() {
        assertEquals(Capture.IGNORED, start.add("isi tugas\n").second)
        assertEquals(Capture.IGNORED, start.add("   ").second)
        val first = start.add("satu").first
        assertEquals(Capture.IGNORED, first.add("satu").second)
        assertEquals("satu", first.result)
    }

    @Test
    fun undoRestoresPreviousResult() {
        val second = start.add("satu").first.add("dua").first
        val back = second.undo()!!
        assertEquals("satu", back.result)
        assertEquals("", back.undo()!!.result)
        assertNull(start.undo())
        assertEquals(Capture.ADDED, back.add("dua").second)
    }

    @Test
    fun tooLongIsRejected() {
        val (next, outcome) = start.add("a".repeat(MAX_RESULT + 1))
        assertEquals(Capture.FULL, outcome)
        assertEquals("", next.result)
    }
}
