package com.multiakun.ui

import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multiakun.R
import com.multiakun.team.Capture
import com.multiakun.team.Recording
import com.multiakun.team.TeamController

/** Selama bar ini tampil, teks yang disalin pengguna dikirim sebagai hasil tugas. */
@Composable
fun RecordingBar(team: TeamController, recording: Recording) {
    val context = LocalContext.current
    DisposableEffect(team) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val listener = ClipboardManager.OnPrimaryClipChangedListener {
            val text = runCatching {
                clipboard.primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.coerceToText(context)?.toString()
            }.getOrNull()
            if (text != null) {
                val message = when (team.capture(text)) {
                    Capture.ADDED -> R.string.record_added
                    Capture.FULL -> R.string.record_full
                    Capture.IGNORED -> null
                }
                message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            }
        }
        clipboard.addPrimaryClipChangedListener(listener)
        onDispose { clipboard.removePrimaryClipChangedListener(listener) }
    }

    val failed = team.failure != null
    val status = when {
        team.pending > 0 -> stringResource(R.string.record_sending)
        failed -> stringResource(R.string.record_failed)
        recording.result.isEmpty() -> stringResource(R.string.record_hint)
        else -> stringResource(R.string.record_saved, recording.result.length)
    }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                stringResource(R.string.record_title, recording.title),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(status, style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = { team.finish() }, enabled = recording.result.isNotEmpty()) {
                    Text(stringResource(R.string.record_done))
                }
                TextButton(onClick = { team.undo() }, enabled = recording.history.isNotEmpty()) {
                    Text(stringResource(R.string.record_undo))
                }
                if (failed) {
                    TextButton(onClick = { team.resend() }) {
                        Text(stringResource(R.string.record_resend))
                    }
                }
                TextButton(onClick = { team.stopRecording() }) {
                    Text(stringResource(R.string.record_stop))
                }
            }
        }
    }
}
