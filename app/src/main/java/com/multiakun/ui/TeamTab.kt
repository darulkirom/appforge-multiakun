package com.multiakun.ui

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multiakun.Account
import com.multiakun.AccountInfo
import com.multiakun.R
import com.multiakun.Status
import com.multiakun.sync.Failure
import com.multiakun.team.Task
import com.multiakun.team.TaskStatus
import com.multiakun.team.Team
import com.multiakun.team.TeamController
import com.multiakun.team.TeamRules
import kotlinx.coroutines.launch
import java.util.Date

private sealed interface TeamDialog {
    data class EditTeam(val team: Team?) : TeamDialog
    data class DeleteTeam(val team: Team) : TeamDialog
    data class EditTask(val team: Team, val task: Task?) : TeamDialog
    data class Result(val task: Task) : TeamDialog
    data class Move(val task: Task) : TeamDialog
    data class Limited(val task: Task, val fresh: Boolean) : TeamDialog
}

private enum class TaskFilter(val label: Int) {
    ALL(R.string.ux_filter_all),
    OPEN(R.string.ux_filter_open),
    DONE(R.string.ux_filter_done),
    ;

    fun matches(task: Task): Boolean = when (this) {
        ALL -> true
        OPEN -> task.status != TaskStatus.DONE
        DONE -> task.status == TaskStatus.DONE
    }
}

