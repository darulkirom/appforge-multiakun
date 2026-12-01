package com.multiakun.ui

import android.content.ClipboardManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.multiakun.Account
import com.multiakun.R
import com.multiakun.team.Task
import com.multiakun.team.Team

private const val MAX_NAME = 60
private const val MAX_TITLE = 120
private const val MAX_BODY = 20_000
private const val MAX_RESULT = 100_000

/** Nama tim, anggota (centang), dan akun utama (bulatan). */
@Composable
fun TeamEditor(
    team: Team?,
    accounts: List<Account>,
    unknown: String,
    onSave: (Team) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(team?.name.orEmpty()) }
    var members by remember { mutableStateOf(team?.members?.toSet().orEmpty()) }
    var lead by remember { mutableStateOf(team?.lead) }
    // Anggota lama yang tidak ada di HP ini tetap tampil agar bisa dikeluarkan.
    val rows = accounts.map { it.id to it.name } +
        team?.members.orEmpty()
            .filter { id -> accounts.none { it.id == id } }
            .map { it to unknown }
    val chosen = lead?.takeIf { it in members } ?: members.firstOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (team == null) R.string.team_new else R.string.team_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_NAME) },
                    label = { Text(stringResource(R.string.team_name)) },
                    singleLine = true,
                )
                Text(stringResource(R.string.team_members_hint))
                Column(
                    Modifier
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    rows.forEach { (id, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = id in members,
                                onCheckedChange = { members = if (it) members + id else members - id },
                            )
                            Text(label, Modifier.weight(1f))
                            RadioButton(
                                selected = id == chosen,
                                onClick = { lead = id },
                                enabled = id in members,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && chosen != null,
                onClick = {
                    val id = team?.id ?: "team_${System.currentTimeMillis()}"
                    val ordered = rows.map { it.first }.filter { it in members }
                    onSave(Team(id, name.trim(), chosen!!, ordered))
                },
            ) { Text(stringResource(R.string.team_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
fun TaskEditor(
    task: Task?,
    members: List<Pair<String, String>>,
    onSave: (accountId: String, title: String, body: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(task?.title.orEmpty()) }
    var body by remember { mutableStateOf(task?.body.orEmpty()) }
    var member by remember {
        mutableStateOf(
            task?.accountId?.takeIf { id -> members.any { it.first == id } }
                ?: members.firstOrNull()?.first,
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (task == null) R.string.team_new_task else R.string.team_edit_task))
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(MAX_TITLE) },
                    label = { Text(stringResource(R.string.team_task_title)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it.take(MAX_BODY) },
                    label = { Text(stringResource(R.string.team_task_body)) },
                    minLines = 4,
                    maxLines = 8,
                )
                Text(stringResource(R.string.team_task_member))
                members.forEach { (id, name) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { member = id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = id == member, onClick = { member = id })
                        Text(name)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && body.isNotBlank() && member != null,
                onClick = { onSave(member!!, title.trim(), body) },
            ) { Text(stringResource(R.string.team_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
fun ResultDialog(task: Task, onSave: (String, Boolean) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var result by remember { mutableStateOf(task.result) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(task.title) },
        text = {
            Column {
                OutlinedTextField(
                    value = result,
                    onValueChange = { result = it.take(MAX_RESULT) },
                    label = { Text(stringResource(R.string.team_result)) },
                    minLines = 5,
                    maxLines = 10,
                )
                TextButton(
                    onClick = {
                        val clip = context.getSystemService(ClipboardManager::class.java)
                            .primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!text.isNullOrEmpty()) result = text.take(MAX_RESULT)
                    },
                ) { Text(stringResource(R.string.team_paste)) }
                TextButton(onClick = { onSave(result, true) }) {
                    Text(stringResource(R.string.team_send_done))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(result, false) }) {
                Text(stringResource(R.string.team_send_result))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
fun MemberPicker(
    members: List<Triple<String, String, String>>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.team_move)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (members.isEmpty()) Text(stringResource(R.string.team_no_other))
                members.forEach { (id, name, status) ->
                    ListItem(
                        modifier = Modifier.clickable { onPick(id) },
                        headlineContent = { Text(name) },
                        supportingContent = { Text(status) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
fun LimitedDialog(message: String, onMove: () -> Unit, onOpen: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.team_state_limited)) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onMove) { Text(stringResource(R.string.team_move)) }
        },
        dismissButton = {
            TextButton(onClick = onOpen) { Text(stringResource(R.string.team_open_anyway)) }
        },
    )
}
