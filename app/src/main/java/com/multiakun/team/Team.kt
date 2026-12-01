package com.multiakun.team

import com.multiakun.Status

enum class TaskStatus { TODO, DOING, DONE }

data class Team(val id: String, val name: String, val lead: String, val members: List<String>)

data class Task(
    val id: Long,
    val teamId: String,
    val accountId: String,
    val title: String,
    val body: String,
    val status: TaskStatus,
    val result: String,
    val chatUrl: String,
)

data class Board(val teams: List<Team> = emptyList(), val tasks: List<Task> = emptyList())

object TeamRules {
    /** Limit tanpa jam reset dianggap masih berlaku sampai status diperbarui. */
    fun isLimited(status: Status, resetAt: Long, now: Long): Boolean =
        status == Status.LIMITED && (resetAt == 0L || now < resetAt)

    fun isAvailable(status: Status, resetAt: Long, now: Long): Boolean =
        status != Status.LOGGED_OUT && !isLimited(status, resetAt, now)

    /** Belum selesai paling atas, lalu belum dikerjakan, lalu selesai. */
    fun sorted(tasks: List<Task>): List<Task> = tasks.sortedWith(
        compareBy<Task> {
            when (it.status) {
                TaskStatus.DOING -> 0
                TaskStatus.TODO -> 1
                TaskStatus.DONE -> 2
            }
        }.thenBy { it.id },
    )

    /** Tugas berikutnya: anggota tersedia, utamakan yang belum dikerjakan. */
    fun next(tasks: List<Task>, last: Long?, available: (String) -> Boolean): Task? {
        val open = tasks.filter { it.status != TaskStatus.DONE && available(it.accountId) }
            .sortedWith(compareBy<Task> { it.status != TaskStatus.TODO }.thenBy { it.id })
        return open.firstOrNull { it.id != last } ?: open.firstOrNull()
    }
}
