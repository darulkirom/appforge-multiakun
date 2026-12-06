package com.multiakun.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.multiakun.R
import com.multiakun.sync.Failure
import com.multiakun.sync.SyncController
import java.util.Date

private enum class Confirm { NONE, RESTORE, FORGET }

/** Ketuk untuk menampilkan pengaturan sinkronisasi di bawahnya. */
@Composable
fun SyncItem(sync: SyncController) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val status = when {
        sync.busy -> stringResource(R.string.sync_busy)
        sync.autoFailed -> stringResource(R.string.sync_auto_failed)
        sync.lastSync > 0 -> stringResource(
            R.string.sync_last,
            DateFormat.format("dd/MM HH:mm", Date(sync.lastSync)).toString(),
        )
        else -> stringResource(R.string.sync_never)
    }
    LaunchedEffect(Unit) { sync.reload() }
    ListItem(
        modifier = Modifier.clickable { expanded = !expanded },
        headlineContent = { Text(stringResource(R.string.sync_title)) },
        supportingContent = { Text(status) },
        trailingContent = {
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                null,
            )
        },
    )
    AnimatedVisibility(expanded) { SyncForm(sync) }
}

@Composable
private fun SyncForm(sync: SyncController) {
    var url by rememberSaveable { mutableStateOf(sync.url) }
    // Token dan kata sandi sengaja tidak ikut disimpan ke state instance.
    var token by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(Confirm.NONE) }
    val idle = !sync.busy

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Hint(R.string.sync_explain)
        Field(url, R.string.sync_url, KeyboardType.Uri, secret = false) { url = it.trim() }
        Field(
            token,
            if (sync.hasToken) R.string.sync_token_saved else R.string.sync_token,
            KeyboardType.Password,
            secret = true,
        ) { token = it.trim() }
        Field(
            password,
            if (sync.hasPassword) R.string.sync_password_saved else R.string.sync_password,
            KeyboardType.Password,
            secret = true,
        ) { password = it }
        Hint(R.string.sync_password_warning)
        sync.failure?.let {
            Text(stringResource(message(it)), color = MaterialTheme.colorScheme.error)
        }
        if (sync.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { sync.backup(url, token, password) },
                enabled = idle,
            ) { Text(stringResource(R.string.sync_backup)) }
            OutlinedButton(
                onClick = { confirm = Confirm.RESTORE },
                enabled = idle,
            ) { Text(stringResource(R.string.sync_restore)) }
        }
        ListItem(
            headlineContent = { Text(stringResource(R.string.sync_auto)) },
            supportingContent = { Text(stringResource(R.string.sync_auto_hint)) },
            trailingContent = {
                Switch(
                    checked = sync.auto,
                    onCheckedChange = sync::enableAuto,
                    // Aktif setelah sekali berhasil, agar cadangan tidak tertimpa.
                    enabled = sync.lastSync > 0,
                )
            },
        )
        if (sync.hasToken) {
            TextButton(onClick = { confirm = Confirm.FORGET }, enabled = idle) {
                Text(stringResource(R.string.sync_forget))
            }
        }
    }

    val close = { confirm = Confirm.NONE }
    when (confirm) {
        Confirm.NONE -> Unit
        Confirm.RESTORE -> ConfirmDialog(
            message = stringResource(R.string.sync_restore_confirm),
            confirmLabel = R.string.sync_restore,
            onConfirm = {
                close()
                sync.restore(url, token, password)
            },
            onDismiss = close,
        )
        Confirm.FORGET -> ConfirmDialog(
            message = stringResource(R.string.sync_forget_confirm),
            confirmLabel = R.string.sync_forget,
            onConfirm = {
                close()
                token = ""
                password = ""
                sync.forget()
            },
            onDismiss = close,
        )
    }
}

@Composable
private fun Field(
    value: String,
    label: Int,
    type: KeyboardType,
    secret: Boolean,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (secret) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
    )
}

@Composable
private fun Hint(text: Int) {
    Text(
        stringResource(text),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

private fun message(failure: Failure): Int = when (failure) {
    Failure.URL -> R.string.sync_error_url
    Failure.TOKEN -> R.string.sync_error_token
    Failure.PASSWORD_SHORT -> R.string.sync_error_short
    Failure.NEED_PASSWORD -> R.string.sync_error_need_password
    Failure.WRONG_PASSWORD -> R.string.sync_error_wrong_password
    Failure.NO_BACKUP -> R.string.sync_error_no_backup
    Failure.NO_LOGIN -> R.string.sync_error_no_login
    Failure.NETWORK -> R.string.sync_error_network
    Failure.SERVER -> R.string.sync_error_server
    Failure.BAD_DATA -> R.string.sync_error_data
    Failure.STALE -> R.string.sync_error_stale
}