@Composable
fun TeamTab(
    modifier: Modifier,
    team: TeamController,
    accounts: List<Account>,
    info: (String) -> AccountInfo,
    snackbar: SnackbarHostState,
    onOpen: (accountId: String, url: String, text: String, onDone: () -> Unit) -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // null = tim pertama terbuka; teks kosong = semua tertutup.
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf(TaskFilter.ALL) }
    var dialog by remember { mutableStateOf<TeamDialog?>(null) }
    // Tugas yang disembunyikan sambil menunggu batas waktu urungkan.
    var hidden by remember { mutableStateOf(setOf<Long>()) }
    val board = team.board
    val newUrl = stringResource(R.string.new_chat_url)
    val unknown = stringResource(R.string.team_unknown_account)
    val nameOf = { id: String -> accounts.firstOrNull { it.id == id }?.name ?: unknown }
    val exists = { id: String -> accounts.any { it.id == id } }
    val available = { id: String ->
        val state = info(id)
        exists(id) && TeamRules.isAvailable(state.status, state.resetAt, System.currentTimeMillis())
    }
    val statusOf: @Composable (String) -> String = { id -> memberStatus(exists(id), info(id)) }

    fun notify(message: Int) {
        scope.launch {
            snackbar.showSnackbar(context.getString(message), duration = SnackbarDuration.Long)
        }
    }

    /** Hapus dengan kesempatan urungkan. Tanpa urungkan (atau bila layar ditinggalkan), terhapus. */
    fun removeTask(task: Task) {
        hidden = hidden + task.id
        scope.launch {
            var undone = false
            try {
                undone = snackbar.showSnackbar(
                    message = context.getString(R.string.ux_task_deleted, task.title),
                    actionLabel = context.getString(R.string.ux_undo),
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                ) == SnackbarResult.ActionPerformed
            } finally {
                if (undone) hidden = hidden - task.id else team.deleteTask(task.id)
            }
        }
    }

    fun open(task: Task, fresh: Boolean) {
        val isNew = fresh || task.chatUrl.isEmpty()
        val url = if (isNew) newUrl else task.chatUrl
        val text = if (isNew) {
            task.body
        } else {
            context.getString(R.string.team_continue_prompt, task.title)
        }
        team.lastOpened = task.id
        val changes = buildList {
            if (task.status == TaskStatus.TODO) add("status" to TaskStatus.DOING.name)
            if (isNew && task.chatUrl.isNotEmpty()) add("chatUrl" to "")
        }
        if (changes.isNotEmpty()) team.updateTask(task.id, *changes.toTypedArray())
        onOpen(task.accountId, url, text) {
            if (isNew) team.awaitChatLink(task.accountId, task.id)
        }
    }

    fun start(task: Task, fresh: Boolean = false) {
        val state = info(task.accountId)
        val limited = TeamRules.isLimited(state.status, state.resetAt, System.currentTimeMillis())
        when {
            !exists(task.accountId) -> dialog = TeamDialog.Move(task)
            limited -> dialog = TeamDialog.Limited(task, fresh)
            else -> open(task, fresh)
        }
    }

    fun combine(current: Team, tasks: List<Task>) {
        val finished = tasks.filter { it.result.isNotBlank() }.sortedBy { it.id }
        if (finished.isEmpty()) {
            notify(R.string.team_no_result)
            return
        }
        if (!exists(current.lead)) {
            notify(R.string.team_unknown_account)
            return
        }
        val text = buildString {
            append(context.getString(R.string.team_combine_header, current.name))
            finished.forEach {
                append("\n\n")
                append(
                    context.getString(
                        R.string.team_combine_item,
                        it.title,
                        nameOf(it.accountId),
                        it.result,
                    ),
                )
            }
        }
        onOpen(current.lead, newUrl, text) {}
    }

    LazyColumn(modifier) {
        item(key = "header", contentType = "header") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { dialog = TeamDialog.EditTeam(null) },
                    enabled = team.configured,
                ) { Text(stringResource(R.string.team_new)) }
                Box(Modifier.weight(1f))
                IconButton(onClick = { team.refresh() }) {
                    Icon(Icons.Default.Refresh, stringResource(R.string.team_refresh))
                }
            }
            if (team.pending > 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!team.configured) {
                Note(R.string.team_need_sync)
                TextButton(onClick = onSettings, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(stringResource(R.string.team_open_settings))
                }
            }
            team.failure?.let {
                Row(
                    Modifier.padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(
                            when (it) {
                                Failure.TOKEN -> R.string.sync_error_token
                                Failure.NETWORK -> R.string.sync_error_network
                                else -> R.string.sync_error_server
                            },
                        ),
                        Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { team.refresh() }) {
                        Text(stringResource(R.string.offline_retry))
                    }
                }
            }
            if (team.configured && board.teams.isEmpty() && team.pending == 0) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.team_empty),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.ux_team_empty_hint),
                        Modifier.padding(top = 4.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = { dialog = TeamDialog.EditTeam(null) },
                        modifier = Modifier.padding(top = 16.dp),
                    ) { Text(stringResource(R.string.team_new)) }
                }
            }
        }
        board.teams.forEach { current ->
            val open = expanded == current.id ||
                (expanded == null && current.id == board.teams.first().id)
            val tasks = TeamRules.sorted(
                board.tasks.filter { it.teamId == current.id && it.id !in hidden },
            )
            val shown = tasks.filter { filter.matches(it) }
            item(key = current.id, contentType = "team") {
                val ready = current.members.count { available(it) }
                ListItem(
                    modifier = Modifier.clickable { expanded = if (open) "" else current.id },
                    headlineContent = {
                        Text(current.name, style = MaterialTheme.typography.titleLarge)
                    },
                    supportingContent = {
                        Text(
                            stringResource(
                                R.string.team_summary,
                                nameOf(current.lead),
                                ready,
                                current.members.size - ready,
                                tasks.count { it.status != TaskStatus.DONE },
                            ),
                        )
                    },
                    trailingContent = {
                        Menu(
                            listOf(
                                R.string.team_edit to { dialog = TeamDialog.EditTeam(current) },
                                R.string.team_delete to {
                                    dialog = TeamDialog.DeleteTeam(current)
                                },
                            ),
                        )
                    },
                )
                if (open) {
                    Column(
                        Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        current.members.forEach { id ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    nameOf(id),
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (exists(id)) StatusChip(info(id))
                            }
                        }
                    }
                    Row(
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(onClick = { dialog = TeamDialog.EditTask(current, null) }) {
                            Text(stringResource(R.string.team_new_task))
                        }
                        OutlinedButton(
                            onClick = {
                                val next = TeamRules.next(tasks, team.lastOpened, available)
                                if (next == null) notify(R.string.team_no_next) else start(next)
                            },
                        ) { Text(stringResource(R.string.team_next)) }
                        OutlinedButton(onClick = { combine(current, tasks) }) {
                            Text(stringResource(R.string.team_combine))
                        }
                    }
                    Row(
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TaskFilter.entries.forEach { option ->
                            FilterChip(
                                selected = filter == option,
                                onClick = { filter = option },
                                label = { Text(stringResource(option.label)) },
                            )
                        }
                    }
                    if (shown.isEmpty()) Note(R.string.ux_no_tasks)
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))
            }
            if (open) {
                items(shown, key = { it.id }, contentType = { "task" }) { task ->
                    TaskCard(
                        task = task,
                        member = stringResource(
                            R.string.team_member_line,
                            nameOf(task.accountId),
                            statusOf(task.accountId),
                        ),
                        onStart = { start(task) },
                        onResult = { dialog = TeamDialog.Result(task) },
                        menu = listOf(
                            if (task.status == TaskStatus.DONE) {
                                R.string.team_reopen to {
                                    team.updateTask(task.id, "status" to TaskStatus.DOING.name)
                                }
                            } else {
                                R.string.team_mark_done to {
                                    team.updateTask(task.id, "status" to TaskStatus.DONE.name)
                                }
                            },
                            R.string.team_new_chat to { start(task, fresh = true) },
                            R.string.team_move to { dialog = TeamDialog.Move(task) },
                            R.string.team_edit_task to {
                                dialog = TeamDialog.EditTask(current, task)
                            },
                            R.string.team_delete_task to { removeTask(task) },
                        ),
                    )
                }
            }
        }
    }

    val close = { dialog = null }
    fun teamOf(task: Task) = board.teams.firstOrNull { it.id == task.teamId }
    when (val shownDialog = dialog) {
        null -> Unit
        is TeamDialog.EditTeam -> TeamEditor(
            team = shownDialog.team,
            accounts = accounts,
            unknown = unknown,
            onSave = {
                close()
                expanded = it.id
                team.saveTeam(it)
            },
            onDismiss = close,
        )
        is TeamDialog.DeleteTeam -> ConfirmDialog(
            message = stringResource(R.string.team_delete_confirm, shownDialog.team.name),
            onConfirm = {
                close()
                team.deleteTeam(shownDialog.team.id)
            },
            onDismiss = close,
        )
        is TeamDialog.EditTask -> TaskEditor(
            task = shownDialog.task,
            members = shownDialog.team.members.filter { exists(it) }.map { it to nameOf(it) },
            onSave = { accountId, title, body ->
                close()
                val task = shownDialog.task
                if (task == null) {
                    team.createTask(shownDialog.team.id, accountId, title, body)
                } else {
                    val changes = buildList {
                        add("title" to title)
                        add("body" to body)
                        if (accountId != task.accountId) {
                            add("accountId" to accountId)
                            add("chatUrl" to "")
                        }
                    }
                    team.updateTask(task.id, *changes.toTypedArray())
                }
            },
            onDismiss = close,
        )
        is TeamDialog.Result -> ResultDialog(
            task = shownDialog.task,
            onSave = { result, done ->
                close()
                val changes = buildList {
                    add("result" to result)
                    if (done) add("status" to TaskStatus.DONE.name)
                }
                team.updateTask(shownDialog.task.id, *changes.toTypedArray())
            },
            onDismiss = close,
        )
        is TeamDialog.Move -> MemberPicker(
            members = teamOf(shownDialog.task)?.members.orEmpty()
                .filter { it != shownDialog.task.accountId && exists(it) }
                .map { Triple(it, nameOf(it), statusOf(it)) },
            onPick = {
                close()
                team.updateTask(shownDialog.task.id, "accountId" to it, "chatUrl" to "")
            },
            onDismiss = close,
        )
        is TeamDialog.Limited -> LimitedDialog(
            message = stringResource(
                R.string.team_limited_message,
                nameOf(shownDialog.task.accountId),
                statusOf(shownDialog.task.accountId),
            ),
            onMove = { dialog = TeamDialog.Move(shownDialog.task) },
            onOpen = {
                close()
                open(shownDialog.task, shownDialog.fresh)
            },
            onDismiss = close,
        )
    }
}

