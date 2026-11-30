package com.multiakun.ui

import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
                Text(
                    stringResource(
                        R.string.update_body,
                        release.version,
                        Formatter.formatShortFileSize(context, release.size),
                    ),
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = updates::updateNow) {
                        Text(stringResource(R.string.update_now))
                    }
                    TextButton(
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
                    ) { Text(stringResource(R.string.update_schedule)) }
                    TextButton(onClick = updates::later) {
                        Text(stringResource(R.string.update_later))
                    }
                }
            },
        )
    }
}
