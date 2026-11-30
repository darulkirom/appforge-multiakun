@file:OptIn(ExperimentalMaterial3Api::class)

package com.multiakun.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.multiakun.Account
import com.multiakun.R

@Composable
fun ProfileSheet(
    account: Account,
    photo: ImageBitmap?,
    onOpenPage: (String) -> Unit,
    onHelp: (String) -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            ListItem(
                leadingContent = { Avatar(account.name, null, photo) },
                headlineContent = { Text(account.name) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            HorizontalDivider()
            val settings = stringResource(R.string.url_settings)
            val profile = stringResource(R.string.url_account)
            val usage = stringResource(R.string.url_usage)
            val billing = stringResource(R.string.url_billing)
            val help = stringResource(R.string.url_help)
            Entry(Icons.Default.Settings, R.string.menu_settings) { onOpenPage(settings) }
            Entry(Icons.Default.Person, R.string.menu_account) { onOpenPage(profile) }
            Entry(Icons.Default.DateRange, R.string.menu_usage) { onOpenPage(usage) }
            Entry(Icons.Default.ShoppingCart, R.string.menu_billing) { onOpenPage(billing) }
            Entry(Icons.Default.Info, R.string.menu_help) { onHelp(help) }
            HorizontalDivider()
            Entry(Icons.Default.ExitToApp, R.string.menu_logout, onLogout)
        }
    }
}

@Composable
private fun Entry(icon: ImageVector, label: Int, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(stringResource(label)) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