@Composable
private fun TaskCard(
    task: Task,
    member: String,
    onStart: () -> Unit,
    onResult: () -> Unit,
    menu: List<Pair<Int, () -> Unit>>,
) {
    Card(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.title,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                Menu(menu)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TaskStatusChip(task.status)
                Spacer(Modifier.width(8.dp))
                Text(
                    member,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (task.status != TaskStatus.DONE) {
                    Button(onClick = onStart) {
                        Text(
                            stringResource(
                                if (task.status == TaskStatus.TODO) {
                                    R.string.team_start
                                } else {
                                    R.string.team_continue
                                },
                            ),
                        )
                    }
                }
                OutlinedButton(onClick = onResult) {
                    Text(
                        stringResource(
                            if (task.result.isEmpty()) {
                                R.string.team_result
                            } else {
                                R.string.team_result_filled
                            },
                        ),
                    )
                }
            }
        }
    }
}

/** Status tugas. Sedang dikerjakan memakai warna tersier, bukan warna kesalahan. */
@Composable
private fun TaskStatusChip(status: TaskStatus) {
    val scheme = MaterialTheme.colorScheme
    val (label, container, content) = when (status) {
        TaskStatus.TODO -> Triple(
            R.string.team_status_todo,
            scheme.surfaceVariant,
            scheme.onSurfaceVariant,
        )
        TaskStatus.DOING -> Triple(
            R.string.team_status_doing,
            scheme.tertiaryContainer,
            scheme.onTertiaryContainer,
        )
        TaskStatus.DONE -> Triple(
            R.string.team_status_done,
            scheme.primaryContainer,
            scheme.onPrimaryContainer,
        )
    }
    Surface(shape = RoundedCornerShape(8.dp), color = container, contentColor = content) {
        Text(
            stringResource(label),
            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun Menu(entries: List<Pair<Int, () -> Unit>>) {
    var shown by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { shown = true }) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.team_menu))
        }
        DropdownMenu(expanded = shown, onDismissRequest = { shown = false }) {
            entries.forEach { (label, action) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        shown = false
                        action()
                    },
                )
            }
        }
    }
}

@Composable
private fun Note(text: Int) {
    Text(
        stringResource(text),
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun memberStatus(exists: Boolean, info: AccountInfo): String {
    val limited = TeamRules.isLimited(info.status, info.resetAt, System.currentTimeMillis())
    return when {
        !exists -> stringResource(R.string.team_unknown_account)
        limited && info.resetAt > 0 -> stringResource(
            R.string.team_state_limited_until,
            DateFormat.format("HH:mm", Date(info.resetAt)).toString(),
        )
        limited -> stringResource(R.string.team_state_limited)
        info.status == Status.LOGGED_OUT -> stringResource(R.string.team_state_logged_out)
        info.status == Status.UNKNOWN -> stringResource(R.string.team_state_unknown)
        else -> stringResource(R.string.team_state_available)
    }
}
