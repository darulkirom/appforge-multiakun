package com.multiakun.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.multiakun.Account
import com.multiakun.AccountInfo
import com.multiakun.R
import java.util.Date

/** Muncul di tab Chat saat akun yang dipakai limit; menawarkan akun lain yang tersedia. */
@Composable
fun LimitBanner(
    name: String,
    info: AccountInfo,
    other: Account?,
    onSwitch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val message = if (info.resetAt > 0) {
        stringResource(
            R.string.ux_banner_limited_until,
            name,
            DateFormat.format("HH:mm", Date(info.resetAt)).toString(),
        )
    } else {
        stringResource(R.string.ux_banner_limited, name)
    }
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
                if (other != null) {
                    TextButton(onClick = onSwitch) {
                        Text(stringResource(R.string.ux_banner_switch, other.name))
                    }
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, stringResource(R.string.ux_banner_dismiss))
            }
        }
    }
}
