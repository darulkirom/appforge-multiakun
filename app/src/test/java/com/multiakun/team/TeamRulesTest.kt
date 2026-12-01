package com.multiakun.team

import com.multiakun.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamRulesTest {
    private fun task(id: Long, status: TaskStatus, account: String = "a") =
        Task(id, "team_1", account, "t$id", "isi", status, "", "")

    private val tasks = listOf(
        task(1, TaskStatus.DONE),
        task(2, TaskStatus.TODO, "b"),
        task(3, TaskStatus.DOING),
        task(4, TaskStatus.TODO),
    )

    @Test
    fun limitExpiresAfterReset() {
        assertTrue(TeamRules.isLimited(Status.LIMITED, 100, 99))
        assertFalse(TeamRules.isLimited(Status.LIMITED, 100, 100))
        assertTrue(TeamRules.isLimited(Status.LIMITED, 0, 100))
        assertTrue(TeamRules.isAvailable(Status.UNKNOWN, 0, 100))
        assertFalse(TeamRules.isAvailable(Status.LOGGED_OUT, 0, 100))
    }

    @Test
    fun unfinishedTasksComeFirst() {
        assertEquals(listOf(3L, 2L, 4L, 1L), TeamRules.sorted(tasks).map { it.id })
    }

    @Test
    fun nextSkipsUnavailableAndLastOpened() {
        assertEquals(4L, TeamRules.next(tasks, null) { it == "a" }?.id)
        assertEquals(3L, TeamRules.next(tasks, 4) { it == "a" }?.id)
        assertEquals(2L, TeamRules.next(tasks, null) { true }?.id)
        assertEquals(2L, TeamRules.next(tasks, 2) { it == "b" }?.id)
        assertNull(TeamRules.next(tasks, null) { false })
    }
}
