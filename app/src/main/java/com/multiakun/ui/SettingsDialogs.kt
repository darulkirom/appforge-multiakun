package com.multiakun.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.webkit.WebViewCompat
import com.multiakun.R
import com.multiakun.ThemeMode

/**
 * Pengaturan tema. Mode terang/gelap memuat ulang activity (WebView membaca tema dari konteks),
 * sedangkan warna dinamis, palet aksen, dan AMOLED berlaku langsung.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeDialog(current: ThemeMode, onSelect: (ThemeMode) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings by ThemeState.state(context)
    val dynamicOn = settings.dynamic && dynamicSupported
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.theme), style = MaterialTheme.typography.headlineSmall)

            Text(
                stringResource(R.string.theme_mode),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val modes = ThemeMode.entries
                modes.forEachIndexed { index, mode ->
                    val label = when (mode) {
                        ThemeMode.SYSTEM -> R.string.theme_system
                        ThemeMode.LIGHT -> R.string.theme_light
                        ThemeMode.DARK -> R.string.theme_dark
                    }
                    SegmentedButton(
                        selected = mode == current,
                        onClick = { if (mode != current) onSelect(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                        label = { Text(stringResource(label)) },
                    )
                }
            }

            ListItem(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.large)
                    .clickable(enabled = dynamicSupported) {
                        ThemeState.update(context, settings.copy(dynamic = !settings.dynamic))
                    },
                colors = transparent,
                headlineContent = { Text(stringResource(R.string.theme_dynamic)) },
                supportingContent = { Text(stringResource(R.string.theme_dynamic_hint)) },
                trailingContent = {
                    Switch(
                        checked = dynamicOn,
                        onCheckedChange = { ThemeState.update(context, settings.copy(dynamic = it)) },
                        enabled = dynamicSupported,
                    )
                },
            )

            Text(
                stringResource(R.string.theme_accent),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .alpha(if (dynamicOn) 0.4f else 1f),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                com.multiakun.Palette.entries.forEach { palette ->
                    val selected = !dynamicOn && palette == settings.palette
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(palette.swatch())
                            .clickable(enabled = !dynamicOn) {
                                ThemeState.update(context, settings.copy(palette = palette))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Default.Check,
                                stringResource(palette.labelRes()),
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
            if (dynamicOn) {
                Text(
                    stringResource(R.string.theme_accent_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ListItem(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.large)
                    .clickable {
                        ThemeState.update(context, settings.copy(amoled = !settings.amoled))
                    },
                colors = transparent,
                headlineContent = { Text(stringResource(R.string.theme_amoled)) },
                supportingContent = { Text(stringResource(R.string.theme_amoled_hint)) },
                trailingContent = {
                    Switch(
                        checked = settings.amoled,
                        onCheckedChange = { ThemeState.update(context, settings.copy(amoled = it)) },
                    )
                },
            )

            Text(
                stringResource(R.string.theme_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun WebViewInfoDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val info = WebViewCompat.getCurrentWebViewPackage(context)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.webview_info)) },
        text = {
            Text(
                if (info == null) {
                    stringResource(R.string.webview_unknown)
                } else {
                    stringResource(R.string.webview_version, info.packageName, info.versionName.orEmpty())
                },
            )
        },
        confirmButton = {
            if (info != null) {
                TextButton(onClick = { openStore(context, info.packageName) }) {
                    Text(stringResource(R.string.webview_update))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}

private fun openStore(context: Context, pkg: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, R.string.no_app, Toast.LENGTH_SHORT).show() }
}
