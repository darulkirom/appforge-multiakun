package com.multiakun.ui

import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import com.multiakun.R
import com.multiakun.ThemeMode
import com.multiakun.security.LocalSecurity
import com.multiakun.sync.SyncController
import com.multiakun.update.CheckResult
import com.multiakun.update.UpdateController
import java.util.Date

@Composable
fun SettingsTab(
    modifier: Modifier,
    theme: ThemeMode,
    activeName: String,
    updates: UpdateController,
    sync: SyncController,
    onTheme: () -> Unit,
    onPasteLink: () -> Unit,
    onWebView: () -> Unit,
) {
    val context = LocalContext.current
    val security = LocalSecurity.current
    val appearance by ThemeState.state(context)
    val themeLabel = when (theme) {
        ThemeMode.SYSTEM -> R.string.theme_system
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
    }
    val accent = if (appearance.dynamic && dynamicSupported) {
        stringResource(R.string.theme_dynamic_short)
    } else {
        stringResource(appearance.palette.labelRes())
    }
    val amoled = if (appearance.amoled) " · " + stringResource(R.string.theme_amoled_short) else ""
    val themeSummary = stringResource(themeLabel) + " · " + accent + amoled
    Column(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
    ) {
        Section(R.string.section_display) {
            Item(stringResource(R.string.theme), themeSummary, onTheme)
            Item(
                stringResource(R.string.paste_link),
                stringResource(R.string.paste_link_for, activeName),
                onPasteLink,
            )
            Item(stringResource(R.string.webview_info), null, onWebView)
            SyncItem(sync)
        }
        if (security != null) {
            Section(R.string.section_security) {
                SwitchItem(R.string.lock_title, R.string.lock_hint, security.lock) { on ->
                    if (!security.setLock(on)) {
                        Toast.makeText(context, R.string.lock_unavailable, Toast.LENGTH_LONG).show()
                    }
                }
                SwitchItem(R.string.secure_title, R.string.secure_hint, security.secure) {
                    security.setSecure(it)
                }
            }
        }
        Section(R.string.section_app) {
            AboutItem()
            UpdateItem(updates)
        }
    }
}

/** Kelompok pengaturan dalam kartu bersudut besar di atas latar wadah, gaya expressive. */
@Composable
private fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Header(title)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(content = content)
    }
}

@Composable
private fun SwitchItem(title: Int, hint: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable { onChange(!checked) },
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(hint)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
    )
}

/** Ketuk untuk menampilkan atau menyembunyikan info versi di bawahnya. */
@Composable
private fun AboutItem() {
    val context = LocalContext.current
    val info = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { expanded = !expanded },
        headlineContent = { Text(stringResource(R.string.about)) },
        trailingContent = {
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                null,
            )
        },
    )
    AnimatedVisibility(expanded) {
        Text(
            stringResource(
                R.string.about_body,
                stringResource(R.string.app_name),
                info.versionName.orEmpty(),
                PackageInfoCompat.getLongVersionCode(info),
            ),
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun UpdateItem(updates: UpdateController) {
    val context = LocalContext.current
    val progress = updates.progress
    val release = updates.available
    val error = updates.error
    val scheduled = updates.scheduledAt > 0 && progress == null
    val status = when {
        updates.checking -> stringResource(R.string.update_checking)
        progress != null -> stringResource(R.string.update_downloading, progress)
        scheduled -> stringResource(
            R.string.update_scheduled,
            DateFormat.format("dd/MM HH:mm", Date(updates.scheduledAt)).toString(),
        )
        error != null -> stringResource(R.string.update_failed, error)
        release != null -> stringResource(R.string.update_available, release.version)
        updates.result == CheckResult.LATEST -> stringResource(R.string.update_latest)
        updates.result == CheckResult.FAILED -> stringResource(R.string.update_check_failed)
        else -> stringResource(R.string.update_tap)
    }
    ListItem(
        modifier = Modifier.clickable(enabled = progress == null) {
            if (updates.ready) {
                updates.installReady()
            } else if (release != null) {
                updates.showPrompt()
            } else {
                updates.check(manual = true)
            }
        },
        headlineContent = { Text(stringResource(R.string.update_check)) },
        supportingContent = { Text(status) },
        trailingContent = if (scheduled) {
            {
                TextButton(onClick = { updates.cancelSchedule() }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        } else {
            null
        },
    )
    // Pastikan status tersimpan terbaru saat tab dibuka.
    remember(context) { updates.reload() }
}

@Composable
private fun Header(title: Int) {
    Text(
        stringResource(title),
        Modifier.padding(start = 28.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun Item(title: String, subtitle: String?, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(title) },
        supportingContent = if (subtitle != null) {
            { Text(subtitle) }
        } else {
            null
        },
    )
}
