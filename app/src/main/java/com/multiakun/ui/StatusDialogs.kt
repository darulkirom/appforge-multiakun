package com.multiakun.ui

import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.multiakun.R
import com.multiakun.update.UpdateController
import java.util.Calendar

/** Tidak bisa ditutup selama offline. */
@Composable
fun OfflineDialog(checking: Boolean, onRetry: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.offline_title)) },
        text = { Text(stringResource(R.string.offline_body)) },
        confirmButton = {
            TextButton(onClick = onRetry, enabled = !checking) {
                Text(stringResource(if (checking) R.string.offline_checking else R.string.offline_retry))
            }
        },
    )
}

@Composable
fun UpdateDialogs(updates: UpdateController) {
    val context = LocalContext.current
    val release = updates.available
    if (updates.ready) {
        AlertDialog(
            onDismissRequest = updates::dismissReady,
            title = { Text(stringResource(R.string.update_ready_title)) },
            text = { Text(stringResource(R.string.update_ready_body)) },
            confirmButton = {
                TextButton(onClick = updates::installReady) {
                    Text(stringResource(R.string.update_install))
                }
            },
            dismissButton = {
                TextButton(onClick = updates::dismissReady) {
                    Text(stringResource(R.string.update_later))
                }
            },
        )
    } else if (updates.prompt && release != null) {
        AlertDialog(
            onDismissRequest = updates::later,
            title = { Text(stringResource(R.string.update_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Text(
                            stringResource(
                                R.string.update_chip,
                                release.version,
                                Formatter.formatShortFileSize(context, release.size),
                            ),
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Text(
                        stringResource(R.string.update_whats_new),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    // Daftar panjang digulir di dalam dialog; tombol tetap terlihat.
                    Column(
                        Modifier
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (release.notes.isEmpty()) {
                            Text(
                                stringResource(R.string.update_no_notes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            release.notes.forEach { note ->
                                Row {
                                    Text("•", Modifier.padding(end = 8.dp))
                                    Text(note, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.update_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = updates::updateNow, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.update_now))
                    }
                    FilledTonalButton(
                        onClick = {
                            val now = Calendar.getInstance()
                            TimePickerDialog(
                                context,
                                { _, hour, minute -> updates.schedule(hour, minute) },
                                now.get(Calendar.HOUR_OF_DAY),
                                now.get(Calendar.MINUTE),
                                DateFormat.is24HourFormat(context),
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.update_schedule)) }
                    TextButton(onClick = updates::later, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.update_later))
                    }
                }
            },
        )
    }
}
